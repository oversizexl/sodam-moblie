package org.sodahub.sodam.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.sodahub.sodam.R
import java.io.File
import uniffi.sodam_ffi.AlbumSummary
import uniffi.sodam_ffi.ArtistSummary
import uniffi.sodam_ffi.HotSearchWord
import uniffi.sodam_ffi.PlaylistSummary
import uniffi.sodam_ffi.Scene
import uniffi.sodam_ffi.SearchResults
import uniffi.sodam_ffi.SearchSuggestion
import uniffi.sodam_ffi.SodaClient
import uniffi.sodam_ffi.SodaException
import uniffi.sodam_ffi.Track
import uniffi.sodam_ffi.TracksPage

/** 官方搜索页的五个范围（综合里的分组展示由界面自己汇总）。 */
internal enum class SearchTab(val label: String) {
    All("综合"),
    Tracks("歌曲"),
    Playlists("歌单"),
    Artists("歌手"),
    Albums("专辑"),
}

/** 搜索 Tab 状态提升容器：切出再切回时保留输入关键词、结果与当前详情。 */
@Stable
internal class SearchState {
    var query by mutableStateOf("")
    var submittedQuery by mutableStateOf("")
    var results by mutableStateOf<SearchResults?>(null)
    var searchPage by mutableIntStateOf(1)
    var searchHasMore by mutableStateOf(false)
    var searchLoadingMore by mutableStateOf(false)
    var tab by mutableStateOf(SearchTab.All)
    var busy by mutableStateOf(false)
    var status by mutableStateOf("")
    var detail by mutableStateOf<SearchDetail?>(null)
    var detailTracks by mutableStateOf<List<Track>>(emptyList())
    var detailLoading by mutableStateOf(false)
    var detailError by mutableStateOf("")
    var detailCursor by mutableStateOf("")
    var detailHasMore by mutableStateOf(false)
    var detailLoadingMore by mutableStateOf(false)
    var suggestions by mutableStateOf<List<SearchSuggestion>>(emptyList())
    var suggestLoading by mutableStateOf(false)
    var showSuggestions by mutableStateOf(false)
    var hotWords by mutableStateOf<List<HotSearchWord>>(emptyList())
    var hotWordsLoaded by mutableStateOf(false)
}

/** 综合页每个分组最多预览几条，其余引导到对应 Tab。 */
private const val PREVIEW_COUNT = 4

/** 音乐人/专辑/歌单的详情页：头部信息 + 曲目列表。 */
internal sealed interface SearchDetail {
    val title: String
    val subtitle: String
    val cover: String
    val circular: Boolean

    data class Playlist(val item: PlaylistSummary) : SearchDetail {
        override val title: String get() = item.name
        override val subtitle: String
            get() = buildString {
                if (item.creator.isNotBlank()) append(item.creator).append(" · ")
                append("${item.trackCount} 首")
            }
        override val cover: String get() = item.cover
        override val circular: Boolean get() = false
    }

    data class Album(val item: AlbumSummary) : SearchDetail {
        override val title: String get() = item.name
        override val subtitle: String
            get() = buildString {
                if (item.artist.isNotBlank()) append(item.artist).append(" · ")
                append("${item.trackCount} 首")
            }
        override val cover: String get() = item.cover
        override val circular: Boolean get() = false
    }

    data class Artist(val item: ArtistSummary) : SearchDetail {
        override val title: String get() = item.name
        override val subtitle: String
            get() = "${formatCount(item.followerCount)}人关注 · ${item.trackCount}首歌"
        override val cover: String get() = item.avatar
        override val circular: Boolean get() = true
    }
}

/** 精选灵感速搜词条：在未输入搜索词时给起始页提供快捷直达与内容填充。 */
private val QUICK_EXPLORE_KEYWORDS = listOf(
    "华语流行",
    "粤语经典",
    "治愈轻音乐",
    "深夜民谣",
    "R&B",
    "欧美热单",
    "独立摇滚",
    "日系纯音",
)

