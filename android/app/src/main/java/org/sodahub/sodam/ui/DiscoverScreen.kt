package org.sodahub.sodam.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sodahub.sodam.PlaybackHub
import org.sodahub.sodam.R
import uniffi.sodam_ffi.MusicWallStats
import uniffi.sodam_ffi.PlaylistGroup
import uniffi.sodam_ffi.PlaylistSummary
import uniffi.sodam_ffi.SodaClient
import uniffi.sodam_ffi.SodaException
import uniffi.sodam_ffi.Track

internal sealed interface DiscoverPage {
    data object Root : DiscoverPage
    data object LocalDownloads : DiscoverPage
    data object RecentlyPlayed : DiscoverPage
    data object ImportPlaylist : DiscoverPage
    data class Tracks(
        val playlist: PlaylistSummary,
        val tracks: List<Track>,
    ) : DiscoverPage
}

/**
 * 发现页状态提到 Tab 之外：进详情页再返回时仍停在原来的歌曲列表，
 * 不会掉回发现根页。
 */
@Stable
internal class DiscoverState {
    var page by mutableStateOf<DiscoverPage>(DiscoverPage.Root)
    var recommended by mutableStateOf<List<PlaylistGroup>>(emptyList())
    var playlists by mutableStateOf<List<PlaylistSummary>>(emptyList())
    var recentTracks by mutableStateOf<List<Track>>(emptyList())
    var recentError by mutableStateOf("")
    var wallStats by mutableStateOf<MusicWallStats?>(null)
    var recommendedLoaded by mutableStateOf(false)
    var recommendedHasMore by mutableStateOf(true)
    var playlistsLoaded by mutableStateOf(false)
    var recentLoaded by mutableStateOf(false)
    var recentCursor by mutableStateOf("")
    var recentHasMore by mutableStateOf(false)
    var status by mutableStateOf("")
    var busy by mutableStateOf(false)
    var recommendedBusy by mutableStateOf(false)
    var recommendedLoadingMore by mutableStateOf(false)
    var playlistsBusy by mutableStateOf(false)
    var recentBusy by mutableStateOf(false)
    var recentLoadingMore by mutableStateOf(false)

    val anyBusy: Boolean
        get() = busy || recommendedBusy || recommendedLoadingMore || playlistsBusy || recentBusy || recentLoadingMore

    /** 进过的歌单曲目缓存：第二次进入不再请求接口。 */
    val tracksCache = mutableMapOf<String, List<Track>>()

    /** 导入歌单二级页持久状态（切歌/切 Tab 后不丢失已解析匹配进度）。 */
    val importState = PlaylistImportState()
}

