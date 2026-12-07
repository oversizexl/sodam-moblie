package org.sodahub.sodam

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.sodahub.sodam.ui.BilibiliCandidate
import org.sodahub.sodam.ui.RadioProgram
import org.sodahub.sodam.ui.RadioStation
import uniffi.sodam_ffi.SodaClient
import uniffi.sodam_ffi.Track
import java.util.concurrent.atomic.AtomicBoolean

enum class PlaybackMode(val label: String) {
    ListLoop("列表循环"),
    SingleLoop("单曲循环"),
    Shuffle("随机循环"),
}

/** 自定义会话命令：UI 与通知栏都通过它们驱动 PlaybackService。 */
const val CMD_PLAY_INDEX = "org.sodahub.sodam.PLAY_INDEX"
const val CMD_NEXT = "org.sodahub.sodam.NEXT"
const val CMD_PREVIOUS = "org.sodahub.sodam.PREVIOUS"
const val CMD_SET_MODE = "org.sodahub.sodam.SET_MODE"
const val CMD_REFRESH_QUALITY = "org.sodahub.sodam.REFRESH_QUALITY"
const val CMD_PLAY_RADIO = "org.sodahub.sodam.PLAY_RADIO"
const val CMD_PLAY_RADIO_PROGRAM = "org.sodahub.sodam.PLAY_RADIO_PROGRAM"
const val CMD_PLAY_TRACK_WITH_BILIBILI = "org.sodahub.sodam.PLAY_TRACK_WITH_BILIBILI"
const val ARG_INDEX = "index"
const val ARG_MODE = "mode"
const val ARG_PROGRAM_ID = "program_id"
const val ARG_STREAM_URL = "stream_url"
const val ARG_TITLE = "title"
const val ARG_SUBTITLE = "subtitle"
const val ARG_COVER_URL = "cover_url"
const val ARG_TRACK_ID = "track_id"
const val ARG_BVID = "bvid"

/**
 * UI 与 [PlaybackService] 共享的播放状态。
 *
 * 队列、当前下标、播放模式都放这里：通知栏的下一首/上一首与“播完自动续拉推荐”都在服务里执行，
 * 不能依赖 Activity/Compose 还活着。
 */
object PlaybackHub {
    @Volatile
    var client: SodaClient? = null

    @Volatile
    private var queueValue: List<Track> = emptyList()

    private val queueState = MutableStateFlow<List<Track>>(emptyList())

    /** 队列变化时通知界面：服务里自动追加推荐后，首页列表要跟着变长。 */
    val queueFlow: StateFlow<List<Track>> = queueState

    var queue: List<Track>
        get() = queueValue
        set(value) {
            queueValue = value
            queueState.value = value
        }

    private val indexState = MutableStateFlow(-1)
    val indexFlow: StateFlow<Int> = indexState

    /** 当前播放的队列下标；写入后界面一帧内跟到新页。 */
    var index: Int
        get() = indexState.value
        set(value) {
            indexState.value = value
        }

    @Volatile
    var mode: PlaybackMode = PlaybackMode.ListLoop

    private val loadingState = MutableStateFlow(false)
    val loadingFlow: StateFlow<Boolean> = loadingState

    /** 正在下载/解密目标歌曲；期间保留旧曲目的展示与播放。 */
    var loading: Boolean
        get() = loadingState.value
        set(value) {
            loadingState.value = value
        }

    private val previewState = MutableStateFlow(false)
    val previewFlow: StateFlow<Boolean> = previewState

    /** 当前曲目是否只是试听片段。 */
    var preview: Boolean
        get() = previewState.value
        set(value) {
            previewState.value = value
        }

    /** 每首歌解析出来的音质标签，按曲目缓存，切歌时标签不闪烁。 */
    private val qualitiesState = MutableStateFlow<Map<String, String>>(emptyMap())
    val qualitiesFlow: StateFlow<Map<String, String>> = qualitiesState

    fun rememberQuality(trackId: String, quality: String) {
        if (quality.isBlank()) return
        qualitiesState.update { it + (trackId to quality) }
    }

    data class RecentPlayNotice(
        val revision: Long = 0L,
        val track: Track? = null,
    )

    private val recentPlayState = MutableStateFlow(RecentPlayNotice())
    val recentPlayFlow: StateFlow<RecentPlayNotice> = recentPlayState

    fun noteRecentPlay(track: Track) {
        if (track.id.isBlank()) return
        recentPlayState.update { prev ->
            RecentPlayNotice(revision = prev.revision + 1L, track = track)
        }
    }