/** 搜索页：折叠大标题 + 联动搜索胶囊 + 滑动分类指示器 + 岛屿分层结果。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SearchScreen(
    client: SodaClient,
    scope: CoroutineScope,
    state: SearchState = remember { SearchState() },
    bottomInset: Dp = 0.dp,
    currentTrackId: String? = null,
    isPlaying: Boolean = false,
    scenes: List<Scene> = emptyList(),
    onSelectScene: ((Scene) -> Unit)? = null,
    onOpenRadio: (() -> Unit)? = null,
    onAddTrackToPlaylist: ((Track) -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    onPlay: (queue: List<Track>, index: Int) -> Unit,
) {
    val context = LocalContext.current
    val historyFile = remember { File(context.filesDir, "search_history.json").absolutePath }
    var searchHistory by remember { mutableStateOf(readSearchHistory(historyFile)) }
    val focusManager = LocalFocusManager.current
    var searchFocused by remember { mutableStateOf(false) }

    val landingScrollState = rememberScrollState()
    val resultListState = rememberLazyListState()

    LaunchedEffect(state.status) {
        if (state.status.isNotEmpty()) {
            delay(3_000)
            state.status = ""
        }
    }

    LaunchedEffect(Unit) {
        TrackDownloader.events.collect { msg ->
            state.status = msg
        }
    }

    // 启动后异步拉取一次官方热搜推荐词（非致命能力，失败静默降级）。
    LaunchedEffect(client, state.hotWordsLoaded) {
        if (state.hotWordsLoaded) return@LaunchedEffect
        val words = withContext(Dispatchers.IO) {
            runCatching { client.hotSearchWords() }.getOrDefault(emptyList())
        }
        if (words.isNotEmpty()) {
            state.hotWords = words
        }
        state.hotWordsLoaded = true
    }

    fun search(keywordOverride: String? = null) {
        val targetQuery = (keywordOverride ?: state.query).trim()
        if (targetQuery.isEmpty() || state.busy) return
        if (keywordOverride != null) state.query = targetQuery
        state.submittedQuery = targetQuery
        state.showSuggestions = false
        state.suggestLoading = false
        val updatedHistory = (listOf(targetQuery) + searchHistory.filter { !it.equals(targetQuery, ignoreCase = true) }).take(12)
        searchHistory = updatedHistory
        scope.launch(Dispatchers.IO) { writeSearchHistory(historyFile, updatedHistory) }
        focusManager.clearFocus()

        state.busy = true
        state.status = ""
        state.searchPage = 1
        state.searchHasMore = false
        state.searchLoadingMore = false
        scope.launch {
            try {
                val pageData = withContext(Dispatchers.IO) { client.searchAllPage(targetQuery, 1L) }
                val found = pageData.results
                state.results = found
                state.searchPage = 1
                state.searchHasMore = pageData.hasMore
                resultListState.scrollToItem(0)
                if (found.tracks.isEmpty() && found.artists.isEmpty() &&
                    found.albums.isEmpty() && found.playlists.isEmpty()
                ) {
                    state.status = "没有搜索到相关内容（部分曲库需要登录后检索）"
                }
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                state.busy = false
            }
        }
    }

    fun loadMoreSearch() {
        val keyword = state.submittedQuery.trim()
        val existing = state.results ?: return
        if (keyword.isEmpty() || state.busy || state.searchLoadingMore || !state.searchHasMore) return
        val nextPage = state.searchPage + 1
        state.searchLoadingMore = true
        scope.launch {
            try {
                val pageData = withContext(Dispatchers.IO) {
                    client.searchAllPage(keyword, nextPage.toLong())
                }
                if (state.submittedQuery.trim() != keyword) return@launch
                val (nextTracks, addedTracks) = appendUniqueById(existing.tracks, pageData.results.tracks) { it.id }
                val (nextPlaylists, addedPlaylists) = appendUniqueById(existing.playlists, pageData.results.playlists) { it.id }
                val (nextArtists, addedArtists) = appendUniqueById(existing.artists, pageData.results.artists) { it.id }
                val (nextAlbums, addedAlbums) = appendUniqueById(existing.albums, pageData.results.albums) { it.id }
                val (nextTopArtists, _) = appendUniqueById(existing.topArtists, pageData.results.topArtists) { it.id }
                val addedAny = (addedTracks + addedPlaylists + addedArtists + addedAlbums) > 0
                state.results = SearchResults(
                    topArtists = nextTopArtists,
                    tracks = nextTracks,
                    playlists = nextPlaylists,
                    artists = nextArtists,
                    albums = nextAlbums,
                )
                state.searchPage = nextPage
                state.searchHasMore = pageData.hasMore && addedAny
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                state.searchLoadingMore = false
            }
        }
    }

    // 输入关键词变化后防抖请求官方实时联想接口，切词自动取消上一次未完成请求。
    LaunchedEffect(state.query) {
        val trimmed = state.query.trim()
        if (trimmed.isEmpty()) {
            state.suggestions = emptyList()
            state.suggestLoading = false
            state.showSuggestions = false
            return@LaunchedEffect
        }
        if (state.results != null && trimmed == state.submittedQuery) {
            state.suggestLoading = false
            return@LaunchedEffect
        }
        state.suggestLoading = true
        delay(220L)
        try {
            val fetched = withContext(Dispatchers.IO) { client.searchSuggest(trimmed) }
            if (state.query.trim() == trimmed) {
                state.suggestions = fetched
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 实时联想属于辅助提示，网络或瞬时失败时静默降级为直达搜索与本地历史匹配。
            if (state.query.trim() == trimmed) {
                state.suggestions = emptyList()
            }
        } finally {
            if (state.query.trim() == trimmed) {
                state.suggestLoading = false
            }
        }
    }

    val trimmedQuery = state.query.trim()
    val editingSuggestions = state.results != null && state.showSuggestions && trimmedQuery.isNotEmpty()

    BackHandler(enabled = state.detail != null || editingSuggestions || onBack != null) {
        when {
            state.detail != null -> state.detail = null
            editingSuggestions -> {
                state.showSuggestions = false
                focusManager.clearFocus()
            }
            else -> onBack?.invoke()
        }
    }

    LaunchedEffect(state.detail) {
        val target = state.detail ?: return@LaunchedEffect
        state.detailTracks = emptyList()
        state.detailError = ""
        state.detailCursor = ""
        state.detailHasMore = false
        state.detailLoadingMore = false
        state.detailLoading = true
        try {
            withContext(Dispatchers.IO) {
                when (target) {
                    is SearchDetail.Playlist -> {
                        state.detailTracks = client.playlistTracks(target.item.id)
                    }
                    is SearchDetail.Album -> {
                        state.detailTracks = client.albumTracks(target.item.id)
                    }
                    is SearchDetail.Artist -> {
                        val page = client.artistTracksPage(target.item.id, "", 50L)
                        val (merged, nextCursor, hasMore) = appendTracksPage(emptyList(), page, "")
                        state.detailTracks = merged
                        state.detailCursor = nextCursor
                        state.detailHasMore = hasMore
                    }
                }
            }
        } catch (e: SodaException) {
            state.detailError = e.readable()
        } finally {
            state.detailLoading = false
        }
    }

    fun loadMoreArtistTracks() {
        val target = state.detail as? SearchDetail.Artist ?: return
        if (state.detailLoading || state.detailLoadingMore || !state.detailHasMore) return
        val cursor = state.detailCursor
        state.detailLoadingMore = true
        scope.launch {
            try {
                val page = withContext(Dispatchers.IO) {
                    client.artistTracksPage(target.item.id, cursor, 50L)
                }
                if ((state.detail as? SearchDetail.Artist)?.item?.id != target.item.id) return@launch
                val (merged, nextCursor, hasMore) = appendTracksPage(state.detailTracks, page, cursor)
                state.detailTracks = merged
                state.detailCursor = nextCursor
                state.detailHasMore = hasMore
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                state.detailLoadingMore = false
            }
        }
    }

    val effectiveBottomInset = if (bottomInset > 0.dp) bottomInset else 24.dp

    AnimatedContent(
        targetState = state.detail,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .then(if (onBack != null) Modifier.navigationBarsPadding() else Modifier),
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(200)))
                    .togetherWith(slideOutHorizontally(tween(220)) { -it / 6 } + fadeOut(tween(150)))
            } else {
                (slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { -it / 5 } + fadeIn(tween(200)))
                    .togetherWith(slideOutHorizontally(tween(220)) { it / 3 } + fadeOut(tween(150)))
            }
        },
        label = "search_detail_transition",
    ) { opened ->
        if (opened != null) {
            SearchDetailPage(
                detail = opened,
                tracks = state.detailTracks,
                loading = state.detailLoading,
                error = state.detailError,
                onBack = { state.detail = null },
                onPlayAll = { if (state.detailTracks.isNotEmpty()) onPlay(state.detailTracks, 0) },
                onPlay = { index -> onPlay(state.detailTracks, index) },
                currentTrackId = currentTrackId,
                isPlaying = isPlaying,
                onAddTrackToPlaylist = onAddTrackToPlaylist,
                hasMore = opened is SearchDetail.Artist && state.detailHasMore,
                loadingMore = state.detailLoadingMore,
                onLoadMore = if (opened is SearchDetail.Artist) {
                    { loadMoreArtistTracks() }
                } else {
                    null
                },
                applySystemBars = false,
                bottomInset = effectiveBottomInset,
            )
            return@AnimatedContent
        }

        val hasResults = state.results != null
        val isScrolled = if (hasResults) {
            resultListState.firstVisibleItemIndex > 0 || resultListState.firstVisibleItemScrollOffset > 16
        } else {
            landingScrollState.value > 16
        }

        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                // 1. 统一冻结顶部标题与搜索区域：与其他 Tab 保持一致，避免滑动突然抽跳
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    ScreenHeader("搜索", onBack = onBack)

                    SearchInputPill(
                        query = state.query,
                        focused = searchFocused,
                        busy = state.busy,
                        onFocusChanged = { isFocused ->
                            searchFocused = isFocused
                            if (isFocused && state.results != null && state.query.trim().isNotEmpty() &&
                                state.query.trim() != state.submittedQuery
                            ) {
                                state.showSuggestions = true
                            }
                        },
                        onQueryChange = { next ->
                            state.query = next
                            val nextTrimmed = next.trim()
                            if (nextTrimmed.isEmpty()) {
                                state.results = null
                                state.submittedQuery = ""
                                state.searchPage = 1
                                state.searchHasMore = false
                                state.searchLoadingMore = false
                                state.suggestions = emptyList()
                                state.suggestLoading = false
                                state.showSuggestions = false
                            } else {
                                state.showSuggestions = true
                            }
                        },
                        onClear = {
                            state.query = ""
                            state.submittedQuery = ""
                            state.results = null
                            state.searchPage = 1
                            state.searchHasMore = false
                            state.searchLoadingMore = false
                            state.suggestions = emptyList()
                            state.suggestLoading = false
                            state.showSuggestions = false
                        },
                        onSubmit = { search() },
                    )

                    // 2. 仅在存在搜索结果且未处于重新输入联想态时展示滑动分类指示器
                    AnimatedVisibility(
                        visible = state.results != null && !editingSuggestions,
                        enter = expandVertically(tween(220)) + fadeIn(tween(200)),
                        exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
                    ) {
                        val found = state.results
                        if (found != null) {
                            SearchCategoryTabBar(
                                selectedTab = state.tab,
                                results = found,
                                onSelectTab = { state.tab = it },
                                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(if (state.results != null && !editingSuggestions) 4.dp else 8.dp))
                }

                if (isScrolled && !editingSuggestions) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f),
                    )
                }

                // 3. 主体内容区：加载骨架 / 结果页编辑实时联想 / 丰富起始页 / 分层结果岛屿
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        editingSuggestions -> SearchSuggestionsPanel(
                            query = trimmedQuery,
                            searchHistory = searchHistory,
                            suggestions = state.suggestions,
                            suggestLoading = state.suggestLoading,
                            bottomInset = effectiveBottomInset,
                            onQuerySearch = { keyword -> search(keyword) },
                            onFillQuery = { keyword ->
                                state.query = keyword
                                state.showSuggestions = true
                            },
                        )
                        state.busy && state.results == null -> SearchLoadingSkeleton(
                            bottomInset = effectiveBottomInset,
                        )
                        state.results == null -> SearchLandingContent(
                            query = state.query,
                            searchHistory = searchHistory,
                            hotWords = state.hotWords,
                            suggestions = state.suggestions,
                            suggestLoading = state.suggestLoading,
                            scenes = scenes,
                            scrollState = landingScrollState,
                            bottomInset = effectiveBottomInset,
                            onQuerySearch = { keyword -> search(keyword) },
                            onFillQuery = { keyword ->
                                state.query = keyword
                                state.showSuggestions = true
                            },
                            onClearHistory = {
                                searchHistory = emptyList()
                                scope.launch(Dispatchers.IO) { writeSearchHistory(historyFile, emptyList()) }
                            },
                            onRemoveHistory = { keyword ->
                                val next = searchHistory.filterNot { it == keyword }
                                searchHistory = next
                                scope.launch(Dispatchers.IO) { writeSearchHistory(historyFile, next) }
                            },
                            onSelectScene = onSelectScene,
                            onOpenRadio = onOpenRadio,
                        )
                        else -> SearchResultsContent(
                            found = state.results!!,
                            tab = state.tab,
                            busy = state.busy,
                            hasMore = state.searchHasMore,
                            loadingMore = state.searchLoadingMore,
                            onLoadMore = { loadMoreSearch() },
                            listState = resultListState,
                            bottomInset = effectiveBottomInset,
                            currentTrackId = currentTrackId,
                            isPlaying = isPlaying,
                            onAddTrackToPlaylist = onAddTrackToPlaylist,
                            onSelectTab = { state.tab = it },
                            onOpenDetail = { state.detail = it },
                            onPlay = onPlay,
                        )
                    }
                }
            }

            FloatingStatusPill(
                message = state.status,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (bottomInset > 0.dp) bottomInset + 8.dp else 16.dp),
            )
        }
    }
}

/** 胶囊搜索输入框：支持清除按钮 + 直达“搜索”按钮 + 内嵌请求态指示。 */
@Composable
private fun SearchInputPill(
    query: String,
    focused: Boolean,
    busy: Boolean,
    onFocusChanged: (Boolean) -> Unit,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val borderColor = if (focused) {
        primary.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (focused) 0.72f else 0.56f))
            .border(
                width = if (focused) 1.2.dp else 0.8.dp,
                color = borderColor,
                shape = RoundedCornerShape(22.dp),
            )
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = if (focused) primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (query.isEmpty()) {
                Text(
                    text = "搜索歌曲、歌手、专辑或歌单",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChanged(it.isFocused) },
            )
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClear),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "清除",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(primary)
                    .bounceClick(enabled = !busy, scaleDown = 0.94f, onClick = onSubmit)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp),
                    )
                } else {
                    Text(
                        text = "搜索",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
    }
}

