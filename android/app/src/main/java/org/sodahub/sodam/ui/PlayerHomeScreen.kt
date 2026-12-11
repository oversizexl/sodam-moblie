package org.sodahub.sodam.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sodahub.sodam.PlaybackMode
import org.sodahub.sodam.R
import uniffi.sodam_ffi.LyricLine
import uniffi.sodam_ffi.Scene
import uniffi.sodam_ffi.SodaClient
import uniffi.sodam_ffi.Track
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 首页 = 全屏沉浸播放页（保留上下滑切歌与左右滑切全屏歌词交互）。
 *
 * - 全版本兼容的动态封面色调提取渐变背景（Android 12+ 同步叠加硬件模糊层），浓度可在设置页自定义；
 * - 切歌触发可自定义强度的震动触感；
 * - 横滑歌词页右下角提供一键滑回封面的胶囊返回按钮；
 * - 点击歌名跳转专辑页、点击歌手跳转歌手页、点击音质跳转设置页。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerHomeScreen(
    client: SodaClient,
    queue: List<Track>,
    currentIndex: Int,
    currentTrackId: String?,
    isPlaying: Boolean,
    positionMs: State<Long>,
    durationMs: State<Long>,
    qualities: Map<String, String>,
    bilibiliMatches: Map<String, BilibiliCandidate> = emptyMap(),
    preview: Boolean,
    playMode: PlaybackMode,
    loading: Boolean,
    refreshing: Boolean,
    status: String,
    sleepRemainingMs: Long,
    scenes: List<Scene>,
    scenesLoading: Boolean,
    currentSceneName: String?,
    backdropAlpha: Float = DEFAULT_BACKDROP_ALPHA,
    hapticLevel: HapticLevel = HapticLevel.Light,
    playButtonStyle: PlayButtonStyle = DEFAULT_PLAY_BUTTON_STYLE,
    karaokeLyricsEnabled: Boolean = true,
    bottomInset: Dp = 0.dp,
    onLoadScenes: () -> Unit,
    onSelectScene: (Scene) -> Unit,
    onSelectRecommendMode: () -> Unit,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    onSelectIndex: (Int) -> Unit,
    onSelectMode: (PlaybackMode) -> Unit,
    onKaraokeLyricsChange: (Boolean) -> Unit = {},
    onAddTrackToPlaylist: ((Track) -> Unit)? = null,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onOpenAlbumForTrack: (Track) -> Unit = {},
    onOpenArtistForTrack: (Track) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onSwitchBilibiliCandidate: (Track, BilibiliCandidate) -> Unit = { _, _ -> },
    onStartSleepTimer: (Int) -> Unit,
    onCancelSleepTimer: () -> Unit,
    needsLogin: Boolean,
    onOpenLogin: () -> Unit,
    activeRadioName: String? = null,
    onOpenRadioControl: () -> Unit = {},
) {
    var showQueue by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showScenes by remember { mutableStateOf(false) }
    var viewerUrl by remember { mutableStateOf<String?>(null) }
    var candidateSheetTrack by remember { mutableStateOf<Track?>(null) }
    var candidateItems by remember { mutableStateOf<List<BilibiliCandidate>>(emptyList()) }
    var candidateLoading by remember { mutableStateOf(false) }
    var candidateError by remember { mutableStateOf("") }
    val lyricOffsets by LyricsCache.offsetsFlow.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun openBilibiliCandidates(target: Track, forceRefresh: Boolean = false) {
        candidateSheetTrack = target
        candidateError = ""
        val cached = if (!forceRefresh) BilibiliAudioRepository.getCachedCandidates(target.id) else emptyList()
        if (cached.isNotEmpty()) {
            candidateItems = cached
            candidateLoading = false
            return
        }
        candidateItems = emptyList()
        candidateLoading = true
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                BilibiliAudioRepository.searchCandidatesBlocking(target, force = forceRefresh)
            }
            candidateLoading = false
            candidateItems = found
            if (found.isEmpty()) {
                candidateError = "未在 Bilibili 搜到可用候选，可在设置中配置 B站 Cookie 后重试"
            }
        }
    }
    var downloadToast by remember { mutableStateOf("") }
    val queueSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val moreSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sceneSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pagerState = rememberPagerState(
        initialPage = currentIndex.coerceAtLeast(0),
        pageCount = { queue.size },
    )
    var autoScrollTarget by remember { mutableStateOf<Int?>(null) }
    var pendingSelect by remember { mutableStateOf<Int?>(null) }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)

    LaunchedEffect(downloadToast) {
        if (downloadToast.isNotEmpty()) {
            delay(3_000)
            downloadToast = ""
        }
    }

    // 只消费一次性的下载提示事件，切换底部导航不再重复出现
    LaunchedEffect(Unit) {
        TrackDownloader.events.collect { msg ->
            downloadToast = msg
        }
    }

    if (queue.isEmpty() && refreshing && !needsLogin) {
        Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(strokeWidth = 2.5.dp)
                Text(
                    "正在调制专属音乐流…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
        }
        return
    }

    // 服务自动切歌后，pager 跟着滑过去。
    LaunchedEffect(resumed, currentIndex, queue.size) {
        if (currentIndex !in queue.indices) return@LaunchedEffect
        if (pendingSelect != null && pendingSelect != currentIndex) return@LaunchedEffect
        if (pagerState.currentPage != currentIndex) {
            val distance = abs(currentIndex - pagerState.currentPage)
            autoScrollTarget = currentIndex
            try {
                if (resumed && distance == 1) {
                    pagerState.animateScrollToPage(currentIndex)
                } else {
                    pagerState.scrollToPage(currentIndex)
                }
            } finally {
                if (autoScrollTarget == currentIndex) autoScrollTarget = null
            }
        }
        if (pendingSelect == currentIndex) pendingSelect = null
    }

    // 用户滑到新的一页 -> 请求播放 + 触发可定制强度的切歌微震触感。
    LaunchedEffect(pagerState.settledPage) {
        val page = pagerState.settledPage
        if (autoScrollTarget != null) {
            autoScrollTarget = null
            return@LaunchedEffect
        }
        if (page in queue.indices && page != currentIndex && page != pendingSelect) {
            performSodamHaptic(context, hapticLevel)
            pendingSelect = page
            onSelectIndex(page)
        }
    }

    LaunchedEffect(loading) {
        if (!loading) pendingSelect = null
    }

    LaunchedEffect(pagerState.settledPage, queue.size) {
        if (queue.isNotEmpty() && queue.lastIndex - pagerState.settledPage <= 2) onLoadMore()
    }

    LaunchedEffect(currentIndex, queue.size) {
        if (currentIndex !in queue.indices) return@LaunchedEffect
        val neighbors = listOfNotNull(
            queue.getOrNull(currentIndex - 1),
            queue.getOrNull(currentIndex + 1),
        )
        for (track in neighbors) {
            if (track.cover.isNotBlank()) {
                // 预热氛围/取色用 240.webp 与主封面用 960.webp，保证切歌时零网络等待秒出
                context.imageLoader.enqueue(
                    ImageRequest.Builder(context).data(track.cover).size(240).build(),
                )
                context.imageLoader.enqueue(
                    ImageRequest.Builder(context).data(track.cover).size(960).build(),
                )
            }
        }
        for (track in neighbors) {
            launch { LyricsCache.prefetch(client, track.id) }
        }
    }

    val activeTrack = queue.getOrNull(currentIndex) ?: queue.getOrNull(pagerState.currentPage)
    val backdropColors = rememberAmbientCoverColors(activeTrack?.cover.orEmpty())
    val lyricPalette = rememberLyricPalette(
        backdropColors = backdropColors,
        backdropIntensity = backdropAlpha,
    )
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            // 全版本兼容的动态封面色提取 + 高斯模糊氛围底板（铺满含状态栏及底部导航区）
            AmbientCoverBackdrop(
                coverUrl = activeTrack?.cover.orEmpty(),
                intensity = backdropAlpha,
                extractedColorsOverride = backdropColors,
            )

            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(bottom = bottomInset),
            ) {
                // 顶部沉浸栏：流光模式切换胶囊 + 定时倒计时 + 搜索/更多圆形微光按钮
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 14.dp, top = 6.dp, bottom = 2.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .border(
                                0.8.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                RoundedCornerShape(18.dp),
                            )
                            .bounceClick(scaleDown = 0.94f) {
                                onLoadScenes()
                                showScenes = true
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_headphones),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = currentSceneName ?: "推荐模式",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    if (sleepRemainingMs > 0) {
                        Box(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                .clickable { showMore = true }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_timer),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = formatCountdown(sleepRemainingMs),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .bounceClick(scaleDown = 0.9f) { showMore = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = "更多",
                            modifier = Modifier.size(19.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                if (!activeRadioName.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .border(
                                0.8.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                RoundedCornerShape(14.dp),
                            )
                            .bounceClick(scaleDown = 0.97f, onClick = onOpenRadioControl)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_radio),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "正在收听电台：$activeRadioName · 点击返回控制",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (queue.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 32.dp),
                        ) {
                            if (needsLogin) {
                                Text(
                                    "欢迎使用 Sodam",
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                )
                                Text(
                                    "登录后即可开启个性化上下滑听歌与歌单同步",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                                Button(
                                    onClick = onOpenLogin,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier.padding(top = 20.dp),
                                ) {
                                    Text("立即登录", modifier = Modifier.padding(horizontal = 12.dp))
                                }
                            } else if (refreshing) {
                                CircularProgressIndicator(strokeWidth = 2.5.dp)
                                Text(
                                    "正在加载曲库…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            } else {
                                Text(
                                    status.ifBlank { "还没有可播放的歌曲" },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                TextButton(onClick = onRefresh, modifier = Modifier.padding(top = 8.dp)) {
                                    Text("重新加载")
                                }
                            }
                        }
                    }
                } else {
                    PullToRefreshBox(
                        isRefreshing = refreshing,
                        onRefresh = { if (pagerState.currentPage == 0) onRefresh() },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        VerticalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                        ) { page ->
                            val track = queue.getOrNull(page) ?: return@VerticalPager
                            val isCurrent = track.id == currentTrackId
                            val biliMatch = bilibiliMatches[track.id]
                            val trackLyricOffsetMs = lyricOffsets[track.id] ?: 0L
                            val lyrics = rememberLyrics(client, track.id, biliMatch)
                            val activePosition = if (isCurrent) positionMs else null
                            val lyricsPager = rememberPagerState(pageCount = { 2 })

                            val pageOffset = (
                                (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                                ).coerceIn(-1f, 1f)
                            val pageScale = lerp(1f, 0.93f, abs(pageOffset))
                            val pageAlpha = lerp(1f, 0.45f, abs(pageOffset))

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = pageScale
                                        scaleY = pageScale
                                        alpha = pageAlpha
                                    },
                            ) {
                                Column(Modifier.fillMaxSize()) {
                                    // 极简双点翻页指示器（实时跟随左滑封面 <-> 全屏歌词过渡伸缩）
                                    val paneProgress = (
                                        lyricsPager.currentPage + lyricsPager.currentPageOffsetFraction
                                        ).coerceIn(0f, 1f)
                                    val leftDotWidth = lerp(14f, 5f, paneProgress).dp
                                    val rightDotWidth = lerp(5f, 14f, paneProgress).dp
                                    val leftDotAlpha = lerp(0.9f, 0.3f, paneProgress)
                                    val rightDotAlpha = lerp(0.3f, 0.9f, paneProgress)
                                    val dotBaseColor = MaterialTheme.colorScheme.onSurface

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp, bottom = 2.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(leftDotWidth)
                                                .height(5.dp)
                                                .clip(CircleShape)
                                                .background(dotBaseColor.copy(alpha = leftDotAlpha)),
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Box(
                                            modifier = Modifier
                                                .width(rightDotWidth)
                                                .height(5.dp)
                                                .clip(CircleShape)
                                                .background(dotBaseColor.copy(alpha = rightDotAlpha)),
                                        )
                                    }

                                    HorizontalPager(
                                        state = lyricsPager,
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                    ) { pane ->
                                        if (pane == 0) {
                                            SongInfoPage(
                                                track = track,
                                                isCurrent = isCurrent,
                                                isPlaying = isPlaying,
                                                quality = qualities[track.id].orEmpty(),
                                                preview = isCurrent && preview,
                                                bilibiliCandidate = biliMatch,
                                                lyricOffsetMs = trackLyricOffsetMs,
                                                karaokeEnabled = karaokeLyricsEnabled,
                                                lyricPalette = lyricPalette,
                                                lyrics = lyrics,
                                                positionMs = activePosition,
                                                onSeek = onSeek,
                                                onOpenCover = { viewerUrl = track.cover },
                                                onClickTitle = { onOpenAlbumForTrack(track) },
                                                onClickArtist = { onOpenArtistForTrack(track) },
                                                onClickQuality = onOpenSettings,
                                                onOpenBilibiliPicker = { openBilibiliCandidates(track) },
                                                onDownloadFeedback = { downloadToast = it },
                                            )
                                        } else {
                                            FullLyricsPane(
                                                lyrics = lyrics,
                                                isPlaying = isCurrent && isPlaying,
                                                karaokeEnabled = karaokeLyricsEnabled,
                                                lyricPalette = lyricPalette,
                                                lyricOffsetMs = trackLyricOffsetMs,
                                                positionMs = activePosition,
                                                clickable = isCurrent,
                                                onSeek = onSeek,
                                                onBackToCover = {
                                                    scope.launch { lyricsPager.animateScrollToPage(0) }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 固定底部控件：流体进度条 + 实体控制核心区
                BottomControls(
                    positionMs = positionMs,
                    durationMs = durationMs,
                    loading = loading,
                    fallbackDurationMs = (activeTrack?.duration ?: 0L) * 1000L,
                    isPlaying = isPlaying,
                    playButtonStyle = playButtonStyle,
                    onToggle = onToggle,
                    onSeek = onSeek,
                    onOpenQueue = { showQueue = true },
                    onOpenScenes = {
                        onLoadScenes()
                        showScenes = true
                    },
                    enabled = queue.isNotEmpty(),
                )
            }

            FloatingStatusPill(
                message = downloadToast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomInset + 16.dp),
            )
        }

        if (showQueue) {
            ModalBottomSheet(
                onDismissRequest = { showQueue = false },
                sheetState = queueSheetState,
                shape = sheetShape,
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "播放队列",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "${queue.size} 首",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    val initialQueuePos = (currentIndex - 2).coerceAtLeast(0)
                    val queueListState = rememberLazyListState(initialFirstVisibleItemIndex = initialQueuePos)
                    LazyColumn(
                        state = queueListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 440.dp)
                            .navigationBarsPadding(),
                        contentPadding = PaddingValues(bottom = 20.dp),
                    ) {
                        itemsIndexed(queue, key = { _, track -> track.id }) { index, track ->
                            TrackRow(
                                track = track,
                                enabled = true,
                                index = index,
                                isCurrent = track.id == currentTrackId,
                                isPlaying = isPlaying,
                                onClick = {
                                    onSelectIndex(index)
                                    showQueue = false
                                },
                            )
                        }
                    }
                }
            }
        }

        if (showMore) {
            ModalBottomSheet(
                onDismissRequest = { showMore = false },
                sheetState = moreSheetState,
                shape = sheetShape,
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                ) {
                    SectionLabel("播放模式")
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp),
                    ) {
                        listOf(
                            PlaybackMode.ListLoop,
                            PlaybackMode.Shuffle,
                            PlaybackMode.SingleLoop,
                        ).forEach { mode ->
                            SelectablePill(
                                label = mode.label,
                                selected = playMode == mode,
                                onClick = { onSelectMode(mode) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    Spacer(Modifier.height(14.dp))

                    SleepTimerPanel(
                        sleepRemainingMs = sleepRemainingMs,
                        onStart = onStartSleepTimer,
                        onCancel = onCancelSleepTimer,
                    )

                    val moreTrack = queue.getOrNull(currentIndex) ?: queue.getOrNull(pagerState.settledPage)
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    Spacer(Modifier.height(14.dp))

                    SectionLabel(
                        title = "歌词显示模式",
                        subtitle = if (karaokeLyricsEnabled) "逐字高亮（无字轴时自动逐行）" else "逐行高亮",
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    ) {
                        SelectablePill(
                            label = "逐字高亮",
                            selected = karaokeLyricsEnabled,
                            onClick = { onKaraokeLyricsChange(true) },
                            modifier = Modifier.weight(1f),
                        )
                        SelectablePill(
                            label = "逐行高亮",
                            selected = !karaokeLyricsEnabled,
                            onClick = { onKaraokeLyricsChange(false) },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (moreTrack != null) {
                        val moreOffsetMs = lyricOffsets[moreTrack.id] ?: 0L
                        val fromBiliLyrics = LyricsCache.getEntry(moreTrack.id)?.fromBilibili == true
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        Spacer(Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            SectionLabel(
                                title = "歌词时间偏移",
                                subtitle = if (fromBiliLyrics) {
                                    "当前：B站字幕 · ${formatLyricOffsetLabel(moreOffsetMs)}"
                                } else {
                                    "当前：${formatLyricOffsetLabel(moreOffsetMs)}"
                                },
                            )
                            if (moreOffsetMs != 0L) {
                                TextButton(
                                    onClick = { LyricsCache.resetOffsetMs(moreTrack.id) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text("归零")
                                }
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        ) {
                            SelectablePill(
                                label = "-0.5s",
                                selected = false,
                                onClick = { LyricsCache.adjustOffsetMs(moreTrack.id, -500L) },
                                modifier = Modifier.weight(1f),
                            )
                            SelectablePill(
                                label = "-0.1s",
                                selected = false,
                                onClick = { LyricsCache.adjustOffsetMs(moreTrack.id, -100L) },
                                modifier = Modifier.weight(1f),
                            )
                            SelectablePill(
                                label = "+0.1s",
                                selected = false,
                                onClick = { LyricsCache.adjustOffsetMs(moreTrack.id, 100L) },
                                modifier = Modifier.weight(1f),
                            )
                            SelectablePill(
                                label = "+0.5s",
                                selected = false,
                                onClick = { LyricsCache.adjustOffsetMs(moreTrack.id, 500L) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (moreTrack != null && onAddTrackToPlaylist != null) {
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = {
                                showMore = false
                                onAddTrackToPlaylist(moreTrack)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("添加到我的歌单")
                        }
                    }

                    if (moreTrack != null && (moreTrack.vip || bilibiliMatches.containsKey(moreTrack.id))) {
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = {
                                showMore = false
                                openBilibiliCandidates(moreTrack)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("切换 B站搜索结果 / 替代音源")
                        }
                    }
                }
            }
        }

        val pickerTrack = candidateSheetTrack
        if (pickerTrack != null) {
            val activeBvid = bilibiliMatches[pickerTrack.id]?.bvid
            ModalBottomSheet(
                onDismissRequest = { candidateSheetTrack = null },
                shape = sheetShape,
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "切换 Bilibili 音源",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            )
                            Text(
                                text = "${pickerTrack.name} · ${pickerTrack.artist}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(
                            enabled = !candidateLoading,
                            onClick = { openBilibiliCandidates(pickerTrack, forceRefresh = true) },
                        ) {
                            Text("刷新搜索")
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    when {
                        candidateLoading -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        }

                        candidateError.isNotEmpty() -> {
                            Text(
                                text = candidateError,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }

                        else -> {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 380.dp),
                                contentPadding = PaddingValues(bottom = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                itemsIndexed(candidateItems, key = { idx, item -> "${item.bvid}_$idx" }) { _, item ->
                                    val selected = item.bvid == activeBvid
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(
                                                if (selected) {
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                                },
                                            )
                                            .clickable {
                                                candidateSheetTrack = null
                                                onSwitchBilibiliCandidate(pickerTrack, item)
                                            }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f).padding(end = 10.dp)) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                ),
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val dur = if (item.durationSec > 0L) formatDuration(item.durationSec * 1000L) else "--:--"
                                            Text(
                                                text = "${item.author.ifBlank { "UP主" }} · $dur · ${item.bvid}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(top = 3.dp),
                                            )
                                        }
                                        if (selected) {
                                            InfoBadge("使用中", MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showScenes) {
            ModalBottomSheet(
                onDismissRequest = { showScenes = false },
                sheetState = sceneSheetState,
                shape = sheetShape,
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                    Text(
                        "听歌模式",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                    if (scenesLoading) {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        }
                    } else if (scenes.isEmpty()) {
                        Text(
                            "没有可用听歌模式（可能需要登录）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 16.dp),
                        )
                    } else {
                        LazyColumn(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 440.dp)
                                .navigationBarsPadding(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
                        ) {
                            item(key = "recommend-mode") {
                                val selected = currentSceneName == null
                                SceneCardRow(
                                    title = "推荐模式",
                                    subtitle = "根据听歌偏好实时生成流式电台",
                                    selected = selected,
                                    leading = {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                painterResource(R.drawable.ic_switch),
                                                contentDescription = null,
                                                modifier = Modifier.size(22.dp),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    },
                                    onClick = {
                                        showScenes = false
                                        onSelectRecommendMode()
                                    },
                                )
                            }
                            itemsIndexed(
                                scenes,
                                key = { _, scene -> "s-${scene.sceneModeId}-${scene.subQueueType}-${scene.text}" },
                            ) { _, scene ->
                                val selected = scene.text == currentSceneName
                                SceneCardRow(
                                    title = scene.text,
                                    subtitle = if (scene.sceneModeId >= 0) "官方场景电台" else "本地频道模式",
                                    selected = selected,
                                    leading = {
                                        SceneModeIconBadge(coverUrl = scene.cover)
                                    },
                                    onClick = {
                                        showScenes = false
                                        onSelectScene(scene)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        viewerUrl?.let { url ->
            CoverViewerDialog(url = url, onDismiss = { viewerUrl = null })
        }
    }
}

/**
 * 兼容全版本 Android 的动态封面背景：
 * 1. 通过 Coil 提取缩略图主色调与呼应色，在 Android 8~16 上均能渲染双色流光渐变底板；
 * 2. Android 12+ 额外叠加硬件模糊封面图层；
 * 3. 背景透明度（浓度）由 [intensity]（0f..1f）实时驱动，支持在设置页自定义。
 */
@Composable
internal fun rememberAmbientCoverColors(coverUrl: String): Pair<Color, Color> {
    val context = LocalContext.current
    val fallbackPrimary = MaterialTheme.colorScheme.primary
    var extractedColors by remember { mutableStateOf(fallbackPrimary to fallbackPrimary) }
    LaunchedEffect(coverUrl, fallbackPrimary) {
        if (coverUrl.isBlank()) {
            extractedColors = fallbackPrimary to fallbackPrimary
            return@LaunchedEffect
        }
        val colors = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(coverUrl)
                    .size(64)
                    .allowHardware(false)
                    .build()
                val res = context.imageLoader.execute(request) as? SuccessResult
                val bmp = res?.drawable?.toBitmap()
                if (bmp != null) extractCoverPalette(bmp, fallbackPrimary) else null
            }.getOrNull()
        }
        if (colors != null) extractedColors = colors
    }
    return extractedColors
}

@Composable
internal fun AmbientCoverBackdrop(
    coverUrl: String,
    intensity: Float,
    extractedColorsOverride: Pair<Color, Color>? = null,
) {
    val surface = MaterialTheme.colorScheme.background
    val extractedColors = extractedColorsOverride ?: rememberAmbientCoverColors(coverUrl)

    val topTone by animateColorAsState(
        targetValue = extractedColors.first,
        animationSpec = tween(750),
        label = "backdrop_tone1",
    )
    val bottomTone by animateColorAsState(
        targetValue = extractedColors.second,
        animationSpec = tween(750),
        label = "backdrop_tone2",
    )
    val strength = intensity.coerceIn(0f, 1f)
    val isLightSurface = surface.luminance() >= 0.5f
    val coverIsDark = (topTone.luminance() * 0.5f + bottomTone.luminance() * 0.5f) < 0.42f
    val blurAlpha = strength * (if (isLightSurface) 0.34f else 0.50f)
    val topOverlayAlpha = if (isLightSurface) {
        if (coverIsDark && strength > 0.1f) 0.54f else 0.46f
    } else {
        0.26f
    }
    val midOverlayAlpha = if (isLightSurface) {
        if (coverIsDark && strength > 0.1f) 0.68f else 0.58f
    } else {
        0.44f
    }
    val botOverlayAlpha = if (isLightSurface) {
        if (coverIsDark && strength > 0.1f) 0.76f else 0.68f
    } else {
        0.60f
    }

    Box(Modifier.fillMaxSize().background(surface)) {
        if (strength > 0.01f) {
            // 全版本生效：提取的主色调双色流光渐变
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to topTone.copy(alpha = strength * 0.55f),
                            0.42f to bottomTone.copy(alpha = strength * 0.34f),
                            0.80f to topTone.copy(alpha = strength * 0.22f),
                            1.0f to bottomTone.copy(alpha = strength * 0.30f),
                        ),
                    ),
            )

            // Android 12+ 叠加坡度更柔和的高斯模糊封面纹理
            if (coverUrl.isNotBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Crossfade(
                    targetState = coverUrl,
                    animationSpec = tween(durationMillis = 600),
                    label = "ambient_cover",
                ) { url ->
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(url)
                            .size(240)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(85.dp)
                            .alpha(blurAlpha),
                    )
                }
            }
        }

        // 柔和前景色保护层：保持流光透出到底，同时保证浅色/深色模式下歌名和歌词高度可读
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to surface.copy(alpha = topOverlayAlpha),
                        0.55f to surface.copy(alpha = midOverlayAlpha),
                        1.0f to surface.copy(alpha = botOverlayAlpha),
                    ),
                ),
        )
    }
}

@Composable
private fun SceneCardRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val bg by animateColorAsState(
        targetValue = if (selected) primary.copy(alpha = 0.13f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        label = "scene_bg",
    )
    val border by animateColorAsState(
        targetValue = if (selected) primary.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        label = "scene_border",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(18.dp))
            .bounceClick(scaleDown = 0.98f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                ),
                color = if (selected) primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(primary)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = "当前",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

@Composable
private fun BottomControls(
    positionMs: State<Long>,
    durationMs: State<Long>,
    loading: Boolean = false,
    fallbackDurationMs: Long = 0L,
    isPlaying: Boolean,
    playButtonStyle: PlayButtonStyle,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenScenes: () -> Unit,
    enabled: Boolean,
) {
    val position = if (loading) 0L else positionMs.value
    val rawDuration = durationMs.value
    val duration = if (loading) {
        if (fallbackDurationMs > 0L) fallbackDurationMs else rawDuration
    } else {
        rawDuration
    }
    val progress = if (duration > 0L) (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 2.dp),
    ) {
        FluidSeekBar(
            positionMs = position,
            durationMs = duration,
            enabled = enabled,
            loading = loading,
            onSeek = onSeek,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .border(
                        0.8.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        CircleShape,
                    )
                    .bounceClick(enabled = enabled, scaleDown = 0.9f, onClick = onOpenQueue),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.List,
                    contentDescription = "播放列表",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(21.dp),
                )
            }

            // 可在设置页切换的 4 种播放/暂停主按键样式
            MorphingPlayButton(
                isPlaying = isPlaying,
                style = playButtonStyle,
                progress = progress,
                enabled = enabled,
                size = 58.dp,
                iconSize = 25.dp,
                onClick = onToggle,
            )

            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .border(
                        0.8.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        CircleShape,
                    )
                    .bounceClick(scaleDown = 0.9f, onClick = onOpenScenes),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_switch),
                    contentDescription = "听歌模式",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
    }
}

/**
 * NeriPlayer 风格流体细轨进度条（FluidSeekBar）：
 * - 默认：精致 3.5dp 圆润轨道 + 小巧发光指示点；
 * - 按住拖动：轨道平稳加粗至 7dp，滑点放大带半透明光环，并悬浮显示实时时间气泡；
 */
@Composable
internal fun FluidSeekBar(
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    loading: Boolean = false,
    onSeek: (Long) -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableStateOf(1) }

    LaunchedEffect(loading) {
        if (loading) dragging = false
    }

    val realFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val shownFraction = if (dragging) dragFraction else realFraction
    val shownPosition = if (dragging) (dragFraction * durationMs).toLong() else positionMs

    val bufferingPhase = if (loading) {
        val transition = rememberInfiniteTransition(label = "seek_buffering")
        transition.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1150),
                repeatMode = RepeatMode.Restart,
            ),
            label = "seek_buffering_phase",
        ).value
    } else {
        0f
    }

    val trackHeight by animateDpAsState(
        targetValue = if (dragging) 7.dp else 3.5.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "seek_height",
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (dragging) 7.5.dp else 4.dp,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "seek_thumb",
    )
    val haloRadius by animateDpAsState(
        targetValue = if (dragging) 15.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "seek_halo",
    )
    val animatedFraction by animateFloatAsState(
        targetValue = shownFraction,
        animationSpec = if (dragging) tween(0) else tween(120),
        label = "seek_frac",
    )

    val primary = MaterialTheme.colorScheme.primary
    val inactiveTrack = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)

    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
                .pointerInput(enabled, loading, durationMs) {
                    if (!enabled || loading) return@pointerInput
                    detectTapGestures { offset ->
                        val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                        onSeek((frac * durationMs).toLong())
                    }
                }
                .pointerInput(enabled, loading, durationMs) {
                    if (!enabled || loading) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            dragFraction = (offset.x / widthPx).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            onSeek((dragFraction * durationMs).toLong())
                            dragging = false
                        },
                        onDragCancel = {
                            dragging = false
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragFraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val trackH = trackHeight.toPx()
                val cy = size.height / 2f
                val corner = CornerRadius(trackH / 2f, trackH / 2f)

                drawRoundRect(
                    color = inactiveTrack,
                    topLeft = Offset(0f, cy - trackH / 2f),
                    size = Size(size.width, trackH),
                    cornerRadius = corner,
                )

                if (loading) {
                    // 切歌解析/缓冲期间展示不定进度扫光条，直观反馈正在加载目标曲目。
                    val segW = (size.width * 0.34f).coerceAtLeast(28.dp.toPx())
                    val segStart = size.width * bufferingPhase - segW / 2f
                    val segEnd = segStart + segW
                    val clippedStart = segStart.coerceIn(0f, size.width)
                    val clippedEnd = segEnd.coerceIn(0f, size.width)
                    if (clippedEnd > clippedStart) {
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    primary.copy(alpha = 0.08f),
                                    primary.copy(alpha = 0.88f),
                                    primary.copy(alpha = 0.08f),
                                ),
                                startX = segStart,
                                endX = segEnd,
                            ),
                            topLeft = Offset(clippedStart, cy - trackH / 2f),
                            size = Size(clippedEnd - clippedStart, trackH),
                            cornerRadius = corner,
                        )
                    }
                } else {
                    val activeW = (size.width * animatedFraction).coerceIn(0f, size.width)
                    if (activeW > 0f) {
                        drawRoundRect(
                            color = primary,
                            topLeft = Offset(0f, cy - trackH / 2f),
                            size = Size(activeW, trackH),
                            cornerRadius = corner,
                        )
                    }

                    val cx = activeW
                    if (haloRadius.toPx() > 0f) {
                        drawCircle(
                            color = primary.copy(alpha = 0.24f),
                            radius = haloRadius.toPx(),
                            center = Offset(cx, cy),
                        )
                    }

                    drawCircle(
                        color = Color.White,
                        radius = thumbRadius.toPx(),
                        center = Offset(cx, cy),
                    )
                }
            }

            if (dragging && !loading && durationMs > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset {
                            val px = ((widthPx * dragFraction).roundToInt() - 40).coerceIn(0, (widthPx - 80).coerceAtLeast(0))
                            IntOffset(px, -48)
                        }
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.92f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = formatDuration(shownPosition),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDuration(shownPosition),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatDuration(durationMs),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 页内第一屏：
 * - 点击歌名跳转包含该曲目的专辑页；
 * - 点击歌手跳转歌手页；
 * - 点击音质标签跳转设置页。
 */
@Composable
private fun SongInfoPage(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    quality: String,
    preview: Boolean,
    bilibiliCandidate: BilibiliCandidate?,
    lyricOffsetMs: Long,
    karaokeEnabled: Boolean,
    lyricPalette: LyricPalette,
    lyrics: LyricsState,
    positionMs: State<Long>?,
    onSeek: (Long) -> Unit,
    onOpenCover: () -> Unit,
    onClickTitle: () -> Unit,
    onClickArtist: () -> Unit,
    onClickQuality: () -> Unit,
    onOpenBilibiliPicker: () -> Unit,
    onDownloadFeedback: (String) -> Unit,
) {
    val qualityLabel = quality.substringBefore(" · 已缓存")
    val showCache = CachedAudio.isCached(track.id) || quality.contains("已缓存")
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(top = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            val side = minOf(maxWidth, maxHeight)
            Box(
                modifier = Modifier.size(side),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size((side * 0.93f).coerceAtLeast(0.dp))
                        .shadow(
                            elevation = 30.dp,
                            shape = RoundedCornerShape(28.dp),
                            spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                            ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        ),
                )
                // 封面加载微光呼吸占位底板
                val pulse by rememberInfiniteTransition(label = "cover_placeholder").animateFloat(
                    initialValue = 0.35f,
                    targetValue = 0.65f,
                    animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
                    label = "cover_pulse",
                )
                Box(
                    modifier = Modifier
                        .size(side)
                        .clip(RoundedCornerShape(26.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = pulse))
                        .border(
                            0.8.dp,
                            Color.White.copy(alpha = 0.14f),
                            RoundedCornerShape(26.dp),
                        )
                        .bounceClick(scaleDown = 0.97f, onClick = onOpenCover),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_music_note),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.32f),
                        modifier = Modifier.size(48.dp),
                    )
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(track.cover)
                            .crossfade(380)
                            .build(),
                        contentDescription = "封面",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 6.dp)) {
                Text(
                    track.name,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onClickTitle)
                        .padding(vertical = 1.dp),
                )
                Text(
                    buildString {
                        append(track.artist)
                        if (track.album.isNotBlank() && track.album != track.artist) {
                            append(" · ").append(track.album)
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onClickArtist)
                        .padding(top = 3.dp, bottom = 1.dp),
                )
            }
            if (isCurrent) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DownloadButton(
                        track = track,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        onFeedback = onDownloadFeedback,
                    )
                    LikeButton(track)
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
        ) {
            if (track.vip) InfoBadge("VIP", Color(0xFFFFB300))
            if (bilibiliCandidate != null) {
                InfoBadge(
                    text = "B站音源 · 换源",
                    color = MaterialTheme.colorScheme.secondary,
                    onClick = onOpenBilibiliPicker,
                )
            } else if (preview) {
                InfoBadge(
                    text = if (track.vip) "试听 · B站" else "试听",
                    color = MaterialTheme.colorScheme.error,
                    onClick = if (track.vip) onOpenBilibiliPicker else null,
                )
            }
            if (qualityLabel.isNotBlank()) {
                InfoBadge(
                    text = qualityLabel,
                    color = MaterialTheme.colorScheme.primary,
                    onClick = onClickQuality,
                )
            }
            if (showCache && bilibiliCandidate == null) InfoBadge("已缓存", MaterialTheme.colorScheme.tertiary)
        }

        LyricWindow(
            lyrics = lyrics,
            isPlaying = isCurrent && isPlaying,
            karaokeEnabled = karaokeEnabled,
            lyricPalette = lyricPalette,
            lyricOffsetMs = lyricOffsetMs,
            positionMs = positionMs,
            clickable = isCurrent,
            onLineClick = { targetMs -> onSeek((targetMs - lyricOffsetMs).coerceAtLeast(0L)) },
            modifier = Modifier.fillMaxWidth().height(102.dp).padding(vertical = 2.dp),
        )
    }
}

