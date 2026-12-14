package org.sodahub.sodam

import android.content.ComponentName
import android.os.Bundle
import android.os.SystemClock
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sodahub.sodam.ui.AboutScreen
import org.sodahub.sodam.ui.AddToPlaylistSheet
import org.sodahub.sodam.ui.AuthSessionMonitor
import org.sodahub.sodam.ui.BilibiliAudioRepository
import org.sodahub.sodam.ui.CachedAudio
import org.sodahub.sodam.ui.CreateOrEditPlaylistDialog
import org.sodahub.sodam.ui.DebugLogger
import org.sodahub.sodam.ui.DebugScreen
import org.sodahub.sodam.ui.DiscoverScreen
import org.sodahub.sodam.ui.DiscoverState
import org.sodahub.sodam.ui.HOME_RECOMMEND
import org.sodahub.sodam.ui.LikedTracks
import org.sodahub.sodam.ui.LiquidGlassBottomBar
import org.sodahub.sodam.ui.LoginScreen
import org.sodahub.sodam.ui.LyricsCache
import org.sodahub.sodam.ui.isSessionExpiredError
import org.sodahub.sodam.ui.PlayerBar
import org.sodahub.sodam.ui.PlayerHomeScreen
import org.sodahub.sodam.ui.PlaylistImportEvent
import org.sodahub.sodam.ui.RadioPlayerBar
import org.sodahub.sodam.ui.RadioPlayerScreen
import org.sodahub.sodam.ui.RadioProgram
import org.sodahub.sodam.ui.RadioRepository
import org.sodahub.sodam.ui.RadioScreen
import org.sodahub.sodam.ui.RadioStation
import org.sodahub.sodam.ui.ReleaseCheckResult
import org.sodahub.sodam.ui.SearchScreen
import org.sodahub.sodam.ui.SearchState
import org.sodahub.sodam.ui.SettingsDetailScreen
import org.sodahub.sodam.ui.SettingsScreen
import org.sodahub.sodam.ui.SettingsSection
import org.sodahub.sodam.ui.SignerEntry
import org.sodahub.sodam.ui.SignerProbeState
import org.sodahub.sodam.ui.SignerStoreState
import org.sodahub.sodam.ui.SodamTheme
import org.sodahub.sodam.ui.StartupUpdateDialog
import org.sodahub.sodam.ui.ThemeScreen
import org.sodahub.sodam.ui.TrackDownloader
import org.sodahub.sodam.ui.TrackLinkDetailScreen
import org.sodahub.sodam.ui.UI_STYLE_CLEAN
import org.sodahub.sodam.ui.SavedScene
import org.sodahub.sodam.ui.HapticLevel
import org.sodahub.sodam.ui.PlayButtonStyle
import org.sodahub.sodam.ui.UpdateProxy
import org.sodahub.sodam.ui.clearCookie
import org.sodahub.sodam.ui.clearSavedScene
import org.sodahub.sodam.ui.createCustomSignerId
import org.sodahub.sodam.ui.downloadUpdateApk
import org.sodahub.sodam.ui.fetchLatestRelease
import org.sodahub.sodam.ui.installApk
import org.sodahub.sodam.ui.nextMode
import org.sodahub.sodam.ui.openUrlInBrowser
import org.sodahub.sodam.ui.paletteStyleLabel
import org.sodahub.sodam.ui.readBackdropAlpha
import org.sodahub.sodam.ui.readBilibiliCookie
import org.sodahub.sodam.ui.readBilibiliFallbackEnabled
import org.sodahub.sodam.ui.readCacheLimit
import org.sodahub.sodam.ui.readCookie
import org.sodahub.sodam.ui.readDebugLogging
import org.sodahub.sodam.ui.readDebugMode
import org.sodahub.sodam.ui.readGuideDebug
import org.sodahub.sodam.ui.readKaraokeLyricsEnabled
import org.sodahub.sodam.ui.writeKaraokeLyricsEnabled
import org.sodahub.sodam.ui.readGuideSeen
import org.sodahub.sodam.ui.readHapticLevel
import org.sodahub.sodam.ui.readHomeQueue
import org.sodahub.sodam.ui.readIgnoredUpdateVersion
import org.sodahub.sodam.ui.readMockNonVip
import org.sodahub.sodam.ui.readPageCount
import org.sodahub.sodam.ui.readPlayButtonStyle
import org.sodahub.sodam.ui.readPlayMode
import org.sodahub.sodam.ui.readQuality
import org.sodahub.sodam.ui.readSavedScene
import org.sodahub.sodam.ui.readSignerStore
import org.sodahub.sodam.ui.readTheme
import org.sodahub.sodam.ui.readThemeColor
import org.sodahub.sodam.ui.readThemeStyle
import org.sodahub.sodam.ui.readUiStyle
import org.sodahub.sodam.ui.readUpdateProxy
import org.sodahub.sodam.ui.readable
import org.sodahub.sodam.ui.resolveActiveSigner
import org.sodahub.sodam.ui.resolveAllSigners
import org.sodahub.sodam.ui.signerHostLabel
import org.sodahub.sodam.ui.themeColorLabel
import org.sodahub.sodam.ui.themeLabel
import org.sodahub.sodam.ui.toFfiEndpoints
import org.sodahub.sodam.ui.uiStyleLabel
import org.sodahub.sodam.ui.writeBackdropAlpha
import org.sodahub.sodam.ui.writeBilibiliCookie
import org.sodahub.sodam.ui.writeBilibiliFallbackEnabled
import org.sodahub.sodam.ui.writeDebugLogging
import org.sodahub.sodam.ui.writeDebugMode
import org.sodahub.sodam.ui.writeGuideDebug
import org.sodahub.sodam.ui.writeGuideSeen
import org.sodahub.sodam.ui.writeHapticLevel
import org.sodahub.sodam.ui.writeHomeQueue
import org.sodahub.sodam.ui.writeIgnoredUpdateVersion
import org.sodahub.sodam.ui.writeMockNonVip
import org.sodahub.sodam.ui.writePageCount
import org.sodahub.sodam.ui.writePlayButtonStyle
import org.sodahub.sodam.ui.writePlayMode
import org.sodahub.sodam.ui.writeSavedScene
import org.sodahub.sodam.ui.writeSignerStore
import org.sodahub.sodam.ui.writeTheme
import org.sodahub.sodam.ui.writeThemeColor
import org.sodahub.sodam.ui.writeThemeStyle
import org.sodahub.sodam.ui.writeUiStyle
import org.sodahub.sodam.ui.writeUpdateProxy
import uniffi.sodam_ffi.AccountInfo
import uniffi.sodam_ffi.SodaClient
import uniffi.sodam_ffi.SodaException
import uniffi.sodam_ffi.Scene
import uniffi.sodam_ffi.Track
import uniffi.sodam_ffi.builtinSigners
import uniffi.sodam_ffi.probeSigner

@Volatile
private var startupUpdateCheckedInProcess = false

private enum class RootTab(val label: String) {
    Home("首页"),
    Search("搜索"),
    Discover("发现"),
    Settings("设置"),
    Debug("调试"),
}

private sealed interface RootPage {
    data object Main : RootPage
    data object Login : RootPage
    data object Theme : RootPage
    data object About : RootPage
    data class SettingDetail(val section: SettingsSection) : RootPage
    data object Radio : RootPage
    data class RadioPlayer(val fromRadioList: Boolean = false) : RootPage
    data class TrackAlbumLookup(val track: Track) : RootPage
    data class TrackArtistLookup(val track: Track) : RootPage
}

/**
 * 应用根：初始化客户端、恢复登录态、底部三个 Tab。
 *
 * 首页是沉浸式全屏播放页（上下滑切歌）；发现/设置保留底部播放条，点它回首页。
 */