/** 分段滑动分类栏：对齐 Miuix TabRow 的平滑胶囊滑动指示器与计数角标。 */
@Composable
private fun SearchCategoryTabBar(
    selectedTab: SearchTab,
    results: SearchResults,
    onSelectTab: (SearchTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = SearchTab.entries
    val selectedIdx = tabs.indexOf(selectedTab).coerceAtLeast(0)
    val primary = MaterialTheme.colorScheme.primary
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDark) 0.36f else 0.48f),
            )
            .border(
                0.8.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.42f else 0.32f),
                RoundedCornerShape(18.dp),
            )
            .padding(3.dp),
    ) {
        val slotWidth = maxWidth / tabs.size
        val indicatorOffset by animateDpAsState(
            targetValue = slotWidth * selectedIdx,
            animationSpec = spring(
                dampingRatio = 0.72f,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "search_tab_indicator",
        )

        val indicatorColor = if (isDark) {
            primary.copy(alpha = 0.24f)
        } else {
            MaterialTheme.colorScheme.surface
        }
        val indicatorBorder = if (isDark) {
            primary.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
        }

        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(slotWidth)
                .height(34.dp)
                .then(
                    if (isDark) {
                        Modifier
                    } else {
                        Modifier.shadow(2.dp, RoundedCornerShape(15.dp), spotColor = primary.copy(alpha = 0.25f))
                    },
                )
                .clip(RoundedCornerShape(15.dp))
                .background(indicatorColor)
                .border(0.9.dp, indicatorBorder, RoundedCornerShape(15.dp)),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val selected = tab == selectedTab
                val count = when (tab) {
                    SearchTab.All -> null
                    SearchTab.Tracks -> results.tracks.size
                    SearchTab.Playlists -> results.playlists.size
                    SearchTab.Artists -> results.artists.size
                    SearchTab.Albums -> results.albums.size
                }
                val label = if (count != null && count > 0) "${tab.label} $count" else tab.label
                val activeTextColor = if (isDark) lerp(primary, Color.White, 0.28f) else primary
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(15.dp))
                        .clickable { onSelectTab(tab) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            fontSize = 11.5.sp,
                        ),
                        color = if (selected) activeTextColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 结果页编辑状态下的全屏实时联想列表容器。 */
@Composable
private fun SearchSuggestionsPanel(
    query: String,
    searchHistory: List<String>,
    suggestions: List<SearchSuggestion>,
    suggestLoading: Boolean,
    bottomInset: Dp,
    onQuerySearch: (String) -> Unit,
    onFillQuery: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = bottomInset + 12.dp),
    ) {
        SearchSuggestionCard(
            trimmedQuery = query,
            searchHistory = searchHistory,
            suggestions = suggestions,
            suggestLoading = suggestLoading,
            onQuerySearch = onQuerySearch,
            onFillQuery = onFillQuery,
        )
    }
}

