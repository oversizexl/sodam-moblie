package org.sodahub.sodam.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class RadioCategory(
    val id: String,
    val name: String,
)

data class RadioProvince(
    val code: String,
    val name: String,
)

data class RadioStation(
    val id: String,
    val name: String,
    val subtitle: String,
    val coverUrl: String,
    val streamUrl: String,
    val freqTag: String,
    val provinceName: String = "",
    val isListenbackOnly: Boolean = false,
)

data class RadioProgram(
    val id: String,
    val name: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val startLabel: String,
    val endLabel: String,
    val replayUrl: String,
    val coverUrl: String,
) {
    fun isLiveAt(nowMs: Long): Boolean =
        startTimeMs > 0L && endTimeMs > 0L && nowMs in startTimeMs..endTimeMs

    fun isUpcomingAt(nowMs: Long): Boolean =
        startTimeMs > 0L && nowMs < startTimeMs
}

/**
 * 云听电台数据源客户端 + 个人收藏本地快照持久化。
 * 纯 Kotlin 实现，不依赖 Rust FFI，与汽水音乐接口完全隔离。
 */
internal object RadioRepository {
    private const val SIGN_KEY = "f0fc4c668392f9f9a447e48584c214ee"
    private const val BASE_URL = "https://ytmsout.radio.cn"
    private const val STATION_CACHE_TTL_MS = 5 * 60_000L
    private const val STREAM_URL_MAX_AGE_MS = 30 * 60_000L
    private val STREAM_TIME_PARAM_REGEX = Regex("""(?:^|[?&])time=([0-9a-fA-F]+)""")

    private data class CachedStationList(
        val items: List<RadioStation>,
        val fetchedAtMs: Long,
    )

    private var favoritesFile: File? = null
    private var lastStationFile: File? = null
    private var allIndexFile: File? = null
    private var lastProvinceFile: File? = null

    val favorites = mutableStateListOf<RadioStation>()
    var categories by mutableStateOf<List<RadioCategory>>(emptyList())
        private set
    var provinces by mutableStateOf<List<RadioProvince>>(emptyList())
        private set
    var featuredStations by mutableStateOf<List<RadioStation>>(emptyList())
        private set
    var lastStation by mutableStateOf<RadioStation?>(null)
        private set
    var lastProvinceCode by mutableStateOf("0")
        private set
    var lastProvinceName by mutableStateOf("全国")
        private set
    var allStationsIndex by mutableStateOf<List<RadioStation>>(emptyList())
        private set
    var indexProgress by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    private var allBroadcastCache: List<RadioStation> = emptyList()
    private val programsCache = ConcurrentHashMap<String, List<RadioProgram>>()
    private val broadcastsCache = ConcurrentHashMap<String, CachedStationList>()
    @Volatile
    private var listenbackCache: CachedStationList? = null

    // 列表页筛选与搜索态内存保留：从播放详情页返回列表时不重置筛选、不重复拉取接口。
    var savedFilterTabKey: String = "All"
    var savedCategoryId: String = "0"
    var savedSearchExpanded: Boolean = false
    var savedSearchQuery: String = ""

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initMutex = Mutex()
    @Volatile
    private var initialized = false
    @Volatile
    private var indexingInProgress = false

    suspend fun init(context: Context) {
        if (initialized) return
        val appCtx = context.applicationContext
        initMutex.withLock {
            if (initialized) return
            val favFile = favoritesFile ?: File(appCtx.filesDir, "radio_favorites.json").also { favoritesFile = it }
            val lastFile = lastStationFile ?: File(appCtx.filesDir, "radio_last_station.json").also { lastStationFile = it }
            val idxFile = allIndexFile ?: File(appCtx.filesDir, "radio_all_index.json").also { allIndexFile = it }
            val provFile = lastProvinceFile ?: File(appCtx.filesDir, "radio_last_province.json").also { lastProvinceFile = it }

            val diskData = withContext(Dispatchers.IO) {
                val favs = parseFavoritesFromFile(favFile)
                val last = parseLastStationFromFile(lastFile)
                val indexList = parseAllIndexFromFile(idxFile)
                val prov = parseLastProvinceFromFile(provFile)
                DiskSnapshot(favs, last, indexList, prov)
            }
            if (diskData.favorites.isNotEmpty() && favorites.isEmpty()) {
                favorites.addAll(diskData.favorites)
            }
            if (diskData.lastStation != null && lastStation == null) {
                lastStation = diskData.lastStation
            }
            if (diskData.allIndex.isNotEmpty() && allStationsIndex.isEmpty()) {
                allStationsIndex = diskData.allIndex
            }
            if (diskData.lastProvince != null) {
                lastProvinceCode = diskData.lastProvince.first
                lastProvinceName = diskData.lastProvince.second
            }
            initialized = true
        }
    }

