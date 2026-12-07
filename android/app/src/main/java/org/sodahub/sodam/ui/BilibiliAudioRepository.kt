package org.sodahub.sodam.ui

import org.json.JSONArray
import org.json.JSONObject
import uniffi.sodam_ffi.LyricLine
import uniffi.sodam_ffi.Track
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap

data class BilibiliCandidate(
    val bvid: String,
    val aid: Long,
    val title: String,
    val author: String,
    val durationSec: Long,
    val coverUrl: String,
    val cid: Long = 0L,
)

data class BilibiliResolvedStream(
    val streamUrl: String,
    val qualityLabel: String,
    val candidate: BilibiliCandidate,
)

/**
 * Bilibili 音频搜索、WBI 签名、流解析与 CC/AI 字幕兜底客户端。
 * 供非 VIP 播放 VIP 曲目时直接作为完整音源替代方案，不写进汽水本地音频缓存。
 */
internal object BilibiliAudioRepository {
    private const val WEB_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val WEB_REFERER = "https://www.bilibili.com/"
    private const val WBI_TTL_MS = 2 * 60 * 60_000L

    private val MIXIN_KEY_ENC_TAB = intArrayOf(
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
        27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
        37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
        22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
    )

    private val NEGATIVE_KEYWORDS = listOf(
        "翻唱", "cover", "鬼畜", "反应", "reaction", "教学", "教程",
        "简谱", "吉他谱", "钢琴谱", "伴奏", "karaoke", "ktv", "卡拉ok",
        "二创", "恶搞", "空耳", "直播回放", "电台剪辑",
    )
    private val POSITIVE_KEYWORDS = listOf(
        "官方", "mv", "hi-res", "无损", "纯享", "音质", "原唱", "完整版", "歌词",
    )

    private val wbiLock = Any()
    private val candidatesCache = ConcurrentHashMap<String, List<BilibiliCandidate>>()
    private val subtitleCache = ConcurrentHashMap<String, List<LyricLine>>()

    @Volatile
    private var customCookie: String = ""

    @Volatile
    private var cachedAnonCookie: String = ""

    @Volatile
    private var cachedMixinKey: String = ""

    @Volatile
    private var mixinFetchedAtMs: Long = 0L

    fun setCustomCookie(cookie: String) {
        customCookie = cookie.trim()
        synchronized(wbiLock) {
            cachedMixinKey = ""
            mixinFetchedAtMs = 0L
        }
    }

    fun effectiveCookieHeader(): String {
        val custom = customCookie.trim()
        if (custom.isNotEmpty()) return custom
        return ensureAnonCookie()
    }

    fun requestHeadersForMedia(): Map<String, String> = buildMap {
        put("User-Agent", WEB_USER_AGENT)
        put("Referer", WEB_REFERER)
        val cookie = effectiveCookieHeader()
        if (cookie.isNotEmpty()) put("Cookie", cookie)
    }

    fun isBilibiliMediaHost(host: String?): Boolean {
        val h = host?.lowercase().orEmpty()
        if (h.isEmpty()) return false
        return h.contains("bilivideo.") || h.contains("bilibili.com") || h.contains("hdslb.com")
    }

    fun getCachedCandidates(trackId: String): List<BilibiliCandidate> =
        candidatesCache[trackId].orEmpty()

    /**
     * 为指定汽水曲目搜索并匹配最优 Bilibili 音频流。
     * 若命中多个候选，按评分从高到低依次尝试提取音频地址，最多尝试前 3 条提升可用率。
     */
    fun resolveBestForTrackBlocking(track: Track): BilibiliResolvedStream? {
        val candidates = searchCandidatesBlocking(track, force = false)
        if (candidates.isEmpty()) {
            DebugLogger.w("BiliAudio", "未找到与《${track.name} - ${track.artist}》匹配的 B站视频")
            return null
        }
        for (candidate in candidates.take(3)) {
            val stream = resolveStreamForCandidateBlocking(candidate)
            if (stream != null) {
                DebugLogger.i(
                    "BiliAudio",
                    "匹配成功: 《${track.name}》 -> ${stream.candidate.bvid} (${stream.qualityLabel})",
                )
                return stream
            }
        }
        DebugLogger.w("BiliAudio", "前 3 条 B站候选均未能提取有效音频流: 《${track.name}》")
        return null
    }