/** 实时搜索联想岛屿卡片：直达搜索入口 + 本地历史命中 + 官方 `/luna/pc/sug` 联想词列表。 */
@Composable
private fun SearchSuggestionCard(
    trimmedQuery: String,
    searchHistory: List<String>,
    suggestions: List<SearchSuggestion>,
    suggestLoading: Boolean,
    onQuerySearch: (String) -> Unit,
    onFillQuery: (String) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val highlightColor = if (isDark) lerp(primary, Color.White, 0.24f) else primary

    val matchedHistory = remember(trimmedQuery, searchHistory) {
        searchHistory
            .filter { it.contains(trimmedQuery, ignoreCase = true) }
            .take(3)
    }
    val dedupSuggestions = remember(matchedHistory, suggestions) {
        val historySet = matchedHistory.mapTo(HashSet()) { it.lowercase() }
        suggestions.filter { it.text.lowercase() !in historySet }
    }

    IslandCard(contentPadding = PaddingValues(6.dp)) {
        // 1. 直达搜索首行
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { onQuerySearch(trimmedQuery) }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = "搜索 “$trimmedQuery”",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = highlightColor,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (suggestLoading) {
                CircularProgressIndicator(
                    strokeWidth = 1.8.dp,
                    color = primary.copy(alpha = 0.75f),
                    modifier = Modifier.size(15.dp),
                )
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // 2. 命中的本地历史搜索
        matchedHistory.forEach { hit ->
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
            )
            SearchSuggestionRow(
                text = hit,
                query = trimmedQuery,
                contentType = "history",
                tagLabel = "历史",
                highlightColor = highlightColor,
                isDark = isDark,
                onClick = { onQuerySearch(hit) },
                onFill = { onFillQuery(hit) },
            )
        }

        // 3. 官方实时联想建议
        dedupSuggestions.forEach { item ->
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
            )
            SearchSuggestionRow(
                text = item.text,
                query = trimmedQuery,
                contentType = item.contentType,
                tagLabel = suggestionTypeLabel(item.contentType),
                highlightColor = highlightColor,
                isDark = isDark,
                onClick = { onQuerySearch(item.text) },
                onFill = { onFillQuery(item.text) },
            )
        }
    }
}

@Composable
private fun SearchSuggestionRow(
    text: String,
    query: String,
    contentType: String,
    tagLabel: String?,
    highlightColor: Color,
    isDark: Boolean,
    onClick: () -> Unit,
    onFill: () -> Unit,
) {
    val iconRes = when (contentType) {
        "track", "album" -> R.drawable.ic_music_note
        "artist" -> R.drawable.ic_headphones
        "playlist" -> R.drawable.ic_discover
        else -> null
    }
    val annotated = remember(text, query, highlightColor) {
        buildHighlightedSuggestion(text, query, highlightColor)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.size(17.dp),
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = annotated,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!tagLabel.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            val tagBg = if (isDark) {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
            }
            Text(
                text = tagLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(tagBg)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                maxLines = 1,
            )
        }
        if (!text.equals(query, ignoreCase = true)) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onFill)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "↖",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
        }
    }
}

private fun suggestionTypeLabel(contentType: String): String? = when (contentType) {
    "track" -> "单曲"
    "artist" -> "歌手"
    "playlist" -> "歌单"
    "album" -> "专辑"
    else -> null
}

private fun buildHighlightedSuggestion(
    text: String,
    query: String,
    highlightColor: Color,
): AnnotatedString = buildAnnotatedString {
    if (query.isEmpty()) {
        append(text)
        return@buildAnnotatedString
    }
    var cursor = 0
    while (cursor < text.length) {
        val idx = text.indexOf(query, startIndex = cursor, ignoreCase = true)
        if (idx < 0) {
            append(text.substring(cursor))
            break
        }
        if (idx > cursor) {
            append(text.substring(cursor, idx))
        }
        val endIdx = (idx + query.length).coerceAtMost(text.length)
        withStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.SemiBold)) {
            append(text.substring(idx, endIdx))
        }
        cursor = endIdx
    }
}

/** 搜索起始发现页：输入即联想 + 最近搜索 + 探索曲风词条 + 官方场景直达/电台入口。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchLandingContent(
    query: String,
    searchHistory: List<String>,
    hotWords: List<HotSearchWord>,
    suggestions: List<SearchSuggestion>,
    suggestLoading: Boolean,
    scenes: List<Scene>,
    scrollState: androidx.compose.foundation.ScrollState,
    bottomInset: Dp,
    onQuerySearch: (String) -> Unit,
    onFillQuery: (String) -> Unit,
    onClearHistory: () -> Unit,
    onRemoveHistory: (String) -> Unit,
    onSelectScene: ((Scene) -> Unit)?,
    onOpenRadio: (() -> Unit)?,
) {
    val trimmedQuery = query.trim()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (historyChipBg, historyChipBorder) = neutralChipColors(isDark)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp)
            .padding(bottom = bottomInset + 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. 输入联想区：用户输入时即时提供“直达搜索 + 本地历史 + 官方实时联想”
        if (trimmedQuery.isNotEmpty()) {
            SearchSuggestionCard(
                trimmedQuery = trimmedQuery,
                searchHistory = searchHistory,
                suggestions = suggestions,
                suggestLoading = suggestLoading,
                onQuerySearch = onQuerySearch,
                onFillQuery = onFillQuery,
            )
        }

        // 2. 最近搜索记录岛屿卡片
        if (searchHistory.isNotEmpty()) {
            Column {
                SectionLabel(
                    title = "最近搜索",
                    subtitle = "清空",
                    onSubtitleClick = onClearHistory,
                )
                IslandCard(contentPadding = PaddingValues(14.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        searchHistory.forEach { keyword ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(historyChipBg)
                                    .border(
                                        if (isDark) 0.9.dp else 0.8.dp,
                                        historyChipBorder,
                                        RoundedCornerShape(16.dp),
                                    )
                                    .bounceClick(scaleDown = 0.95f) { onQuerySearch(keyword) }
                                    .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = keyword,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "移除",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable { onRemoveHistory(keyword) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2.5 官方热门搜索（来自 /luna/suggest-words/default）
        if (hotWords.isNotEmpty()) {
            val primary = MaterialTheme.colorScheme.primary
            Column {
                SectionLabel(title = "热门搜索", subtitle = "实时榜单")
                IslandCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        hotWords.chunked(2).forEachIndexed { rowIdx, pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                pair.forEachIndexed { colIdx, item ->
                                    val rank = rowIdx * 2 + colIdx + 1
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onQuerySearch(item.keyword) }
                                            .padding(horizontal = 6.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "$rank",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = if (rank <= 3) primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            modifier = Modifier.width(20.dp),
                                        )
                                        Text(
                                            text = item.keyword,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = if (rank <= 3) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // 3. 探索词条与灵感速搜
        Column {
            SectionLabel(title = "曲风与心情速搜")
            IslandCard(contentPadding = PaddingValues(14.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    QUICK_EXPLORE_KEYWORDS.forEach { keyword ->
                        SelectablePill(
                            label = keyword,
                            selected = false,
                            onClick = { onQuerySearch(keyword) },
                        )
                    }
                }
            }
        }

        // 4. 快捷场景电台直达（若已拉取场景则双列呈现，另保留全国 FM 免登录直达）
        val quickScenes = scenes.take(4)
        if (quickScenes.isNotEmpty() || onOpenRadio != null) {
            Column {
                SectionLabel(title = "随心频道直达")
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    quickScenes.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            pair.forEach { scene ->
                                IslandCard(
                                    modifier = Modifier.weight(1f),
                                    cornerRadius = 18.dp,
                                    contentPadding = PaddingValues(10.dp),
                                    onClick = {
                                        if (onSelectScene != null) onSelectScene(scene)
                                        else onQuerySearch(scene.text)
                                    },
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        SceneModeIconBadge(coverUrl = scene.cover)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = scene.text,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "点击立即播放",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }

                    if (onOpenRadio != null) {
                        IslandCard(
                            cornerRadius = 18.dp,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            onClick = onOpenRadio,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_radio),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = "全国 FM 广播电台",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "央广、省台及地方调频免登录直听",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    painter = painterResource(R.drawable.ic_chevron_right),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 加载中骨架占位屏：呼吸脉冲替代生硬跳动转圈。 */