@Composable
fun SodamApp(
    deviceFile: String,
    cookieFile: String,
    cacheDir: String,
    qualityFile: String,
    cacheLimitFile: String,
    pagesFile: String,
    themeFile: String,
    themeColorFile: String,
    themeStyleFile: String,
    uiStyleFile: String,
    guideFile: String,
    guideDebugFile: String,
    likedFile: String,
    homeQueueFile: String,
    playModeFile: String,
    sceneFile: String,
    downloadDirFile: String,
    hapticFile: String,
    backdropAlphaFile: String,
    playButtonStyleFile: String,
    updateProxyFile: String,
    ignoredUpdateFile: String,
    debugModeFile: String,
    debugLoggingFile: String,
    debugMockNonVipFile: String,
    bilibiliFallbackFile: String,
    bilibiliCookieFile: String,
    lyricOffsetsFile: String,
    signersFile: String,
) {
    val builtinSignerPresets = remember { runCatching { builtinSigners() }.getOrDefault(emptyList()) }
    var signerStore by remember { mutableStateOf(readSignerStore(signersFile, builtinSignerPresets)) }
    val allSigners = remember(builtinSignerPresets, signerStore) {
        resolveAllSigners(builtinSignerPresets, signerStore)
    }
    val activeSigner = remember(builtinSignerPresets, signerStore) {
        resolveActiveSigner(builtinSignerPresets, signerStore)
    }
    val signerProbeStates = remember { mutableStateMapOf<String, SignerProbeState>() }
    var probingAllSigners by remember { mutableStateOf(false) }
    var themeMode by remember { mutableStateOf(readTheme(themeFile)) }
    var themeColor by remember { mutableStateOf(readThemeColor(themeColorFile)) }
    var paletteStyle by remember { mutableStateOf(readThemeStyle(themeStyleFile)) }
    var uiStyle by remember { mutableStateOf(readUiStyle(uiStyleFile)) }
    var hapticLevel by remember { mutableStateOf(readHapticLevel(hapticFile)) }
    var backdropAlpha by remember { mutableFloatStateOf(readBackdropAlpha(backdropAlphaFile)) }
    var playButtonStyle by remember { mutableStateOf(readPlayButtonStyle(playButtonStyleFile)) }
    var updateProxy by remember { mutableStateOf(readUpdateProxy(updateProxyFile)) }
    var debugMode by remember { mutableStateOf(readDebugMode(debugModeFile)) }
    var debugLogging by remember { mutableStateOf(readDebugLogging(debugLoggingFile)) }
    var mockNonVip by remember { mutableStateOf(readMockNonVip(debugMockNonVipFile)) }
    var bilibiliFallbackEnabled by remember {
        val enabled = readBilibiliFallbackEnabled(bilibiliFallbackFile)
        PlaybackHub.bilibiliFallbackEnabled = enabled
        mutableStateOf(enabled)
    }
    var bilibiliCookieConfigured by remember {
        val ck = readBilibiliCookie(bilibiliCookieFile)
        BilibiliAudioRepository.setCustomCookie(ck)
        mutableStateOf(ck.isNotBlank())
    }
    val karaokeLyricsFile = remember(lyricOffsetsFile) {
        val parent = java.io.File(lyricOffsetsFile).parentFile ?: java.io.File(".")
        java.io.File(parent, "karaoke_lyrics.flag").absolutePath
    }
    var karaokeLyricsEnabled by remember {
        mutableStateOf(readKaraokeLyricsEnabled(karaokeLyricsFile))
    }

    SodamTheme(themeMode, themeColor, paletteStyle, uiStyle) {
        var client by remember { mutableStateOf<SodaClient?>(null) }
        var initError by remember { mutableStateOf("") }
        var initAttempt by remember { mutableIntStateOf(0) }
        var account by remember { mutableStateOf<AccountInfo?>(null) }
        var tab by remember { mutableStateOf(RootTab.Home) }
        var page by remember { mutableStateOf<RootPage>(RootPage.Main) }
        // 若运行期触发过签名服务自动故障转移，在查看设置时同步最新实际生效的节点标识与持久化。
        LaunchedEffect(client, tab, page) {
            val active = client ?: return@LaunchedEffect
            if (tab == RootTab.Settings || page is RootPage.SettingDetail) {
                val actualId = withContext(Dispatchers.IO) {
                    runCatching { active.activeSignerId() }.getOrNull()
                } ?: return@LaunchedEffect
                if (actualId.isNotEmpty() &&
                    actualId != signerStore.activeId &&
                    allSigners.any { it.id == actualId }
                ) {
                    val synced = signerStore.copy(activeId = actualId)
                    signerStore = synced
                    withContext(Dispatchers.IO) { writeSignerStore(signersFile, synced) }
                }
            }
        }
        var pageCount by remember { mutableStateOf(readPageCount(pagesFile)) }
        var playMode by remember {
            val restored = readPlayMode(playModeFile)
            PlaybackHub.mode = restored
            mutableStateOf(restored)
        }
        var savedScene by remember { mutableStateOf(readSavedScene(sceneFile)) }
        val discoverState = remember { DiscoverState() }
        val searchState = remember { SearchState() }
        val scope = rememberCoroutineScope()

        var controller by remember { mutableStateOf<MediaController?>(null) }
        var isPlaying by remember { mutableStateOf(false) }
        val positionState = remember { mutableLongStateOf(0L) }
        val durationState = remember { mutableLongStateOf(0L) }
        val currentIndex by PlaybackHub.indexFlow.collectAsState()
        val qualities by PlaybackHub.qualitiesFlow.collectAsState()
        val bilibiliMatches by PlaybackHub.bilibiliMatchedFlow.collectAsState()
        val currentPreview by PlaybackHub.previewFlow.collectAsState()
        val loading by PlaybackHub.loadingFlow.collectAsState()
        val activeRadio by PlaybackHub.activeRadioFlow.collectAsState()
        val activeProgram by PlaybackHub.activeProgramFlow.collectAsState()
        val liveProgram by PlaybackHub.liveProgramFlow.collectAsState()
        val radioError by PlaybackHub.radioErrorFlow.collectAsState()
        var homeStatus by remember { mutableStateOf("") }
        var homeRefreshing by remember { mutableStateOf(false) }
        var autoPlayPending by remember { mutableStateOf(false) }
        var currentSceneName by remember { mutableStateOf<String?>(null) }
        var scenes by remember { mutableStateOf<List<Scene>>(emptyList()) }
        var scenesLoading by remember { mutableStateOf(false) }
        var sceneSwitching by remember { mutableStateOf(false) }
        // 登录态校验完成前不发需要身份的请求；本地缓存起播不受它影响。
        var sessionReady by remember { mutableStateOf(false) }
        // 是否有可用登录态（本机存有 cookie 且未被服务端判失效）。未登录时不拉推荐/歌单，改引导登录。
        var hasSession by remember { mutableStateOf(false) }
        // 首批推荐（或场景）是否已落定，用来延后非关键的启动预热。
        var homeReady by remember { mutableStateOf(false) }
        // 当前队列是否为“优先起播”的本地缓存临时队列；是则推荐到达时追加而非替换。
        var bootstrapActive by remember { mutableStateOf(false) }
        var guideDebug by remember { mutableStateOf(readGuideDebug(guideDebugFile)) }
        var showGuide by remember {
            mutableStateOf(!readGuideSeen(guideFile) || readGuideDebug(guideDebugFile))
        }
        var sleepDeadline by remember { mutableStateOf<Long?>(null) }
        var sleepRemainingMs by remember { mutableLongStateOf(0L) }
        var pendingUpdate by remember { mutableStateOf<ReleaseCheckResult?>(null) }
        var updateDialogVisible by remember { mutableStateOf(false) }
        var updateDownloading by remember { mutableStateOf(false) }
        var updateDownloadProgress by remember { mutableFloatStateOf(-1f) }
        var updateDownloadedApk by remember { mutableStateOf<java.io.File?>(null) }
        var updateDownloadError by remember { mutableStateOf("") }
        var sessionExpiredPrompt by remember { mutableStateOf<String?>(null) }
        var authPromptShown by remember { mutableStateOf(false) }
        var addToPlaylistTargetTrack by remember { mutableStateOf<Track?>(null) }
        var addToPlaylistBusy by remember { mutableStateOf(false) }
        var createAndAddPlaylistTrack by remember { mutableStateOf<Track?>(null) }

        val context = LocalContext.current
        LaunchedEffect(Unit) {
            DebugLogger.init(context, debugLogging)
            LyricsCache.initOffsets(lyricOffsetsFile)
        }
        LaunchedEffect(account, debugMode, mockNonVip) {
            PlaybackHub.isVipAccount = (account?.vip == true) && !(debugMode && mockNonVip)
        }
        @Suppress("DEPRECATION")
        val appVersion = remember(context) {
            runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull().orEmpty().ifBlank { "0.1.0" }
        }

        /**
         * 冷启动优先出声：从上次落盘的首页队列快照里挑 1–2 首已缓存的曲目立即起播。
         * 只读磁盘，不依赖网络与登录校验；推荐随后异步补到队列后面。
         */
        suspend fun playCachedFirst(active: SodaClient): Boolean {
            CachedAudio.init(cacheDir)
            val snapshot = withContext(Dispatchers.IO) { readHomeQueue(homeQueueFile) }
            if (snapshot.isEmpty()) return false
            if (CachedAudio.cachedIds.isEmpty()) {
                CachedAudio.refresh()
            }
            val cached = CachedAudio.cachedIds
            if (cached.isEmpty()) return false
            // 优先播“最近缓存”的一首：按音频文件最近落盘时间取最大者，每次只起播 1 首。
            val at = CachedAudio.cachedAt
            val pick = snapshot.asSequence()
                .filter { it.id in cached }
                .maxByOrNull { at[it.id] ?: 0L }
                ?: return false
            PlaybackHub.client = active
            PlaybackHub.queue = listOf(pick)
            PlaybackHub.mode = playMode
            // 缓存队列不参与自动续拉；等推荐回来再接管。
            PlaybackHub.recommendRequest = null
            bootstrapActive = true
            autoPlayPending = true
            return true
        }

        // 缓存索引先建好（缓存曲目的「已缓存」标签与首批起播都要用）。
        LaunchedEffect(Unit) {
            CachedAudio.init(cacheDir)
            CachedAudio.refresh()
        }

        // 冷启动延后静默检查一次应用更新：不阻塞开屏与起播，未忽略的新版本自动弹窗提醒。
        LaunchedEffect(Unit) {
            if (startupUpdateCheckedInProcess) return@LaunchedEffect
            startupUpdateCheckedInProcess = true
            delay(1_800)
            val ignored = withContext(Dispatchers.IO) { readIgnoredUpdateVersion(ignoredUpdateFile) }
            val result = withContext(Dispatchers.IO) { fetchLatestRelease(appVersion, updateProxy) }
            val info = result.getOrNull() ?: return@LaunchedEffect
            if (info.hasUpdate && info.versionTag != ignored) {
                pendingUpdate = info
                updateDialogVisible = true
            }
        }

        // 从手机文件管理器等外部应用返回前台时，重新核验已下载物理文件是否存在。
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    scope.launch { TrackDownloader.reconcileLocalFiles() }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        LaunchedEffect(initAttempt) {
            initError = ""
            try {
                // 如果后台服务仍在同一进程内持有活跃队列与播放下标（例如系统配置变动导致 Activity 重建），
                // 直接沿用原有客户端与队列，绝不重置队列或打断正在播放的歌曲。
                val existingClient = PlaybackHub.client
                val hasActiveHub = existingClient != null && (
                    PlaybackHub.isRadioActive ||
                        (PlaybackHub.queue.isNotEmpty() && PlaybackHub.index in PlaybackHub.queue.indices)
                    )
                val created = existingClient ?: withContext(Dispatchers.IO) {
                    SodaClient(deviceFile, cacheDir)
                }
                withContext(Dispatchers.IO) {
                    created.setQualityPreference(readQuality(qualityFile))
                    created.setCacheLimit(readCacheLimit(cacheLimitFile))
                    activeSigner?.let { entry ->
                        runCatching {
                            created.setSigners(allSigners.toFfiEndpoints(), entry.id)
                        }
                    }
                }
                // 「喜欢」写服务端：拿到 client 后挂上；登录校验后再异步拉一次已喜欢曲目。
                LikedTracks.attach(created)
                TrackDownloader.init(context, created, downloadDirFile)
                RadioRepository.init(context)
                if (hasActiveHub) {
                    bootstrapActive = false
                    autoPlayPending = false
                    homeReady = true
                    homeRefreshing = false
                } else {
                    // 先本地起播：只读磁盘，不挡网络与登录校验，用户几乎立刻有声音。
                    val booted = playCachedFirst(created)
                    // 没有可秒开的缓存时先占住加载态，避免闪一帧空状态。
                    if (!booted) homeRefreshing = true
                }
                client = created
                // 登录态校验放后台：只回填账号信息，不再阻塞首屏与起播。
                val saved = withContext(Dispatchers.IO) { readCookie(cookieFile) }
                hasSession = saved != null
                if (saved != null) {
                    try {
                        val verified = withContext(Dispatchers.IO) { created.verifyCookie(saved) }
                        account = verified
                        PlaybackHub.isVipAccount = verified.vip && !(debugMode && mockNonVip)
                        hasSession = true
                        DebugLogger.i("Session", "冷启动校验 Cookie 成功 (vip=${verified.vip})")
                    } catch (e: SodaException) {
                        if (e.isSessionExpiredError()) {
                            // 服务端明确判定登录态无效（1000016 / 1000006 / 7/need login / HTTP 401）：清掉本机凭据并提示重登。
                            withContext(Dispatchers.IO) {
                                runCatching { created.logout() }
                                clearCookie(cookieFile)
                            }
                            account = null
                            hasSession = false
                            AuthSessionMonitor.reportAuthExpired(e.readable(notifyAuth = false))
                        }
                        // 其余情况（网络抖动、签名器临时 5xx、超时）：保留 cookie，本次按已有登录态继续，
                        // 下次启动再校验。临时故障绝不能当登出，否则推荐/发现页会一起拉不出来。
                    } catch (e: Exception) {
                        // 网络或底层临时异常：保留 cookie，下次启动再校验。
                    }
                    if (hasSession && !PlaybackHub.isRadioActive && PlaybackHub.index in PlaybackHub.queue.indices) {
                        val activeTrack = PlaybackHub.queue[PlaybackHub.index]
                        if (activeTrack.id.isNotBlank()) {
                            val isBili = PlaybackHub.currentBilibiliMatch(activeTrack.id) != null
                            launch(Dispatchers.IO) {
                                runCatching {
                                    if (isBili) {
                                        created.recordRecentlyPlayed(activeTrack.id)
                                    } else {
                                        created.reportPlayStart(activeTrack.id)
                                    }
                                }.onSuccess {
                                    PlaybackHub.noteRecentPlay(activeTrack)
                                }.onFailure { err ->
                                    DebugLogger.w("Playback", "冷启动补报最近播放失败: 《${activeTrack.name}》", err)
                                }
                            }
                        }
                    }
                }
                if (!hasSession) {
                    homeRefreshing = false
                }
                sessionReady = true
                launch { LikedTracks.reload() }
            } catch (e: SodaException) {
                initError = "初始化失败：${e.readable()}"
            } catch (e: Exception) {
                initError = "初始化失败：${e.message ?: e::class.java.simpleName}"
            }
        }
        // 注意：不调用 client.destroy()。播放服务在 Activity 销毁后仍可能持有同一个
        // SodaClient（PlaybackHub.client），提前释放会造成原生指针悬空。

        DisposableEffect(Unit) {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val future = MediaController.Builder(context, token).buildAsync()
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    durationState.longValue = controller?.duration?.coerceAtLeast(0L) ?: 0L
                }
            }
            future.addListener(
                {
                    try {
                        val connected = future.get()
                        controller = connected
                        connected.addListener(listener)
                        isPlaying = connected.isPlaying
                        durationState.longValue = connected.duration.coerceAtLeast(0L)
                    } catch (_: Exception) {
                        // 连接失败时首页仍可浏览，点播会给出提示。
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
            onDispose {
                controller?.removeListener(listener)
                MediaController.releaseFuture(future)
            }
        }

        val hubQueue by PlaybackHub.queueFlow.collectAsState()

        // 落盘首页队列快照：下次冷启动据此挑已缓存曲目优先起播。
        // 临时缓存队列（bootstrapActive）不写，避免用 1–2 首覆盖掉完整快照。
        LaunchedEffect(hubQueue, bootstrapActive) {
            if (bootstrapActive || hubQueue.isEmpty()) return@LaunchedEffect
            withContext(Dispatchers.IO) { writeHomeQueue(homeQueueFile, hubQueue) }
        }

        // 切歌瞬间先归零，避免进度条停在上一首末尾再跳回开头。
        LaunchedEffect(currentIndex) {
            positionState.longValue = 0L
            durationState.longValue = 0L
        }

        // 解析/预取落盘后刷新缓存索引，让「已缓存」标签及时出现。
        LaunchedEffect(currentIndex, loading) {
            if (!loading) CachedAudio.refresh()
        }

        // 只刷新进度/时长，并把 State 对象往下传：每 200ms 只重组真正读它的控件。
        LaunchedEffect(Unit) {
            while (true) {
                val active = controller
                if (active != null) {
                    positionState.longValue = active.currentPosition.coerceAtLeast(0L)
                    durationState.longValue = active.duration.coerceAtLeast(0L)
                }
                delay(if (active?.isPlaying == true) 200 else 500)
            }
        }

        LaunchedEffect(pageCount) {
            PlaybackHub.pagesPerFetch = pageCount
        }

        // 被动监听全链路鉴权失效事件（1000016、7/need login、HTTP 401、缺 Cookie 等）
        LaunchedEffect(Unit) {
            AuthSessionMonitor.expiredFlow.collect { reason ->
                val detail = reason ?: return@collect
                AuthSessionMonitor.consume()
                if (page == RootPage.Login) return@collect
                val hadLocalCookie = hasSession || withContext(Dispatchers.IO) { readCookie(cookieFile) != null }
                if (hadLocalCookie) {
                    withContext(Dispatchers.IO) {
                        runCatching { client?.logout() }
                        clearCookie(cookieFile)
                    }
                    account = null
                    hasSession = false
                    LikedTracks.attach(null)
                    discoverState.recommendedLoaded = false
                    discoverState.playlistsLoaded = false
                    discoverState.recentLoaded = false
                    discoverState.recentTracks = emptyList()
                    discoverState.wallStats = null
                }
                val isServerExpiredCode = detail.contains("1000016") ||
                    detail.contains("1000006") ||
                    detail.contains("401") ||
                    detail.contains("need login", ignoreCase = true) ||
                    detail.contains("错误码 7") ||
                    detail.contains("7：") ||
                    detail.contains("登录已失效") ||
                    detail.contains("登录态已失效") ||
                    detail.contains("登录态已过期")
                if ((hadLocalCookie || isServerExpiredCode) && !authPromptShown) {
                    authPromptShown = true
                    sessionExpiredPrompt = detail
                    homeStatus = detail
                }
            }
        }

        LaunchedEffect(sleepDeadline) {
            val deadline = sleepDeadline
            if (deadline == null) {
                sleepRemainingMs = 0L
                return@LaunchedEffect
            }
            while (true) {
                val left = deadline - SystemClock.elapsedRealtime()
                if (left <= 0L) {
                    controller?.pause()
                    sleepRemainingMs = 0L
                    sleepDeadline = null
                    break
                }
                sleepRemainingMs = left
                delay(1_000)
            }
        }

        LaunchedEffect(homeStatus) {
            if (homeStatus.isNotEmpty()) {
                delay(3_000)
                homeStatus = ""
            }
        }

        fun playIndex(index: Int) {
            controller?.sendCustomCommand(
                SessionCommand(CMD_PLAY_INDEX, Bundle.EMPTY),
                Bundle().apply { putInt(ARG_INDEX, index) },
            )
        }

        fun playRadioLiveByIndex(index: Int) {
            val ctl = controller
            val station = PlaybackHub.radioQueue.getOrNull(index) ?: return
            if (ctl == null) {
                homeStatus = "播放器还在连接，请稍后再点"
                return
            }
            if (station.streamUrl.isBlank() && station.isListenbackOnly) {
                PlaybackHub.radioIndex = index
                PlaybackHub.activeRadio = station
                PlaybackHub.activeProgram = null
                PlaybackHub.liveProgram = null
                PlaybackHub.radioError = "该频道暂无实时直播，请在节目单中选择回听"
                page = RootPage.RadioPlayer(fromRadioList = (page == RootPage.Radio))
                return
            }
            ctl.sendCustomCommand(
                SessionCommand(CMD_PLAY_RADIO, Bundle.EMPTY),
                Bundle().apply { putInt(ARG_INDEX, index) },
            )
        }

        fun playRadioStation(station: RadioStation, list: List<RadioStation>) {
            val effectiveQueue = list.ifEmpty { listOf(station) }
            val targetIdx = effectiveQueue.indexOfFirst { it.id == station.id }.let {
                if (it >= 0) it else 0
            }
            PlaybackHub.radioQueue = effectiveQueue
            playRadioLiveByIndex(targetIdx)
        }

        fun playRadioProgramItem(program: RadioProgram) {
            val ctl = controller ?: return
            if (program.replayUrl.isBlank()) return
            val stationName = activeRadio?.name ?: "广播电台"
            ctl.sendCustomCommand(
                SessionCommand(CMD_PLAY_RADIO_PROGRAM, Bundle.EMPTY),
                Bundle().apply {
                    putString(ARG_PROGRAM_ID, program.id)
                    putString(ARG_STREAM_URL, program.replayUrl)
                    putString(ARG_TITLE, program.name)
                    putString(ARG_SUBTITLE, "$stationName · 回听")
                    putString(ARG_COVER_URL, program.coverUrl)
                },
            )
        }

        /** 首页滑到队列末尾时预拉下一批：只扩充队列，不打断当前播放。 */
        fun loadMoreQueue(active: SodaClient) {
            val request = PlaybackHub.recommendRequest ?: return
            if (!PlaybackHub.beginAppend()) return
            scope.launch {
                try {
                    val more = withContext(Dispatchers.IO) {
                        buildList {
                            repeat(pageCount.coerceAtLeast(1)) {
                                addAll(active.recommend(request.first, request.second))
                            }
                        }
                    }
                    val now = PlaybackHub.queue
                    val ids = now.mapTo(HashSet()) { it.id }
                    val fresh = more.distinctBy { it.id }.filter { it.id !in ids }
                    if (fresh.isNotEmpty()) {
                        PlaybackHub.queue = now + fresh
                        // 续拉进来的新歌同样异步预取前几首。
                        active.prefetch(fresh.take(3).map { it.id })
                    }
                } catch (e: SodaException) {
                    // 若鉴权失效触发全局重登提示；普通网络错误保持原队列，下次滑到末尾再试。
                    AuthSessionMonitor.reportIfAuthExpired(e)
                } finally {
                    PlaybackHub.endAppend()
                }
            }
        }

        fun startPlay(queue: List<Track>?, index: Int, request: Pair<Long, String>?) {            val active = client ?: return
            val tracks = queue ?: return
            if (controller == null) {
                homeStatus = "播放器还在连接，请稍后再点"
                return
            }
            PlaybackHub.client = active
            PlaybackHub.queue = tracks
            PlaybackHub.mode = playMode
            PlaybackHub.recommendRequest = request
            currentSceneName = null
            bootstrapActive = false
            // 预取交给播放服务：切歌成功后解析下一首并预取再往后两首。
            playIndex(index)
        }

        fun loadScenes() {
            if (scenesLoading || scenes.isNotEmpty()) return
            val active = client ?: return
            scenesLoading = true
            scope.launch {
                try {
                    scenes = withContext(Dispatchers.IO) { active.feedScenes() }
                } catch (e: SodaException) {
                    homeStatus = e.readable()
                } finally {
                    scenesLoading = false
                }
            }
        }

        fun startScene(sceneModeId: Long, subQueueType: String, text: String, keepBootstrap: Boolean = false) {
            if (sceneSwitching) return
            val active = client ?: return
            sceneSwitching = true
            scope.launch {
                try {
                    val list = withContext(Dispatchers.IO) {
                        active.recommend(sceneModeId, subQueueType)
                    }.distinctBy { it.id }
                    if (list.isEmpty()) {
                        homeStatus = "《$text》没有可播放的歌曲"
                    } else {
                        // 冷启动恢复场景时保留正在播的缓存曲目；手动切场景则整队替换。
                        val base = if (keepBootstrap && bootstrapActive) PlaybackHub.queue else emptyList()
                        val baseIds = base.mapTo(HashSet()) { it.id }
                        val fresh = list.filter { it.id !in baseIds }
                        PlaybackHub.client = active
                        PlaybackHub.queue = if (base.isEmpty()) fresh else base + fresh
                        PlaybackHub.mode = playMode
                        PlaybackHub.recommendRequest = sceneModeId to subQueueType
                        currentSceneName = text
                        savedScene = SavedScene(sceneModeId, subQueueType, text)
                        writeSavedScene(sceneFile, sceneModeId, subQueueType, text)
                        val willAutoPlayFirst = !PlaybackHub.isRadioActive && (!keepBootstrap || PlaybackHub.index < 0)
                        if (willAutoPlayFirst) {
                            autoPlayPending = true
                        }
                        bootstrapActive = false
                        // 场景歌曲同样先异步预取后续几首；若首曲即将直接起播，则跳过首曲避免与起播并发竞争。
                        val prefetchCandidates = if (willAutoPlayFirst && base.isEmpty()) {
                            fresh.drop(1)
                        } else {
                            fresh
                        }
                        val upcoming = prefetchCandidates
                            .filterNot { PlaybackHub.bilibiliFallbackEnabled && it.vip && !PlaybackHub.isVipAccount }
                            .take(3)
                            .map { it.id }
                        if (upcoming.isNotEmpty()) active.prefetch(upcoming)
                    }
                } catch (e: SodaException) {
                    homeStatus = e.readable()
                } finally {
                    homeReady = true
                    homeRefreshing = false
                    sceneSwitching = false
                }
            }
        }

        /** 从首页切换听歌模式：取该场景的首批歌曲，整队替换并开始播放。 */
        fun selectScene(scene: Scene) {
            startScene(scene.sceneModeId, scene.subQueueType, scene.text)
        }

        /**
         * 拉取首页推荐。`background = true` 用于冷启动：不显示加载态，也不打断正在播放的
         * 本地缓存曲目；推荐去重后接到缓存队列后面（下标不变、播放不断）。
         */
        fun refreshHome(active: SodaClient, background: Boolean = false) {
            if (!background && homeRefreshing) return
            if (!PlaybackHub.beginAppend()) {
                // 若当前并非由其他刷新占用，只收起后台预占态，避免干扰正在进行的前台登录后首刷。
                if (background && !homeRefreshing) {
                    homeRefreshing = false
                    homeReady = true
                }
                return
            }
            if (!background) {
                homeRefreshing = true
                homeStatus = "正在加载…"
            }
            scope.launch {
                try {
                    val list = withContext(Dispatchers.IO) {
                        buildList {
                            repeat(pageCount.coerceAtLeast(1)) {
                                addAll(active.recommend(HOME_RECOMMEND.first, HOME_RECOMMEND.second))
                            }
                        }
                    }.distinctBy { it.id }
                    if (list.isEmpty()) {
                        homeStatus = "没有推荐（可能需要登录）"
                    } else {
                        // 缓存曲目正在播时把推荐去重接到其后：当前下标不变、播放不断。
                        val base = if (bootstrapActive) PlaybackHub.queue else emptyList()
                        val baseIds = base.mapTo(HashSet()) { it.id }
                        val fresh = list.filter { it.id !in baseIds }
                        PlaybackHub.client = active
                        PlaybackHub.queue = if (base.isEmpty()) fresh else base + fresh
                        PlaybackHub.mode = playMode
                        PlaybackHub.recommendRequest = HOME_RECOMMEND
                        currentSceneName = null
                        savedScene = null
                        clearSavedScene(sceneFile)
                        val willAutoPlayFirst = !PlaybackHub.isRadioActive && PlaybackHub.index < 0
                        if (willAutoPlayFirst) {
                            autoPlayPending = true
                        }
                        bootstrapActive = false
                        // 推荐到达后预取后续几首；若即将起播首曲则跳过首曲本身，避免后台预取占用首曲文件锁。
                        val prefetchCandidates = if (willAutoPlayFirst && base.isEmpty()) {
                            fresh.drop(1)
                        } else {
                            fresh
                        }
                        val upcoming = prefetchCandidates
                            .filterNot { PlaybackHub.bilibiliFallbackEnabled && it.vip && !PlaybackHub.isVipAccount }
                            .take(3)
                            .map { it.id }
                        if (upcoming.isNotEmpty()) active.prefetch(upcoming)
                        homeStatus = "推荐 ${PlaybackHub.queue.size} 首"
                    }
                } catch (e: SodaException) {
                    homeStatus = e.readable()
                } finally {
                    homeReady = true
                    PlaybackHub.endAppend()
                    homeRefreshing = false
                }
            }
        }

        // 队列就绪且控制器连上后，自动从第一首开始播放（后台电台活跃时不打断）。
        LaunchedEffect(autoPlayPending, controller, hubQueue.size) {
            if (autoPlayPending && controller != null && hubQueue.isNotEmpty()) {
                autoPlayPending = false
                if (!PlaybackHub.isRadioActive) {
                    playIndex(0)
                }
            }
        }

        fun togglePlayback() {
            controller?.let { active ->
                if (active.isPlaying) {
                    active.pause()
                } else {
                    if (active.playbackState == Player.STATE_ENDED) active.seekTo(0)
                    active.play()
                }
            }
        }

        fun logout(active: SodaClient) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching { active.logout() }
                    clearCookie(cookieFile)
                }
                account = null
                hasSession = false
                LikedTracks.attach(null)
                // 重置发现页“已加载”标记，重新登录后能再次拉取。
                discoverState.importState.reset()
                discoverState.recommendedLoaded = false
                discoverState.playlistsLoaded = false
                discoverState.recentLoaded = false
                discoverState.recentTracks = emptyList()
                discoverState.wallStats = null
                discoverState.status = ""
                homeStatus = "已退出登录"
            }
        }

        fun reportPlaylistFeedback(message: String) {
            when (tab) {
                RootTab.Home -> homeStatus = message
                RootTab.Search -> searchState.status = message
                RootTab.Discover -> discoverState.status = message
                RootTab.Settings, RootTab.Debug -> homeStatus = message
            }
        }

        // 监听后台歌单导入事件：即使切去首页/搜索听歌也能实时刷新“我的歌单”并展示反馈提示。
        LaunchedEffect(discoverState.importState, client) {
            discoverState.importState.events.collect { event ->
                when (event) {
                    is PlaylistImportEvent.Notice -> reportPlaylistFeedback(event.message)
                    PlaylistImportEvent.RefreshPlaylists -> {
                        discoverState.tracksCache.clear()
                        val active = client ?: return@collect
                        runCatching { withContext(Dispatchers.IO) { active.myPlaylists() } }
                            .onSuccess { list ->
                                discoverState.playlists = list
                                discoverState.playlistsLoaded = true
                            }
                    }
                }
            }
        }

        fun requestAddToPlaylist(targetTrack: Track) {
            val active = client ?: return
            if (!hasSession) {
                reportPlaylistFeedback("请先登录账号后再添加到歌单")
                return
            }
            addToPlaylistTargetTrack = targetTrack
            if (!discoverState.playlistsLoaded && !discoverState.playlistsBusy) {
                discoverState.playlistsBusy = true
                scope.launch {
                    try {
                        val list = withContext(Dispatchers.IO) { active.myPlaylists() }
                        discoverState.playlists = list
                        if (list.isNotEmpty()) {
                            discoverState.playlistsLoaded = true
                        }
                    } catch (_: SodaException) {
                    } finally {
                        discoverState.playlistsBusy = false
                    }
                }
            }
        }

        // 启动自动加载：上次选过听歌场景就继续该场景，否则拉首页推荐。
        // 等登录校验（sessionReady）完成、且确有登录态再发身份相关请求；此时缓存曲目已经在播。
        // 若当前已有完整队列（如后台正在播歌接管），则不再重新加载覆盖队列。
        LaunchedEffect(client, sessionReady, hasSession) {
            val active = client ?: return@LaunchedEffect
            if (!sessionReady || !hasSession || homeReady) return@LaunchedEffect
            val restored = savedScene
            if (restored != null) {
                startScene(
                    restored.sceneModeId,
                    restored.subQueueType,
                    restored.text,
                    keepBootstrap = true,
                )
            } else {
                refreshHome(active, background = true)
            }
        }

        // 发现页推荐歌单：登录态就绪即独立预热；与“我的歌单”完全解耦不互锁。
        LaunchedEffect(client, sessionReady, hasSession) {
            val active = client ?: return@LaunchedEffect
            if (!sessionReady || !hasSession) return@LaunchedEffect
            if (discoverState.recommendedLoaded || discoverState.recommendedBusy) return@LaunchedEffect
            discoverState.recommendedBusy = true
            try {
                discoverState.recommended = withContext(Dispatchers.IO) {
                    active.discoverPlaylists()
                }
                discoverState.recommendedLoaded = true
            } catch (e: SodaException) {
                discoverState.status = e.readable()
            } finally {
                discoverState.recommendedBusy = false
            }
        }

        // 我的歌单（含「我喜欢的音乐」）：登录态就绪后立刻独立并行预加载，打开发现页直接展示。
        LaunchedEffect(client, sessionReady, hasSession) {
            val active = client ?: return@LaunchedEffect
            if (!sessionReady || !hasSession) return@LaunchedEffect
            if (discoverState.playlistsLoaded || discoverState.playlistsBusy) return@LaunchedEffect
            discoverState.playlistsBusy = true
            try {
                val list = withContext(Dispatchers.IO) { active.myPlaylists() }
                discoverState.playlists = list
                if (list.isNotEmpty()) {
                    discoverState.playlistsLoaded = true
                }
            } catch (e: SodaException) {
                discoverState.status = e.readable()
            } finally {
                discoverState.playlistsBusy = false
            }
        }

        // 听歌模式列表同样在登录态就绪后独立预热；未登录则不发请求。
        LaunchedEffect(client, sessionReady, hasSession) {
            val active = client ?: return@LaunchedEffect
            if (!sessionReady || !hasSession) return@LaunchedEffect
            if (scenes.isNotEmpty() || scenesLoading) return@LaunchedEffect
            scenesLoading = true
            try {
                scenes = withContext(Dispatchers.IO) { active.feedScenes() }
            } catch (e: SodaException) {
                homeStatus = e.readable()
            } finally {
                scenesLoading = false
            }
        }

        // 服务端自动续拉后，首页页数跟着长（pager 自动扩容）。
        val currentTrack = hubQueue.getOrNull(currentIndex)

        val active = client
        if (active == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (initError.isEmpty()) {
                        CircularProgressIndicator()
                        Text("正在启动…", Modifier.padding(top = 12.dp))
                    } else {
                        Text(initError, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { initAttempt++ }) { Text("重试") }
                    }
                }
            }
            return@SodamTheme
        }

        val isRadioActive = activeRadio != null
        val musicIsPlaying = isPlaying && !isRadioActive
        val radioIsPlaying = isPlaying && isRadioActive
        val zeroPositionState = remember { mutableLongStateOf(0L) }
        val zeroDurationState = remember { mutableLongStateOf(0L) }

        Box(Modifier.fillMaxSize()) {
            when (val currentPage = page) {
                RootPage.Login -> LoginScreen(
                    client = active,
                    cookieFile = cookieFile,
                    onLoggedIn = { info ->
                        account = info
                        PlaybackHub.isVipAccount = info.vip && !(debugMode && mockNonVip)
                        hasSession = true
                        authPromptShown = false
                        sessionExpiredPrompt = null
                        DebugLogger.i("Session", "账号登录成功 (vip=${info.vip})")
                        page = RootPage.Main
                        tab = RootTab.Home
                        homeReady = false
                        homeRefreshing = false
                        // 登录后重置发现页“已加载”标记，让推荐歌单重新拉取。
                        discoverState.recommendedLoaded = false
                        discoverState.playlistsLoaded = false
                        discoverState.status = ""
                        // 登录后重新拉一次已喜欢曲目，爱心状态才对得上。
                        LikedTracks.attach(active)
                        scope.launch { LikedTracks.reload() }
                        refreshHome(active)
                    },
                    onBack = { page = RootPage.Main },
                )

                RootPage.Theme -> ThemeScreen(
                    themeMode = themeMode,
                    themeColorHex = themeColor,
                    paletteStyle = paletteStyle,
                    uiStyle = uiStyle,
                    onModeChange = {
                        themeMode = it
                        writeTheme(themeFile, it)
                    },
                    onColorChange = {
                        themeColor = it
                        writeThemeColor(themeColorFile, it)
                    },
                    onPaletteStyleChange = {
                        paletteStyle = it
                        writeThemeStyle(themeStyleFile, it)
                    },
                    onUiStyleChange = {
                        uiStyle = it
                        writeUiStyle(uiStyleFile, it)
                    },
                    onBack = { page = RootPage.Main },
                )

                RootPage.About -> AboutScreen(
                    appVersion = appVersion,
                    updateProxy = updateProxy,
                    debugMode = debugMode,
                    onUnlockDebugMode = {
                        debugMode = true
                        writeDebugMode(debugModeFile, true)
                    },
                    onUpdateProxyChange = { next ->
                        updateProxy = next
                        writeUpdateProxy(updateProxyFile, next)
                    },
                    onBack = { page = RootPage.Main },
                )

                is RootPage.SettingDetail -> SettingsDetailScreen(
                    section = currentPage.section,
                    client = active,
                    qualityFile = qualityFile,
                    cacheLimitFile = cacheLimitFile,
                    pageCount = pageCount,
                    signers = allSigners,
                    activeSignerId = activeSigner?.id.orEmpty(),
                    signerProbeStates = signerProbeStates,
                    probingAllSigners = probingAllSigners,
                    bilibiliFallbackEnabled = bilibiliFallbackEnabled,
                    bilibiliCookieConfigured = bilibiliCookieConfigured,
                    backdropAlpha = backdropAlpha,
                    hapticLevel = hapticLevel,
                    playButtonStyle = playButtonStyle,
                    onSelectSigner = { entry, reportStatus ->
                        scope.launch {
                            val ok = runCatching {
                                withContext(Dispatchers.IO) {
                                    active.setSigners(allSigners.toFfiEndpoints(), entry.id)
                                }
                            }.isSuccess
                            if (ok) {
                                val next = signerStore.copy(activeId = entry.id)
                                signerStore = next
                                withContext(Dispatchers.IO) { writeSignerStore(signersFile, next) }
                                DebugLogger.i("Signer", "切换签名服务: ${signerHostLabel(entry.url)}")
                                reportStatus("已切换至 ${signerHostLabel(entry.url)}")
                            } else {
                                reportStatus("切换失败：服务地址格式无效")
                            }
                        }
                    },
                    onProbeSigner = { entry ->
                        if (signerProbeStates[entry.id] !is SignerProbeState.Testing) {
                            signerProbeStates[entry.id] = SignerProbeState.Testing
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    probeSigner(entry.url, entry.token)
                                }
                                signerProbeStates[entry.id] = if (result.ok) {
                                    SignerProbeState.Success(result.latencyMs)
                                } else {
                                    SignerProbeState.Failed(result.message)
                                }
                            }
                        }
                    },
                    onProbeAllSigners = {
                        if (!probingAllSigners && allSigners.isNotEmpty()) {
                            probingAllSigners = true
                            val targets = allSigners.toList()
                            targets.forEach { signerProbeStates[it.id] = SignerProbeState.Testing }
                            scope.launch {
                                try {
                                    coroutineScope {
                                        targets.map { entry ->
                                            async(Dispatchers.IO) {
                                                val result = probeSigner(entry.url, entry.token)
                                                entry.id to result
                                            }
                                        }.awaitAll()
                                    }.forEach { (id, result) ->
                                        signerProbeStates[id] = if (result.ok) {
                                            SignerProbeState.Success(result.latencyMs)
                                        } else {
                                            SignerProbeState.Failed(result.message)
                                        }
                                    }
                                } finally {
                                    probingAllSigners = false
                                }
                            }
                        }
                    },
                    onAddCustomSigner = { rawUrl, rawToken, reportStatus ->
                        val cleanUrl = rawUrl.trim()
                        val lower = cleanUrl.lowercase()
                        when {
                            !lower.startsWith("http://") && !lower.startsWith("https://") -> {
                                reportStatus("服务地址必须以 http:// 或 https:// 开头")
                                false
                            }
                            allSigners.any { it.url.trim().trimEnd('/') == cleanUrl.trimEnd('/') } -> {
                                reportStatus("该签名服务地址已存在于列表中")
                                false
                            }
                            else -> {
                                val entry = SignerEntry(
                                    id = createCustomSignerId(),
                                    url = cleanUrl,
                                    token = rawToken.trim(),
                                    builtin = false,
                                )
                                val next = signerStore.copy(
                                    customSigners = signerStore.customSigners + entry,
                                )
                                signerStore = next
                                val updatedAll = resolveAllSigners(builtinSignerPresets, next)
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        writeSignerStore(signersFile, next)
                                        runCatching {
                                            active.setSigners(updatedAll.toFfiEndpoints(), next.activeId)
                                        }
                                    }
                                    signerProbeStates[entry.id] = SignerProbeState.Testing
                                    val result = withContext(Dispatchers.IO) {
                                        probeSigner(entry.url, entry.token)
                                    }
                                    signerProbeStates[entry.id] = if (result.ok) {
                                        SignerProbeState.Success(result.latencyMs)
                                    } else {
                                        SignerProbeState.Failed(result.message)
                                    }
                                }
                                DebugLogger.i("Signer", "添加自定义签名服务: ${signerHostLabel(entry.url)}")
                                reportStatus("已添加 ${signerHostLabel(entry.url)}")
                                true
                            }
                        }
                    },
                    onDeleteCustomSigner = { entry, reportStatus ->
                        val remaining = signerStore.customSigners.filterNot { it.id == entry.id }
                        val deletingActive = signerStore.activeId == entry.id
                        val fallbackId = builtinSignerPresets.firstOrNull()?.id ?: "builtin_default"
                        val nextActiveId = if (deletingActive) fallbackId else signerStore.activeId
                        val next = SignerStoreState(
                            activeId = nextActiveId,
                            customSigners = remaining,
                        )
                        signerStore = next
                        signerProbeStates.remove(entry.id)
                        val updatedAll = resolveAllSigners(builtinSignerPresets, next)
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                writeSignerStore(signersFile, next)
                                runCatching {
                                    active.setSigners(updatedAll.toFfiEndpoints(), next.activeId)
                                }
                            }
                        }
                        reportStatus("已删除 ${signerHostLabel(entry.url)}")
                    },
                    onQualityChanged = {
                        controller?.sendCustomCommand(
                            SessionCommand(CMD_REFRESH_QUALITY, Bundle.EMPTY),
                            Bundle.EMPTY,
                        )
                    },
                    onPageCountChange = { pages ->
                        pageCount = pages
                        writePageCount(pagesFile, pages)
                    },
                    onBilibiliFallbackChange = { enabled ->
                        bilibiliFallbackEnabled = enabled
                        PlaybackHub.bilibiliFallbackEnabled = enabled
                        writeBilibiliFallbackEnabled(bilibiliFallbackFile, enabled)
                    },
                    onReadBilibiliCookie = { readBilibiliCookie(bilibiliCookieFile) },
                    onSaveBilibiliCookie = { raw ->
                        writeBilibiliCookie(bilibiliCookieFile, raw)
                        BilibiliAudioRepository.setCustomCookie(raw)
                        bilibiliCookieConfigured = raw.isNotBlank()
                    },
                    onBackdropAlphaChange = { a ->
                        backdropAlpha = a
                        writeBackdropAlpha(backdropAlphaFile, a)
                    },
                    onHapticLevelChange = { lvl ->
                        hapticLevel = lvl
                        writeHapticLevel(hapticFile, lvl)
                    },
                    onPlayButtonStyleChange = { style ->
                        playButtonStyle = style
                        writePlayButtonStyle(playButtonStyleFile, style)
                    },
                    onBack = { page = RootPage.Main },
                )

                RootPage.Radio -> RadioScreen(
                    activeRadio = activeRadio,
                    activeProgram = activeProgram,
                    liveProgram = liveProgram,
                    radioIsPlaying = radioIsPlaying,
                    positionMs = positionState,
                    durationMs = durationState,
                    playButtonStyle = playButtonStyle,
                    onPlayStation = { station, list -> playRadioStation(station, list) },
                    onTogglePlayback = {
                        val activeStation = activeRadio
                        if (activeStation != null && activeStation.streamUrl.isBlank() && activeProgram == null) {
                            page = RootPage.RadioPlayer(fromRadioList = true)
                        } else {
                            togglePlayback()
                        }
                    },
                    onPrevious = {
                        controller?.sendCustomCommand(
                            SessionCommand(CMD_PREVIOUS, Bundle.EMPTY),
                            Bundle.EMPTY,
                        )
                    },
                    onNext = {
                        controller?.sendCustomCommand(
                            SessionCommand(CMD_NEXT, Bundle.EMPTY),
                            Bundle.EMPTY,
                        )
                    },
                    onOpenPlayer = { page = RootPage.RadioPlayer(fromRadioList = true) },
                    onBack = { page = RootPage.Main },
                )

                is RootPage.RadioPlayer -> {
                    val station = activeRadio
                    if (station == null) {
                        LaunchedEffect(Unit) {
                            page = if (currentPage.fromRadioList) RootPage.Radio else RootPage.Main
                        }
                    } else {
                        RadioPlayerScreen(
                            station = station,
                            program = activeProgram,
                            liveProgram = liveProgram,
                            isPlaying = radioIsPlaying,
                            positionMs = positionState,
                            durationMs = durationState,
                            backdropAlpha = backdropAlpha,
                            playButtonStyle = playButtonStyle,
                            sleepRemainingMs = sleepRemainingMs,
                            radioError = radioError,
                            onTogglePlayback = { togglePlayback() },
                            onPrevious = {
                                controller?.sendCustomCommand(
                                    SessionCommand(CMD_PREVIOUS, Bundle.EMPTY),
                                    Bundle.EMPTY,
                                )
                            },
                            onNext = {
                                controller?.sendCustomCommand(
                                    SessionCommand(CMD_NEXT, Bundle.EMPTY),
                                    Bundle.EMPTY,
                                )
                            },
                            onSeek = { ms ->
                                if (activeProgram != null) {
                                    controller?.seekTo(ms)
                                    positionState.longValue = ms
                                }
                            },
                            onBackToLive = {
                                val idx = PlaybackHub.radioIndex
                                if (idx >= 0) {
                                    playRadioLiveByIndex(idx)
                                }
                            },
                            onPlayProgram = { prog -> playRadioProgramItem(prog) },
                            onStartSleepTimer = { minutes ->
                                val total = minutes.coerceAtLeast(1) * 60_000L
                                sleepRemainingMs = total
                                sleepDeadline = SystemClock.elapsedRealtime() + total
                            },
                            onCancelSleepTimer = {
                                sleepDeadline = null
                                sleepRemainingMs = 0L
                            },
                            onBack = {
                                page = if (currentPage.fromRadioList) RootPage.Radio else RootPage.Main
                            },
                        )
                    }
                }

                is RootPage.TrackAlbumLookup -> TrackLinkDetailScreen(
                    client = active,
                    track = currentPage.track,
                    lookupAlbum = true,
                    onBack = { page = RootPage.Main },
                    onPlay = { queue, index ->
                        startPlay(queue, index, HOME_RECOMMEND)
                        page = RootPage.Main
                        tab = RootTab.Home
                    },
                )

                is RootPage.TrackArtistLookup -> TrackLinkDetailScreen(
                    client = active,
                    track = currentPage.track,
                    lookupAlbum = false,
                    onBack = { page = RootPage.Main },
                    onPlay = { queue, index ->
                        startPlay(queue, index, HOME_RECOMMEND)
                        page = RootPage.Main
                        tab = RootTab.Home
                    },
                )

                RootPage.Main -> {
                    // 非首页 Tab 上按返回：先回首页，再按一次才退出 App。
                    BackHandler(enabled = tab != RootTab.Home) { tab = RootTab.Home }

                    val isCleanMode = uiStyle == UI_STYLE_CLEAN
                    val navBarInsetsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    val miniRadio = if (tab != RootTab.Home) activeRadio else null
                    val miniTrack = if (tab != RootTab.Home && miniRadio == null) currentTrack else null
                    val hasMiniPlayer = miniRadio != null || miniTrack != null
                    val homeBottomInset = (if (isCleanMode) 76.dp else 82.dp) + navBarInsetsBottom
                    val subPageBottomInset = (if (hasMiniPlayer) 156.dp else 88.dp) + navBarInsetsBottom
                    val navBackgroundColor = MaterialTheme.colorScheme.background
                    val navBackdrop = rememberLayerBackdrop {
                        drawRect(navBackgroundColor)
                        drawContent()
                    }

                    Box(Modifier.fillMaxSize()) {
                        Crossfade(
                            targetState = tab,
                            animationSpec = tween(durationMillis = 180),
                            label = "root_tab_crossfade",
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (isCleanMode) Modifier.layerBackdrop(navBackdrop) else Modifier),
                        ) { activeTab ->
                            when (activeTab) {
                                RootTab.Home -> PlayerHomeScreen(
                                    client = active,
                                    queue = hubQueue,
                                    currentIndex = currentIndex,
                                    currentTrackId = currentTrack?.id,
                                    isPlaying = musicIsPlaying,
                                    positionMs = if (isRadioActive) zeroPositionState else positionState,
                                    durationMs = if (isRadioActive) zeroDurationState else durationState,
                                    qualities = qualities,
                                    bilibiliMatches = bilibiliMatches,
                                    preview = currentPreview,
                                    playMode = playMode,
                                    loading = loading,
                                    refreshing = homeRefreshing,
                                    status = homeStatus,
                                    sleepRemainingMs = sleepRemainingMs,
                                    scenes = scenes,
                                    scenesLoading = scenesLoading,
                                    currentSceneName = currentSceneName,
                                    backdropAlpha = backdropAlpha,
                                    hapticLevel = hapticLevel,
                                    playButtonStyle = playButtonStyle,
                                    karaokeLyricsEnabled = karaokeLyricsEnabled,
                                    bottomInset = homeBottomInset,
                                    onLoadScenes = { loadScenes() },
                                    onSelectScene = { scene -> selectScene(scene) },
                                    onSelectRecommendMode = { refreshHome(active) },
                                    onToggle = {
                                        // 方式一状态隔离：若当前在播电台，点击首页播放按钮才主动让音乐接管播放器。
                                        if (isRadioActive) {
                                            if (hubQueue.isNotEmpty()) {
                                                playIndex(currentIndex.coerceIn(0, hubQueue.lastIndex))
                                            } else {
                                                refreshHome(active)
                                            }
                                        } else {
                                            togglePlayback()
                                        }
                                    },
                                    onSeek = { ms ->
                                        if (!isRadioActive) {
                                            controller?.seekTo(ms)
                                            positionState.longValue = ms
                                        }
                                    },
                                    onSelectIndex = { index -> playIndex(index) },
                                    onSelectMode = { mode ->
                                        playMode = mode
                                        writePlayMode(playModeFile, mode)
                                        controller?.sendCustomCommand(
                                            SessionCommand(CMD_SET_MODE, Bundle.EMPTY),
                                            Bundle().apply { putString(ARG_MODE, mode.name) },
                                        )
                                    },
                                    onKaraokeLyricsChange = { enabled ->
                                        karaokeLyricsEnabled = enabled
                                        scope.launch(Dispatchers.IO) {
                                            writeKaraokeLyricsEnabled(karaokeLyricsFile, enabled)
                                        }
                                    },
                                    onAddTrackToPlaylist = { track -> requestAddToPlaylist(track) },
                                    onLoadMore = { loadMoreQueue(active) },
                                    onRefresh = { refreshHome(active) },
                                    onOpenAlbumForTrack = { t -> page = RootPage.TrackAlbumLookup(t) },
                                    onOpenArtistForTrack = { t -> page = RootPage.TrackArtistLookup(t) },
                                    onOpenSettings = { tab = RootTab.Settings },
                                    onSwitchBilibiliCandidate = { targetTrack, candidate ->
                                        PlaybackHub.rememberBilibiliMatch(targetTrack.id, candidate)
                                        val ctl = controller
                                        if (ctl == null) {
                                            homeStatus = "播放器还在连接，请稍后再试"
                                        } else {
                                            ctl.sendCustomCommand(
                                                SessionCommand(CMD_PLAY_TRACK_WITH_BILIBILI, Bundle.EMPTY),
                                                Bundle().apply {
                                                    putString(ARG_TRACK_ID, targetTrack.id)
                                                    putString(ARG_BVID, candidate.bvid)
                                                },
                                            )
                                        }
                                    },
                                    onStartSleepTimer = { minutes ->
                                        val total = minutes.coerceAtLeast(1) * 60_000L
                                        sleepRemainingMs = total
                                        sleepDeadline = SystemClock.elapsedRealtime() + total
                                    },
                                    onCancelSleepTimer = {
                                        sleepDeadline = null
                                        sleepRemainingMs = 0L
                                    },
                                    needsLogin = !hasSession,
                                    onOpenLogin = { page = RootPage.Login },
                                    activeRadioName = activeRadio?.name,
                                    onOpenRadioControl = { page = RootPage.RadioPlayer(fromRadioList = false) },
                                )

                                RootTab.Search -> SearchScreen(
                                    client = active,
                                    scope = scope,
                                    state = searchState,
                                    bottomInset = subPageBottomInset,
                                    currentTrackId = if (isRadioActive) null else currentTrack?.id,
                                    isPlaying = musicIsPlaying,
                                    scenes = scenes,
                                    onSelectScene = { scene ->
                                        selectScene(scene)
                                        tab = RootTab.Home
                                    },
                                    onOpenRadio = { page = RootPage.Radio },
                                    onAddTrackToPlaylist = { track -> requestAddToPlaylist(track) },
                                    onPlay = { queue, index ->
                                        // 搜索/详情页的队列播完后继续接首页推荐，别在最后一首停住。
                                        startPlay(queue, index, HOME_RECOMMEND)
                                        tab = RootTab.Home
                                    },
                                )

                                RootTab.Discover -> DiscoverScreen(
                                    state = discoverState,
                                    client = active,
                                    scope = scope,
                                    loading = loading,
                                    isPlaying = musicIsPlaying,
                                    currentTrackId = if (isRadioActive) null else currentTrack?.id,
                                    sessionReady = sessionReady,
                                    bottomInset = subPageBottomInset,
                                    onPlay = { queue, index, request ->
                                        startPlay(queue, index, request)
                                        tab = RootTab.Home
                                    },
                                    onAddTrackToPlaylist = { track -> requestAddToPlaylist(track) },
                                    activeRadioId = activeRadio?.id,
                                    radioIsPlaying = radioIsPlaying,
                                    onPlayRadio = { station, list -> playRadioStation(station, list) },
                                    onOpenRadio = { page = RootPage.Radio },
                                    needsLogin = !hasSession,
                                    onOpenLogin = { page = RootPage.Login },
                                )

                                RootTab.Settings -> SettingsScreen(
                                    client = active,
                                    account = account?.let { if (debugMode && mockNonVip) it.copy(vip = false) else it },
                                    qualityFile = qualityFile,
                                    cacheLimitFile = cacheLimitFile,
                                    pageCount = pageCount,
                                    signerSummary = run {
                                        val entry = activeSigner
                                        if (entry == null) {
                                            "未配置"
                                        } else {
                                            val host = signerHostLabel(entry.url)
                                            val tag = if (entry.builtin) "内置" else "自定义"
                                            when (val p = signerProbeStates[entry.id]) {
                                                is SignerProbeState.Success -> "$host · ${p.latencyMs} ms"
                                                is SignerProbeState.Failed -> "$host · ${p.reason}"
                                                SignerProbeState.Testing -> "$host · 测速中…"
                                                else -> "$host · $tag"
                                            }
                                        }
                                    },
                                    themeSummary = "${themeLabel(themeMode)} · ${uiStyleLabel(uiStyle)} · ${themeColorLabel(themeColor)} · ${paletteStyleLabel(paletteStyle)}",
                                    bilibiliFallbackEnabled = bilibiliFallbackEnabled,
                                    bilibiliCookieConfigured = bilibiliCookieConfigured,
                                    backdropAlpha = backdropAlpha,
                                    hapticLevel = hapticLevel,
                                    playButtonStyle = playButtonStyle,
                                    appVersion = appVersion,
                                    bottomInset = subPageBottomInset,
                                    onOpenSection = { section -> page = RootPage.SettingDetail(section) },
                                    onOpenLogin = { page = RootPage.Login },
                                    onOpenTheme = { page = RootPage.Theme },
                                    onOpenAbout = { page = RootPage.About },
                                    onLogout = { logout(active) },
                                )

                                RootTab.Debug -> DebugScreen(
                                    client = active,
                                    cookieFile = cookieFile,
                                    guideDebug = guideDebug,
                                    loggingEnabled = debugLogging,
                                    mockNonVip = mockNonVip,
                                    bottomInset = subPageBottomInset,
                                    onGuideDebugChange = { enabled ->
                                        guideDebug = enabled
                                        writeGuideDebug(guideDebugFile, enabled)
                                    },
                                    onLoggingEnabledChange = { enabled ->
                                        debugLogging = enabled
                                        DebugLogger.setLoggingEnabled(enabled)
                                        writeDebugLogging(debugLoggingFile, enabled)
                                    },
                                    onMockNonVipChange = { enabled ->
                                        mockNonVip = enabled
                                        writeMockNonVip(debugMockNonVipFile, enabled)
                                        PlaybackHub.isVipAccount = (account?.vip == true) && !(debugMode && enabled)
                                        DebugLogger.i("Debug", "测试非 VIP 开关已${if (enabled) "开启（前端模拟非 VIP）" else "关闭"}")
                                        controller?.sendCustomCommand(
                                            SessionCommand(CMD_REFRESH_QUALITY, Bundle.EMPTY),
                                            Bundle.EMPTY,
                                        )
                                    },
                                    onDisableDebugMode = {
                                        debugMode = false
                                        writeDebugMode(debugModeFile, false)
                                        if (mockNonVip) {
                                            mockNonVip = false
                                            writeMockNonVip(debugMockNonVipFile, false)
                                            PlaybackHub.isVipAccount = account?.vip == true
                                            controller?.sendCustomCommand(
                                                SessionCommand(CMD_REFRESH_QUALITY, Bundle.EMPTY),
                                                Bundle.EMPTY,
                                            )
                                        }
                                        if (tab == RootTab.Debug) tab = RootTab.Settings
                                    },
                                )
                            }
                        }

                        // 底部控制区：简洁模式为悬浮胶囊，Material You 为固定贴底栏
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .then(if (isCleanMode) Modifier.navigationBarsPadding() else Modifier),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (miniRadio != null) {
                                RadioPlayerBar(
                                    station = miniRadio,
                                    program = activeProgram,
                                    liveProgram = liveProgram,
                                    isPlaying = radioIsPlaying,
                                    positionMs = positionState,
                                    durationMs = durationState,
                                    playButtonStyle = playButtonStyle,
                                    onToggle = { togglePlayback() },
                                    onPrevious = {
                                        controller?.sendCustomCommand(
                                            SessionCommand(CMD_PREVIOUS, Bundle.EMPTY),
                                            Bundle.EMPTY,
                                        )
                                    },
                                    onNext = {
                                        controller?.sendCustomCommand(
                                            SessionCommand(CMD_NEXT, Bundle.EMPTY),
                                            Bundle.EMPTY,
                                        )
                                    },
                                    onOpen = { page = RootPage.RadioPlayer(fromRadioList = false) },
                                )
                            } else if (miniTrack != null) {
                                PlayerBar(
                                    track = miniTrack,
                                    isPlaying = musicIsPlaying,
                                    positionMs = positionState,
                                    durationMs = durationState,
                                    playButtonStyle = playButtonStyle,
                                    onToggle = { togglePlayback() },
                                    onPrevious = {
                                        controller?.sendCustomCommand(
                                            SessionCommand(CMD_PREVIOUS, Bundle.EMPTY),
                                            Bundle.EMPTY,
                                        )
                                    },
                                    onNext = {
                                        controller?.sendCustomCommand(
                                            SessionCommand(CMD_NEXT, Bundle.EMPTY),
                                            Bundle.EMPTY,
                                        )
                                    },
                                    onSeek = { ms ->
                                        controller?.seekTo(ms)
                                        positionState.longValue = ms
                                    },
                                    onOpen = { tab = RootTab.Home },
                                )
                            }
                            val navTabs = if (debugMode) {
                                RootTab.entries
                            } else {
                                listOf(RootTab.Home, RootTab.Search, RootTab.Discover, RootTab.Settings)
                            }
                            if (isCleanMode) {
                                LiquidGlassBottomBar(
                                    items = navTabs,
                                    selectedIndex = navTabs.indexOf(tab).coerceAtLeast(0),
                                    backdrop = navBackdrop,
                                    labelOf = { it.label },
                                    onSelect = { idx -> tab = navTabs[idx] },
                                    icon = { item, tint, iconModifier ->
                                        NavTabIcon(tabItem = item, tint = tint, modifier = iconModifier)
                                    },
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp),
                                )
                            } else {
                                MaterialFixedNavBar(
                                    current = tab,
                                    tabs = navTabs,
                                    transparent = (tab == RootTab.Home),
                                    onSelect = { tab = it },
                                )
                            }
                        }

                        // 引导提示置灰层：放在最外层全屏 Box，100% 覆盖顶部状态栏、主内容与底部导航栏！
                        val guideActive = tab == RootTab.Home && showGuide && currentTrack != null
                        if (guideActive) {
                            SwipeGuideOverlay(
                                onDismiss = {
                                    showGuide = false
                                    writeGuideSeen(guideFile)
                                },
                            )
                        }

                        // 启动自动检查更新弹框：等待引导层收起且处于主页面后再弹出，避免多层遮罩重叠。
                        val updateTarget = pendingUpdate
                        if (updateTarget != null && updateDialogVisible && !guideActive && page == RootPage.Main) {
                            StartupUpdateDialog(
                                release = updateTarget,
                                currentVersion = appVersion,
                                updateProxy = updateProxy,
                                downloading = updateDownloading,
                                downloadProgress = updateDownloadProgress,
                                downloadedApk = updateDownloadedApk,
                                errorMessage = updateDownloadError,
                                onStartUpdate = {
                                    val apkUrl = updateTarget.apkUrl ?: return@StartupUpdateDialog
                                    if (updateDownloading) return@StartupUpdateDialog
                                    updateDownloading = true
                                    updateDownloadError = ""
                                    updateDownloadProgress = -1f
                                    scope.launch {
                                        var lastReportedPct = -1
                                        val dlResult = withContext(Dispatchers.IO) {
                                            downloadUpdateApk(
                                                context = context,
                                                rawUrl = apkUrl,
                                                proxy = updateProxy,
                                                versionTag = updateTarget.versionTag,
                                                onProgress = { p ->
                                                    val pct = (p * 100).toInt().coerceIn(0, 100)
                                                    if (pct != lastReportedPct) {
                                                        lastReportedPct = pct
                                                        scope.launch { updateDownloadProgress = p }
                                                    }
                                                },
                                            )
                                        }
                                        updateDownloading = false
                                        dlResult.fold(
                                            onSuccess = { apk ->
                                                updateDownloadedApk = apk
                                                homeStatus = "更新包已就绪，正在调起安装"
                                                installApk(context, apk) { msg ->
                                                    if (updateDialogVisible) {
                                                        updateDownloadError = msg
                                                    } else {
                                                        homeStatus = msg
                                                    }
                                                }
                                            },
                                            onFailure = { err ->
                                                val errMsg = "下载失败：${err.message ?: "请尝试更换更新代理"}"
                                                updateDownloadError = errMsg
                                                if (!updateDialogVisible) {
                                                    homeStatus = errMsg
                                                }
                                            },
                                        )
                                    }
                                },
                                onInstallReady = { apk ->
                                    installApk(context, apk) { msg ->
                                        updateDownloadError = msg
                                        homeStatus = msg
                                    }
                                },
                                onOpenBrowser = {
                                    openUrlInBrowser(context, updateTarget.htmlUrl)
                                },
                                onDismiss = {
                                    updateDialogVisible = false
                                    if (updateDownloading) {
                                        homeStatus = "正在后台下载更新…"
                                    }
                                },
                                onIgnoreVersion = {
                                    updateDialogVisible = false
                                    pendingUpdate = null
                                    val tag = updateTarget.versionTag
                                    scope.launch(Dispatchers.IO) {
                                        writeIgnoredUpdateVersion(ignoredUpdateFile, tag)
                                    }
                                },
                            )
                        }

                        addToPlaylistTargetTrack?.let { targetTrack ->
                            AddToPlaylistSheet(
                                track = targetTrack,
                                playlists = discoverState.playlists,
                                busy = addToPlaylistBusy || discoverState.playlistsBusy,
                                onDismiss = { addToPlaylistTargetTrack = null },
                                onSelectPlaylist = { targetPlaylist ->
                                    if (addToPlaylistBusy) return@AddToPlaylistSheet
                                    addToPlaylistBusy = true
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                active.appendPlaylistTracks(targetPlaylist.id, listOf(targetTrack.id))
                                            }
                                            val immediateCover = targetPlaylist.cover.ifBlank { targetTrack.cover }
                                            discoverState.tracksCache.remove(targetPlaylist.id)
                                            discoverState.playlists = discoverState.playlists.map {
                                                if (it.id == targetPlaylist.id) {
                                                    it.copy(
                                                        trackCount = it.trackCount + 1,
                                                        cover = it.cover.ifBlank { targetTrack.cover },
                                                    )
                                                } else {
                                                    it
                                                }
                                            }
                                            val curPage = discoverState.page
                                            if (curPage is org.sodahub.sodam.ui.DiscoverPage.Tracks &&
                                                curPage.playlist.id == targetPlaylist.id
                                            ) {
                                                val updatedList = if (curPage.tracks.none { it.id == targetTrack.id }) {
                                                    curPage.tracks + targetTrack
                                                } else {
                                                    curPage.tracks
                                                }
                                                val nextCover = curPage.playlist.cover.ifBlank {
                                                    updatedList.firstOrNull { it.cover.isNotBlank() }?.cover.orEmpty()
                                                }
                                                discoverState.tracksCache[targetPlaylist.id] = updatedList
                                                discoverState.page = curPage.copy(
                                                    playlist = curPage.playlist.copy(
                                                        trackCount = updatedList.size.toLong(),
                                                        cover = nextCover,
                                                    ),
                                                    tracks = updatedList,
                                                )
                                            }
                                            addToPlaylistTargetTrack = null
                                            reportPlaylistFeedback("已添加到《${targetPlaylist.name}》")
                                            scope.launch {
                                                runCatching { withContext(Dispatchers.IO) { active.myPlaylists() } }
                                                    .onSuccess { synced ->
                                                        val patched = synced.map { item ->
                                                            if (item.id == targetPlaylist.id && item.cover.isBlank() && immediateCover.isNotBlank()) {
                                                                item.copy(cover = immediateCover)
                                                            } else {
                                                                item
                                                            }
                                                        }
                                                        discoverState.playlists = patched
                                                        discoverState.playlistsLoaded = true
                                                        val pageNow = discoverState.page
                                                        if (pageNow is org.sodahub.sodam.ui.DiscoverPage.Tracks &&
                                                            pageNow.playlist.id == targetPlaylist.id
                                                        ) {
                                                            patched.firstOrNull { it.id == targetPlaylist.id }?.let { syncedItem ->
                                                                discoverState.page = pageNow.copy(playlist = syncedItem)
                                                            }
                                                        }
                                                    }
                                            }
                                        } catch (e: SodaException) {
                                            reportPlaylistFeedback(e.readable())
                                        } finally {
                                            addToPlaylistBusy = false
                                        }
                                    }
                                },
                                onRequestCreatePlaylist = {
                                    addToPlaylistTargetTrack = null
                                    createAndAddPlaylistTrack = targetTrack
                                },
                            )
                        }

                        createAndAddPlaylistTrack?.let { pendingTrack ->
                            CreateOrEditPlaylistDialog(
                                editingPlaylist = null,
                                busy = addToPlaylistBusy,
                                onDismiss = { createAndAddPlaylistTrack = null },
                                onConfirm = { name, isPrivate ->
                                    if (addToPlaylistBusy) return@CreateOrEditPlaylistDialog
                                    addToPlaylistBusy = true
                                    scope.launch {
                                        try {
                                            val createdId = withContext(Dispatchers.IO) {
                                                active.createPlaylist(name, isPrivate, listOf(pendingTrack.id))
                                            }
                                            val refreshed = withContext(Dispatchers.IO) { active.myPlaylists() }
                                            discoverState.playlists = refreshed.map { item ->
                                                val matched = (createdId.isNotBlank() && item.id == createdId) ||
                                                    (createdId.isBlank() && item.name == name)
                                                if (matched && item.cover.isBlank() && pendingTrack.cover.isNotBlank()) {
                                                    item.copy(cover = pendingTrack.cover)
                                                } else {
                                                    item
                                                }
                                            }
                                            discoverState.playlistsLoaded = true
                                            createAndAddPlaylistTrack = null
                                            reportPlaylistFeedback("已新建《$name》并加入歌曲")
                                        } catch (e: SodaException) {
                                            reportPlaylistFeedback(e.readable())
                                        } finally {
                                            addToPlaylistBusy = false
                                        }
                                    }
                                },
                            )
                        }

                        val expiredNotice = sessionExpiredPrompt
                        if (expiredNotice != null && page != RootPage.Login) {
                            AlertDialog(
                                onDismissRequest = { sessionExpiredPrompt = null },
                                title = { Text("登录已失效") },
                                text = {
                                    Text("$expiredNotice\n请重新登录后继续同步推荐歌单、个人喜欢及完整曲库。")
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            sessionExpiredPrompt = null
                                            page = RootPage.Login
                                        },
                                    ) {
                                        Text("重新登录")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { sessionExpiredPrompt = null }) {
                                        Text("稍后再说")
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 简洁模式悬浮胶囊导航栏（NeriPlayer 液态悬浮交互）：
 * - 悬浮圆角胶囊 + 柔和投影与高光描边；
 * - 支持直接点击，以及按下/长按左右拖动手指连续滑动高亮游标并切换页面（带震动反馈）。
 */
@Composable
private fun NavTabIcon(
    tabItem: RootTab,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    when (tabItem) {
        RootTab.Home -> Icon(
            painter = painterResource(R.drawable.ic_home),
            contentDescription = tabItem.label,
            modifier = modifier,
            tint = tint,
        )
        RootTab.Search -> Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = tabItem.label,
            modifier = modifier,
            tint = tint,
        )
        RootTab.Discover -> Icon(
            painter = painterResource(R.drawable.ic_discover),
            contentDescription = tabItem.label,
            modifier = modifier,
            tint = tint,
        )
        RootTab.Settings -> Icon(
            painter = painterResource(R.drawable.ic_settings),
            contentDescription = tabItem.label,
            modifier = modifier,
            tint = tint,
        )
        RootTab.Debug -> Icon(
            imageVector = Icons.Filled.Build,
            contentDescription = tabItem.label,
            modifier = modifier,
            tint = tint,
        )
    }
}

/**
 * Material You 模式底部固定导航栏：标准 Material 3 贴底风格，不再悬浮。
 * 在首页时透明融于流光背景，非首页时展示统一容器底色。
 */
@Composable
private fun MaterialFixedNavBar(
    current: RootTab,
    tabs: List<RootTab>,
    transparent: Boolean = false,
    onSelect: (RootTab) -> Unit,
) {
    NavigationBar(
        containerColor = if (transparent) {
            Color.Transparent
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
        },
        tonalElevation = if (transparent) 0.dp else 6.dp,
    ) {
        tabs.forEach { tabItem ->
            val selected = current == tabItem
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(tabItem) },
                icon = {
                    val iconTint = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    NavTabIcon(
                        tabItem = tabItem,
                        tint = iconTint,
                        modifier = Modifier.size(22.dp),
                    )
                },
                label = {
                    Text(
                        text = tabItem.label,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                },
            )
        }
    }
}

/** 首次进首页的上下滑切歌提示：淡入，5 秒后淡出，点击任意位置立即关闭。 */
@Composable
private fun SwipeGuideOverlay(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf(false) }
    var closed by remember { mutableStateOf(false) }

    fun close() {
        if (closed) return
        closed = true
        shown = false
        scope.launch {
            delay(220)
            onDismiss()
        }
    }

    LaunchedEffect(Unit) {
        shown = true
        delay(5_000)
        close()
    }

    val pulse by rememberInfiniteTransition(label = "swipe-guide").animateFloat(
        initialValue = 1f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
        label = "swipe-guide-alpha",
    )

    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(tween(220)),
        exit = fadeOut(tween(180)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .clickable { close() },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.graphicsLayer { alpha = pulse },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("↑", style = MaterialTheme.typography.displayMedium, color = Color.White)
                Text(
                    "上滑切换下一首",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                Text("↓", style = MaterialTheme.typography.displayMedium, color = Color.White)
                Text(
                    "下滑回到上一首",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(28.dp))
                Text(
                    "轻点任意位置开始",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.7f),
                )
            }
        }
    }
}