    fun resolveByBvidBlocking(trackId: String, bvid: String): BilibiliResolvedStream? {
        val cached = candidatesCache[trackId].orEmpty().firstOrNull { it.bvid == bvid }
        val base = cached ?: BilibiliCandidate(
            bvid = bvid,
            aid = 0L,
            title = bvid,
            author = "Bilibili",
            durationSec = 0L,
            coverUrl = "",
        )
        return resolveStreamForCandidateBlocking(base)?.also { resolved ->
            val current = candidatesCache[trackId].orEmpty()
            if (current.isNotEmpty()) {
                candidatesCache[trackId] = current.map {
                    if (it.bvid == resolved.candidate.bvid) resolved.candidate else it
                }
            }
        }
    }

    fun searchCandidatesBlocking(track: Track, force: Boolean = false): List<BilibiliCandidate> {
        if (!force) {
            candidatesCache[track.id]?.let { if (it.isNotEmpty()) return it }
        }
        val cleanName = track.name.trim()
        val mainArtist = track.artist.split("/", "、", ",").firstOrNull()?.trim().orEmpty()
        val keyword = listOf(cleanName, mainArtist).filter { it.isNotEmpty() }.joinToString(" ")
        if (keyword.isBlank()) return emptyList()

        ensureAnonCookie()
        val rawResult = runCatching {
            val signed = signWbiParams(
                mapOf(
                    "search_type" to "video",
                    "keyword" to keyword,
                    "page" to "1",
                    "page_size" to "15",
                ),
            )
            httpGetJson("https://api.bilibili.com/x/web-interface/wbi/search/type?$signed")
        }.getOrNull()

        val wbiCode = rawResult?.optInt("code", -1) ?: -1
        val finalJson = if (wbiCode == 0) {
            rawResult
        } else {
            DebugLogger.w("BiliAudio", "WBI 搜索返回异常 code=$wbiCode，回退基础搜索接口")
            runCatching {
                val encKw = encodeUriComponent(keyword)
                httpGetJson(
                    "https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword=$encKw&page=1&page_size=15",
                )
            }.getOrNull()
        }

        if (finalJson == null || finalJson.optInt("code", -1) != 0) {
            DebugLogger.w(
                "BiliAudio",
                "B站搜索失败 code=${finalJson?.optInt("code")} msg=${finalJson?.optString("message")}",
            )
            return emptyList()
        }

        val arr = finalJson.optJSONObject("data")?.optJSONArray("result") ?: JSONArray()
        val parsed = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val bvid = obj.optString("bvid").trim()
                if (bvid.isEmpty()) continue
                val title = stripHtml(obj.optString("title"))
                val author = obj.optString("author").trim()
                val durationSec = parseDurationToSeconds(obj.optString("duration"))
                val rawPic = obj.optString("pic").trim()
                val coverUrl = if (rawPic.startsWith("//")) "https:$rawPic" else rawPic
                add(
                    BilibiliCandidate(
                        bvid = bvid,
                        aid = obj.optLong("aid", 0L),
                        title = title.ifBlank { bvid },
                        author = author,
                        durationSec = durationSec,
                        coverUrl = coverUrl,
                    ),
                )
            }
        }

        val sorted = parsed
            .filter { it.durationSec == 0L || it.durationSec in 25L..1200L }
            .sortedByDescending { scoreCandidate(it, track) }
            .take(12)

        if (sorted.isNotEmpty()) {
            candidatesCache[track.id] = sorted
        }
        return sorted
    }

    fun resolveStreamForCandidateBlocking(candidate: BilibiliCandidate): BilibiliResolvedStream? {
        val cid = if (candidate.cid > 0L) candidate.cid else fetchCidBlocking(candidate.bvid)
        if (cid <= 0L) {
            DebugLogger.w("BiliAudio", "获取 cid 失败: bvid=${candidate.bvid}")
            return null
        }
        val enriched = if (candidate.cid == cid) candidate else candidate.copy(cid = cid)

        val query = runCatching {
            signWbiParams(
                mapOf(
                    "bvid" to enriched.bvid,
                    "cid" to cid.toString(),
                    "fnval" to "16",
                    "fnver" to "0",
                    "fourk" to "1",
                    "qn" to "80",
                ),
            )
        }.getOrElse {
            "bvid=${enriched.bvid}&cid=$cid&fnval=16&fnver=0&fourk=1&qn=80"
        }

        val json = runCatching {
            httpGetJson("https://api.bilibili.com/x/player/wbi/playurl?$query")
        }.onFailure {
            DebugLogger.w("BiliAudio", "请求 playurl 异常: bvid=${enriched.bvid}", it)
        }.getOrNull() ?: return null

        if (json.optInt("code", -1) != 0) {
            DebugLogger.w(
                "BiliAudio",
                "playurl 返回错误 code=${json.optInt("code")} msg=${json.optString("message")}",
            )
            return null
        }

        val data = json.optJSONObject("data") ?: return null
        val dashAudio = data.optJSONObject("dash")?.optJSONArray("audio")
        if (dashAudio != null && dashAudio.length() > 0) {
            val streams = buildList {
                for (i in 0 until dashAudio.length()) {
                    val item = dashAudio.optJSONObject(i) ?: continue
                    val url = item.optString("baseUrl")
                        .ifBlank { item.optString("base_url") }
                        .trim()
                    if (url.isNotEmpty()) {
                        add(
                            Triple(
                                item.optLong("bandwidth", 0L),
                                item.optInt("id", 0),
                                url,
                            ),
                        )
                    }
                }
            }.sortedByDescending { it.first }

            val picked = streams.firstOrNull()
            if (picked != null) {
                val (bw, qnId, url) = picked
                val label = when (qnId) {
                    30280 -> "B站 192K"
                    30232 -> "B站 132K"
                    30216 -> "B站 64K"
                    else -> if (bw > 0L) "B站 ${bw / 1000}K" else "B站音频"
                }
                return BilibiliResolvedStream(url, label, enriched)
            }
        }

        // 回退 durl（部分老视频无 dash 音轨分离流）
        val durl = data.optJSONArray("durl")
        val fallbackUrl = durl?.optJSONObject(0)?.optString("url")?.trim().orEmpty()
        if (fallbackUrl.isNotEmpty()) {
            return BilibiliResolvedStream(fallbackUrl, "B站音频", enriched)
        }
        return null
    }

    /**
     * 兜底抓取 B站 CC / AI 字幕并清洗噪点（参考 NeriPlayer 清洗规则）。
     */
    fun fetchLyricsBlocking(bvid: String, cid: Long): List<LyricLine> {
        if (bvid.isBlank()) return emptyList()
        val resolvedCid = if (cid > 0L) cid else fetchCidBlocking(bvid)
        if (resolvedCid <= 0L) return emptyList()
        val cacheKey = "${bvid}_$resolvedCid"
        subtitleCache[cacheKey]?.let { return it }

        val query = runCatching {
            signWbiParams(mapOf("bvid" to bvid, "cid" to resolvedCid.toString()))
        }.getOrElse {
            "bvid=$bvid&cid=$resolvedCid"
        }

        val v2Json = runCatching {
            httpGetJson("https://api.bilibili.com/x/player/wbi/v2?$query")
        }.getOrNull() ?: return emptyList()

        val subs = v2Json
            .optJSONObject("data")
            ?.optJSONObject("subtitle")
            ?.optJSONArray("subtitles")
            ?: return emptyList()
        if (subs.length() == 0) return emptyList()

        // 优先人工中文字幕，其次 AI 中文字幕，其余取首条可用字幕
        val candidates = buildList {
            for (i in 0 until subs.length()) {
                val obj = subs.optJSONObject(i) ?: continue
                val lan = obj.optString("lan").trim()
                val rawUrl = obj.optString("subtitle_url").trim()
                if (rawUrl.isNotEmpty()) {
                    val fullUrl = if (rawUrl.startsWith("//")) "https:$rawUrl" else rawUrl
                    add(lan to fullUrl)
                }
            }
        }
        val chosenUrl = candidates.firstOrNull { (lan, _) ->
            lan.equals("zh-CN", ignoreCase = true) || lan.equals("zh-Hans", ignoreCase = true)
        }?.second ?: candidates.firstOrNull { (lan, _) ->
            lan.startsWith("zh", ignoreCase = true) || lan == "ai-zh"
        }?.second ?: candidates.firstOrNull()?.second ?: return emptyList()

        val subBody = runCatching { httpGetText(chosenUrl, withCookie = false) }.getOrNull() ?: return emptyList()
        val bodyArr = runCatching { JSONObject(subBody).optJSONArray("body") }.getOrNull() ?: return emptyList()
        val lines = buildList {
            for (i in 0 until bodyArr.length()) {
                val item = bodyArr.optJSONObject(i) ?: continue
                val fromSec = item.optDouble("from", -1.0)
                if (fromSec < 0.0) continue
                val cleanText = item.optString("content")
                    .replace("♪", "")
                    .trim()
                if (cleanText.isEmpty()) continue
                add(
                    LyricLine(
                        startMs = (fromSec * 1000.0).toLong(),
                        durationMs = 0L,
                        text = cleanText,
                        words = emptyList(),
                    ),
                )
            }
        }
        if (lines.isNotEmpty()) {
            subtitleCache[cacheKey] = lines
            DebugLogger.i("BiliLyrics", "成功加载 B站字幕 $cacheKey (${lines.size} 行)")
        }
        return lines
    }

    /** 调试用：测试 B站匿名 spi (`buvid3/buvid4`) 与 `/x/web-interface/nav` 登录态及 WBI 密钥提取。 */
    fun debugNavAndSpiBlocking(): String {
        val usingCustomCookie = customCookie.trim().isNotEmpty()
        val anonCookie = ensureAnonCookie()
        val navJson = httpGetJson("https://api.bilibili.com/x/web-interface/nav")
        val code = navJson.optInt("code", -1)
        val msg = navJson.optString("message")
        val data = navJson.optJSONObject("data")
        val isLogin = data?.optBoolean("isLogin", false) ?: false
        val uname = data?.optString("uname").orEmpty()
        val vipStatus = data?.optInt("vipStatus", 0) ?: 0
        val wbiReady = runCatching { getWbiMixinKey() }.isSuccess
        return buildString {
            appendLine("鉴权模式: ${if (usingCustomCookie) "自定义 Cookie" else "匿名模式"}")
            appendLine("匿名 SPI(buvid3/4): ${if (anonCookie.isNotEmpty()) "已获取" else "未获取"}")
            appendLine("nav 接口: code=$code, message=$msg")
            appendLine("登录状态: isLogin=$isLogin, uname=${uname.ifBlank { "-" }}, vipStatus=$vipStatus")
            append("WBI MixinKey: ${if (wbiReady) "已就绪 (32位)" else "提取失败"}")
        }
    }

    /** 调试用：测试 B站搜索接口，返回第一条 bvid 与详细候选列表。 */
    fun debugSearchBlocking(keyword: String): Pair<String?, String> {
        val kw = keyword.trim()
        if (kw.isEmpty()) return null to "请输入有效的搜索关键词"
        ensureAnonCookie()
        var usedFallback = false
        val wbiJson = runCatching {
            val signed = signWbiParams(
                mapOf(
                    "search_type" to "video",
                    "keyword" to kw,
                    "page" to "1",
                    "page_size" to "15",
                ),
            )
            httpGetJson("https://api.bilibili.com/x/web-interface/wbi/search/type?$signed")
        }.getOrNull()

        val wbiCode = wbiJson?.optInt("code", -1) ?: -1
        val finalJson = if (wbiCode == 0) {
            wbiJson!!
        } else {
            usedFallback = true
            val encKw = encodeUriComponent(kw)
            httpGetJson(
                "https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword=$encKw&page=1&page_size=15",
            )
        }

        val code = finalJson.optInt("code", -1)
        val msg = finalJson.optString("message")
        val arr = finalJson.optJSONObject("data")?.optJSONArray("result") ?: JSONArray()
        val items = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val bvid = obj.optString("bvid").trim()
                if (bvid.isEmpty()) continue
                add(
                    BilibiliCandidate(
                        bvid = bvid,
                        aid = obj.optLong("aid", 0L),
                        title = stripHtml(obj.optString("title")),
                        author = obj.optString("author").trim(),
                        durationSec = parseDurationToSeconds(obj.optString("duration")),
                        coverUrl = obj.optString("pic").trim().let { if (it.startsWith("//")) "https:$it" else it },
                    ),
                )
            }
        }
        val firstBvid = items.firstOrNull()?.bvid
        val text = buildString {
            appendLine("请求接口: ${if (usedFallback) "search/type (WBI失败回退: code=$wbiCode)" else "wbi/search/type"}")
            appendLine("Cookie 模式: ${if (customCookie.isNotBlank()) "自定义 Cookie" else "匿名模式"}")
            appendLine("响应状态: code=$code, message=$msg, 结果数=${items.size}")
            if (items.isNotEmpty()) {
                appendLine()
                items.take(12).forEachIndexed { idx, item ->
                    appendLine("${idx + 1}. [${item.bvid}] ${item.title} | UP=${item.author} | 时长=${item.durationSec}s")
                }
            }
        }
        return firstBvid to text
    }

    /** 调试用：测试指定 BV 号的 cid 与 dash/durl 音频流提取详情。 */
    fun debugPlayUrlBlocking(bvid: String): String {
        val cleanBvid = bvid.trim()
        if (cleanBvid.isEmpty()) return "请输入有效 BV 号"
        ensureAnonCookie()
        val pageJson = httpGetJson("https://api.bilibili.com/x/player/pagelist?bvid=$cleanBvid")
        val pageCode = pageJson.optInt("code", -1)
        val cid = pageJson.optJSONArray("data")?.optJSONObject(0)?.optLong("cid", 0L) ?: 0L
        if (pageCode != 0 || cid <= 0L) {
            return "pagelist 失败: code=$pageCode, message=${pageJson.optString("message")}, cid=$cid"
        }

        val query = runCatching {
            signWbiParams(
                mapOf(
                    "bvid" to cleanBvid,
                    "cid" to cid.toString(),
                    "fnval" to "16",
                    "fnver" to "0",
                    "fourk" to "1",
                    "qn" to "80",
                ),
            )
        }.getOrElse {
            "bvid=$cleanBvid&cid=$cid&fnval=16&fnver=0&fourk=1&qn=80"
        }
        val playJson = httpGetJson("https://api.bilibili.com/x/player/wbi/playurl?$query")
        val playCode = playJson.optInt("code", -1)
        val playMsg = playJson.optString("message")
        val data = playJson.optJSONObject("data")
        val audioArr = data?.optJSONObject("dash")?.optJSONArray("audio")
        val durlArr = data?.optJSONArray("durl")

        return buildString {
            appendLine("bvid: $cleanBvid | cid: $cid")
            appendLine("playurl 响应: code=$playCode, message=$playMsg")
            appendLine("dash.audio 音轨数: ${audioArr?.length() ?: 0} | durl 数: ${durlArr?.length() ?: 0}")
            if (audioArr != null && audioArr.length() > 0) {
                appendLine()
                appendLine("-- dash.audio 音轨 --")
                for (i in 0 until audioArr.length()) {
                    val item = audioArr.optJSONObject(i) ?: continue
                    val id = item.optInt("id", 0)
                    val bw = item.optLong("bandwidth", 0L)
                    val codecs = item.optString("codecs")
                    val url = item.optString("baseUrl").ifBlank { item.optString("base_url") }
                    val host = runCatching { URL(url).host }.getOrDefault("-")
                    appendLine("${i + 1}. id=$id | ${bw / 1000}kbps | codecs=$codecs | host=$host")
                }
            }
            if (durlArr != null && durlArr.length() > 0) {
                val u = durlArr.optJSONObject(0)?.optString("url").orEmpty()
                val host = runCatching { URL(u).host }.getOrDefault("-")
                appendLine("\n-- durl 回退 --\nhost=$host")
            }
        }
    }

    /** 调试用：测试指定 BV 号的 CC/AI 字幕列表与字幕正文提取。 */
    fun debugSubtitleBlocking(bvid: String): String {
        val cleanBvid = bvid.trim()
        if (cleanBvid.isEmpty()) return "请输入有效 BV 号"
        ensureAnonCookie()
        val cid = fetchCidBlocking(cleanBvid)
        if (cid <= 0L) return "未获取到有效的 cid (bvid=$cleanBvid)"
        val query = runCatching {
            signWbiParams(mapOf("bvid" to cleanBvid, "cid" to cid.toString()))
        }.getOrElse {
            "bvid=$cleanBvid&cid=$cid"
        }
        val v2Json = httpGetJson("https://api.bilibili.com/x/player/wbi/v2?$query")
        val code = v2Json.optInt("code", -1)
        val msg = v2Json.optString("message")
        val subs = v2Json.optJSONObject("data")?.optJSONObject("subtitle")?.optJSONArray("subtitles")
        val parsedLines = fetchLyricsBlocking(cleanBvid, cid)

        return buildString {
            appendLine("bvid: $cleanBvid | cid: $cid")
            appendLine("wbi/v2 响应: code=$code, message=$msg, 字幕轨数=${subs?.length() ?: 0}")
            if (subs != null && subs.length() > 0) {
                for (i in 0 until subs.length()) {
                    val obj = subs.optJSONObject(i) ?: continue
                    appendLine("  ${i + 1}. lan=${obj.optString("lan")} (${obj.optString("lan_doc")}) ai_type=${obj.optInt("ai_type", 0)}")
                }
            }
            appendLine("清洗后有效字幕行数: ${parsedLines.size}")
            if (parsedLines.isNotEmpty()) {
                appendLine("\n-- 字幕预览（前 10 行）--")
                parsedLines.take(10).forEach { line ->
                    appendLine("[${line.startMs}ms] ${line.text}")
                }
            }
        }
    }

    private fun fetchCidBlocking(bvid: String): Long {
        val json = runCatching {
            httpGetJson("https://api.bilibili.com/x/player/pagelist?bvid=$bvid")
        }.getOrNull() ?: return 0L
        return json.optJSONArray("data")?.optJSONObject(0)?.optLong("cid", 0L) ?: 0L
    }

    private fun scoreCandidate(candidate: BilibiliCandidate, track: Track): Int {
        val titleLower = candidate.title.lowercase()
        val trackNameLower = track.name.trim().lowercase()
        val artistTokens = track.artist.split("/", "、", ",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }

        var score = 0
        if (trackNameLower.isNotEmpty() && titleLower.contains(trackNameLower)) score += 45
        if (artistTokens.any { titleLower.contains(it) || candidate.author.lowercase().contains(it) }) {
            score += 25
        }
        for (pos in POSITIVE_KEYWORDS) {
            if (titleLower.contains(pos)) score += 10
        }
        for (neg in NEGATIVE_KEYWORDS) {
            if (!trackNameLower.contains(neg) && titleLower.contains(neg)) {
                score -= 35
            }
        }
        if (track.duration > 0L && candidate.durationSec > 0L) {
            val diff = kotlin.math.abs(candidate.durationSec - track.duration)
            when {
                diff <= 5L -> score += 35
                diff <= 15L -> score += 20
                diff <= 30L -> score += 5
                diff > 60L -> score -= 40
            }
        }
        return score
    }

    private fun ensureAnonCookie(): String {
        val existing = cachedAnonCookie
        if (existing.isNotEmpty()) return existing
        return runCatching {
            val res = httpGetJson("https://api.bilibili.com/x/frontend/finger/spi", withCookie = false)
            val data = res.optJSONObject("data")
            val b3 = data?.optString("b_3").orEmpty().trim()
            val b4 = data?.optString("b_4").orEmpty().trim()
            val cookie = buildList {
                if (b3.isNotEmpty()) add("buvid3=$b3")
                if (b4.isNotEmpty()) add("buvid4=$b4")
            }.joinToString("; ")
            if (cookie.isNotEmpty()) cachedAnonCookie = cookie
            cookie
        }.getOrDefault("")
    }

    private fun getWbiMixinKey(): String {
        val now = System.currentTimeMillis()
        synchronized(wbiLock) {
            if (cachedMixinKey.isNotEmpty() && now - mixinFetchedAtMs < WBI_TTL_MS) {
                return cachedMixinKey
            }
        }
        val json = httpGetJson("https://api.bilibili.com/x/web-interface/nav")
        val wbiImg = json.optJSONObject("data")?.optJSONObject("wbi_img")
            ?: throw IllegalStateException("nav 接口未返回 wbi_img")
        val imgKey = extractWbiKeyPart(wbiImg.optString("img_url"))
        val subKey = extractWbiKeyPart(wbiImg.optString("sub_url"))
        val rawKey = "$imgKey$subKey"
        if (rawKey.length < 64) {
            throw IllegalStateException("WBI key 长度不足")
        }
        val mixed = buildString(32) {
            for (idx in MIXIN_KEY_ENC_TAB.take(32)) {
                append(rawKey[idx])
            }
        }
        synchronized(wbiLock) {
            cachedMixinKey = mixed
            mixinFetchedAtMs = now
        }
        return mixed
    }

    private fun signWbiParams(params: Map<String, String>): String {
        val mixinKey = getWbiMixinKey()
        val wts = (System.currentTimeMillis() / 1000L).toString()
        val sorted = TreeMap<String, String>()
        sorted.putAll(params)
        sorted["wts"] = wts
        val query = sorted.entries.joinToString("&") { (k, v) ->
            val sanitizedVal = v.filter { it !in "!'()*" }
            "${encodeUriComponent(k)}=${encodeUriComponent(sanitizedVal)}"
        }
        val wRid = md5Hex("$query$mixinKey")
        return "$query&w_rid=$wRid"
    }

    private fun extractWbiKeyPart(url: String): String =
        url.substringAfterLast('/').substringBefore('.')

    private fun encodeUriComponent(s: String): String =
        URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun stripHtml(raw: String): String =
        raw.replace(Regex("<[^>]+>"), "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .trim()

    private fun parseDurationToSeconds(raw: String): Long {
        val parts = raw.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60L + parts[1]
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            else -> 0L
        }
    }

    private fun httpGetJson(url: String, withCookie: Boolean = true): JSONObject =
        JSONObject(httpGetText(url, withCookie))

    private fun httpGetText(url: String, withCookie: Boolean = true): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("User-Agent", WEB_USER_AGENT)
            setRequestProperty("Referer", WEB_REFERER)
            if (withCookie) {
                val ck = customCookie.trim().ifEmpty { cachedAnonCookie }
                if (ck.isNotEmpty()) setRequestProperty("Cookie", ck)
            }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code: ${body.take(180)}")
            }
            body
        } finally {
            conn.disconnect()
        }
    }
}