@Composable
private fun SearchLoadingSkeleton(bottomInset: Dp) {
    val pulse by rememberInfiniteTransition(label = "search_skeleton").animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
        label = "skeleton_alpha",
    )
    val blockColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = pulse)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 6.dp, bottom = bottomInset),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IslandCard(contentPadding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(62.dp).clip(CircleShape).background(blockColor))
                Spacer(Modifier.width(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.width(120.dp).height(16.dp).clip(RoundedCornerShape(8.dp)).background(blockColor))
                    Box(Modifier.width(180.dp).height(12.dp).clip(RoundedCornerShape(6.dp)).background(blockColor))
                }
            }
        }
        IslandCard(contentPadding = PaddingValues(12.dp)) {
            repeat(4) { idx ->
                if (idx > 0) Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(blockColor))
                    Spacer(Modifier.width(12.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(Modifier.fillMaxWidth(0.58f).height(14.dp).clip(RoundedCornerShape(7.dp)).background(blockColor))
                        Box(Modifier.fillMaxWidth(0.36f).height(11.dp).clip(RoundedCornerShape(6.dp)).background(blockColor))
                    }
                }
            }
        }
    }
}

/** 搜索结果主体：最佳匹配焦点大卡 + IslandCard 岛屿分组呈现。 */
@Composable
private fun SearchResultsContent(
    found: SearchResults,
    tab: SearchTab,
    busy: Boolean,
    hasMore: Boolean,
    loadingMore: Boolean,
    onLoadMore: () -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState,
    bottomInset: Dp,
    currentTrackId: String?,
    isPlaying: Boolean,
    onAddTrackToPlaylist: ((Track) -> Unit)? = null,
    onSelectTab: (SearchTab) -> Unit,
    onOpenDetail: (SearchDetail) -> Unit,
    onPlay: (queue: List<Track>, index: Int) -> Unit,
) {
    val empty = found.tracks.isEmpty() && found.playlists.isEmpty() &&
        found.artists.isEmpty() && found.albums.isEmpty()
    val topIds = remember(found) { found.topArtists.mapTo(HashSet()) { it.id } }
    val restArtists = remember(found) { found.artists.filter { it.id !in topIds } }
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)

    LaunchedEffect(listState, tab, found, hasMore, loadingMore, busy) {
        if (tab == SearchTab.All || !hasMore || loadingMore || busy) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            total > 0 && last >= total - 4
        }
            .distinctUntilChanged()
            .filter { it }
            .collect { onLoadMore() }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().alpha(if (busy) 0.65f else 1f),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomInset + 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (tab) {
            SearchTab.All -> {
                if (empty) {
                    item { EmptyHint("没有找到符合关键词的结果") }
                }

                // 最佳匹配突出焦点大卡（第一位关联歌手）
                if (found.topArtists.isNotEmpty()) {
                    val primaryArtist = found.topArtists.first()
                    item(key = "spotlight:${primaryArtist.id}") {
                        Column {
                            SectionLabel(
                                title = "最佳匹配",
                                subtitle = if (found.artists.size > 1) "全部歌手 >" else null,
                                onSubtitleClick = if (found.artists.size > 1) {
                                    { onSelectTab(SearchTab.Artists) }
                                } else {
                                    null
                                },
                            )
                            TopArtistSpotlightCard(
                                artist = primaryArtist,
                                enabled = !busy,
                                onClick = { onOpenDetail(SearchDetail.Artist(primaryArtist)) },
                            )
                        }
                    }
                    val extraTop = found.topArtists.drop(1).take(PREVIEW_COUNT - 1)
                    if (extraTop.isNotEmpty()) {
                        item(key = "extra_top_artists") {
                            IslandCard(contentPadding = PaddingValues(6.dp)) {
                                extraTop.forEachIndexed { idx, artist ->
                                    if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 10.dp), color = dividerColor)
                                    ArtistRow(artist, !busy) { onOpenDetail(SearchDetail.Artist(artist)) }
                                }
                            }
                        }
                    }
                }

                if (found.tracks.isNotEmpty()) {
                    item(key = "group_tracks") {
                        Column {
                            SectionLabel(
                                title = "歌曲",
                                subtitle = "全部 ${found.tracks.size} 首 >",
                                onSubtitleClick = { onSelectTab(SearchTab.Tracks) },
                            )
                            IslandCard(contentPadding = PaddingValues(6.dp)) {
                                val preview = found.tracks.take(PREVIEW_COUNT)
                                preview.forEachIndexed { idx, track ->
                                    if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 10.dp), color = dividerColor)
                                    TrackRow(
                                        track = track,
                                        enabled = !busy,
                                        isCurrent = track.id == currentTrackId,
                                        isPlaying = isPlaying,
                                        onAddToPlaylist = onAddTrackToPlaylist,
                                        onClick = { onPlay(found.tracks, idx) },
                                    )
                                }
                            }
                        }
                    }
                }

                if (found.playlists.isNotEmpty()) {
                    item(key = "group_playlists") {
                        Column {
                            SectionLabel(
                                title = "歌单",
                                subtitle = "全部 ${found.playlists.size} 个 >",
                                onSubtitleClick = { onSelectTab(SearchTab.Playlists) },
                            )
                            IslandCard(contentPadding = PaddingValues(6.dp)) {
                                val preview = found.playlists.take(PREVIEW_COUNT)
                                preview.forEachIndexed { idx, playlist ->
                                    if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 10.dp), color = dividerColor)
                                    PlaylistRow(playlist, !busy) { onOpenDetail(SearchDetail.Playlist(playlist)) }
                                }
                            }
                        }
                    }
                }

                if (restArtists.isNotEmpty()) {
                    item(key = "group_artists") {
                        Column {
                            SectionLabel(
                                title = "歌手",
                                subtitle = "全部 ${found.artists.size} 位 >",
                                onSubtitleClick = { onSelectTab(SearchTab.Artists) },
                            )
                            IslandCard(contentPadding = PaddingValues(6.dp)) {
                                val preview = restArtists.take(PREVIEW_COUNT)
                                preview.forEachIndexed { idx, artist ->
                                    if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 10.dp), color = dividerColor)
                                    ArtistRow(artist, !busy) { onOpenDetail(SearchDetail.Artist(artist)) }
                                }
                            }
                        }
                    }
                }

                if (found.albums.isNotEmpty()) {
                    item(key = "group_albums") {
                        Column {
                            SectionLabel(
                                title = "专辑",
                                subtitle = "全部 ${found.albums.size} 张 >",
                                onSubtitleClick = { onSelectTab(SearchTab.Albums) },
                            )
                            IslandCard(contentPadding = PaddingValues(6.dp)) {
                                val preview = found.albums.take(PREVIEW_COUNT)
                                preview.forEachIndexed { idx, album ->
                                    if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 10.dp), color = dividerColor)
                                    AlbumRow(album, !busy) { onOpenDetail(SearchDetail.Album(album)) }
                                }
                            }
                        }
                    }
                }
            }

            SearchTab.Tracks -> {
                if (found.tracks.isEmpty()) {
                    item { EmptyHint("没有找到相关歌曲") }
                } else {
                    itemsIndexed(
                        found.tracks,
                        key = { _, track -> "t:${track.id}" },
                    ) { index, track ->
                        IslandCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(2.dp),
                        ) {
                            TrackRow(
                                track = track,
                                enabled = !busy,
                                index = index,
                                isCurrent = track.id == currentTrackId,
                                isPlaying = isPlaying,
                                onAddToPlaylist = onAddTrackToPlaylist,
                                onClick = { onPlay(found.tracks, index) },
                            )
                        }
                    }
                }
            }

            SearchTab.Playlists -> {
                if (found.playlists.isEmpty()) {
                    item { EmptyHint("没有找到相关歌单") }
                } else {
                    itemsIndexed(
                        found.playlists,
                        key = { _, item -> "p:${item.id}" },
                    ) { _, item ->
                        IslandCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(2.dp),
                        ) {
                            PlaylistRow(item, !busy) { onOpenDetail(SearchDetail.Playlist(item)) }
                        }
                    }
                }
            }

            SearchTab.Artists -> {
                if (found.artists.isEmpty()) {
                    item { EmptyHint("没有找到相关音乐人") }
                } else {
                    itemsIndexed(
                        found.artists,
                        key = { _, item -> "a:${item.id}" },
                    ) { _, item ->
                        IslandCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(2.dp),
                        ) {
                            ArtistRow(item, !busy) { onOpenDetail(SearchDetail.Artist(item)) }
                        }
                    }
                }
            }

            SearchTab.Albums -> {
                if (found.albums.isEmpty()) {
                    item { EmptyHint("没有找到相关专辑") }
                } else {
                    itemsIndexed(
                        found.albums,
                        key = { _, item -> "b:${item.id}" },
                    ) { _, item ->
                        IslandCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(2.dp),
                        ) {
                            AlbumRow(item, !busy) { onOpenDetail(SearchDetail.Album(item)) }
                        }
                    }
                }
            }
        }
        if (tab != SearchTab.All && loadingMore) {
            item(key = "__search_loading_more") {
                PaginationLoadingRow("正在加载更多结果…")
            }
        }
    }
}