/** 发现：沉浸焦点收藏卡 + 两行整体横向推荐网格 + 我的歌单岛屿分组。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoverScreen(
    state: DiscoverState,
    client: SodaClient,
    scope: CoroutineScope,
    loading: Boolean,
    isPlaying: Boolean,
    currentTrackId: String?,
    sessionReady: Boolean = true,
    bottomInset: Dp = 96.dp,
    onPlay: (queue: List<Track>, index: Int, recommendRequest: Pair<Long, String>?) -> Unit,
    onAddTrackToPlaylist: ((Track) -> Unit)? = null,
    activeRadioId: String? = null,
    radioIsPlaying: Boolean = false,
    onPlayRadio: (RadioStation, List<RadioStation>) -> Unit = { _, _ -> },
    onOpenRadio: () -> Unit = {},
    needsLogin: Boolean,
    onOpenLogin: () -> Unit,
) {
    if (needsLogin) {
        Box(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = bottomInset),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 32.dp),
            ) {
                Text(
                    text = "探索专属音乐",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                )
                Text(
                    text = "登录后即可同步我的歌单、我喜欢的音乐以及个性推荐",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Button(
                    onClick = onOpenLogin,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.padding(top = 20.dp),
                ) {
                    Text("立即登录", modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .border(
                            0.8.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            RoundedCornerShape(18.dp),
                        )
                        .bounceClick(scaleDown = 0.95f, onClick = onOpenRadio)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_radio),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = "先听全国 FM 电台",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        return
    }

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var editingPlaylist by remember { mutableStateOf<PlaylistSummary?>(null) }
    var reorderingPlaylist by remember { mutableStateOf<DiscoverPage.Tracks?>(null) }
    var playlistMutating by remember { mutableStateOf(false) }

    fun loadRecommended() {
        if (!sessionReady || state.recommendedBusy) return
        state.recommendedBusy = true
        state.status = "正在刷新推荐歌单…"
        scope.launch {
            try {
                val groups = withContext(Dispatchers.IO) { client.discoverPlaylists() }
                state.recommended = groups
                val total = groups.sumOf { it.playlists.size }
                state.recommendedHasMore = total > 0
                state.status = if (total == 0) "暂无推荐歌单" else "已刷新 $total 个推荐歌单"
                state.recommendedLoaded = true
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                state.recommendedBusy = false
            }
        }
    }

    fun loadMoreRecommended() {
        if (!sessionReady || state.recommendedBusy || state.recommendedLoadingMore || !state.recommendedHasMore) return
        state.recommendedLoadingMore = true
        scope.launch {
            try {
                val incoming = withContext(Dispatchers.IO) { client.discoverPlaylistsMore() }
                val existingIds = state.recommended
                    .flatMapTo(HashSet()) { group -> group.playlists.map { it.id } }
                val fresh = incoming.filter { existingIds.add(it.id) }
                if (fresh.isEmpty()) {
                    state.recommendedHasMore = false
                    state.status = "没有更多推荐歌单了"
                } else {
                    state.recommended = if (state.recommended.isEmpty()) {
                        listOf(PlaylistGroup(title = "精选推荐", playlists = fresh))
                    } else {
                        val lastIndex = state.recommended.lastIndex
                        state.recommended.mapIndexed { index, group ->
                            if (index == lastIndex) {
                                group.copy(playlists = group.playlists + fresh)
                            } else {
                                group
                            }
                        }
                    }
                    state.recommendedLoaded = true
                    state.status = "已新增 ${fresh.size} 个推荐歌单"
                }
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                state.recommendedLoadingMore = false
            }
        }
    }

    fun loadRecentAndStats(force: Boolean = false) {
        if (!sessionReady || state.recentBusy) return
        if (!force && state.recentLoaded) return
        state.recentBusy = true
        state.recentError = ""
        scope.launch {
            try {
                val (page, stats) = withContext(Dispatchers.IO) {
                    val fetched = client.recentlyPlayedPage("", 50L)
                    val wall = runCatching { client.musicWallStats() }.getOrNull()
                    fetched to wall
                }
                val (merged, nextCursor, hasMore) = appendTracksPage(emptyList(), page, "")
                state.recentTracks = merged
                state.recentCursor = nextCursor
                state.recentHasMore = hasMore
                if (stats != null) {
                    state.wallStats = stats
                }
                state.recentLoaded = true
            } catch (e: SodaException) {
                val msg = e.readable()
                state.recentError = msg
                DebugLogger.w("Discover", "拉取最近播放失败: $msg", e)
                if (force) state.status = msg
            } finally {
                state.recentBusy = false
            }
        }
    }

    fun loadMoreRecent() {
        if (!sessionReady || state.recentBusy || state.recentLoadingMore || !state.recentHasMore) return
        val cursor = state.recentCursor
        state.recentLoadingMore = true
        scope.launch {
            try {
                val page = withContext(Dispatchers.IO) { client.recentlyPlayedPage(cursor, 50L) }
                val (merged, nextCursor, hasMore) = appendTracksPage(state.recentTracks, page, cursor)
                state.recentTracks = merged
                state.recentCursor = nextCursor
                state.recentHasMore = hasMore
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                state.recentLoadingMore = false
            }
        }
    }

    fun removeRecentTrack(track: Track) {
        if (state.recentBusy) return
        scope.launch {
            try {
                withContext(Dispatchers.IO) { client.deleteRecentlyPlayed(track.id) }
                state.recentTracks = state.recentTracks.filterNot { it.id == track.id }
                state.status = "已从最近播放中移除"
            } catch (e: SodaException) {
                state.status = e.readable()
            }
        }
    }

    fun refreshMyPlaylistsQuietly() {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { client.myPlaylists() } }
                .onSuccess { list ->
                    state.playlists = list
                    state.playlistsLoaded = true
                }
        }
    }

    fun handleCreatePlaylist(name: String, isPrivate: Boolean) {
        if (playlistMutating) return
        playlistMutating = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.createPlaylist(name, isPrivate, emptyList())
                }
                showCreatePlaylistDialog = false
                refreshMyPlaylistsQuietly()
                state.status = "已创建歌单《$name》"
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                playlistMutating = false
            }
        }
    }

    fun handleEditPlaylist(target: PlaylistSummary, name: String, isPrivate: Boolean) {
        if (playlistMutating) return
        playlistMutating = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.updatePlaylistInfo(target.id, name, isPrivate)
                }
                val updated = target.copy(name = name, isPrivate = isPrivate)
                state.playlists = state.playlists.map { if (it.id == target.id) updated else it }
                val current = state.page
                if (current is DiscoverPage.Tracks && current.playlist.id == target.id) {
                    state.page = current.copy(playlist = updated)
                }
                editingPlaylist = null
                state.status = "已更新歌单信息"
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                playlistMutating = false
            }
        }
    }

    fun handleDeletePlaylist(target: PlaylistSummary) {
        if (playlistMutating) return
        playlistMutating = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.deletePlaylist(target.id)
                }
                state.playlists = state.playlists.filterNot { it.id == target.id }
                state.tracksCache.remove(target.id)
                val current = state.page
                if (current is DiscoverPage.Tracks && current.playlist.id == target.id) {
                    state.page = DiscoverPage.Root
                }
                editingPlaylist = null
                state.status = "已删除歌单《${target.name}》"
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                playlistMutating = false
            }
        }
    }

    fun handleRemoveTrackFromPlaylist(playlist: PlaylistSummary, track: Track) {
        if (playlistMutating) return
        playlistMutating = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.deletePlaylistTracks(playlist.id, listOf(track.id))
                }
                val current = state.page
                if (current is DiscoverPage.Tracks && current.playlist.id == playlist.id) {
                    val remaining = current.tracks.filterNot { it.id == track.id }
                    val fallbackCover = remaining.firstOrNull { it.cover.isNotBlank() }?.cover.orEmpty()
                    val nextCover = when {
                        remaining.isEmpty() -> ""
                        current.playlist.cover.isBlank() || current.playlist.cover == track.cover -> fallbackCover
                        else -> current.playlist.cover
                    }
                    val updatedPlaylist = current.playlist.copy(
                        trackCount = remaining.size.toLong(),
                        cover = nextCover,
                    )
                    state.tracksCache[playlist.id] = remaining
                    state.page = current.copy(playlist = updatedPlaylist, tracks = remaining)
                    state.playlists = state.playlists.map {
                        if (it.id == playlist.id) {
                            it.copy(trackCount = remaining.size.toLong(), cover = nextCover)
                        } else {
                            it
                        }
                    }
                }
                refreshMyPlaylistsQuietly()
                state.status = "已从《${playlist.name}》移除"
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                playlistMutating = false
            }
        }
    }

    fun handleSavePlaylistOrder(page: DiscoverPage.Tracks, orderedTracks: List<Track>) {
        if (playlistMutating) return
        playlistMutating = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.sortPlaylistTracks(page.playlist.id, orderedTracks.map { it.id })
                }
                state.tracksCache[page.playlist.id] = orderedTracks
                val current = state.page
                if (current is DiscoverPage.Tracks && current.playlist.id == page.playlist.id) {
                    state.page = current.copy(tracks = orderedTracks)
                }
                reorderingPlaylist = null
                state.status = "已保存歌单排序"
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                playlistMutating = false
            }
        }
    }

    fun loadPlaylists() {
        if (!sessionReady || state.playlistsBusy) return
        state.playlistsBusy = true
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { client.myPlaylists() }
                state.playlists = list
                if (list.isNotEmpty()) {
                    state.playlistsLoaded = true
                }
                // 服务端歌单摘要里的 trackCount 可能有缓存延迟，同步校准真实已喜欢歌曲总数。
                if (!LikedTracks.loaded) {
                    launch { LikedTracks.reload() }
                }
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                state.playlistsBusy = false
            }
        }
    }

    fun openPlaylist(playlist: PlaylistSummary) {
        val isLikedPlaylist = playlist.name.contains("我喜欢的音乐")
        if (!isLikedPlaylist) {
            state.tracksCache[playlist.id]?.let { cached ->
                state.page = DiscoverPage.Tracks(playlist = playlist, tracks = cached)
                return
            }
        }
        if (state.busy) return
        state.busy = true
        state.status = "加载《${playlist.name}》…"
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { client.playlistTracks(playlist.id) }
                    .distinctBy { it.id }
                if (list.isNotEmpty()) client.prefetch(list.take(3).map { it.id })
                if (isLikedPlaylist) {
                    LikedTracks.setFromServerTracks(list)
                } else {
                    state.tracksCache[playlist.id] = list
                }
                val fallbackCover = list.firstOrNull { it.cover.isNotBlank() }?.cover.orEmpty()
                val resolvedPlaylist = if (playlist.cover.isBlank() && fallbackCover.isNotBlank()) {
                    playlist.copy(cover = fallbackCover)
                } else {
                    playlist
                }
                if (resolvedPlaylist.cover != playlist.cover) {
                    state.playlists = state.playlists.map {
                        if (it.id == playlist.id && it.cover.isBlank()) it.copy(cover = resolvedPlaylist.cover) else it
                    }
                }
                state.page = DiscoverPage.Tracks(playlist = resolvedPlaylist, tracks = list)
                state.status = ""
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                state.busy = false
            }
        }
    }

    fun quickPlayPlaylist(playlist: PlaylistSummary) {
        val isLikedPlaylist = playlist.name.contains("我喜欢的音乐")
        if (!isLikedPlaylist) {
            state.tracksCache[playlist.id]?.let { cached ->
                if (cached.isNotEmpty()) {
                    onPlay(cached, 0, HOME_RECOMMEND)
                    return
                }
            }
        }
        if (state.busy) return
        state.busy = true
        state.status = "正在准备播放《${playlist.name}》…"
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { client.playlistTracks(playlist.id) }
                    .distinctBy { it.id }
                if (isLikedPlaylist) {
                    LikedTracks.setFromServerTracks(list)
                } else {
                    state.tracksCache[playlist.id] = list
                }
                if (list.isNotEmpty()) {
                    onPlay(list, 0, HOME_RECOMMEND)
                    state.status = ""
                } else {
                    state.status = "歌单暂无可播放歌曲"
                }
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                state.busy = false
            }
        }
    }

    LaunchedEffect(state.status) {
        if (state.status.isNotEmpty()) {
            delay(3_000)
            state.status = ""
        }
    }

    // 只接收一次性的下载提示事件，切换底部导航时不再重复出现。
    LaunchedEffect(Unit) {
        TrackDownloader.events.collect { msg ->
            state.status = msg
        }
    }

    val refreshRotation = remember { Animatable(0f) }
    LaunchedEffect(state.anyBusy) {
        if (state.anyBusy) {
            while (isActive) {
                refreshRotation.snapTo(0f)
                refreshRotation.animateTo(360f, tween(700, easing = LinearEasing))
            }
        } else {
            refreshRotation.snapTo(0f)
        }
    }

    // 进发现页自动核验本地已下载文件真实存在性（如用户手动删过文件，数量与列表实时更新）
    LaunchedEffect(Unit) {
        TrackDownloader.reconcileLocalFiles()
    }
    LaunchedEffect(state.page) {
        if (state.page == DiscoverPage.LocalDownloads) {
            TrackDownloader.reconcileLocalFiles()
        }
    }

    // 登录态就绪后独立并发加载“我的歌单”与“推荐歌单”，互不锁死；未登录时只展示登录引导。
    LaunchedEffect(sessionReady, needsLogin, state.playlistsLoaded) {
        if (sessionReady && !needsLogin && !state.playlistsLoaded && !state.playlistsBusy) {
            loadPlaylists()
        }
    }

    LaunchedEffect(sessionReady, needsLogin, state.recommendedLoaded) {
        if (sessionReady && !needsLogin && !state.recommendedLoaded && !state.recommendedBusy) {
            loadRecommended()
        }
    }

    LaunchedEffect(sessionReady, needsLogin, state.recentLoaded) {
        if (sessionReady && !needsLogin && !state.recentLoaded && !state.recentBusy) {
            loadRecentAndStats(force = false)
        }
    }

    val recentPlayNotice by PlaybackHub.recentPlayFlow.collectAsState()
    LaunchedEffect(recentPlayNotice.revision) {
        val played = recentPlayNotice.track ?: return@LaunchedEffect
        if (recentPlayNotice.revision == 0L || played.id.isBlank()) return@LaunchedEffect
        state.recentTracks = listOf(played) + state.recentTracks.filterNot { it.id == played.id }
        state.recentError = ""
        if (state.page == DiscoverPage.RecentlyPlayed && sessionReady && !needsLogin) {
            loadRecentAndStats(force = true)
        }
    }

    fun refreshLikedPage() {
        val page = state.page as? DiscoverPage.Tracks ?: return
        if (!page.playlist.name.contains("我喜欢的音乐")) return
        if (state.busy) return
        state.busy = true
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { client.playlistTracks(page.playlist.id) }
                    .distinctBy { it.id }
                LikedTracks.setFromServerTracks(list)
                state.page = DiscoverPage.Tracks(playlist = page.playlist, tracks = list)
            } catch (e: SodaException) {
                state.status = e.readable()
            } finally {
                state.busy = false
            }
        }
    }

    LaunchedEffect(LikedTracks.likedIds) {
        val page = state.page as? DiscoverPage.Tracks ?: return@LaunchedEffect
        if (!page.playlist.name.contains("我喜欢的音乐")) return@LaunchedEffect
        val shownIds = page.tracks.mapTo(HashSet()) { it.id }
        if (LikedTracks.likedIds.any { it !in shownIds }) {
            refreshLikedPage()
        }
    }

    val hubQueue by PlaybackHub.queueFlow.collectAsState()
    LaunchedEffect(hubQueue) {
        val current = state.page
        if (current is DiscoverPage.Tracks &&
            !current.playlist.name.contains("我喜欢的音乐") &&
            current.tracks.isNotEmpty() &&
            hubQueue.size > current.tracks.size &&
            hubQueue.take(current.tracks.size).map { it.id } == current.tracks.map { it.id }
        ) {
            state.page = current.copy(tracks = hubQueue.distinctBy { it.id })
        }
    }

    when (val current = state.page) {
        is DiscoverPage.Tracks -> {
            BackHandler { state.page = DiscoverPage.Root }
            val isLikedPlaylist = current.playlist.name.contains("我喜欢的音乐")
            val isOwnedCustom = !isLikedPlaylist && state.playlists.any { it.id == current.playlist.id }
            val shown = if (isLikedPlaylist) {
                current.tracks.filter { it.id in LikedTracks.likedIds }
            } else {
                current.tracks
            }
            val exactSubtitle = buildString {
                if (current.playlist.creator.isNotBlank()) append(current.playlist.creator).append(" · ")
                append("${shown.size} 首")
                if (current.playlist.isPrivate) append(" · 私密")
            }
            Box(Modifier.fillMaxSize().statusBarsPadding()) {
                SearchDetailPage(
                    detail = SearchDetail.Playlist(current.playlist),
                    tracks = shown,
                    loading = loading || playlistMutating,
                    error = "",
                    currentTrackId = currentTrackId,
                    isPlaying = isPlaying,
                    subtitleOverride = exactSubtitle,
                    headerTitle = if (isOwnedCustom) "自建歌单" else "歌单详情",
                    headerActions = if (isOwnedCustom) {
                        {
                            if (shown.size > 1) {
                                TextButton(
                                    onClick = {
                                        reorderingPlaylist = current.copy(tracks = shown)
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                ) {
                                    Text("排序")
                                }
                            }
                            IconButton(
                                onClick = { editingPlaylist = current.playlist },
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = "编辑歌单",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    } else {
                        {}
                    },
                    onAddTrackToPlaylist = onAddTrackToPlaylist,
                    extraTrackMenuLabel = if (isOwnedCustom) "从本歌单移除" else null,
                    onExtraTrackMenuAction = if (isOwnedCustom) {
                        { track -> handleRemoveTrackFromPlaylist(current.playlist, track) }
                    } else {
                        null
                    },
                    onBack = { state.page = DiscoverPage.Root },
                    onPlayAll = {
                        if (shown.isNotEmpty()) onPlay(shown, 0, HOME_RECOMMEND)
                    },
                    onPlay = { index -> onPlay(shown, index, HOME_RECOMMEND) },
                    applySystemBars = false,
                    bottomInset = bottomInset,
                )
                FloatingStatusPill(
                    message = state.status,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = bottomInset + 8.dp),
                )
            }
        }

        DiscoverPage.RecentlyPlayed -> {
            BackHandler { state.page = DiscoverPage.Root }
            val recentSubtitle = buildString {
                append("账号云端同步 · ${state.recentTracks.size} 首")
                state.wallStats?.let { stats ->
                    if (stats.weekSeconds > 0 || stats.totalSeconds > 0) {
                        append("\n本周听歌 ${formatListenDuration(stats.weekSeconds)} · 累计 ${formatListenDuration(stats.totalSeconds)}")
                    }
                }
            }
            Box(Modifier.fillMaxSize().statusBarsPadding()) {
                SearchDetailPage(
                    detail = SearchDetail.Playlist(
                        PlaylistSummary(
                            id = "recently-played",
                            name = "最近播放",
                            creator = "云端同步",
                            cover = state.recentTracks.firstOrNull()?.cover.orEmpty(),
                            trackCount = state.recentTracks.size.toLong(),
                            isPrivate = false,
                        ),
                    ),
                    tracks = state.recentTracks,
                    loading = state.recentBusy && state.recentTracks.isEmpty(),
                    error = if (state.recentTracks.isEmpty()) state.recentError else "",
                    hasMore = state.recentHasMore,
                    loadingMore = state.recentLoadingMore,
                    onLoadMore = { loadMoreRecent() },
                    currentTrackId = currentTrackId,
                    isPlaying = isPlaying,
                    subtitleOverride = recentSubtitle,
                    headerTitle = "最近播放",
                    headerActions = {
                        IconButton(
                            enabled = !state.recentBusy,
                            onClick = { loadRecentAndStats(force = true) },
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "刷新最近播放",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .size(19.dp)
                                    .rotate(refreshRotation.value),
                            )
                        }
                    },
                    emptyHint = "还没有云端播放记录，去首页听一首歌吧",
                    onAddTrackToPlaylist = onAddTrackToPlaylist,
                    extraTrackMenuLabel = "从最近播放移除",
                    onExtraTrackMenuAction = { track -> removeRecentTrack(track) },
                    onBack = { state.page = DiscoverPage.Root },
                    onPlayAll = {
                        if (state.recentTracks.isNotEmpty()) {
                            onPlay(state.recentTracks, 0, HOME_RECOMMEND)
                        }
                    },
                    onPlay = { index -> onPlay(state.recentTracks, index, HOME_RECOMMEND) },
                    applySystemBars = false,
                    bottomInset = bottomInset,
                )
                FloatingStatusPill(
                    message = state.status,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = bottomInset + 8.dp),
                )
            }
        }

        DiscoverPage.LocalDownloads -> {
            BackHandler { state.page = DiscoverPage.Root }
            val localTracks = TrackDownloader.downloadedTracks
            Box(Modifier.fillMaxSize().statusBarsPadding()) {
                SearchDetailPage(
                    detail = SearchDetail.Playlist(
                        PlaylistSummary(
                            id = "local-downloads",
                            name = "本地已下载",
                            creator = "离线曲库",
                            cover = localTracks.firstOrNull()?.cover.orEmpty(),
                            trackCount = localTracks.size.toLong(),
                            isPrivate = false,
                        ),
                    ),
                    tracks = localTracks,
                    loading = false,
                    error = "",
                    currentTrackId = currentTrackId,
                    isPlaying = isPlaying,
                    subtitleOverride = "已导出 ${localTracks.size} 首到本地",
                    onAddTrackToPlaylist = onAddTrackToPlaylist,
                    onBack = { state.page = DiscoverPage.Root },
                    onPlayAll = {
                        if (localTracks.isNotEmpty()) onPlay(localTracks, 0, HOME_RECOMMEND)
                    },
                    onPlay = { index -> onPlay(localTracks, index, HOME_RECOMMEND) },
                    showDownloadAll = false,
                    applySystemBars = false,
                    bottomInset = bottomInset,
                )
                FloatingStatusPill(
                    message = state.status,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = bottomInset + 8.dp),
                )
            }
        }

        DiscoverPage.ImportPlaylist -> {
            Box(Modifier.fillMaxSize()) {
                PlaylistImportScreen(
                    importState = state.importState,
                    client = client,
                    scope = scope,
                    existingPlaylists = state.playlists,
                    bottomInset = bottomInset,
                    onBack = { state.page = DiscoverPage.Root },
                    onToast = { msg -> state.status = msg },
                    onRefreshPlaylists = {
                        state.tracksCache.clear()
                        refreshMyPlaylistsQuietly()
                    },
                    onOpenImportedPlaylist = { playlist ->
                        state.tracksCache.remove(playlist.id)
                        if (state.playlists.none { it.id == playlist.id }) {
                            state.playlists = listOf(playlist) + state.playlists
                        }
                        refreshMyPlaylistsQuietly()
                        openPlaylist(playlist)
                    },
                )
                FloatingStatusPill(
                    message = state.status,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = bottomInset + 8.dp),
                )
            }
        }

        DiscoverPage.Root -> {
            val likedPlaylist = remember(state.playlists) {
                state.playlists.firstOrNull { it.name.contains("我喜欢的音乐") }
            }
            val otherPlaylists = remember(state.playlists, likedPlaylist) {
                if (likedPlaylist == null) state.playlists else state.playlists.filter { it.id != likedPlaylist.id }
            }
            val likedCount = if (LikedTracks.loaded) {
                LikedTracks.count
            } else {
                likedPlaylist?.trackCount?.toInt() ?: 0
            }

            Box(Modifier.fillMaxSize().statusBarsPadding()) {
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    ScreenHeader(
                        "发现",
                        actions = {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                    .bounceClick(enabled = !state.anyBusy, scaleDown = 0.9f) {
                                        if (!state.anyBusy) {
                                            loadRecommended()
                                            loadPlaylists()
                                            loadRecentAndStats(force = true)
                                            scope.launch {
                                                LikedTracks.reload()
                                                TrackDownloader.reconcileLocalFiles()
                                                RadioRepository.loadDiscoveryFeatured(force = true)
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Filled.Refresh,
                                    contentDescription = "刷新推荐歌单",
                                    modifier = Modifier
                                        .size(20.dp)
                                        .rotate(refreshRotation.value),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        },
                    )

                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(top = 6.dp, bottom = bottomInset),
                    ) {
                        if (state.importState.hasBanner) {
                            item(key = "import-banner") {
                                ImportProgressBanner(
                                    importState = state.importState,
                                    onOpen = { state.page = DiscoverPage.ImportPlaylist },
                                    onDismiss = { state.importState.reset() },
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                        }

                        // 1. 「我喜欢的音乐」专属焦点大卡片 + 「本地已下载」入口
                        if (likedPlaylist != null) {
                            item(key = "liked-hero") {
                                LikedHeroCard(
                                    playlist = likedPlaylist,
                                    realTrackCount = likedCount,
                                    enabled = !state.busy,
                                    onOpen = { openPlaylist(likedPlaylist) },
                                    onQuickPlay = { quickPlayPlaylist(likedPlaylist) },
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                        }

                        item(key = "local-downloads-entry") {
                            LocalDownloadsEntryCard(
                                count = TrackDownloader.downloadedTracks.size,
                                onClick = { state.page = DiscoverPage.LocalDownloads },
                            )
                            Spacer(Modifier.height(12.dp))
                        }

                        item(key = "recently-played-entry") {
                            RecentlyPlayedEntryCard(
                                count = state.recentTracks.size,
                                wallStats = state.wallStats,
                                onClick = {
                                    state.page = DiscoverPage.RecentlyPlayed
                                    loadRecentAndStats(force = true)
                                },
                            )
                            Spacer(Modifier.height(20.dp))
                        }

                        // 1.5 全国广播电台 · FM 横向发现区（方案 2：无收藏默认展示央广/热门精选，有收藏置前展示）
                        item(key = "radio-discover-section") {
                            RadioDiscoverSection(
                                activeRadioId = activeRadioId,
                                isPlaying = radioIsPlaying,
                                onPlayStation = onPlayRadio,
                                onOpenAllRadio = onOpenRadio,
                            )
                        }

                        // 2. 推荐歌单两行整体横向滑动网格（GridCells.Fixed(2)）
                        if (state.recommendedLoaded) {
                            state.recommended.forEachIndexed { idx, group ->
                                val title = group.title.takeIf { it.isNotBlank() && it != "推荐歌单" }
                                    ?: "精选推荐"
                                item(key = "rg-title-$idx-$title") {
                                    SectionLabel(
                                        title = title,
                                        subtitle = "${group.playlists.size} 张歌单 · 左滑查看更多",
                                    )
                                }
                                item(key = "rg-grid-$idx-$title") {
                                    val rowCount = if (group.playlists.size <= 1) 1 else 2
                                    val gridHeight = if (rowCount == 2) 368.dp else 182.dp
                                    LazyHorizontalGrid(
                                        rows = GridCells.Fixed(rowCount),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp),
                                        contentPadding = PaddingValues(vertical = 6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(gridHeight),
                                    ) {
                                        items(group.playlists, key = { "rp-${it.id}" }) { playlist ->
                                            RecommendedCarouselCard(
                                                playlist = playlist,
                                                enabled = !state.busy,
                                                onClick = { openPlaylist(playlist) },
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(16.dp))
                                }
                            }
                            if (state.recommended.isNotEmpty() && (state.recommendedHasMore || state.recommendedLoadingMore)) {
                                item(key = "rg-load-more") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 12.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        TextButton(
                                            enabled = !state.recommendedLoadingMore && !state.recommendedBusy,
                                            onClick = { loadMoreRecommended() },
                                        ) {
                                            if (state.recommendedLoadingMore) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(14.dp),
                                                    strokeWidth = 2.dp,
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text("正在加载更多推荐歌单…")
                                            } else {
                                                Text("加载更多推荐歌单")
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 3. 我的歌单（支持新建歌单、导入歌单 + 其余自建/收藏歌单收拢进岛屿卡片）
                        if (state.playlistsLoaded || !state.playlistsBusy) {
                            item(key = "my-playlists-header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "我的歌单",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 0.4.sp,
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = if (state.importState.isRunning) "导入中…" else "导入歌单",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    state.page = DiscoverPage.ImportPlaylist
                                                }
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                        Text(
                                            text = "+ 新建歌单",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { showCreatePlaylistDialog = true }
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                            if (otherPlaylists.isEmpty()) {
                                item(key = "my-playlists-empty") {
                                    IslandCard(
                                        contentPadding = PaddingValues(16.dp),
                                        onClick = { showCreatePlaylistDialog = true },
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Add,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                                Text(
                                                    text = "创建一个自建歌单",
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                )
                                                Text(
                                                    text = "支持私密设置、随时加歌、删歌与自定义排序",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                item(key = "my-playlists-island") {
                                    IslandCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                                        otherPlaylists.forEachIndexed { index, playlist ->
                                            DiscoverPlaylistTile(
                                                playlist = playlist,
                                                enabled = !state.busy,
                                                onClick = { openPlaylist(playlist) },
                                            )
                                            if (index < otherPlaylists.lastIndex) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(start = 66.dp),
                                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                FloatingStatusPill(
                    message = state.status,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = bottomInset + 8.dp),
                )
            }
        }
    }

    if (showCreatePlaylistDialog) {
        CreateOrEditPlaylistDialog(
            editingPlaylist = null,
            busy = playlistMutating,
            onDismiss = { showCreatePlaylistDialog = false },
            onConfirm = { name, isPrivate -> handleCreatePlaylist(name, isPrivate) },
            onOpenImport = {
                showCreatePlaylistDialog = false
                state.page = DiscoverPage.ImportPlaylist
            },
        )
    }
    editingPlaylist?.let { target ->
        CreateOrEditPlaylistDialog(
            editingPlaylist = target,
            busy = playlistMutating,
            onDismiss = { editingPlaylist = null },
            onConfirm = { name, isPrivate -> handleEditPlaylist(target, name, isPrivate) },
            onDelete = { handleDeletePlaylist(target) },
        )
    }
    reorderingPlaylist?.let { targetPage ->
        ReorderPlaylistSheet(
            playlistName = targetPage.playlist.name,
            initialTracks = targetPage.tracks,
            busy = playlistMutating,
            onDismiss = { reorderingPlaylist = null },
            onSaveOrder = { ordered -> handleSavePlaylistOrder(targetPage, ordered) },
        )
    }
}

@Composable
private fun LikedHeroCard(
    playlist: PlaylistSummary,
    realTrackCount: Int,
    enabled: Boolean,
    onOpen: () -> Unit,
    onQuickPlay: () -> Unit,
) {
    val heartColor = Color(0xFFE53935)
    val cardGradient = Brush.linearGradient(
        colors = listOf(
            heartColor.copy(alpha = 0.22f),
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        ),
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 8.dp,
                shape = RoundedCornerShape(24.dp),
                spotColor = heartColor.copy(alpha = 0.25f),
            )
            .clip(RoundedCornerShape(24.dp))
            .background(cardGradient)
            .border(
                width = 1.dp,
                color = heartColor.copy(alpha = 0.3f),
                shape = RoundedCornerShape(24.dp),
            )
            .bounceClick(enabled = enabled, scaleDown = 0.98f, onClick = onOpen)
            .padding(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            LikedIcon(size = 60.dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp),
            ) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (realTrackCount > 0) "$realTrackCount 首红心单曲" else "点击查看与同步收藏曲目",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .shadow(4.dp, CircleShape, spotColor = heartColor.copy(alpha = 0.45f))
                    .clip(CircleShape)
                    .background(heartColor)
                    .bounceClick(enabled = enabled, scaleDown = 0.9f, onClick = onQuickPlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_play),
                    contentDescription = "播放我喜欢的音乐",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun RecommendedCarouselCard(
    playlist: PlaylistSummary,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(124.dp)
            .bounceClick(enabled = enabled, scaleDown = 0.95f, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .size(124.dp)
                .shadow(
                    elevation = 6.dp,
                    shape = RoundedCornerShape(18.dp),
                    spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                )
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            PlaylistCoverArt(
                coverUrl = playlist.cover,
                contentDescription = playlist.name,
                shape = RoundedCornerShape(18.dp),
                iconSize = 42.dp,
                modifier = Modifier.fillMaxSize(),
            )
            if (playlist.trackCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.56f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "${playlist.trackCount}首",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = Color.White,
                    )
                }
            }
        }
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}

@Composable
private fun DiscoverPlaylistTile(
    playlist: PlaylistSummary,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .bounceClick(enabled = enabled, scaleDown = 0.98f, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistCoverArt(
            coverUrl = playlist.cover,
            contentDescription = playlist.name,
            shape = RoundedCornerShape(12.dp),
            iconSize = 24.dp,
            modifier = Modifier.size(52.dp),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildString {
                if (playlist.trackCount > 0) append("${playlist.trackCount} 首")
                if (playlist.isPrivate) {
                    if (isNotEmpty()) append(" · ")
                    append("私密")
                }
                if (playlist.creator.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(playlist.creator)
                }
            }
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(18.dp),
        )
    }
}

/** 「本地已下载」离线曲库入口卡片。 */
@Composable
private fun LocalDownloadsEntryCard(
    count: Int,
    onClick: () -> Unit,
) {
    DiscoverShortcutEntryCard(
        title = "本地已下载",
        subtitle = if (count > 0) "已导出 $count 首可离线播放歌曲" else "下载后的歌曲将保存在这里",
        iconRes = R.drawable.ic_download,
        accentColor = MaterialTheme.colorScheme.primary,
        onClick = onClick,
    )
}