    @Volatile
    var isVipAccount: Boolean = false

    @Volatile
    var bilibiliFallbackEnabled: Boolean = true

    private val bilibiliMatchedState = MutableStateFlow<Map<String, BilibiliCandidate>>(emptyMap())
    val bilibiliMatchedFlow: StateFlow<Map<String, BilibiliCandidate>> = bilibiliMatchedState

    fun rememberBilibiliMatch(trackId: String, candidate: BilibiliCandidate) {
        bilibiliMatchedState.update { it + (trackId to candidate) }
    }

    fun clearBilibiliMatch(trackId: String) {
        if (trackId !in bilibiliMatchedState.value) return
        bilibiliMatchedState.update { it - trackId }
    }

    fun currentBilibiliMatch(trackId: String): BilibiliCandidate? = bilibiliMatchedState.value[trackId]

    /** 服务端提前续拉 / 首页上拉 / 下拉刷新共用的互斥标记。 */
    private val appending = AtomicBoolean(false)

    /** 抢到续拉权返回 true；抢不到说明已有请求在路上，调用方别把它当作已接管。 */
    fun beginAppend(): Boolean = appending.compareAndSet(false, true)

    fun endAppend() {
        appending.set(false)
    }

    /** 每次续拉请求几页，由界面按用户设置的页数同步。 */
    @Volatile
    var pagesPerFetch: Int = 3

    /** 当前队列来自推荐时可自动追加；`null` 表示队列不可延长。 */
    @Volatile
    var recommendRequest: Pair<Long, String>? = null

    // ---- 全国电台独立会话状态（与汽水音乐队列严格隔离） ----

    @Volatile
    var radioQueue: List<RadioStation> = emptyList()

    @Volatile
    var radioIndex: Int = -1

    private val activeRadioState = MutableStateFlow<RadioStation?>(null)
    val activeRadioFlow: StateFlow<RadioStation?> = activeRadioState
    var activeRadio: RadioStation?
        get() = activeRadioState.value
        set(value) {
            activeRadioState.value = value
        }

    private val activeProgramState = MutableStateFlow<RadioProgram?>(null)
    val activeProgramFlow: StateFlow<RadioProgram?> = activeProgramState
    var activeProgram: RadioProgram?
        get() = activeProgramState.value
        set(value) {
            activeProgramState.value = value
        }

    private val liveProgramState = MutableStateFlow<RadioProgram?>(null)
    val liveProgramFlow: StateFlow<RadioProgram?> = liveProgramState
    var liveProgram: RadioProgram?
        get() = liveProgramState.value
        set(value) {
            liveProgramState.value = value
        }

    private val radioErrorState = MutableStateFlow<String?>(null)
    val radioErrorFlow: StateFlow<String?> = radioErrorState
    var radioError: String?
        get() = radioErrorState.value
        set(value) {
            radioErrorState.value = value
        }

    val isRadioActive: Boolean
        get() = activeRadioState.value != null

    fun clearRadioSession() {
        activeRadioState.value = null
        activeProgramState.value = null
        liveProgramState.value = null
        radioErrorState.value = null
    }

    fun nextRadioIndex(from: Int): Int? {
        if (radioQueue.isEmpty()) return null
        if (radioQueue.size == 1) return 0
        for (offset in 1..radioQueue.size) {
            val idx = ((if (from >= 0) from else -1) + offset) % radioQueue.size
            if (radioQueue[idx].streamUrl.isNotBlank()) return idx
        }
        return ((if (from >= 0) from else -1) + 1) % radioQueue.size
    }

    fun previousRadioIndex(from: Int): Int? {
        if (radioQueue.isEmpty()) return null
        if (radioQueue.size == 1) return 0
        val size = radioQueue.size
        for (offset in 1..size) {
            val idx = ((if (from >= 0) from else 0) - offset + size * 2) % size
            if (radioQueue[idx].streamUrl.isNotBlank()) return idx
        }
        return ((if (from > 0) from else size) - 1) % size
    }

    fun nextIndex(from: Int, shuffle: Boolean): Int? {
        if (queue.isEmpty()) return null
        if (queue.size == 1) return 0
        if (shuffle) {
            var pick = kotlin.random.Random.nextInt(queue.size)
            if (pick == from) pick = (pick + 1) % queue.size
            return pick
        }
        return ((if (from >= 0) from else -1) + 1) % queue.size
    }

    fun previousIndex(from: Int): Int {
        if (queue.isEmpty()) return -1
        if (queue.size == 1) return 0
        return ((if (from > 0) from else queue.size) - 1) % queue.size
    }
}
