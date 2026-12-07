package org.sodahub.sodam

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.sodahub.sodam.ui.AuthSessionMonitor
import org.sodahub.sodam.ui.BilibiliAudioRepository
import org.sodahub.sodam.ui.BilibiliCandidate
import org.sodahub.sodam.ui.DebugLogger
import org.sodahub.sodam.ui.LyricsCache
import org.sodahub.sodam.ui.RadioProgram
import org.sodahub.sodam.ui.RadioRepository
import org.sodahub.sodam.ui.RadioStation
import uniffi.sodam_ffi.SodaClient
import uniffi.sodam_ffi.Track
import java.io.File
import java.util.concurrent.Executors

private const val OPEN_APP_REQUEST = 1

/** 队列剩余少于等于这个数时提前续拉，不等播到最后一首。 */
private const val PREFETCH_AHEAD = 2

/**
 * 后台播放宿主：队列、下一首/上一首、播完自动续拉推荐都在这里执行。
 * 通知栏通过自定义命令按钮驱动同一套逻辑，不依赖 Activity 是否存活。
 */
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val mainHandler = Handler(Looper.getMainLooper())

    private data class ResolvedMedia(
        val uri: Uri,
        val quality: String,
        val preview: Boolean,
        val bilibiliCandidate: BilibiliCandidate? = null,
    )

    /** 已预解析、排在当前曲后面的队列下标。 */
    private var nextQueueIndex: Int? = null
    private var nextResolved: ResolvedMedia? = null

    /** 每次 playAt 自增：后台解析回来时据此丢弃过时结果。 */
    private var generation = 0
    private var nextToken = 0

    /** 电台直播断网重连与跨档期自动刷新节目名调度器。 */
    private var radioRetryCount = 0
    private var radioRetryRunnable: Runnable? = null
    private var radioProgramTimerRunnable: Runnable? = null

    /** 云端播放行为与听歌时长异步上报追踪（独立后台单线程串行执行，不阻塞播放）。 */
    private val reportExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "sodam-play-report").apply { isDaemon = true }
    }
    private var activeReportTrackId: String? = null
    private var activeReportDurationSec: Double = 0.0
    private var activePlayStartedAtElapsedMs: Long = 0L
    private var activeAccumulatedPlayMs: Long = 0L
    private var activeProgressReported: Boolean = false

    override fun onCreate() {
        super.onCreate()
        // 与参考实现一致：标准 Media3 通知，三键布局（上一首 / 播放暂停 / 下一首），
        // 只把小图标换成应用自己的音符，免得用 Media3 默认的圆环播放键。
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider(this).apply {
                setSmallIcon(R.drawable.ic_stat_sodam)
            },
        )
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(buildMediaSourceFactory())
            .build()
            .apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true,
            )
        }
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!PlaybackHub.isRadioActive) {
                    onMusicPlayingChanged(isPlaying)
                    return
                }
                if (!isPlaying) {
                    // 暂停电台时暂停后台节目单定时轮询，避免后台反复唤醒拉接口。
                    radioProgramTimerRunnable?.let { mainHandler.removeCallbacks(it) }
                    radioProgramTimerRunnable = null
                } else if (PlaybackHub.activeProgram == null && radioProgramTimerRunnable == null) {
                    PlaybackHub.activeRadio?.let { refreshLiveProgramForStation(it, generation) }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && PlaybackHub.isRadioActive) {
                    radioRetryCount = 0
                    PlaybackHub.radioError = null
                } else if (playbackState == Player.STATE_ENDED) {
                    onTrackEnded()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!PlaybackHub.isRadioActive) return
                val station = PlaybackHub.activeRadio
                val isLive = PlaybackHub.activeProgram == null && station != null && station.streamUrl.isNotBlank()
                if (isLive && radioRetryCount < 2) {
                    val attempt = ++radioRetryCount
                    val delayMs = if (attempt == 1) 400L else 1_500L
                    PlaybackHub.radioError = "正在重连并刷新直播流… ($attempt/2)"
                    cancelRadioTimers(keepProgramTimer = true)
                    val gen = generation
                    val retryTask = Runnable {
                        if (gen != generation || !PlaybackHub.isRadioActive || PlaybackHub.activeProgram != null) {
                            return@Runnable
                        }
                        Thread {
                            val resolved = RadioRepository.refreshStationStreamBlocking(station, force = true)
                            mainHandler.post {
                                if (
                                    gen != generation ||
                                    !PlaybackHub.isRadioActive ||
                                    PlaybackHub.activeProgram != null ||
                                    PlaybackHub.activeRadio?.id != station.id
                                ) {
                                    return@post
                                }
                                if (resolved.streamUrl.isNotBlank() && resolved.streamUrl != station.streamUrl) {
                                    val idx = PlaybackHub.radioIndex
                                    if (idx in PlaybackHub.radioQueue.indices && PlaybackHub.radioQueue[idx].id == resolved.id) {
                                        PlaybackHub.radioQueue = PlaybackHub.radioQueue.toMutableList().apply {
                                            set(idx, resolved)
                                        }
                                    }
                                    PlaybackHub.activeRadio = resolved
                                    RadioRepository.recordLastPlayed(resolved)
                                    startResolvedRadioPlayback(resolved, gen)
                                } else {
                                    player.prepare()
                                    player.play()
                                }
                            }
                        }.apply { name = "sodam-radio-retry" }.start()
                    }
                    radioRetryRunnable = retryTask
                    mainHandler.postDelayed(retryTask, delayMs)
                } else {
                    PlaybackHub.loading = false
                    PlaybackHub.radioError = "流地址暂不可用，可换台或查看节目回听"
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // 自然播完是 AUTO；通知栏/系统媒体面板的“下一首”走 seekToNextMediaItem，是 SEEK。
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                    reason != Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
                ) {
                    return
                }
                if (PlaybackHub.isRadioActive) return
                adoptNext(mediaItem)
            }
        })

        // 系统媒体控制（Android 13+ 的 |< / >|）发的是播放器命令，不是自定义命令。
        // 队列是一首一首解析出来的，播放器里只有一个媒体项，原生 seekToNext/Previous 只会
        // 在本曲内跳。这里把四个切歌入口都接到服务自己的队列逻辑上。
        //
        // 另外强制把「上一首/下一首」命令标成可用：单曲播放列表 + 不循环时，
        // ExoPlayer 会把它们判为不可用，Media3 通知栏和系统媒体面板就不显示这两个按钮
        // （或显示成同一个）。补上之后通知栏就是标准的三键：上一首 / 播放暂停 / 下一首。
        val commandPlayer = object : ForwardingPlayer(player) {
            override fun getAvailableCommands(): Player.Commands =
                super.getAvailableCommands().buildUpon()
                    .addAll(
                        Player.COMMAND_SEEK_TO_PREVIOUS,
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_NEXT,
                        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    )
                    .build()

            override fun seekToPrevious() = playPrevious()
            override fun seekToPreviousMediaItem() = playPrevious()
            override fun seekToNext() = playNext()
            override fun seekToNextMediaItem() = playNext()

            override fun getMediaMetadata(): MediaMetadata {
                val base = super.getMediaMetadata()
                val station = PlaybackHub.activeRadio
                val live = PlaybackHub.liveProgram
                if (station != null && PlaybackHub.activeProgram == null) {
                    val liveText = (
                        live?.name?.takeIf { it.isNotBlank() }
                            ?: station.subtitle.takeIf { it.isNotBlank() }
                            ?: station.name
                        )
                        .removePrefix("正在直播：")
                        .removePrefix("正在直播:")
                        .trim()
                    return base.buildUpon()
                        .setTitle(station.name)
                        .setArtist("正在直播：$liveText")
                        .build()
                }
                return base
            }
        }

        val openApp = PendingIntent.getActivity(
            this,
            OPEN_APP_REQUEST,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(this, commandPlayer)
            .setCallback(sessionCallback)
            .setSessionActivity(openApp)
            .build()
    }

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(SessionCommand(CMD_PLAY_INDEX, Bundle.EMPTY))
                .add(SessionCommand(CMD_NEXT, Bundle.EMPTY))
                .add(SessionCommand(CMD_PREVIOUS, Bundle.EMPTY))
                .add(SessionCommand(CMD_SET_MODE, Bundle.EMPTY))
                .add(SessionCommand(CMD_REFRESH_QUALITY, Bundle.EMPTY))
                .add(SessionCommand(CMD_PLAY_RADIO, Bundle.EMPTY))
                .add(SessionCommand(CMD_PLAY_RADIO_PROGRAM, Bundle.EMPTY))
                .add(SessionCommand(CMD_PLAY_TRACK_WITH_BILIBILI, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                CMD_PLAY_INDEX -> {
                    val index = args.getInt(ARG_INDEX, -1)
                    if (index >= 0) playAt(index)
                }
                CMD_NEXT -> playNext()
                CMD_PREVIOUS -> playPrevious()
                CMD_SET_MODE -> {
                    val name = args.getString(ARG_MODE)
                    val mode = PlaybackMode.entries.firstOrNull { it.name == name }
                    if (mode != null) applyMode(mode)
                }
                CMD_REFRESH_QUALITY -> refreshQuality()
                CMD_PLAY_RADIO -> {
                    val index = args.getInt(ARG_INDEX, -1)
                    if (index >= 0) playRadioAt(index)
                }
                CMD_PLAY_RADIO_PROGRAM -> {
                    val programId = args.getString(ARG_PROGRAM_ID).orEmpty()
                    val streamUrl = args.getString(ARG_STREAM_URL).orEmpty()
                    val title = args.getString(ARG_TITLE).orEmpty()
                    val subtitle = args.getString(ARG_SUBTITLE).orEmpty()
                    val coverUrl = args.getString(ARG_COVER_URL).orEmpty()
                    if (streamUrl.isNotBlank()) {
                        playRadioProgram(programId, title, subtitle, streamUrl, coverUrl)
                    }
                }
                CMD_PLAY_TRACK_WITH_BILIBILI -> {
                    val trackId = args.getString(ARG_TRACK_ID).orEmpty()
                    val bvid = args.getString(ARG_BVID).orEmpty()
                    if (trackId.isNotBlank() && bvid.isNotBlank()) {
                        val idx = PlaybackHub.queue.indexOfFirst { it.id == trackId }
                        if (idx >= 0) {
                            playAt(idx, forceBvid = bvid)
                        }
                    }
                }
                else -> return Futures.immediateFuture(
                    SessionResult(SessionError.ERROR_NOT_SUPPORTED),
                )
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun buildMediaSourceFactory(): DefaultMediaSourceFactory {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(15_000)
        val baseFactory = DefaultDataSource.Factory(this, httpFactory)
        val bilibiliAwareFactory = DataSource.Factory {
            val delegate = baseFactory.createDataSource()
            object : DataSource by delegate {
                override fun open(dataSpec: DataSpec): Long {
                    val spec = if (BilibiliAudioRepository.isBilibiliMediaHost(dataSpec.uri.host)) {
                        dataSpec.withAdditionalHeaders(BilibiliAudioRepository.requestHeadersForMedia())
                    } else {
                        dataSpec
                    }
                    return delegate.open(spec)
                }
            }
        }
        return DefaultMediaSourceFactory(bilibiliAwareFactory)
    }

    private fun shouldUseBilibiliFallback(track: Track): Boolean =
        PlaybackHub.bilibiliFallbackEnabled && track.vip && !PlaybackHub.isVipAccount

    private fun resolvePlaybackMedia(
        client: SodaClient,
        track: Track,
        forceBvid: String? = null,
    ): ResolvedMedia? {
        val preferredBvid = forceBvid?.takeIf { it.isNotBlank() }
            ?: if (shouldUseBilibiliFallback(track)) {
                PlaybackHub.currentBilibiliMatch(track.id)?.bvid
            } else {
                null
            }

        if (preferredBvid != null) {
            val resolved = BilibiliAudioRepository.resolveByBvidBlocking(track.id, preferredBvid)
            if (resolved != null) {
                return ResolvedMedia(
                    uri = Uri.parse(resolved.streamUrl),
                    quality = resolved.qualityLabel,
                    preview = false,
                    bilibiliCandidate = resolved.candidate,
                )
            }
            if (!forceBvid.isNullOrBlank()) {
                return null
            }
        }

        // 点播前只要满足 track.vip && !isVipAccount 且开启兜底，直接走 B站而不先下载汽水试听片段。
        if (shouldUseBilibiliFallback(track)) {
            val bili = BilibiliAudioRepository.resolveBestForTrackBlocking(track)
            if (bili != null) {
                return ResolvedMedia(
                    uri = Uri.parse(bili.streamUrl),
                    quality = bili.qualityLabel,
                    preview = false,
                    bilibiliCandidate = bili.candidate,
                )
            }
            DebugLogger.w("Playback", "B站兜底未命中或解析失败，回退汽水试听: 《${track.name}》")
        }

        val resolved = runCatching { client.resolveTrack(track.id) }
            .onFailure {
                AuthSessionMonitor.reportIfAuthExpired(it)
                DebugLogger.w("Playback", "汽水音轨解析失败: 《${track.name}》", it)
            }
            .getOrNull() ?: return null

        return ResolvedMedia(
            uri = Uri.fromFile(File(resolved.path)),
            quality = resolved.quality,
            preview = resolved.preview,
            bilibiliCandidate = null,
        )
    }

    private fun playAt(index: Int, forceBvid: String? = null, autoSkipCount: Int = 0) {
        if (forceBvid == null && autoSkipCount == 0 && PlaybackHub.loading) return
        val track = PlaybackHub.queue.getOrNull(index) ?: return
        val client = PlaybackHub.client ?: return
        // 若正在播电台，立即切回音乐会话并清空电台状态及后台重连/档期定时器。
        cancelRadioTimers()
        radioRetryCount = 0
        PlaybackHub.clearRadioSession()
        // 首次未选中任何曲目时立即落定当前下标，避免解析期间或异常时死卡在 -1 且引导层无法触发。
        if (PlaybackHub.index < 0) {
            PlaybackHub.index = index
        }
        // 先置加载态：旧歌继续播、旧信息继续显示，等解析完成才切换。
        PlaybackHub.loading = true
        PlaybackHub.preview = false
        // 作废在途的下一首解析，避免它落到新的播放列表里。
        generation++
        nextToken++
        nextQueueIndex = null
        nextResolved = null
        val gen = generation
        LyricsCache.warmup(client, track.id)
        Thread {
            val resolved = resolvePlaybackMedia(client, track, forceBvid)
            mainHandler.post {
                if (gen != generation) return@post
                PlaybackHub.loading = false
                if (resolved == null) {
                    if (forceBvid == null && autoSkipCount < 2 && PlaybackHub.queue.size > 1) {
                        val next = PlaybackHub.nextIndex(
                            index,
                            shuffle = PlaybackHub.mode == PlaybackMode.Shuffle,
                        )
                        if (next != null && next != index) {
                            DebugLogger.w("Playback", "曲目解析为空，自动顺延下一首: index=$index -> $next")
                            playAt(next, autoSkipCount = autoSkipCount + 1)
                        }
                    }
                    return@post
                }
                PlaybackHub.index = index
                PlaybackHub.preview = resolved.preview
                PlaybackHub.rememberQuality(track.id, resolved.quality)
                if (resolved.bilibiliCandidate != null) {
                    PlaybackHub.rememberBilibiliMatch(track.id, resolved.bilibiliCandidate)
                    LyricsCache.warmup(client, track.id, resolved.bilibiliCandidate)
                } else {
                    PlaybackHub.clearBilibiliMatch(track.id)
                }
                player.repeatMode = if (PlaybackHub.mode == PlaybackMode.SingleLoop) {
                    Player.REPEAT_MODE_ONE
                } else {
                    Player.REPEAT_MODE_OFF
                }
                player.setMediaItems(listOf(mediaItemFor(track, resolved.uri)), 0, 0L)
                player.prepare()
                player.play()
                beginTrackPlaybackReport(track, isBilibili = resolved.bilibiliCandidate != null)
                scheduleNext(index)
                prefetchAround(index)
                maybeAppendMore(index)
            }
        }.apply { name = "sodam-resolve" }.start()
    }

    /**
     * 后台解析下一首，成功后作为第二个媒体项入队；播完或点“下一首”直接过渡，接近无缝。
     * 播放列表只在主线程整理，且始终只有 [当前, 下一首]。
     */
    private fun scheduleNext(fromIndex: Int) {
        if (PlaybackHub.mode == PlaybackMode.SingleLoop) return
        if (PlaybackHub.queue.size <= 1) return
        val next = PlaybackHub.nextIndex(
            fromIndex,
            shuffle = PlaybackHub.mode == PlaybackMode.Shuffle,
        ) ?: return
        if (next == fromIndex) return
        val track = PlaybackHub.queue.getOrNull(next) ?: return
        val client = PlaybackHub.client ?: return
        val gen = generation
        val token = ++nextToken
        Thread {
            val resolved = resolvePlaybackMedia(client, track) ?: return@Thread
            mainHandler.post {
                if (gen != generation || token != nextToken) return@post
                if (PlaybackHub.index != fromIndex || nextQueueIndex != null) return@post
                if (PlaybackHub.mode == PlaybackMode.SingleLoop) return@post
                // 丢掉已经播完的历史项，保持列表不无限增长。
                val current = player.currentMediaItemIndex
                if (current > 0) player.removeMediaItems(0, current)
                player.addMediaItem(mediaItemFor(track, resolved.uri))
                nextQueueIndex = next
                nextResolved = resolved
            }
        }.apply { name = "sodam-next" }.start()
    }

    /** 过渡到预解析的下一首后，把它提升为当前曲并继续向后预解析。 */
    private fun adoptNext(mediaItem: MediaItem?) {
        val index = nextQueueIndex ?: return
        val track = PlaybackHub.queue.getOrNull(index)
        if (track == null || mediaItem?.mediaId != track.id) {
            // 队列已被替换或播放项不是排好的那一首：丢掉预解析记录，清掉多余项后按当前队列重排。
            nextQueueIndex = null
            nextResolved = null
            mainHandler.post {
                val from = player.currentMediaItemIndex + 1
                if (player.mediaItemCount > from) player.removeMediaItems(from, player.mediaItemCount)
                if (PlaybackHub.index >= 0) scheduleNext(PlaybackHub.index)
            }
            return
        }
        val resolved = nextResolved
        nextQueueIndex = null
        nextResolved = null
        PlaybackHub.index = index
        PlaybackHub.preview = resolved?.preview ?: false
        if (resolved != null) {
            PlaybackHub.rememberQuality(track.id, resolved.quality)
            if (resolved.bilibiliCandidate != null) {
                PlaybackHub.rememberBilibiliMatch(track.id, resolved.bilibiliCandidate)
            } else {
                PlaybackHub.clearBilibiliMatch(track.id)
            }
        }
        mainHandler.post {
            if (PlaybackHub.index != index) return@post
            beginTrackPlaybackReport(track, isBilibili = resolved?.bilibiliCandidate != null)
            scheduleNext(index)
            prefetchAround(index)
            maybeAppendMore(index)
        }
    }

    private fun playNext() {
        if (PlaybackHub.isRadioActive) {
            val next = PlaybackHub.nextRadioIndex(PlaybackHub.radioIndex) ?: return
            playRadioAt(next)
            return
        }
        if (PlaybackHub.loading) return
        // 下一首已经预解析在播放列表里：直接过渡，不再走下载。
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            return
        }
        val next = PlaybackHub.nextIndex(
            PlaybackHub.index,
            shuffle = PlaybackHub.mode == PlaybackMode.Shuffle,
        ) ?: return
        playAt(next)
    }

    private fun playPrevious() {
        if (PlaybackHub.isRadioActive) {
            val prev = PlaybackHub.previousRadioIndex(PlaybackHub.radioIndex) ?: return
            playRadioAt(prev)
            return
        }
        if (PlaybackHub.loading) return
        // 上一首就是切歌。以前这里有个「播放超过 3 秒先回到开头」的分支，
        // 结果无论点几次都只回到本曲开头，永远切不到上一首。
        val previous = PlaybackHub.previousIndex(PlaybackHub.index)
        if (previous >= 0) playAt(previous)
    }

    private fun onTrackEnded() {
        if (PlaybackHub.isRadioActive) {
            // 回听节目播完后自动切回该电台实时直播；直播流意外结束时尝试暂停等待或重连。
            val station = PlaybackHub.activeRadio
            if (PlaybackHub.activeProgram != null && station != null && station.streamUrl.isNotBlank()) {
                PlaybackHub.activeProgram = null
                playRadioAt(PlaybackHub.radioIndex)
            }
            return
        }
        if (PlaybackHub.loading) return
        if (PlaybackHub.mode == PlaybackMode.SingleLoop) {
            flushTrackPlaybackReport(finished = true)
            player.seekTo(0)
            player.play()
            PlaybackHub.queue.getOrNull(PlaybackHub.index)?.let { current ->
                beginTrackPlaybackReport(
                    current,
                    isBilibili = PlaybackHub.currentBilibiliMatch(current.id) != null,
                )
            }
            return
        }
        flushTrackPlaybackReport(finished = true)
        // 正常情况下预解析项会自动接上；走到这里说明下一首没排上（解析失败/队列耗尽），兜底续播。
        val next = PlaybackHub.nextIndex(
            PlaybackHub.index,
            shuffle = PlaybackHub.mode == PlaybackMode.Shuffle,
        ) ?: return
        playAt(next)
    }

    private fun cancelRadioTimers(keepProgramTimer: Boolean = false) {
        radioRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        radioRetryRunnable = null
        if (!keepProgramTimer) {
            radioProgramTimerRunnable?.let { mainHandler.removeCallbacks(it) }
            radioProgramTimerRunnable = null
        }
    }

    private fun refreshLiveProgramForStation(station: RadioStation, expectedGen: Int) {
        Thread {
            val liveProg = RadioRepository.fetchCurrentLiveProgramBlocking(station)
            mainHandler.post {
                if (expectedGen != generation || PlaybackHub.activeRadio?.id != station.id) return@post
                PlaybackHub.liveProgram = liveProg
                if (liveProg != null && PlaybackHub.activeProgram == null) {
                    val cleanLiveName = liveProg.name
                        .removePrefix("正在直播：")
                        .removePrefix("正在直播:")
                        .trim()
                    val currentItem = player.currentMediaItem
                    if (currentItem != null && currentItem.mediaId == "radio_${station.id}") {
                        // 原位替换同 URI 的 MediaItem 元数据：ExoPlayer 热更新不重缓冲，且能真正触发通知栏/锁屏刷新。
                        val updatedItem = mediaItemForRadio(
                            id = currentItem.mediaId,
                            streamUrl = station.streamUrl,
                            title = station.name,
                            subtitle = "正在直播：$cleanLiveName",
                            coverUrl = station.coverUrl,
                        )
                        val idx = player.currentMediaItemIndex
                        if (idx in 0 until player.mediaItemCount) {
                            player.replaceMediaItem(idx, updatedItem)
                        }
                    }
                }
                // 到达当前节目结束时间（或默认 60 秒后）自动检查切换下一档节目名
                radioProgramTimerRunnable?.let { mainHandler.removeCallbacks(it) }
                val nowMs = System.currentTimeMillis()
                val nextCheckDelayMs = if (liveProg != null && liveProg.endTimeMs > nowMs) {
                    (liveProg.endTimeMs - nowMs + 1_500L).coerceIn(5_000L, 60 * 60_000L)
                } else {
                    60_000L
                }
                val task = Runnable {
                    if (expectedGen == generation && PlaybackHub.activeRadio?.id == station.id && PlaybackHub.activeProgram == null) {
                        refreshLiveProgramForStation(station, expectedGen)
                    }
                }
                radioProgramTimerRunnable = task
                mainHandler.postDelayed(task, nextCheckDelayMs)
            }
        }.apply { name = "sodam-radio-program" }.start()
    }

    private fun playRadioAt(index: Int) {
        val station = PlaybackHub.radioQueue.getOrNull(index) ?: return
        flushTrackPlaybackReport(finished = false)
        // 作废所有在途汽水歌曲预取与旧电台定时器。
        cancelRadioTimers()
        radioRetryCount = 0
        generation++
        nextToken++
        nextQueueIndex = null
        nextResolved = null
        PlaybackHub.preview = false

        PlaybackHub.radioIndex = index
        PlaybackHub.activeRadio = station
        PlaybackHub.activeProgram = null
        PlaybackHub.liveProgram = null
        PlaybackHub.radioError = null
        RadioRepository.recordLastPlayed(station)

        if (station.isListenbackOnly && station.streamUrl.isBlank()) {
            startResolvedRadioPlayback(station, generation)
            return
        }

        if (!RadioRepository.isStreamUrlLikelyStale(station.streamUrl)) {
            startResolvedRadioPlayback(station, generation)
            return
        }

        // 收藏/历史电台的流地址可能带有过期的 time/key 签名，起播前先刷新后再交给播放器。
        val expectedGen = generation
        player.pause()
        PlaybackHub.loading = true
        Thread {
            val resolved = RadioRepository.refreshStationStreamBlocking(station, force = false)
            mainHandler.post {
                if (
                    expectedGen != generation ||
                    !PlaybackHub.isRadioActive ||
                    PlaybackHub.radioIndex != index ||
                    PlaybackHub.activeRadio?.id != station.id
                ) {
                    return@post
                }
                if (resolved != station) {
                    if (index in PlaybackHub.radioQueue.indices && PlaybackHub.radioQueue[index].id == resolved.id) {
                        PlaybackHub.radioQueue = PlaybackHub.radioQueue.toMutableList().apply {
                            set(index, resolved)
                        }
                    }
                    PlaybackHub.activeRadio = resolved
                    RadioRepository.recordLastPlayed(resolved)
                }
                startResolvedRadioPlayback(resolved, expectedGen)
            }
        }.apply { name = "sodam-radio-resolve" }.start()
    }

    private fun startResolvedRadioPlayback(station: RadioStation, expectedGen: Int) {
        if (expectedGen != generation || !PlaybackHub.isRadioActive || PlaybackHub.activeProgram != null) {
            return
        }
        PlaybackHub.loading = false
        if (station.streamUrl.isBlank()) {
            player.pause()
            PlaybackHub.radioError = "该频道暂无实时直播，请在节目单中选择回听"
            return
        }

        val liveHint = (station.subtitle.takeIf { it.isNotBlank() } ?: station.name)
            .removePrefix("正在直播：")
            .removePrefix("正在直播:")
            .trim()
        val item = mediaItemForRadio(
            id = "radio_${station.id}",
            streamUrl = station.streamUrl,
            title = station.name,
            subtitle = "正在直播：$liveHint",
            coverUrl = station.coverUrl,
        )
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.setMediaItems(listOf(item), 0, 0L)
        player.prepare()
        player.play()

        // 异步同步当前正在直播的具体节目名，并在档期结束跨整点时自动刷新。
        refreshLiveProgramForStation(station, expectedGen)
    }

    private fun playRadioProgram(
        programId: String,
        title: String,
        subtitle: String,
        streamUrl: String,
        coverUrl: String,
    ) {
        val station = PlaybackHub.activeRadio ?: return
        cancelRadioTimers()
        radioRetryCount = 0
        generation++
        nextToken++
        nextQueueIndex = null
        nextResolved = null
        PlaybackHub.loading = false
        PlaybackHub.radioError = null
        PlaybackHub.activeProgram = RadioProgram(
            id = programId,
            name = title,
            startTimeMs = 0L,
            endTimeMs = 0L,
            startLabel = "",
            endLabel = "",
            replayUrl = streamUrl,
            coverUrl = coverUrl,
        )

        val item = mediaItemForRadio(
            id = "radio_prog_${station.id}_$programId",
            streamUrl = streamUrl,
            title = title,
            subtitle = subtitle.ifBlank { "${station.name} · 回听" },
            coverUrl = coverUrl.ifBlank { station.coverUrl },
        )
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.setMediaItems(listOf(item), 0, 0L)
        player.prepare()
        player.play()
    }

    private fun mediaItemForRadio(
        id: String,
        streamUrl: String,
        title: String,
        subtitle: String,
        coverUrl: String,
    ): MediaItem {
        val artwork = coverUrl.takeIf { it.isNotBlank() }?.let(Uri::parse)
        val builder = MediaItem.Builder()
            .setMediaId(id)
            .setUri(Uri.parse(streamUrl))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(subtitle)
                    .setAlbumTitle("全国广播电台")
                    .setArtworkUri(artwork)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .build(),
            )
        if (streamUrl.contains(".m3u8", ignoreCase = true)) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        return builder.build()
    }

    /** 切换播放模式：单曲循环交给播放器自身 repeat，并清掉已排队的下一首。 */
    private fun applyMode(mode: PlaybackMode) {
        PlaybackHub.mode = mode
        player.repeatMode = if (mode == PlaybackMode.SingleLoop) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        if (mode == PlaybackMode.SingleLoop) {
            nextToken++
            nextQueueIndex = null
            nextResolved = null
            val from = player.currentMediaItemIndex + 1
            if (player.mediaItemCount > from) {
                player.removeMediaItems(from, player.mediaItemCount)
            }
        } else if (PlaybackHub.index >= 0) {
            scheduleNext(PlaybackHub.index)
        }
    }

    /** 设置页切换音质后：作废旧的预解析下一首，按新音质重新排期与预取。 */
    private fun refreshQuality() {
        nextToken++
        nextQueueIndex = null
        nextResolved = null
        val from = player.currentMediaItemIndex + 1
        if (player.mediaItemCount > from) {
            player.removeMediaItems(from, player.mediaItemCount)
        }
        val idx = PlaybackHub.index
        if (idx >= 0) {
            scheduleNext(idx)
            prefetchAround(idx)
        }
    }

    /** 队列剩余不多时提前续拉，不等播到最后一首。 */
    private fun maybeAppendMore(fromIndex: Int) {
        if (PlaybackHub.queue.size - 1 - fromIndex > PREFETCH_AHEAD) return
        val request = PlaybackHub.recommendRequest ?: return
        val client = PlaybackHub.client ?: return
        if (!PlaybackHub.beginAppend()) return
        val pages = PlaybackHub.pagesPerFetch.coerceAtLeast(1)
        Thread {
            val more = runCatching {
                buildList {
                    repeat(pages) { addAll(client.recommend(request.first, request.second)) }
                }
            }.onFailure { AuthSessionMonitor.reportIfAuthExpired(it) }
                .getOrNull()
            mainHandler.post {
                PlaybackHub.endAppend()
                val existing = PlaybackHub.queue.mapTo(HashSet()) { it.id }
                val fresh = more.orEmpty().distinctBy { it.id }.filter { it.id !in existing }
                if (fresh.isEmpty()) return@post
                PlaybackHub.queue = PlaybackHub.queue + fresh
                // 追加进来的新歌异步预取前几首，滑过去/播到时不现下载。
                client.prefetch(fresh.take(3).map { it.id })
                if (nextQueueIndex == null && PlaybackHub.index == fromIndex) {
                    scheduleNext(fromIndex)
                }
            }
        }.apply { name = "sodam-append" }.start()
    }

    /** 预取再往后两首到本地缓存（下一首由 [scheduleNext] 预解析）。 */
    private fun prefetchAround(index: Int) {
        val client = PlaybackHub.client ?: return
        val queue = PlaybackHub.queue
        val ids = (index + 2..index + 3).mapNotNull { idx ->
            val t = queue.getOrNull(idx) ?: return@mapNotNull null
            if (shouldUseBilibiliFallback(t)) null else t.id
        }
        if (ids.isNotEmpty()) client.prefetch(ids)
    }

    /** 媒体项带上 trackId，过渡回调据此确认落到的是预解析的那一首。 */
    private fun mediaItemFor(track: Track, uri: Uri): MediaItem {
        val artwork = track.cover.takeIf { it.isNotBlank() }?.let(Uri::parse)
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.name)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .setArtworkUri(artwork)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .build(),
            )
            .build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = mediaSession?.player
        if (p == null || !p.playWhenReady || p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED) {
            cancelRadioTimers()
            p?.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        flushTrackPlaybackReport(finished = false)
        cancelRadioTimers()
        reportExecutor.shutdown()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun beginTrackPlaybackReport(track: Track, isBilibili: Boolean) {
        flushTrackPlaybackReport(finished = false)
        if (track.id.isBlank()) return
        val client = PlaybackHub.client ?: return
        if (isBilibili) {
            submitReportTask {
                runCatching { client.recordRecentlyPlayed(track.id) }
                    .onSuccess {
                        PlaybackHub.noteRecentPlay(track)
                        DebugLogger.i("Playback", "已同步云端最近播放(B站兜底): 《${track.name}》")
                    }
                    .onFailure { err ->
                        DebugLogger.w("Playback", "同步云端最近播放失败: 《${track.name}》", err)
                    }
            }
            return
        }
        activeReportTrackId = track.id
        activeReportDurationSec = track.duration.toDouble().coerceAtLeast(0.0)
        activePlayStartedAtElapsedMs = SystemClock.elapsedRealtime()
        activeAccumulatedPlayMs = 0L
        activeProgressReported = false
        submitReportTask {
            runCatching { client.reportPlayStart(track.id) }
                .onSuccess {
                    PlaybackHub.noteRecentPlay(track)
                    DebugLogger.i("Playback", "已上报开播并同步最近播放: 《${track.name}》")
                }
                .onFailure { err ->
                    PlaybackHub.noteRecentPlay(track)
                    DebugLogger.w("Playback", "开播上报/最近播放同步失败: 《${track.name}》", err)
                }
        }
    }

    private fun onMusicPlayingChanged(isPlaying: Boolean) {
        val trackId = activeReportTrackId ?: return
        val now = SystemClock.elapsedRealtime()
        if (isPlaying) {
            if (activePlayStartedAtElapsedMs == 0L) {
                activePlayStartedAtElapsedMs = now
            }
            return
        }
        if (activePlayStartedAtElapsedMs > 0L) {
            activeAccumulatedPlayMs += (now - activePlayStartedAtElapsedMs).coerceAtLeast(0L)
            activePlayStartedAtElapsedMs = 0L
        }
        if (!activeProgressReported && activeAccumulatedPlayMs >= 5_000L && activeReportDurationSec > 0.0) {
            activeProgressReported = true
            val posSec = (activeAccumulatedPlayMs / 1000.0).coerceAtMost(activeReportDurationSec)
            val durSec = activeReportDurationSec
            val client = PlaybackHub.client ?: return
            submitReportTask {
                client.reportPlayProgress(trackId, posSec, durSec)
            }
        }
    }

    private fun flushTrackPlaybackReport(finished: Boolean) {
        val trackId = activeReportTrackId ?: return
        val now = SystemClock.elapsedRealtime()
        if (activePlayStartedAtElapsedMs > 0L) {
            activeAccumulatedPlayMs += (now - activePlayStartedAtElapsedMs).coerceAtLeast(0L)
            activePlayStartedAtElapsedMs = 0L
        }
        val totalPlayedMs = activeAccumulatedPlayMs
        val durSec = activeReportDurationSec
        val needProgress = !activeProgressReported && totalPlayedMs >= 5_000L && durSec > 0.0

        activeReportTrackId = null
        activeReportDurationSec = 0.0
        activeAccumulatedPlayMs = 0L
        activeProgressReported = false

        if (totalPlayedMs < 1_000L) return
        val client = PlaybackHub.client ?: return
        submitReportTask {
            if (needProgress) {
                val posSec = (totalPlayedMs / 1000.0).coerceAtMost(durSec)
                client.reportPlayProgress(trackId, posSec, durSec)
            }
            client.reportPlayDuration(trackId, totalPlayedMs, durSec, finished)
        }
    }

    private fun submitReportTask(block: () -> Unit) {
        if (reportExecutor.isShutdown) return
        runCatching {
            reportExecutor.execute {
                runCatching { block() }
            }
        }
    }
}