/** 「最近播放」云端历史与听歌统计入口卡片。 */
@Composable
private fun RecentlyPlayedEntryCard(
    count: Int,
    wallStats: MusicWallStats?,
    onClick: () -> Unit,
) {
    val subtitle = buildString {
        if (wallStats != null && (wallStats.weekSeconds > 0 || wallStats.totalSeconds > 0)) {
            append("本周听歌 ${formatListenDuration(wallStats.weekSeconds)}")
            append(" · 累计 ${formatListenDuration(wallStats.totalSeconds)}")
        } else if (count > 0) {
            append("已同步最近 $count 首听歌记录")
        } else {
            append("账号云端最近播放历史")
        }
    }
    DiscoverShortcutEntryCard(
        title = "最近播放",
        subtitle = subtitle,
        iconRes = R.drawable.ic_headphones,
        accentColor = MaterialTheme.colorScheme.secondary,
        onClick = onClick,
    )
}

@Composable
private fun DiscoverShortcutEntryCard(
    title: String,
    subtitle: String,
    iconRes: Int,
    accentColor: Color,
    onClick: () -> Unit,
) {
    IslandCard(
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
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
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private fun formatListenDuration(seconds: Long): String {
    val safeSec = seconds.coerceAtLeast(0L)
    if (safeSec < 60L) return "${safeSec} 秒"
    val mins = safeSec / 60L
    if (mins < 60L) return "$mins 分钟"
    val hours = mins / 60L
    val remMins = mins % 60L
    return if (remMins == 0L) "$hours 小时" else "$hours 小时 $remMins 分"
}

/** 「我喜欢的音乐」图标：深墨红圆角底 + 发光实心爱心。 */
@Composable
internal fun LikedIcon(size: Dp = 48.dp) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF2B1419), Color(0xFF1A161A)),
                ),
            )
            .border(0.8.dp, Color(0xFFE53935).copy(alpha = 0.4f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.Favorite,
            contentDescription = null,
            tint = Color(0xFFE53935),
            modifier = Modifier.size(size * 0.48f),
        )
    }
}

