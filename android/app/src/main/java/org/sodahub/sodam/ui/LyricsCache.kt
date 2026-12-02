package org.sodahub.sodam.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uniffi.sodam_ffi.LyricLine
import uniffi.sodam_ffi.SodaClient
import uniffi.sodam_ffi.SodaException

internal data class CachedLyricsEntry(
    val lines: List<LyricLine>,
    val fromBilibili: Boolean = false,
)

/** 歌词随曲目缓存 + 单曲歌词时间偏移管理 + B站 CC/AI 字幕兜底。 */
internal object LyricsCache {
    private const val CAPACITY = 24
    private val entries = object : LinkedHashMap<String, CachedLyricsEntry>(CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, CachedLyricsEntry>?,
        ): Boolean = size > CAPACITY
    }

    /** 串行化拉取：邻居预取和页面组合撞上同一首时只请求一次。 */
    private val requests = Mutex()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var offsetFilePath: String? = null
    private val offsetsState = MutableStateFlow<Map<String, Long>>(emptyMap())
    val offsetsFlow: StateFlow<Map<String, Long>> = offsetsState

    fun initOffsets(path: String) {
        offsetFilePath = path
        ioScope.launch {
            val loaded = readAllLyricOffsets(path)
            if (loaded.isNotEmpty()) {
                offsetsState.value = loaded
            }
        }
    }

    fun getOffsetMs(trackId: String): Long = offsetsState.value[trackId] ?: 0L

    fun adjustOffsetMs(trackId: String, deltaMs: Long) {
        val nextVal = (getOffsetMs(trackId) + deltaMs).coerceIn(-30_000L, 30_000L)
        updateOffset(trackId, nextVal)
    }

    fun resetOffsetMs(trackId: String) {
        updateOffset(trackId, 0L)
    }

    private fun updateOffset(trackId: String, offsetMs: Long) {
        offsetsState.update { current ->
            if (offsetMs == 0L) current - trackId else current + (trackId to offsetMs)
        }
        val snapshot = offsetsState.value
        val targetPath = offsetFilePath ?: return
        ioScope.launch {
            writeAllLyricOffsets(targetPath, snapshot)
        }
    }

    fun getEntry(trackId: String): CachedLyricsEntry? = synchronized(entries) { entries[trackId] }

    fun get(trackId: String): List<LyricLine>? = getEntry(trackId)?.lines

    fun put(trackId: String, lines: List<LyricLine>, fromBilibili: Boolean = false) {
        synchronized(entries) { entries[trackId] = CachedLyricsEntry(lines, fromBilibili) }
    }

    /**
     * 优先命中缓存或汽水原曲逐句歌词；
     * 若原曲无歌词且当前正在播放 Bilibili 兜底音源，则兜底抓取 B站 CC/AI 字幕。
     */
    suspend fun ensure(
        client: SodaClient,
        trackId: String,
        bilibiliCandidate: BilibiliCandidate? = null,
    ): CachedLyricsEntry {
        val existing = getEntry(trackId)
        if (existing != null && (existing.lines.isNotEmpty() || bilibiliCandidate == null)) {
            return existing
        }
        return requests.withLock {
            val recheck = getEntry(trackId)
            if (recheck != null && (recheck.lines.isNotEmpty() || bilibiliCandidate == null)) {
                return@withLock recheck
            }

            var sodaErr: SodaException? = null
            val sodaLines = if (recheck != null) {
                recheck.lines
            } else {
                try {
                    withContext(Dispatchers.IO) { client.lyrics(trackId) }
                } catch (e: SodaException) {
                    sodaErr = e
                    emptyList()
                }
            }

            if (sodaLines.isNotEmpty()) {
                return@withLock CachedLyricsEntry(sodaLines, fromBilibili = false).also {
                    synchronized(entries) { entries[trackId] = it }
                }
            }

            if (bilibiliCandidate != null) {
                val biliLines = withContext(Dispatchers.IO) {
                    BilibiliAudioRepository.fetchLyricsBlocking(
                        bvid = bilibiliCandidate.bvid,
                        cid = bilibiliCandidate.cid,
                    )
                }
                if (biliLines.isNotEmpty()) {
                    return@withLock CachedLyricsEntry(biliLines, fromBilibili = true).also {
                        synchronized(entries) { entries[trackId] = it }
                    }
                }
            }

            if (sodaErr != null) {
                throw sodaErr
            }
            CachedLyricsEntry(emptyList(), fromBilibili = false).also {
                synchronized(entries) { entries[trackId] = it }
            }
        }
    }

    /** 预取邻居歌词；失败静默，真正播放到该页时会再拉一次。 */
    suspend fun prefetch(client: SodaClient, trackId: String) {
        if (getEntry(trackId) != null) return
        runCatching { ensure(client, trackId, null) }
    }
}

internal data class LyricsState(
    val lines: List<LyricLine>,
    val loading: Boolean,
    val error: String,
    val fromBilibili: Boolean = false,
)

internal fun formatLyricOffsetLabel(offsetMs: Long): String {
    if (offsetMs == 0L) return "0.0s"
    val sign = if (offsetMs > 0L) "+" else "-"
    val absMs = kotlin.math.abs(offsetMs)
    val sec = absMs / 1000L
    val tenths = (absMs % 1000L) / 100L
    return "$sign$sec.${tenths}s"
}

@Composable
internal fun rememberLyrics(
    client: SodaClient,
    trackId: String,
    bilibiliCandidate: BilibiliCandidate? = null,
): LyricsState {
    var state by remember(trackId) {
        val cached = LyricsCache.getEntry(trackId)
        mutableStateOf(
            if (cached != null) {
                LyricsState(cached.lines, false, "", cached.fromBilibili)
            } else {
                LyricsState(emptyList(), true, "", false)
            },
        )
    }
    LaunchedEffect(trackId, bilibiliCandidate?.bvid) {
        val cached = LyricsCache.getEntry(trackId)
        if (cached != null && (cached.lines.isNotEmpty() || bilibiliCandidate == null)) {
            state = LyricsState(cached.lines, false, "", cached.fromBilibili)
            return@LaunchedEffect
        }
        state = LyricsState(emptyList(), true, "", false)
        try {
            val fetched = LyricsCache.ensure(client, trackId, bilibiliCandidate)
            state = LyricsState(fetched.lines, false, "", fetched.fromBilibili)
        } catch (e: SodaException) {
            state = LyricsState(emptyList(), false, e.readable(), false)
        }
    }
    return state
}