private const val LYRIC_SLOT_INTRO = -1

private data class LyricPalette(
    val litColor: Color,
    val unlitColor: Color,
    val textShadow: Shadow,
)

private fun wcagContrastRatio(a: Color, b: Color): Float {
    val l1 = a.luminance()
    val l2 = b.luminance()
    val lighter = maxOf(l1, l2)
    val darker = minOf(l1, l2)
    return (lighter + 0.05f) / (darker + 0.05f)
}

/**
 * 动态背景下的歌词自适应配色：
 * - 未激活歌词弃用不透明死灰，改用与底板反差相反的高对比基色叠加透明通道，随氛围流光自然混色不显脏；
 * - 控制甜点透明度并针对单色/中性主题加大明暗阶差，同时对高亮色做背景撞色保护。
 */
@Composable
private fun rememberLyricPalette(
    backdropColors: Pair<Color, Color>,
    backdropIntensity: Float,
): LyricPalette {
    val surface = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary
    val strength = backdropIntensity.coerceIn(0f, 1f)
    val density = LocalDensity.current
    val shadowBlurPx = with(density) { 2.dp.toPx() }

    val animTop by animateColorAsState(
        targetValue = backdropColors.first,
        animationSpec = tween(750),
        label = "lyric_bg_top",
    )
    val animBot by animateColorAsState(
        targetValue = backdropColors.second,
        animationSpec = tween(750),
        label = "lyric_bg_bot",
    )

    // 估算中部歌词区域与 AmbientCoverBackdrop 保护层叠加后的有效底色
    val approxBg = remember(surface, animTop, animBot, strength) {
        if (strength <= 0.01f) {
            surface
        } else {
            val isLight = surface.luminance() >= 0.5f
            val coverAvg = lerp(animTop, animBot, 0.5f)
            val coverIsDark = coverAvg.luminance() < 0.42f
            val midOverlayAlpha = if (isLight) {
                if (coverIsDark && strength > 0.1f) 0.68f else 0.58f
            } else {
                0.44f
            }
            val glowFactor = if (isLight) 0.42f else 0.52f
            val underGlow = lerp(surface, coverAvg, (strength * glowFactor).coerceIn(0f, 0.85f))
            lerp(underGlow, surface, midOverlayAlpha)
        }
    }

    val isDarkBg = approxBg.luminance() < 0.45f
    val maxCh = maxOf(primary.red, primary.green, primary.blue)
    val minCh = minOf(primary.red, primary.green, primary.blue)
    val isLowSaturation = (maxCh - minCh) < 0.14f

    // 1. 未激活歌词：深底用半透明白，浅底用净透冷灰并收敛最大透明度以与高亮彩字拉开明暗阶差
    val unlitBase = if (isDarkBg) Color.White else Color(0xFF20252C)
    val targetAlpha = when {
        isDarkBg && isLowSaturation -> 0.34f
        isDarkBg -> 0.44f
        isLowSaturation -> 0.34f
        else -> 0.38f
    }
    val minContrast = if (isDarkBg) 2.5f else 2.45f
    val maxAlpha = if (isDarkBg) 0.64f else 0.54f
    var resolvedAlpha = targetAlpha
    while (resolvedAlpha < maxAlpha) {
        val composited = lerp(approxBg, unlitBase, resolvedAlpha)
        if (wcagContrastRatio(composited, approxBg) >= minContrast) break
        resolvedAlpha += 0.04f
    }
    val unlitColor = unlitBase.copy(alpha = resolvedAlpha.coerceAtMost(maxAlpha))

    // 2. 已激活高亮歌词：
    //    - 浅底优先在 HSV 空间降明度提饱和度，保留主题鲜明色相，不直接向纯黑混出脏灰；
    //    - 仅在低饱和单色主题或极端撞色情况下，才回落到高对比锚点色。
    val contrastAnchor = if (isDarkBg) Color.White else Color(0xFF14181F)
    val minLitContrast = if (isDarkBg) 3.8f else 4.5f
    var litColor = when {
        isLowSaturation -> lerp(primary, contrastAnchor, if (isDarkBg) 0.75f else 0.82f)
        !isDarkBg && wcagContrastRatio(primary, approxBg) < minLitContrast -> {
            var tuned = primary
            var scale = 0.90f
            while (scale >= 0.26f) {
                val candidate = primary.adjustHsv(
                    saturationScale = 1.18f,
                    valueScale = scale,
                )
                tuned = candidate
                if (wcagContrastRatio(candidate, approxBg) >= minLitContrast) break
                scale -= 0.08f
            }
            tuned
        }
        else -> primary
    }
    if (wcagContrastRatio(litColor, approxBg) < minLitContrast) {
        var step = 0.15f
        while (step <= 1.0f) {
            val candidate = lerp(litColor, contrastAnchor, step)
            if (wcagContrastRatio(candidate, approxBg) >= minLitContrast) {
                litColor = candidate
                break
            }
            step += 0.15f
        }
        if (wcagContrastRatio(litColor, approxBg) < minLitContrast) {
            litColor = contrastAnchor
        }
    }

    // 3. 仅在深色氛围背景下叠加轻微暗影压边；浅色底加白色阴影易产生糊边，保持零阴影以保证锐利清晰
    val textShadow = if (isDarkBg && strength > 0.05f) {
        Shadow(color = Color.Black.copy(alpha = 0.22f), offset = Offset.Zero, blurRadius = shadowBlurPx)
    } else {
        Shadow.None
    }

    return LyricPalette(
        litColor = litColor,
        unlitColor = unlitColor,
        textShadow = textShadow,
    )
}