/** 最佳匹配歌手焦点大卡：突出主头像、粉丝与作品胶囊以及导引指示。 */
@Composable
private fun TopArtistSpotlightCard(
    artist: ArtistSummary,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val badgeColors = rememberAdaptiveBadgeColors(primary)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        primary.copy(alpha = 0.14f),
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    ),
                ),
            )
            .border(
                0.8.dp,
                primary.copy(alpha = 0.28f),
                RoundedCornerShape(22.dp),
            )
            .bounceClick(enabled = enabled, scaleDown = 0.98f, onClick = onClick)
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = artist.avatar,
                contentDescription = null,
                modifier = Modifier
                    .size(62.dp)
                    .shadow(6.dp, CircleShape, spotColor = primary.copy(alpha = 0.35f))
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentScale = ContentScale.Crop,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = artist.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeColors.container)
                            .border(0.7.dp, badgeColors.border, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = "歌手",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = badgeColors.content,
                        )
                    }
                }
                Text(
                    text = "${formatCount(artist.followerCount)}人关注 · ${artist.trackCount} 首歌曲",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun EmptyHint(text: String) {
    IslandCard(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 28.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.size(34.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun TrackRow(
    track: Track,
    enabled: Boolean,
    index: Int? = null,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    onAddToPlaylist: ((Track) -> Unit)? = null,
    extraMenuLabel: String? = null,
    onExtraMenuAction: ((Track) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val rowBg = if (isCurrent) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
    } else {
        Color.Transparent
    }
    val vipColors = rememberAdaptiveBadgeColors(Color(0xFFFFB300))
    val cachedColors = rememberAdaptiveBadgeColors(MaterialTheme.colorScheme.primary)
    val isCached = CachedAudio.isCached(track.id)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Box(
                modifier = Modifier.width(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isCurrent) {
                    PlayingBars(active = isPlaying)
                } else {
                    Text(
                        text = "${index + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
        }
        AsyncImage(
            model = track.cover,
            contentDescription = null,
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentScale = ContentScale.Crop,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = track.name,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = 15.sp,
                ),
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 3.dp),
            ) {
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (track.vip) {
                    Spacer(Modifier.width(5.dp))
                    MiniInlineBadge(text = "VIP", colors = vipColors)
                }
                if (isCached) {
                    Spacer(Modifier.width(5.dp))
                    MiniInlineBadge(text = "缓存", colors = cachedColors)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatDuration(track.duration * 1000),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            var menuOpen by remember { mutableStateOf(false) }
            val liked = LikedTracks.isLiked(track.id)
            val downloading = TrackDownloader.isDownloading(track.id)
            val downloaded = TrackDownloader.isDownloaded(track.id)
            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(36.dp),
                ) {
                    if (downloading) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "更多操作",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    shape = RoundedCornerShape(16.dp),
                ) {
                    DropdownMenuItem(
                        text = { Text(if (liked) "取消喜欢" else "喜欢歌曲") },
                        leadingIcon = {
                            Icon(
                                imageVector = if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = null,
                                tint = if (liked) Color(0xFFE53935) else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            menuOpen = false
                            LikedTracks.toggle(track)
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                when {
                                    downloading -> "正在下载…"
                                    downloaded -> "重新下载（当前音质）"
                                    else -> "下载歌曲"
                                },
                            )
                        },
                        leadingIcon = {
                            if (downloaded) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            } else {
                                Icon(
                                    painter = painterResource(R.drawable.ic_download),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        },
                        enabled = !downloading,
                        onClick = {
                            menuOpen = false
                            if (!downloading) {
                                TrackDownloader.download(track, force = downloaded)
                            }
                        },
                    )
                    if (onAddToPlaylist != null) {
                        DropdownMenuItem(
                            text = { Text("添加到歌单") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = {
                                menuOpen = false
                                onAddToPlaylist(track)
                            },
                        )
                    }
                    if (!extraMenuLabel.isNullOrBlank() && onExtraMenuAction != null) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = extraMenuLabel,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = {
                                menuOpen = false
                                onExtraMenuAction(track)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniInlineBadge(text: String, colors: BadgeColors) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(colors.container)
            .border(0.6.dp, colors.border, RoundedCornerShape(5.dp))
            .padding(horizontal = 4.dp, vertical = 0.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = colors.content,
            maxLines = 1,
        )
    }
}

@Composable
internal fun PlaylistRow(item: PlaylistSummary, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.name.contains("我喜欢的音乐")) {
            LikedIcon()
        } else {
            PlaylistCoverArt(
                coverUrl = item.cover,
                contentDescription = item.name,
                shape = RoundedCornerShape(12.dp),
                iconSize = 22.dp,
                modifier = Modifier.size(48.dp),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = buildString {
                if (item.creator.isNotBlank()) append(item.creator).append(" · ")
                append("${item.trackCount} 首")
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ArtistRow(item: ArtistSummary, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = item.avatar,
            contentDescription = null,
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentScale = ContentScale.Crop,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${formatCount(item.followerCount)}人关注 · ${item.trackCount}首歌",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun AlbumRow(item: AlbumSummary, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = item.cover,
            contentDescription = null,
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentScale = ContentScale.Crop,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    if (item.artist.isNotBlank()) append(item.artist).append(" · ")
                    append("${item.trackCount} 首")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 音乐人 / 专辑 / 歌单详情：沉浸式头图卡片 + 流光播放胶囊 + 曲目列表。 */
@Composable
internal fun SearchDetailPage(
    detail: SearchDetail,
    tracks: List<Track>,
    loading: Boolean,
    error: String,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onPlay: (Int) -> Unit,
    currentTrackId: String? = null,
    isPlaying: Boolean = false,
    subtitleOverride: String? = null,
    headerTitle: String = "详情",
    headerActions: @Composable RowScope.() -> Unit = {},
    emptyHint: String = "没有可播放的曲目",
    showDownloadAll: Boolean = true,
    onAddTrackToPlaylist: ((Track) -> Unit)? = null,
    extraTrackMenuLabel: String? = null,
    onExtraTrackMenuAction: ((Track) -> Unit)? = null,
    hasMore: Boolean = false,
    loadingMore: Boolean = false,
    onLoadMore: (() -> Unit)? = null,
    applySystemBars: Boolean = true,
    bottomInset: androidx.compose.ui.unit.Dp = 24.dp,
) {
    val primary = MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .fillMaxSize()
            .then(
                if (applySystemBars) {
                    Modifier.statusBarsPadding().navigationBarsPadding()
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp),
    ) {
        ScreenHeader(
            title = headerTitle,
            onBack = onBack,
            actions = headerActions,
        )

        // 沉浸式头部卡片
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            primary.copy(alpha = 0.14f),
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        ),
                    ),
                )
                .border(
                    0.8.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    RoundedCornerShape(22.dp),
                )
                .padding(14.dp),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val coverShape = if (detail.circular) CircleShape else RoundedCornerShape(16.dp)
                    PlaylistCoverArt(
                        coverUrl = detail.cover,
                        contentDescription = detail.title,
                        shape = coverShape,
                        iconSize = 36.dp,
                        modifier = Modifier
                            .size(92.dp)
                            .shadow(8.dp, coverShape, spotColor = primary.copy(alpha = 0.35f)),
                    )
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(
                            text = detail.title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val shownSubtitle = subtitleOverride ?: detail.subtitle
                        if (shownSubtitle.isNotBlank()) {
                            Text(
                                text = shownSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // 播放全部 + 全部下载 双操作胶囊栏
                val canPlay = tracks.isNotEmpty() && !loading
                val batchBusy = TrackDownloader.batchBusy
                val allDownloaded = tracks.isNotEmpty() && tracks.all { TrackDownloader.isDownloaded(it.id) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .shadow(
                                elevation = if (canPlay) 4.dp else 0.dp,
                                shape = RoundedCornerShape(16.dp),
                                spotColor = primary.copy(alpha = 0.45f),
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (canPlay) primary else MaterialTheme.colorScheme.surfaceVariant,
                            )
                            .bounceClick(enabled = canPlay, scaleDown = 0.97f, onClick = onPlayAll)
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_play),
                                contentDescription = null,
                                tint = if (canPlay) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (tracks.isNotEmpty()) "播放全部 (${tracks.size}首)" else "播放全部",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (canPlay) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (showDownloadAll && tracks.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                                .border(
                                    0.8.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    RoundedCornerShape(16.dp),
                                )
                                .bounceClick(
                                    enabled = canPlay && !batchBusy && !allDownloaded,
                                    scaleDown = 0.95f,
                                ) {
                                    TrackDownloader.downloadAll(tracks)
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (batchBusy) {
                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                } else if (allDownloaded) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = primary,
                                        modifier = Modifier.size(17.dp),
                                    )
                                } else {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_download),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = when {
                                        batchBusy -> "下载中"
                                        allDownloaded -> "已下载"
                                        else -> "下载"
                                    },
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                    color = if (allDownloaded) primary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        when {
            loading -> Box(
                Modifier.fillMaxWidth().padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp)
            }
            error.isNotEmpty() -> Text(
                error,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            tracks.isEmpty() -> EmptyHint(emptyHint)
            else -> {
                val detailListState = rememberLazyListState()
                LaunchedEffect(detailListState, tracks.size, hasMore, loadingMore, onLoadMore) {
                    if (!hasMore || loadingMore || onLoadMore == null) return@LaunchedEffect
                    snapshotFlow {
                        val info = detailListState.layoutInfo
                        val total = info.totalItemsCount
                        val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                        total > 0 && last >= total - 5
                    }
                        .distinctUntilChanged()
                        .filter { it }
                        .collect { onLoadMore() }
                }
                LazyColumn(
                    state = detailListState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = bottomInset),
                ) {
                    itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                        TrackRow(
                            track = track,
                            enabled = true,
                            index = index,
                            isCurrent = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            onAddToPlaylist = onAddTrackToPlaylist,
                            extraMenuLabel = extraTrackMenuLabel,
                            onExtraMenuAction = onExtraTrackMenuAction,
                            onClick = { onPlay(index) },
                        )
                    }
                    if (loadingMore) {
                        item(key = "__detail_loading_more") {
                            PaginationLoadingRow("正在加载更多曲目…")
                        }
                    }
                }
            }
        }
    }
}

internal fun <T> appendUniqueById(
    existing: List<T>,
    incoming: List<T>,
    idSelector: (T) -> String,
): Pair<List<T>, Int> {
    if (incoming.isEmpty()) return existing to 0
    val seen = existing.mapTo(HashSet(existing.size)) { idSelector(it) }
    val fresh = incoming.filter { seen.add(idSelector(it)) }
    return if (fresh.isEmpty()) existing to 0 else (existing + fresh) to fresh.size
}

internal fun appendTracksPage(
    existing: List<Track>,
    page: TracksPage,
    currentCursor: String,
): Triple<List<Track>, String, Boolean> {
    val (merged, added) = appendUniqueById(existing, page.tracks) { it.id }
    val nextCursor = page.nextCursor
    val canContinue = page.hasMore && added > 0 && nextCursor.isNotEmpty() && nextCursor != currentCursor
    return Triple(merged, nextCursor, canContinue)
}

@Composable
private fun PaginationLoadingRow(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 首页点击歌名（跳所属专辑）或点击歌手名（跳歌手页）的直达详情页：
 * 自动检索并匹配对应专辑/歌手并加载全部曲目。
 */
@Composable
internal fun TrackLinkDetailScreen(
    client: SodaClient,
    track: Track,
    lookupAlbum: Boolean,
    onBack: () -> Unit,
    onPlay: (queue: List<Track>, index: Int) -> Unit,
) {
    BackHandler(onBack = onBack)

    var detail by remember(track.id, lookupAlbum) {
        mutableStateOf<SearchDetail>(
            if (lookupAlbum) {
                SearchDetail.Album(
                    AlbumSummary(
                        id = "",
                        name = track.album.ifBlank { track.name },
                        artist = track.artist,
                        cover = track.cover,
                        trackCount = 0,
                    ),
                )
            } else {
                val primaryArtist = track.artist.split('/', '、', ',', '&')
                    .firstOrNull()?.trim().orEmpty().ifBlank { track.artist }
                SearchDetail.Artist(
                    ArtistSummary(
                        id = "",
                        name = primaryArtist,
                        avatar = track.cover,
                        followerCount = 0,
                        trackCount = 0,
                    ),
                )
            },
        )
    }
    var tracks by remember(track.id, lookupAlbum) { mutableStateOf<List<Track>>(emptyList()) }
    var loading by remember(track.id, lookupAlbum) { mutableStateOf(true) }
    var error by remember(track.id, lookupAlbum) { mutableStateOf("") }
    var matchedArtistId by remember(track.id, lookupAlbum) { mutableStateOf("") }
    var nextCursor by remember(track.id, lookupAlbum) { mutableStateOf("") }
    var hasMore by remember(track.id, lookupAlbum) { mutableStateOf(false) }
    var loadingMore by remember(track.id, lookupAlbum) { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(3_000)
            toast = ""
        }
    }
    LaunchedEffect(Unit) {
        TrackDownloader.events.collect { toast = it }
    }

    LaunchedEffect(track.id, lookupAlbum) {
        loading = true
        error = ""
        try {
            if (lookupAlbum) {
                val keyword = track.album.ifBlank { "${track.name} ${track.artist}".trim() }
                val primaryArtist = track.artist.split('/', '、', ',', '&')
                    .firstOrNull()?.trim().orEmpty()
                val found = withContext(Dispatchers.IO) { client.searchAll(keyword) }
                val matched = found.albums.firstOrNull { album ->
                    album.name.equals(track.album, ignoreCase = true) &&
                        (primaryArtist.isBlank() || album.artist.contains(primaryArtist, ignoreCase = true))
                } ?: found.albums.firstOrNull { album ->
                    track.album.isNotBlank() && album.name.contains(track.album, ignoreCase = true)
                } ?: found.albums.firstOrNull()

                if (matched != null) {
                    detail = SearchDetail.Album(matched)
                    val list = withContext(Dispatchers.IO) { client.albumTracks(matched.id) }
                    tracks = list
                } else if (found.tracks.isNotEmpty()) {
                    // 未匹配到专辑对象时兜底展示关联歌曲
                    tracks = found.tracks
                } else {
                    error = "未能找到包含《${track.name}》的专辑信息"
                }
            } else {
                val primaryArtist = track.artist.split('/', '、', ',', '&')
                    .firstOrNull()?.trim().orEmpty().ifBlank { track.artist }
                val found = withContext(Dispatchers.IO) { client.searchAll(primaryArtist) }
                val candidates = found.topArtists + found.artists
                val matched = candidates.firstOrNull {
                    it.name.equals(primaryArtist, ignoreCase = true)
                } ?: candidates.firstOrNull()

                if (matched != null) {
                    detail = SearchDetail.Artist(matched)
                    matchedArtistId = matched.id
                    val page = withContext(Dispatchers.IO) { client.artistTracksPage(matched.id, "", 50L) }
                    val (merged, cursor, more) = appendTracksPage(emptyList(), page, "")
                    tracks = merged
                    nextCursor = cursor
                    hasMore = more
                } else {
                    error = "未能找到歌手「$primaryArtist」的主页信息"
                }
            }
        } catch (e: SodaException) {
            error = e.readable()
        } finally {
            loading = false
        }
    }

    fun loadMoreArtistTracks() {
        val artistId = matchedArtistId
        if (lookupAlbum || artistId.isEmpty() || loading || loadingMore || !hasMore) return
        val cursor = nextCursor
        loadingMore = true
        scope.launch {
            try {
                val page = withContext(Dispatchers.IO) {
                    client.artistTracksPage(artistId, cursor, 50L)
                }
                if (matchedArtistId != artistId) return@launch
                val (merged, next, more) = appendTracksPage(tracks, page, cursor)
                tracks = merged
                nextCursor = next
                hasMore = more
            } catch (e: SodaException) {
                toast = e.readable()
            } finally {
                loadingMore = false
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        SearchDetailPage(
            detail = detail,
            tracks = tracks,
            loading = loading,
            error = error,
            hasMore = !lookupAlbum && hasMore,
            loadingMore = loadingMore,
            onLoadMore = if (!lookupAlbum) {
                { loadMoreArtistTracks() }
            } else {
                null
            },
            onBack = onBack,
            onPlayAll = { if (tracks.isNotEmpty()) onPlay(tracks, 0) },
            onPlay = { index -> onPlay(tracks, index) },
        )
        FloatingStatusPill(
            message = toast,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 20.dp),
        )
    }
}

private fun readSearchHistory(path: String): List<String> = runCatching {
    val text = File(path).takeIf { it.isFile }?.readText().orEmpty()
    if (text.isBlank()) return emptyList()
    val array = JSONArray(text)
    buildList {
        for (i in 0 until array.length()) {
            val word = array.optString(i).trim()
            if (word.isNotEmpty()) add(word)
        }
    }
}.getOrDefault(emptyList())

private fun writeSearchHistory(path: String, items: List<String>) {
    runCatching {
        val array = JSONArray()
        items.forEach { array.put(it) }
        File(path).apply {
            parentFile?.mkdirs()
            writeText(array.toString())
        }
    }
}