@Composable
private fun ImportProgressBanner(
    importState: PlaylistImportState,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val title = importState.suggestedTitle.ifBlank {
        importState.resultPlaylistName.ifBlank { "外部歌单" }
    }
    val statusText: String
    val actionLabel: String
    val progressFraction: Float?

    when {
        importState.parsing -> {
            statusText = "正在解析歌单《$title》…"
            actionLabel = "查看"
            progressFraction = null
        }
        importState.matchingRunning -> {
            val total = importState.items.size.coerceAtLeast(1)
            statusText = "正在后台匹配《$title》 (${importState.matchedCount}/$total)"
            actionLabel = "查看"
            progressFraction = (importState.matchedCount.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
        importState.committing -> {
            val totalBatches = importState.commitTotalBatches.coerceAtLeast(1)
            statusText = "正在后台写入《$title》 (第 ${importState.commitDoneBatches}/$totalBatches 批)"
            actionLabel = "查看"
            progressFraction = (importState.commitDoneBatches.toFloat() / totalBatches.toFloat()).coerceIn(0f, 1f)
        }
        importState.step == PlaylistImportStep.Result -> {
            statusText = "《${importState.resultPlaylistName}》已导入 ${importState.resultImportedCount} 首"
            actionLabel = "去查看"
            progressFraction = null
        }
        else -> {
            val exactCount = importState.items.count { it.tier == "exact" }
            val fuzzyCount = importState.items.count { it.tier == "fuzzy" }
            statusText = "《$title》匹配完成：精准 $exactCount · 需核对 $fuzzyCount"
            actionLabel = "去确认"
            progressFraction = null
        }
    }

    IslandCard(
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = onOpen,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (importState.isRunning) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(
                        text = if (importState.isRunning) "歌单后台导入进行中" else "歌单导入待处理",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = primary,
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = primary,
                )
                if (!importState.isRunning) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(28.dp).padding(start = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "关闭提示",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            if (importState.isRunning) {
                Spacer(Modifier.height(8.dp))
                if (progressFraction != null) {
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
    }
}