/** 页内第二屏（左滑进入）：清晰无模糊的全屏歌词舞台，支持统一排版无跳动扫光与前奏三点动画。 */
@Composable
private fun FullLyricsPane(
    lyrics: LyricsState,
    isPlaying: Boolean,
    karaokeEnabled: Boolean,
    lyricPalette: LyricPalette,
    lyricOffsetMs: Long,
    positionMs: State<Long>?,
    clickable: Boolean,
    onSeek: (Long) -> Unit,
    onBackToCover: () -> Unit,
) {
    val hasKaraokeWords = remember(lyrics.lines) { lyrics.lines.any { it.words.isNotEmpty() } }
    val smoothPosMs = rememberSmoothLyricPositionMs(
        enabled = clickable && (hasKaraokeWords || lyrics.lines.isNotEmpty()),
        isPlaying = isPlaying,
        positionMs = positionMs,
        lyricOffsetMs = lyricOffsetMs,
    )
    val firstStartMs = lyrics.lines.firstOrNull()?.startMs ?: 0L
    val hasIntroDots = firstStartMs >= 800L
    val activeLineIndex by remember(lyrics.lines, smoothPosMs) {
        derivedStateOf {
            val position = smoothPosMs.value
            lyrics.lines.indexOfLast { it.startMs <= position }
        }
    }
    val activeSlot by remember(lyrics.lines, smoothPosMs, hasIntroDots) {
        derivedStateOf {
            val pos = smoothPosMs.value
            val lineIdx = lyrics.lines.indexOfLast { it.startMs <= pos }
            if (lineIdx < 0) {
                if (hasIntroDots) LYRIC_SLOT_INTRO else 0
            } else {
                lineIdx
            }
        }
    }

    val litColor = lyricPalette.litColor
    val unlitColor = lyricPalette.unlitColor
    val textShadow = lyricPalette.textShadow
    val density = LocalDensity.current
    val horizontalPadPx = with(density) { 28.dp.toPx() }.toInt()
    val scrollCurve = remember { CubicBezierEasing(0.25f, 0.1f, 0.25f, 1.0f) }

    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                lyrics.loading -> CircularProgressIndicator(strokeWidth = 2.5.dp)
                lyrics.error.isNotEmpty() -> Text(
                    lyrics.error,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
                lyrics.lines.isEmpty() -> Text(
                    "暂无歌词",
                    color = unlitColor,
                )
                else -> {
                    val scrollState = rememberScrollState()
                    val slotCenters = remember(lyrics.lines) { mutableStateMapOf<Int, Float>() }
                    val viewportPx = constraints.maxHeight.toFloat()
                    val centerPad = with(density) { (viewportPx * 0.42f).toDp() }
                    val maxLineWidthPx = (constraints.maxWidth - horizontalPadPx).coerceAtLeast(1)

                    // 仅监听用户手指触控输入，彻底杜绝程序 animateScrollTo 被误判为手滑而引起暂停自动跳动
                    var manualBrowsing by remember(lyrics.lines) { mutableStateOf(false) }
                    var userScrollEpoch by remember(lyrics.lines) { mutableIntStateOf(0) }
                    val userScrollDetector = remember {
                        object : NestedScrollConnection {
                            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                                if (source == NestedScrollSource.UserInput && abs(available.y) > 0.5f) {
                                    manualBrowsing = true
                                    userScrollEpoch++
                                }
                                return Offset.Zero
                            }

                            override fun onPostScroll(
                                consumed: Offset,
                                available: Offset,
                                source: NestedScrollSource,
                            ): Offset {
                                // 歌词滚动到顶/底后吞掉剩余竖直手势，避免溢出到外层 VerticalPager 误触切歌，
                                // 同时保留 available.x 不受影响，确保可随时横向滑回封面页。
                                return if (source == NestedScrollSource.UserInput) {
                                    Offset(0f, available.y)
                                } else {
                                    Offset.Zero
                                }
                            }

                            override suspend fun onPostFling(
                                consumed: Velocity,
                                available: Velocity,
                            ): Velocity {
                                return Velocity(0f, available.y)
                            }
                        }
                    }
                    LaunchedEffect(userScrollEpoch) {
                        if (userScrollEpoch == 0) return@LaunchedEffect
                        while (scrollState.isScrollInProgress) {
                            delay(100L)
                        }
                        delay(2500L)
                        manualBrowsing = false
                    }

                    LaunchedEffect(activeSlot, manualBrowsing, lyrics.lines) {
                        if (manualBrowsing) return@LaunchedEffect
                        var centerY = slotCenters[activeSlot]
                        var waits = 0
                        while (centerY == null && waits < 10) {
                            withFrameNanos { }
                            centerY = slotCenters[activeSlot]
                            waits++
                        }
                        val targetCenter = centerY ?: return@LaunchedEffect
                        val targetScroll = (targetCenter - viewportPx * 0.42f).roundToInt().coerceAtLeast(0)
                        if (abs(scrollState.value - targetScroll) <= 1) return@LaunchedEffect
                        scrollState.animateScrollTo(
                            value = targetScroll,
                            animationSpec = tween(durationMillis = 420, easing = scrollCurve),
                        )
                    }

                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalEdgeFade(edgeFraction = 0.11f)
                            .nestedScroll(userScrollDetector)
                            .verticalScroll(scrollState),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.height(centerPad))

                        if (hasIntroDots) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { coords ->
                                        slotCenters[LYRIC_SLOT_INTRO] =
                                            coords.positionInParent().y + coords.size.height * 0.5f
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                InterludeDotsRow(
                                    active = activeLineIndex < 0,
                                    isPlaying = isPlaying,
                                    litColor = litColor,
                                    unlitColor = unlitColor,
                                    rowHeightDp = 44.dp,
                                    dotRadiusDp = 4.6.dp,
                                    dotSpacingDp = 16.dp,
                                )
                            }
                        }

                        lyrics.lines.forEachIndexed { index, line ->
                            val active = index == activeLineIndex
                            val targetScale = if (active) 1.0f else 0.88f
                            val animScale by animateFloatAsState(
                                targetValue = targetScale,
                                animationSpec = tween(280, easing = scrollCurve),
                                label = "lyric_line_scale",
                            )
                            val karaokeGeom = if (karaokeEnabled && line.words.isNotEmpty()) {
                                rememberKaraokeLineLayout(
                                    line = line,
                                    maxWidthPx = maxLineWidthPx,
                                    fontSize = 22.sp,
                                    lineHeight = 31.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            } else {
                                null
                            }

                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { coords ->
                                        slotCenters[index] =
                                            coords.positionInParent().y + coords.size.height * 0.5f
                                    }
                                    .graphicsLayer {
                                        scaleX = animScale
                                        scaleY = animScale
                                    }
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(enabled = clickable) {
                                        manualBrowsing = false
                                        onSeek((line.startMs - lyricOffsetMs).coerceAtLeast(0L))
                                    }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (karaokeGeom != null) {
                                    KaraokeSweepLineCanvas(
                                        geom = karaokeGeom,
                                        isActiveLine = active,
                                        smoothPosMs = smoothPosMs,
                                        litColor = litColor,
                                        unlitColor = unlitColor,
                                        textShadow = textShadow,
                                    )
                                } else {
                                    Text(
                                        line.text,
                                        textAlign = TextAlign.Center,
                                        maxLines = Int.MAX_VALUE,
                                        softWrap = true,
                                        style = TextStyle(
                                            fontSize = 22.sp,
                                            lineHeight = 31.sp,
                                            fontWeight = FontWeight.Bold,
                                            shadow = textShadow,
                                        ),
                                        color = if (active) litColor else unlitColor,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(centerPad))
                    }
                }
            }
        }

        // 悬浮“返回封面”轻量磨砂胶囊按钮
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = 12.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                .border(
                    0.8.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    RoundedCornerShape(18.dp),
                )
                .bounceClick(scaleDown = 0.94f, onClick = onBackToCover)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回封面",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "封面",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun InfoBadge(
    text: String,
    color: Color,
    onClick: (() -> Unit)? = null,
) {
    val badgeColors = rememberAdaptiveBadgeColors(color)
    val modifier = Modifier
        .padding(end = 6.dp)
        .clip(RoundedCornerShape(8.dp))
        .background(badgeColors.container)
        .border(0.7.dp, badgeColors.border, RoundedCornerShape(8.dp))
        .let { m -> if (onClick != null) m.bounceClick(scaleDown = 0.92f, onClick = onClick) else m }
        .padding(horizontal = 7.dp, vertical = 2.dp)

    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        color = badgeColors.content,
        modifier = modifier,
    )
}