    private data class DiskSnapshot(
        val favorites: List<RadioStation>,
        val lastStation: RadioStation?,
        val allIndex: List<RadioStation>,
        val lastProvince: Pair<String, String>?,
    )

    fun saveLastProvince(code: String, name: String) {
        lastProvinceCode = code
        lastProvinceName = if (code == "0") "全国" else name
        val target = lastProvinceFile ?: return
        val payload = JSONObject().apply {
            put("code", lastProvinceCode)
            put("name", lastProvinceName)
        }.toString()
        ioScope.launch {
            runCatching {
                target.parentFile?.mkdirs()
                target.writeText(payload)
            }
        }
    }

    private fun parseLastProvinceFromFile(file: File): Pair<String, String>? {
        val text = runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull().orEmpty()
        if (text.isBlank()) return null
        return runCatching {
            val obj = JSONObject(text)
            val code = obj.optString("code", "0").ifBlank { "0" }
            val name = obj.optString("name", "全国").ifBlank { "全国" }
            code to (if (code == "0") "全国" else name)
        }.getOrNull()
    }

    fun isFavorite(stationId: String): Boolean = favorites.any { it.id == stationId }

    fun toggleFavorite(station: RadioStation): Boolean {
        val existingIdx = favorites.indexOfFirst { it.id == station.id }
        val nowLiked = if (existingIdx >= 0) {
            favorites.removeAt(existingIdx)
            false
        } else {
            favorites.add(0, station)
            true
        }
        saveFavoritesToDisk()
        return nowLiked
    }

    fun recordLastPlayed(station: RadioStation) {
        lastStation = station
        val target = lastStationFile ?: return
        val payload = stationToJson(station).toString()
        ioScope.launch {
            runCatching {
                target.parentFile?.mkdirs()
                target.writeText(payload)
            }
        }
    }

    suspend fun loadDiscoveryFeatured(force: Boolean = false): List<RadioStation> = withContext(Dispatchers.IO) {
        if (!force && featuredStations.isNotEmpty()) {
            return@withContext featuredStations
        }
        val list = fetchBroadcasts("0", "0").getOrElse { emptyList() }
        if (list.isNotEmpty()) {
            allBroadcastCache = list
            featuredStations = list.take(10)
        }
        featuredStations
    }

    suspend fun ensureFiltersLoaded() = withContext(Dispatchers.IO) {
        ensureFiltersLoadedSync()
    }