/** 固定高度的首页歌词窗：统一布局零跳动、前奏三点 loading 动画与像素级平滑逐字扫光。 */
@Composable
private fun LyricWindow(
    lyrics: LyricsState,
    isPlaying: Boolean,
    karaokeEnabled: Boolean,
    lyricPalette: LyricPalette,
    lyricOffsetMs: Long,
    positionMs: State<Long>?,
    clickable: Boolean,
    onLineClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasKaraokeWords = remember(lyrics.lines) { lyrics.lines.any { it.words.isNotEmpty() } }
    val smoothPosMs = rememberSmoothLyricPositionMs(
        enabled = clickable && (hasKaraokeWords || lyrics.lines.isNotEmpty()),
        isPlaying = isPlaying,
        positionMs = positionMs,
        lyricOffsetMs = lyricOffsetMs,
    )
    val firstStartMs = lyrics.lines.firstOrNull()?.startMs ?: 0L
    val hasIntroDots = firstStartMs >= 800L
    val activeLineIndex by remember(lyrics.lines, smoothPosMs) {
        derivedStateOf {
            val position = smoothPosMs.value
            lyrics.lines.indexOfLast { it.startMs <= position }
        }
    }
    val activeSlot by remember(lyrics.lines, smoothPosMs, hasIntroDots) {
        derivedStateOf {
            val lineIdx = lyrics.lines.indexOfLast { it.startMs <= smoothPosMs.value }
            if (lineIdx < 0) {
                if (hasIntroDots) LYRIC_SLOT_INTRO else 0
            } else {
                lineIdx
            }
        }
    }

    val litColor = lyricPalette.litColor
    val unlitColor = lyricPalette.unlitColor
    val textShadow = lyricPalette.textShadow
    val density = LocalDensity.current
    val horizontalPadPx = with(density) { 12.dp.toPx() }.toInt()
    val scrollCurve = remember { CubicBezierEasing(0.25f, 0.1f, 0.25f, 1.0f) }

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        when {
            lyrics.loading -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            lyrics.error.isNotEmpty() -> Text(
                lyrics.error,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
            lyrics.lines.isEmpty() -> Text(
                "暂无歌词",
                style = MaterialTheme.typography.labelSmall,
                color = unlitColor,
            )
            else -> {
                val scrollState = rememberScrollState()
                val slotCenters = remember(lyrics.lines) { mutableStateMapOf<Int, Float>() }
                val viewportPx = constraints.maxHeight.toFloat()
                val centerPad = with(density) { (viewportPx * 0.40f).toDp() }
                val maxLineWidthPx = (constraints.maxWidth - horizontalPadPx).coerceAtLeast(1)

                LaunchedEffect(activeSlot, lyrics.lines) {
                    var centerY = slotCenters[activeSlot]
                    var waits = 0
                    while (centerY == null && waits < 10) {
                        withFrameNanos { }
                        centerY = slotCenters[activeSlot]
                        waits++
                    }
                    val targetCenter = centerY ?: return@LaunchedEffect
                    val targetScroll = (targetCenter - viewportPx * 0.44f).roundToInt().coerceAtLeast(0)
                    if (abs(scrollState.value - targetScroll) <= 1) return@LaunchedEffect
                    scrollState.animateScrollTo(
                        value = targetScroll,
                        animationSpec = tween(durationMillis = 380, easing = scrollCurve),
                    )
                }
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalEdgeFade(edgeFraction = 0.20f)
                        .verticalScroll(scrollState, enabled = false),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(centerPad))

                    if (hasIntroDots) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { coords ->
                                    slotCenters[LYRIC_SLOT_INTRO] =
                                        coords.positionInParent().y + coords.size.height * 0.5f
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            InterludeDotsRow(
                                active = activeLineIndex < 0,
                                isPlaying = isPlaying,
                                litColor = litColor,
                                unlitColor = unlitColor,
                                rowHeightDp = 28.dp,
                                dotRadiusDp = 3.5.dp,
                                dotSpacingDp = 12.dp,
                            )
                        }
                    }

                    lyrics.lines.forEachIndexed { index, line ->
                        val active = index == activeLineIndex
                        val targetScale = if (active) 1.0f else 0.84f
                        val animScale by animateFloatAsState(
                            targetValue = targetScale,
                            animationSpec = tween(260, easing = scrollCurve),
                            label = "window_lyric_scale",
                        )
                        val karaokeGeom = if (karaokeEnabled && line.words.isNotEmpty()) {
                            rememberKaraokeLineLayout(
                                line = line,
                                maxWidthPx = maxLineWidthPx,
                                fontSize = 16.sp,
                                lineHeight = 22.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        } else {
                            null
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { coords ->
                                    slotCenters[index] =
                                        coords.positionInParent().y + coords.size.height * 0.5f
                                }
                                .graphicsLayer {
                                    scaleX = animScale
                                    scaleY = animScale
                                }
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = clickable) { onLineClick(line.startMs) }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (karaokeGeom != null) {
                                KaraokeSweepLineCanvas(
                                    geom = karaokeGeom,
                                    isActiveLine = active,
                                    smoothPosMs = smoothPosMs,
                                    litColor = litColor,
                                    unlitColor = unlitColor,
                                    textShadow = textShadow,
                                )
                            } else {
                                Text(
                                    line.text,
                                    textAlign = TextAlign.Center,
                                    maxLines = Int.MAX_VALUE,
                                    softWrap = true,
                                    style = TextStyle(
                                        fontSize = 16.sp,
                                        lineHeight = 22.sp,
                                        fontWeight = FontWeight.Bold,
                                        shadow = textShadow,
                                    ),
                                    color = if (active) litColor else unlitColor,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(centerPad))
                }
            }
        }
    }
}

private fun Modifier.verticalEdgeFade(edgeFraction: Float): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val f = edgeFraction.coerceIn(0.01f, 0.45f)
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                f to Color.Black,
                (1f - f) to Color.Black,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

/**
 * 为逐字扫光与切行提供统一的 60fps 平滑毫秒时钟：
 * 暂停时严格锁定当前进度不推进；仅在真实 seek（误差 > 350ms）时重锚，其余微小差值平稳收敛。
 */
@Composable
private fun rememberSmoothLyricPositionMs(
    enabled: Boolean,
    isPlaying: Boolean,
    positionMs: State<Long>?,
    lyricOffsetMs: Long,
): State<Long> {
    val smooth = remember(positionMs) { mutableLongStateOf(positionMs?.value ?: 0L) }
    LaunchedEffect(enabled, isPlaying, positionMs, lyricOffsetMs) {
        if (!enabled || !isPlaying || positionMs == null) {
            smooth.longValue = (positionMs?.value ?: 0L) + lyricOffsetMs
            return@LaunchedEffect
        }
        var lastFrameMs = -1L
        var clockMs = positionMs.value
        smooth.longValue = clockMs + lyricOffsetMs
        while (isActive) {
            withFrameMillis { frameMs ->
                val rawPos = positionMs.value
                if (lastFrameMs < 0L) {
                    lastFrameMs = frameMs
                    clockMs = rawPos
                } else {
                    val dt = (frameMs - lastFrameMs).coerceIn(0L, 64L)
                    lastFrameMs = frameMs
                    val nextClock = clockMs + dt
                    val diff = rawPos - nextClock
                    clockMs = when {
                        abs(diff) > 350L -> rawPos
                        diff > 20L -> nextClock + (diff / 6L)
                        diff < -30L -> clockMs + (dt * 0.8f).roundToInt().toLong()
                        else -> nextClock
                    }
                }
                smooth.longValue = clockMs + lyricOffsetMs
            }
        }
    }
    return if (!enabled || !isPlaying || positionMs == null) {
        remember(positionMs, lyricOffsetMs) {
            derivedStateOf { (positionMs?.value ?: 0L) + lyricOffsetMs }
        }
    } else {
        smooth
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepTimerPanel(
    sleepRemainingMs: Long,
    onStart: (Int) -> Unit,
    onCancel: () -> Unit,
) {
    var chosenMinutes by remember { mutableStateOf<Int?>(30) }
    var showCustom by remember { mutableStateOf(false) }
    var customMinutes by remember { mutableStateOf("") }

    Column(Modifier.fillMaxWidth()) {
        SectionLabel("定时关闭", subtitle = "到点后自动暂停播放")
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 6.dp),
        ) {
            listOf(15, 30, 45, 60).forEach { minutes ->
                SelectablePill(
                    label = "${minutes}m",
                    selected = !showCustom && chosenMinutes == minutes,
                    onClick = {
                        showCustom = false
                        chosenMinutes = minutes
                        customMinutes = ""
                    },
                )
            }
            SelectablePill(
                label = "自定义",
                selected = showCustom,
                onClick = { showCustom = !showCustom },
            )
        }

        AnimatedVisibility(visible = showCustom) {
            OutlinedTextField(
                value = customMinutes,
                onValueChange = { customMinutes = it },
                label = { Text("自定义分钟数（1-720）") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
        }

        Spacer(Modifier.height(14.dp))

        if (sleepRemainingMs > 0) {
            IslandCard(
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(
                            text = "倒计时运行中",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = formatCountdown(sleepRemainingMs),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    SelectablePill(
                        label = "取消定时",
                        selected = true,
                        onClick = onCancel,
                    )
                }
            }
        } else {
            val validMinutes = (if (showCustom) customMinutes.trim().toIntOrNull() else chosenMinutes)
                ?.takeIf { it in 1..720 }
            Button(
                onClick = { if (validMinutes != null) onStart(validMinutes) },
                enabled = validMinutes != null,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (validMinutes != null) "开启 $validMinutes 分钟定时关闭" else "开启定时关闭",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

internal fun formatCountdown(ms: Long): String {
    val seconds = ((ms - 1_000L).coerceAtLeast(0L)) / 1_000L
    return "%02d:%02d".format(seconds / 60, seconds % 60)
}