    private fun ensureFiltersLoadedSync() {
        if (categories.isEmpty()) {
            runCatching { apiGet("/web/appCategory/list/all") }.onSuccess { json ->
                val arr = json.optJSONArray("data") ?: JSONArray()
                val parsed = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").ifBlank { "0" }
                        val name = obj.optString("categoryName").ifBlank { "全部分类" }
                        add(RadioCategory(id = id, name = name))
                    }
                }
                if (parsed.isNotEmpty()) categories = parsed
            }
        }
        if (provinces.isEmpty()) {
            runCatching { apiGet("/web/appProvince/list/all") }.onSuccess { json ->
                val arr = json.optJSONArray("data") ?: JSONArray()
                val parsed = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val code = obj.optString("provinceCode").ifBlank { "0" }
                        val name = obj.optString("provinceName").ifBlank { "全部地区" }
                        add(RadioProvince(code = code, name = name))
                    }
                }
                if (parsed.isNotEmpty()) provinces = parsed
            }
        }
    }

    fun isStreamUrlLikelyStale(
        streamUrl: String,
        maxAgeMs: Long = STREAM_URL_MAX_AGE_MS,
    ): Boolean {
        if (streamUrl.isBlank()) return true
        val match = STREAM_TIME_PARAM_REGEX.find(streamUrl) ?: return false
        val tsSec = match.groupValues[1].toLongOrNull(16) ?: return false
        val ageMs = System.currentTimeMillis() - tsSec * 1000L
        return ageMs > maxAgeMs
    }

    fun peekCachedBroadcasts(categoryId: String, provinceCode: String): List<RadioStation>? {
        val entry = broadcastsCache["$categoryId|$provinceCode"] ?: return null
        if (System.currentTimeMillis() - entry.fetchedAtMs > STATION_CACHE_TTL_MS) return null
        return entry.items
    }

    fun peekCachedListenback(): List<RadioStation>? {
        val entry = listenbackCache ?: return null
        if (System.currentTimeMillis() - entry.fetchedAtMs > STATION_CACHE_TTL_MS) return null
        return entry.items
    }

    suspend fun fetchBroadcasts(
        categoryId: String,
        provinceCode: String,
        provinceLabel: String = "",
        force: Boolean = false,
    ): Result<List<RadioStation>> = withContext(Dispatchers.IO) {
        fetchBroadcastsSync(
            categoryId = categoryId,
            provinceCode = provinceCode,
            provinceLabel = provinceLabel,
            force = force,
        )
    }

    private fun fetchBroadcastsSync(
        categoryId: String,
        provinceCode: String,
        provinceLabel: String = "",
        force: Boolean = false,
    ): Result<List<RadioStation>> {
        if (!force) {
            peekCachedBroadcasts(categoryId, provinceCode)?.let { return Result.success(it) }
        }
        return runCatching {
            val res = apiGet(
                path = "/web/appBroadcast/list",
                params = mapOf(
                    "categoryId" to categoryId,
                    "provinceCode" to provinceCode,
                ),
            )
            val arr = res.optJSONArray("data") ?: JSONArray()
            val list = parseStationArray(arr, listenbackMode = false, provinceName = provinceLabel)
            broadcastsCache["$categoryId|$provinceCode"] = CachedStationList(list, System.currentTimeMillis())
            if (categoryId == "0" && provinceCode == "0" && list.isNotEmpty()) {
                allBroadcastCache = list
                if (featuredStations.isEmpty()) featuredStations = list.take(10)
            }
            if (list.isNotEmpty()) {
                applyFreshStationsToState(list)
            }
            list
        }
    }

    private fun resolveProvinceCandidates(station: RadioStation): List<RadioProvince> {
        val label = station.provinceName.trim()
        val matched = if (label.isNotBlank()) {
            provinces.firstOrNull {
                it.code != "0" && (it.name == label || label.contains(it.name) || it.name.contains(label))
            }
        } else {
            null
        }
        return buildList {
            if (matched != null) add(matched)
            add(RadioProvince("0", ""))
            if (lastProvinceCode.isNotBlank() && lastProvinceCode != "0" && matched?.code != lastProvinceCode) {
                provinces.firstOrNull { it.code == lastProvinceCode }?.let { add(it) }
            }
        }.distinctBy { it.code }
    }

    private fun mergeResolvedStation(original: RadioStation, fresh: RadioStation): RadioStation {
        val mergedProvince = fresh.provinceName.ifBlank { original.provinceName }
        return if (mergedProvince == fresh.provinceName) fresh else fresh.copy(provinceName = mergedProvince)
    }

    /**
     * 同步刷新单个电台的最新直播流地址。
     * 收藏 / 最近播放 / 本地索引中保存的 `streamUrl` 含有服务端时效签名（`time=<hex>&key=...`），
     * 过期后会返回 HTTP 403；起播前或遇到播放错误时通过所属地区台表刷新签名即可恢复播放。
     */
    fun refreshStationStreamBlocking(station: RadioStation, force: Boolean = false): RadioStation {
        if (!force && !isStreamUrlLikelyStale(station.streamUrl)) {
            return station
        }
        if (!force) {
            val nowMs = System.currentTimeMillis()
            for (entry in broadcastsCache.values) {
                if (nowMs - entry.fetchedAtMs > STATION_CACHE_TTL_MS) continue
                val cachedFresh = entry.items.firstOrNull {
                    it.id == station.id && it.streamUrl.isNotBlank() && !isStreamUrlLikelyStale(it.streamUrl)
                }
                if (cachedFresh != null) {
                    val resolved = mergeResolvedStation(station, cachedFresh)
                    applyFreshStationsToState(listOf(resolved))
                    return resolved
                }
            }
        }

        ensureFiltersLoadedSync()
        val triedCodes = HashSet<String>()
        val primaryCandidates = resolveProvinceCandidates(station)
        for (prov in primaryCandidates) {
            triedCodes.add(prov.code)
            val list = fetchBroadcastsSync(
                categoryId = "0",
                provinceCode = prov.code,
                provinceLabel = if (prov.code == "0") "" else prov.name,
                force = force,
            ).getOrNull().orEmpty()
            val hit = list.firstOrNull { it.id == station.id && it.streamUrl.isNotBlank() }
            if (hit != null) {
                return mergeResolvedStation(station, hit)
            }
        }

        // 若本地记录缺失所属省份且不在央广列表中，兜底并发扫描剩余省市台表定位最新流地址。
        val remaining = provinces.filter { it.code != "0" && triedCodes.add(it.code) }
        if (remaining.isNotEmpty()) {
            val found = runBlocking {
                val gate = Semaphore(6)
                coroutineScope {
                    remaining.map { prov ->
                        async(Dispatchers.IO) {
                            val list = gate.withPermit {
                                fetchBroadcastsSync(
                                    categoryId = "0",
                                    provinceCode = prov.code,
                                    provinceLabel = prov.name,
                                    force = force,
                                ).getOrNull().orEmpty()
                            }
                            list.firstOrNull { it.id == station.id && it.streamUrl.isNotBlank() }
                        }
                    }.awaitAll().firstOrNull { it != null }
                }
            }
            if (found != null) {
                return mergeResolvedStation(station, found)
            }
        }
        return station
    }

    /** 刷新收藏列表中流地址为空或签名可能已过期的电台元数据。 */
    suspend fun refreshStaleFavorites() = withContext(Dispatchers.IO) {
        val snapshot = favorites.toList()
        val staleList = snapshot.filter { !it.isListenbackOnly && isStreamUrlLikelyStale(it.streamUrl) }
        if (staleList.isEmpty()) return@withContext

        ensureFiltersLoadedSync()
        val targetProvinces = staleList
            .flatMap { resolveProvinceCandidates(it) }
            .distinctBy { it.code }

        val gate = Semaphore(4)
        val fetchedIds = coroutineScope {
            targetProvinces.map { prov ->
                async {
                    gate.withPermit {
                        fetchBroadcastsSync(
                            categoryId = "0",
                            provinceCode = prov.code,
                            provinceLabel = if (prov.code == "0") "" else prov.name,
                            force = true,
                        ).getOrNull().orEmpty()
                            .filter { it.streamUrl.isNotBlank() }
                            .map { it.id }
                    }
                }
            }.awaitAll().flatten().toHashSet()
        }

        // 对仍未命中（通常为无省份记录的地方台）执行单台兜底解析。
        val unresolved = staleList.filter { it.id !in fetchedIds }
        for (fav in unresolved) {
            refreshStationStreamBlocking(fav, force = true)
        }
    }

    /**
     * 在仓库独立作用域后台异步构建全国 32 省市电台索引：
     * 进入 FM 电台列表时即可触发，不阻塞首屏列表展示，也不会在用户切往播放页时被 UI 协程取消。
     */
    fun ensureNationalSearchIndexAsync(force: Boolean = false) {
        if (indexingInProgress) return
        if (!force && hasFreshNationalIndex()) return
        ioScope.launch {
            ensureNationalSearchIndex(force = force)
        }
    }

    private fun hasFreshNationalIndex(): Boolean {
        if (allStationsIndex.size <= 50) return false
        val indexFile = allIndexFile ?: return true
        if (!indexFile.isFile) return false
        val ageMs = System.currentTimeMillis() - indexFile.lastModified()
        return ageMs < 24 * 60 * 60 * 1000L
    }

    /**
     * 拉取全国 32 省市全部台表构建跨省全文搜索索引（并发 6 路，仅在需要跨省搜索且本地未缓存时拉取）。
     * 解决接口 `provinceCode=0` 仅返回 19 个央广台、导致无法直接搜到省市台（如邯郸）的问题。
     */
    suspend fun ensureNationalSearchIndex(force: Boolean = false) = withContext(Dispatchers.IO) {
        if (indexingInProgress) return@withContext
        if (!force && hasFreshNationalIndex()) return@withContext

        indexingInProgress = true
        try {
            ensureFiltersLoaded()
            val targets = buildList {
                add(RadioProvince("0", "央广"))
                provinces.filter { it.code != "0" }.forEach { add(it) }
            }
            val total = targets.size.coerceAtLeast(1)
            var doneCount = 0
            indexProgress = 0 to total

            val merged = LinkedHashMap<String, RadioStation>()
            allStationsIndex.forEach { merged[it.id] = it }

            val gate = Semaphore(6)
            coroutineScope {
                targets.map { prov ->
                    async {
                        val list = gate.withPermit {
                            fetchBroadcasts(
                                categoryId = "0",
                                provinceCode = prov.code,
                                provinceLabel = if (prov.code == "0") "" else prov.name,
                            ).getOrNull().orEmpty()
                        }
                        synchronized(merged) {
                            for (s in list) {
                                merged.putIfAbsent(s.id, s)
                            }
                            doneCount++
                            indexProgress = doneCount to total
                            if (doneCount % 4 == 0 || doneCount == total) {
                                allStationsIndex = merged.values.toList()
                            }
                        }
                    }
                }.awaitAll()
            }
            allStationsIndex = merged.values.toList()
            saveAllIndexToDisk(allStationsIndex)
        } finally {
            indexProgress = null
            indexingInProgress = false
        }
    }

    /** 供后台服务同步查询当前正在直播的节目名称，不阻塞主线程。 */
    fun fetchCurrentLiveProgramBlocking(station: RadioStation): RadioProgram? {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val cacheKey = "${station.id}_$today"
        val cached = programsCache[cacheKey]
        val list = cached ?: runCatching {
            val res = apiGet(
                path = "/web/appProgram/listByDate",
                params = mapOf(
                    "date" to today,
                    "broadcastId" to station.id,
                ),
            )
            parseProgramArray(res.optJSONArray("data") ?: JSONArray(), station.coverUrl, station.id)
                .also { programsCache[cacheKey] = it }
        }.getOrNull().orEmpty()
        val nowMs = System.currentTimeMillis()
        return list.firstOrNull { it.isLiveAt(nowMs) }
    }

    suspend fun fetchListenbackList(force: Boolean = false): Result<List<RadioStation>> = withContext(Dispatchers.IO) {
        if (!force) {
            peekCachedListenback()?.let { return@withContext Result.success(it) }
        }
        runCatching {
            if (allBroadcastCache.isEmpty()) {
                fetchBroadcasts("0", "0")
            }
            val res = apiGet(
                path = "/web/appBroadcast/listenbackList",
                params = mapOf("provinceCode" to ""),
            )
            val arr = res.optJSONArray("data") ?: JSONArray()
            val list = parseStationArray(arr, listenbackMode = true)
            listenbackCache = CachedStationList(list, System.currentTimeMillis())
            list
        }
    }

    suspend fun fetchTodayPrograms(
        station: RadioStation,
        force: Boolean = false,
    ): Result<List<RadioProgram>> = withContext(Dispatchers.IO) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val cacheKey = "${station.id}_$today"
        if (!force) {
            programsCache[cacheKey]?.let { return@withContext Result.success(it) }
        }
        runCatching {
            val res = apiGet(
                path = "/web/appProgram/listByDate",
                params = mapOf(
                    "date" to today,
                    "broadcastId" to station.id,
                ),
            )
            val arr = res.optJSONArray("data") ?: JSONArray()
            val list = parseProgramArray(arr, station.coverUrl, station.id)
            programsCache[cacheKey] = list
            list
        }
    }

    private fun parseProgramArray(
        arr: JSONArray,
        defaultCover: String,
        stationId: String,
    ): List<RadioProgram> {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("programName")
                    .ifBlank { obj.optString("name") }
                    .ifBlank { obj.optString("title") }
                    .ifBlank { "广播节目" }
                val startMs = obj.optLong("startTime", 0L)
                val endMs = obj.optLong("endTime", 0L)
                val startLabel = if (startMs > 0L) timeFmt.format(Date(startMs)) else "--:--"
                val endLabel = if (endMs > 0L) timeFmt.format(Date(endMs)) else "--:--"
                val replayUrl = obj.optString("playUrlHigh")
                    .ifBlank { obj.optString("playUrlLow") }
                    .ifBlank { obj.optString("downloadUrl") }
                val cover = obj.optString("image")
                    .ifBlank { obj.optString("imageLong") }
                    .ifBlank { defaultCover }
                val pid = obj.optString("id").ifBlank { "${stationId}_$i" }
                add(
                    RadioProgram(
                        id = pid,
                        name = name,
                        startTimeMs = startMs,
                        endTimeMs = endMs,
                        startLabel = startLabel,
                        endLabel = endLabel,
                        replayUrl = replayUrl,
                        coverUrl = cover,
                    ),
                )
            }
        }
    }

    private fun parseStationArray(
        arr: JSONArray,
        listenbackMode: Boolean,
        provinceName: String = "",
    ): List<RadioStation> {
        val cacheById = allBroadcastCache.associateBy { it.id }
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = firstNonBlank(
                    obj.optString("id"),
                    obj.optString("contentId"),
                    obj.optString("broadcastId"),
                )
                if (id.isBlank()) continue
                val title = firstNonBlank(
                    obj.optString("broadcastName"),
                    obj.optString("title"),
                    obj.optString("name"),
                ).ifBlank { "未知电台" }
                val rawSub = obj.optString("subtitle")
                    .removePrefix("正在直播：")
                    .removePrefix("正在直播:")
                    .trim()
                val sub = rawSub.ifBlank {
                    if (listenbackMode) "央广回听频道" else "在线广播"
                }
                var stream = firstNonBlank(
                    obj.optString("playUrlMulti"),
                    obj.optString("mp3PlayUrlHigh"),
                    obj.optString("mp3PlayUrlLow"),
                    obj.optString("playUrlLow"),
                )
                var cover = obj.optString("image")
                if (listenbackMode) {
                    val cached = cacheById[id]
                    if (cached != null) {
                        if (cover.isBlank()) cover = cached.coverUrl
                        if (stream.isBlank()) stream = cached.streamUrl
                    }
                }
                val freq = extractFreqTag(title, hasStream = stream.isNotBlank())
                add(
                    RadioStation(
                        id = id,
                        name = title,
                        subtitle = sub,
                        coverUrl = cover,
                        streamUrl = stream,
                        freqTag = freq,
                        provinceName = provinceName,
                        isListenbackOnly = stream.isBlank(),
                    ),
                )
            }
        }
    }

    private fun extractFreqTag(title: String, hasStream: Boolean): String {
        val decimalMatch = Regex("""(\d{2,3}\.\d)""").find(title)
        if (decimalMatch != null) return "FM ${decimalMatch.groupValues[1]}"
        // 部分地方台名使用无小数点频点（如“张家口986”“动听1011”），限定国内 FM 87.0–107.9 整数倍频段避免误匹配年份。
        val compactMatch = Regex("""(?:^|[^0-9])(8[7-9]\d|9\d\d|10[0-7]\d)(?:$|[^0-9])""").find(title)
        if (compactMatch != null) {
            val digits = compactMatch.groupValues[1]
            val mhz = "${digits.dropLast(1)}.${digits.last()}"
            return "FM $mhz"
        }
        return if (hasStream) "正在直播" else "回听"
    }

    private fun applyFreshStationsToState(freshList: List<RadioStation>) {
        if (freshList.isEmpty()) return
        val freshById = freshList.associateBy { it.id }
        val updateOnMain = {
            var favChanged = false
            for (i in favorites.indices) {
                val fav = favorites[i]
                val fresh = freshById[fav.id] ?: continue
                val merged = mergeResolvedStation(fav, fresh)
                if (merged != fav) {
                    favorites[i] = merged
                    favChanged = true
                }
            }
            if (favChanged) saveFavoritesToDisk()

            val currentLast = lastStation
            if (currentLast != null) {
                freshById[currentLast.id]?.let { fresh ->
                    val merged = mergeResolvedStation(currentLast, fresh)
                    if (merged != currentLast) {
                        recordLastPlayed(merged)
                    }
                }
            }

            if (allStationsIndex.isNotEmpty()) {
                var idxChanged = false
                val updatedIndex = allStationsIndex.map { existing ->
                    val fresh = freshById[existing.id] ?: return@map existing
                    val merged = mergeResolvedStation(existing, fresh)
                    if (merged != existing) {
                        idxChanged = true
                        merged
                    } else {
                        existing
                    }
                }
                if (idxChanged) {
                    allStationsIndex = updatedIndex
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            updateOnMain()
        } else {
            mainHandler.post(updateOnMain)
        }
    }

    private fun apiGet(path: String, params: Map<String, String> = emptyMap()): JSONObject {
        val effectiveParams = if (params.isEmpty()) mapOf("_t" to "1") else params
        val ts = System.currentTimeMillis()
        val sorted = effectiveParams.keys.sorted().joinToString("&") { k ->
            "$k=${effectiveParams[k].orEmpty()}"
        }
        val sign = md5Upper("$sorted&timestamp=$ts&key=$SIGN_KEY")
        val qs = effectiveParams.entries.joinToString("&") { (k, v) ->
            "$k=${URLEncoder.encode(v, "UTF-8")}"
        }
        val conn = (URL("$BASE_URL$path?$qs").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("equipmentId", "0000")
            setRequestProperty("platformCode", "WEB")
            setRequestProperty("timestamp", ts.toString())
            setRequestProperty("sign", sign)
            setRequestProperty("User-Agent", "SodaM-Android")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val bizCode = json.optInt("code", 0)
            if (bizCode != 0) {
                throw IllegalStateException(json.optString("message").ifBlank { "接口错误 ($bizCode)" })
            }
            return json
        } finally {
            conn.disconnect()
        }
    }

    private fun md5Upper(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02X".format(it) }
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }.orEmpty()

    private fun parseFavoritesFromFile(file: File): List<RadioStation> {
        val text = runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull().orEmpty()
        if (text.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(text)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    stationFromJson(obj)?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveFavoritesToDisk() {
        val file = favoritesFile ?: return
        val snapshot = favorites.toList()
        ioScope.launch {
            val arr = JSONArray()
            snapshot.forEach { arr.put(stationToJson(it)) }
            val payload = arr.toString()
            runCatching {
                file.parentFile?.mkdirs()
                file.writeText(payload)
            }
        }
    }

    private fun parseLastStationFromFile(file: File): RadioStation? {
        val text = runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull().orEmpty()
        if (text.isBlank()) return null
        return runCatching { stationFromJson(JSONObject(text)) }.getOrNull()
    }

    private fun stationToJson(s: RadioStation): JSONObject =
        JSONObject().apply {
            put("id", s.id)
            put("name", s.name)
            put("subtitle", s.subtitle)
            put("coverUrl", s.coverUrl)
            put("streamUrl", s.streamUrl)
            put("freqTag", s.freqTag)
            put("provinceName", s.provinceName)
            put("isListenbackOnly", s.isListenbackOnly)
        }

    private fun stationFromJson(obj: JSONObject): RadioStation? {
        val id = obj.optString("id")
        if (id.isBlank()) return null
        val name = obj.optString("name", "未知电台")
        val streamUrl = obj.optString("streamUrl", "")
        val listenbackOnly = obj.optBoolean("isListenbackOnly", false)
        val rawSub = obj.optString("subtitle", "在线广播")
            .removePrefix("正在直播：")
            .removePrefix("正在直播:")
            .trim()
            .ifBlank { "在线广播" }
        val savedFreq = obj.optString("freqTag", "")
        val normalizedFreq = when {
            savedFreq.startsWith("FM ") && savedFreq != "FM 直播" -> savedFreq
            else -> extractFreqTag(name, hasStream = streamUrl.isNotBlank() && !listenbackOnly)
        }
        return RadioStation(
            id = id,
            name = name,
            subtitle = rawSub,
            coverUrl = obj.optString("coverUrl", ""),
            streamUrl = streamUrl,
            freqTag = normalizedFreq,
            provinceName = obj.optString("provinceName", ""),
            isListenbackOnly = listenbackOnly,
        )
    }

    private fun parseAllIndexFromFile(file: File): List<RadioStation> {
        val text = runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull().orEmpty()
        if (text.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(text)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    stationFromJson(obj)?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveAllIndexToDisk(list: List<RadioStation>) {
        val file = allIndexFile ?: return
        val arr = JSONArray()
        list.forEach { arr.put(stationToJson(it)) }
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(arr.toString())
        }
    }
}
