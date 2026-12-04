package org.sodahub.sodam.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.sodahub.sodam.PlaybackHub
import org.sodahub.sodam.R
import kotlin.math.abs

private enum class RadioFilterTab {
    All,
    Favorites,
    Listenback,
}

/**
 * 发现页嵌入的「全国广播电台 · FM」内容区块（方案 2）：
 * - 优先展示用户收藏的电台，数量不足时以云听默认精选电台补齐；
 * - 右上角带 `FM xx.x` 或 `● LIVE` 清晰标签，点击卡片直接开听；
 * - 点击区块标题右侧「全部 >」进入完整的全国电台浏览与省市筛选二级页。
 */
@Composable
internal fun RadioDiscoverSection(
    activeRadioId: String?,
    isPlaying: Boolean,
    onPlayStation: (station: RadioStation, queue: List<RadioStation>) -> Unit,
    onOpenAllRadio: () -> Unit,
) {
    val favorites = RadioRepository.favorites
    val featured = RadioRepository.featuredStations
    // 仅在进入发现页时锚定一次最近收听电台，避免点击列表中的电台时瞬间重排跑出视野外
    val anchoredLastStation = remember { RadioRepository.lastStation }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (featured.isEmpty()) {
            loading = true
            RadioRepository.loadDiscoveryFeatured()
            loading = false
        }
    }

    // 最近收听置前（即使未收藏也能直接续播）-> 个人收藏 -> 云听默认精选
    val displayList = remember(anchoredLastStation, favorites.toList(), featured) {
        val seen = HashSet<String>()
        buildList {
            if (anchoredLastStation != null && seen.add(anchoredLastStation.id)) {
                add(anchoredLastStation)
            }
            for (s in favorites) {
                if (seen.add(s.id)) add(s)
            }
            for (s in featured) {
                if (size >= 10) break
                if (seen.add(s.id)) add(s)
            }
        }
    }

    SectionLabel(
        title = "FM 电台",
        subtitle = "全部 >",
        onSubtitleClick = onOpenAllRadio,
    )

    if (displayList.isEmpty() && loading) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 6.dp),
        ) {
            items(4) {
                Column(modifier = Modifier.width(114.dp)) {
                    Box(
                        modifier = Modifier
                            .size(114.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                    )
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .width(82.dp)
                            .height(12.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                    )
                }
            }
        }
    } else if (displayList.isEmpty()) {
        IslandCard(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            onClick = onOpenAllRadio,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_radio),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "收听央广与全国省市广播",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    )
                    Text(
                        text = "点击进入频道列表与今日节目回听",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    } else {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 6.dp),
        ) {
            items(displayList, key = { "dr-${it.id}" }) { station ->
                val isCurrent = station.id == activeRadioId
                DiscoverRadioTile(
                    station = station,
                    isCurrent = isCurrent,
                    isPlaying = isCurrent && isPlaying,
                    onClick = { onPlayStation(station, displayList) },
                )
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun DiscoverRadioTile(
    station: RadioStation,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(114.dp)
            .clip(RoundedCornerShape(18.dp))
            .bounceClick(scaleDown = 0.96f, onClick = onClick)
            .padding(2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(110.dp)
                .shadow(if (isCurrent) 6.dp else 2.dp, RoundedCornerShape(18.dp))
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                .then(
                    if (isCurrent) {
                        Modifier.border(1.6.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp))
                    } else {
                        Modifier.border(
                            0.7.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            RoundedCornerShape(18.dp),
                        )
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            RadioStationThumb(
                station = station,
                size = 110.dp,
                cornerRadius = 18.dp,
                isPlaying = isPlaying,
                showPlayingOverlay = isCurrent,
            )

            val badgeBg = if (isCurrent) {
                MaterialTheme.colorScheme.primary
            } else {
                Color.Black.copy(alpha = 0.62f)
            }
            val badgeFg = if (isCurrent) MaterialTheme.colorScheme.onPrimary else Color.White
            val badgeText = if (isCurrent) "● LIVE" else station.freqTag
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeBg)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = badgeFg,
                    maxLines = 1,
                )
            }
        }
        Text(
            text = station.name,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp, start = 2.dp, end = 2.dp),
        )
        Text(
            text = station.subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp, start = 2.dp, end = 2.dp),
        )
    }
}

/**
 * 全国广播电台二级页（`RadioScreen`）：
 * - 顶栏整合返回、地区弹窗触发按钮与原地展开搜索框；
 * - 首排固定分段切换 `[全部]`、`[★ 收藏 N]`、`[↺ 央广回听]`；
 * - 频道列表采用紧凑横卡，跳动音柱叠在左侧台标上，右侧仅留星标收藏以防长台名截断；
 * - 底部仅在电台播放态保留统一胶囊 `RadioPlayerBar`，避免双重播控占位。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun RadioScreen(
    activeRadio: RadioStation?,
    activeProgram: RadioProgram?,
    liveProgram: RadioProgram? = null,
    radioIsPlaying: Boolean,
    positionMs: State<Long>,
    durationMs: State<Long>,
    playButtonStyle: PlayButtonStyle,
    onPlayStation: (station: RadioStation, queue: List<RadioStation>) -> Unit,
    onTogglePlayback: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenPlayer: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var filterTab by remember {
        mutableStateOf(
            RadioFilterTab.entries.firstOrNull { it.name == RadioRepository.savedFilterTabKey }
                ?: RadioFilterTab.All,
        )
    }
    var selectedCategoryId by remember { mutableStateOf(RadioRepository.savedCategoryId) }
    var selectedProvinceCode by remember { mutableStateOf(RadioRepository.lastProvinceCode) }
    var searchExpanded by remember { mutableStateOf(RadioRepository.savedSearchExpanded) }
    var searchQuery by remember { mutableStateOf(RadioRepository.savedSearchQuery) }
    var showProvinceSheet by remember { mutableStateOf(false) }

    LaunchedEffect(filterTab, selectedCategoryId, searchExpanded, searchQuery) {
        RadioRepository.savedFilterTabKey = filterTab.name
        RadioRepository.savedCategoryId = selectedCategoryId
        RadioRepository.savedSearchExpanded = searchExpanded
        RadioRepository.savedSearchQuery = searchQuery
    }

    BackHandler {
        if (searchExpanded) {
            searchQuery = ""
            searchExpanded = false
        } else {
            onBack()
        }
    }

    var remoteStations by remember {
        val cached = when (filterTab) {
            RadioFilterTab.All -> RadioRepository.peekCachedBroadcasts(selectedCategoryId, selectedProvinceCode)
            RadioFilterTab.Listenback -> RadioRepository.peekCachedListenback()
            RadioFilterTab.Favorites -> null
        }
        mutableStateOf(cached.orEmpty())
    }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var statusTip by remember { mutableStateOf("") }

    val categories = RadioRepository.categories
    val provinces = RadioRepository.provinces
    val favorites = RadioRepository.favorites
    val allStationsIndex = RadioRepository.allStationsIndex
    val indexProgress = RadioRepository.indexProgress
    val favoriteIds by remember {
        derivedStateOf { favorites.mapTo(HashSet()) { it.id } }
    }

    LaunchedEffect(statusTip) {
        if (statusTip.isNotEmpty()) {
            delay(2_400)
            statusTip = ""
        }
    }

    LaunchedEffect(Unit) {
        RadioRepository.init(context)
        RadioRepository.ensureFiltersLoaded()
        // 未构建过全量 32 省电台索引时，进入 FM 电台列表即在后台异步拉取匹配，不必等到打开搜索时才开始等。
        RadioRepository.ensureNationalSearchIndexAsync()
    }

    // 若此前首次异步索引因网络中断未完成，展开搜索框时可再触发一次补拉（已缓存时会直接跳过）
    LaunchedEffect(searchExpanded) {
        if (searchExpanded) {
            RadioRepository.ensureNationalSearchIndexAsync()
        }
    }

    suspend fun reloadRemote(force: Boolean = false) {
        val cached = if (!force) {
            when (filterTab) {
                RadioFilterTab.All -> RadioRepository.peekCachedBroadcasts(selectedCategoryId, selectedProvinceCode)
                RadioFilterTab.Listenback -> RadioRepository.peekCachedListenback()
                RadioFilterTab.Favorites -> favorites.toList()
            }
        } else {
            null
        }
        if (cached != null) {
            remoteStations = cached
            loading = false
            errorMsg = ""
            return
        }
        loading = true
        errorMsg = ""
        val provLabel = if (selectedProvinceCode == "0") {
            ""
        } else {
            provinces.firstOrNull { it.code == selectedProvinceCode }?.name.orEmpty()
        }
        val result = when (filterTab) {
            RadioFilterTab.All -> RadioRepository.fetchBroadcasts(selectedCategoryId, selectedProvinceCode, provLabel, force = force)
            RadioFilterTab.Listenback -> RadioRepository.fetchListenbackList(force = force)
            RadioFilterTab.Favorites -> Result.success(favorites.toList())
        }
        loading = false
        result.fold(
            onSuccess = { list -> remoteStations = list },
            onFailure = { err -> errorMsg = err.message ?: "电台列表加载失败" },
        )
    }

    LaunchedEffect(filterTab, selectedCategoryId, selectedProvinceCode) {
        if (filterTab == RadioFilterTab.Favorites) {
            loading = false
            errorMsg = ""
            RadioRepository.refreshStaleFavorites()
        } else {
            reloadRemote()
        }
    }

    val baseStations = when (filterTab) {
        RadioFilterTab.Favorites -> favorites.toList()
        RadioFilterTab.All, RadioFilterTab.Listenback -> remoteStations
    }

    val isSearching = searchExpanded && searchQuery.isNotBlank()
    val searchPool = remember(searchExpanded, allStationsIndex, baseStations, if (searchExpanded) favorites.toList() else null) {
        if (!searchExpanded) {
            emptyList()
        } else {
            val totalCap = allStationsIndex.size + baseStations.size + favorites.size
            val seen = HashSet<String>(totalCap)
            buildList(totalCap) {
                for (s in allStationsIndex) if (seen.add(s.id)) add(s)
                for (s in baseStations) if (seen.add(s.id)) add(s)
                for (s in favorites) if (seen.add(s.id)) add(s)
            }
        }
    }
    val shownStations = remember(baseStations, searchPool, searchExpanded, searchQuery) {
        val kw = searchQuery.trim().lowercase()
        if (!searchExpanded || kw.isEmpty()) {
            baseStations.distinctBy { it.id }
        } else {
            searchPool.filter {
                it.name.lowercase().contains(kw) ||
                    it.subtitle.lowercase().contains(kw) ||
                    it.provinceName.lowercase().contains(kw) ||
                    it.freqTag.lowercase().contains(kw)
            }
        }
    }

    val selectedProvinceName = remember(provinces, selectedProvinceCode) {
        if (selectedProvinceCode == "0") {
            "全国"
        } else {
            provinces.firstOrNull { it.code == selectedProvinceCode }?.name
                ?: RadioRepository.lastProvinceName.takeIf { RadioRepository.lastProvinceCode == selectedProvinceCode }
                ?: "地区"
        }
    }

    val barBottomInset = if (activeRadio != null) 88.dp else 20.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
        ) {
            if (!searchExpanded) {
                ScreenHeader(
                    title = "全国电台",
                    onBack = onBack,
                    actions = {
                        if (filterTab == RadioFilterTab.All) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                    .border(
                                        0.8.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                        RoundedCornerShape(18.dp),
                                    )
                                    .bounceClick(scaleDown = 0.94f) { showProvinceSheet = true }
                                    .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LocationOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = selectedProvinceName,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                    maxLines = 1,
                                )
                                Icon(
                                    imageVector = Icons.Filled.ArrowDropDown,
                                    contentDescription = "切换地区",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                        }

                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .bounceClick(scaleDown = 0.9f) { searchExpanded = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "搜索电台",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    },
                )
            } else {
                // 顶栏原地展开的胶囊搜索框
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(21.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .border(
                                0.8.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                                RoundedCornerShape(21.dp),
                            )
                            .padding(horizontal = 14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "搜索电台名或当前节目…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "清除",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "取消",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                searchQuery = ""
                                searchExpanded = false
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }

            // 固定第一行主分段：全部 / ★ 收藏 / 央广回听
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
            ) {
                SelectablePill(
                    label = "全部",
                    selected = filterTab == RadioFilterTab.All && !isSearching,
                    onClick = {
                        filterTab = RadioFilterTab.All
                        searchExpanded = false
                        searchQuery = ""
                    },
                    modifier = Modifier.weight(1f),
                )
                SelectablePill(
                    label = "★ 收藏 ${favorites.size}",
                    selected = filterTab == RadioFilterTab.Favorites && !isSearching,
                    onClick = {
                        filterTab = RadioFilterTab.Favorites
                        searchExpanded = false
                        searchQuery = ""
                    },
                    modifier = Modifier.weight(1f),
                )
                SelectablePill(
                    label = "央广回听",
                    selected = filterTab == RadioFilterTab.Listenback && !isSearching,
                    onClick = {
                        filterTab = RadioFilterTab.Listenback
                        searchExpanded = false
                        searchQuery = ""
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            if (searchExpanded && indexProgress != null) {
                val (done, total) = indexProgress
                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    LinearProgressIndicator(
                        progress = { (done.toFloat() / total.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(2.5.dp).clip(CircleShape),
                    )
                    Text(
                        text = "正在索引全国各省市电台 ($done/$total)… 输入城市或台名即可直接搜索",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            // 仅「全部」且非搜索态展示横向内容分类筛选
            AnimatedVisibility(visible = filterTab == RadioFilterTab.All && !isSearching && categories.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 10.dp),
                ) {
                    items(categories, key = { "rcat-${it.id}" }) { cat ->
                        SelectablePill(
                            label = cat.name,
                            selected = selectedCategoryId == cat.id,
                            onClick = { selectedCategoryId = cat.id },
                        )
                    }
                }
            }

            // 列表主体
            when {
                loading -> {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Text(
                                text = "正在获取全国广播台表…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 10.dp),
                            )
                        }
                    }
                }

                errorMsg.isNotEmpty() && shownStations.isEmpty() -> {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = errorMsg,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Spacer(Modifier.height(10.dp))
                            SelectablePill(
                                label = "重试",
                                selected = true,
                                onClick = { scope.launch { reloadRemote(force = true) } },
                            )
                        }
                    }
                }

                shownStations.isEmpty() -> {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = when {
                                searchQuery.isNotBlank() -> "没有匹配「$searchQuery」的电台"
                                filterTab == RadioFilterTab.Favorites -> "暂无收藏电台，点击列表右侧星标即可收藏"
                                else -> "当前筛选条件下暂无电台"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                else -> {
                    val cardColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                    val lastIdx = shownStations.lastIndex
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(top = 2.dp, bottom = barBottomInset),
                    ) {
                        itemsIndexed(
                            items = shownStations,
                            key = { _, station -> station.id },
                        ) { index, station ->
                            val isFirst = index == 0
                            val isLast = index == lastIdx
                            val rowShape = RoundedCornerShape(
                                topStart = if (isFirst) 22.dp else 0.dp,
                                topEnd = if (isFirst) 22.dp else 0.dp,
                                bottomStart = if (isLast) 22.dp else 0.dp,
                                bottomEnd = if (isLast) 22.dp else 0.dp,
                            )
                            val isCurrent = activeRadio?.id == station.id
                            val liked = station.id in favoriteIds
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = rowShape,
                                color = cardColor,
                                tonalElevation = 2.dp,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = 12.dp,
                                            end = 12.dp,
                                            top = if (isFirst) 6.dp else 0.dp,
                                            bottom = if (isLast) 6.dp else 0.dp,
                                        ),
                                ) {
                                    RadioStationRow(
                                        station = station,
                                        isCurrent = isCurrent,
                                        isPlaying = isCurrent && radioIsPlaying,
                                        liked = liked,
                                        onPlay = { onPlayStation(station, shownStations) },
                                        onToggleLike = {
                                            val added = RadioRepository.toggleFavorite(station)
                                            statusTip = if (added) "已收藏《${station.name}》" else "已取消收藏"
                                        },
                                    )
                                    if (!isLast) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 62.dp),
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

        if (activeRadio != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
            ) {
                RadioPlayerBar(
                    station = activeRadio,
                    program = activeProgram,
                    liveProgram = liveProgram,
                    isPlaying = radioIsPlaying,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    playButtonStyle = playButtonStyle,
                    onToggle = onTogglePlayback,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onOpen = onOpenPlayer,
                )
            }
        }

        FloatingStatusPill(
            message = statusTip,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (activeRadio != null) 84.dp else 20.dp),
        )
    }

    if (showProvinceSheet) {
        ModalBottomSheet(
            onDismissRequest = { showProvinceSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 24.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "选择地区",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        text = "${provinces.size} 个地区",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(14.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    val list = provinces.ifEmpty { listOf(RadioProvince("0", "全部地区")) }
                    list.forEach { province ->
                        SelectablePill(
                            label = province.name,
                            selected = selectedProvinceCode == province.code,
                            onClick = {
                                selectedProvinceCode = province.code
                                RadioRepository.saveLastProvince(province.code, province.name)
                                showProvinceSheet = false
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioStationRow(
    station: RadioStation,
    isCurrent: Boolean,
    isPlaying: Boolean,
    liked: Boolean,
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onPlay)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioStationThumb(
            station = station,
            size = 48.dp,
            cornerRadius = 12.dp,
            isPlaying = isPlaying,
            showPlayingOverlay = isCurrent,
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = station.name,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 15.sp,
                ),
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val cleanTag = if (station.freqTag == "FM 直播") "正在直播" else station.freqTag
            val cleanSub = station.subtitle.takeUnless { it == "暂无节目单" }.orEmpty()
            val metaLine = buildList {
                if (station.provinceName.isNotBlank()) add(station.provinceName)
                add(cleanTag)
                if (cleanSub.isNotBlank()) add(cleanSub)
            }.joinToString(" · ")
            Text(
                text = metaLine,
                style = MaterialTheme.typography.bodySmall,
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }

        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .bounceClick(scaleDown = 0.85f, onClick = onToggleLike),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(if (liked) R.drawable.ic_star_filled else R.drawable.ic_star_outline),
                contentDescription = if (liked) "取消收藏" else "收藏电台",
                tint = if (liked) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                },
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun RadioStationThumb(
    station: RadioStation,
    size: Dp,
    cornerRadius: Dp,
    isPlaying: Boolean,
    showPlayingOverlay: Boolean,
) {
    val fallbackPalette = remember(station.id) {
        val hues = listOf(
            Color(0xFF4E8D9C),
            Color(0xFF6B7BA6),
            Color(0xFF8C7284),
            Color(0xFF5D8A78),
            Color(0xFFA07B60),
        )
        hues[abs(station.id.hashCode()) % hues.size]
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(fallbackPalette.copy(alpha = 0.24f)),
        contentAlignment = Alignment.Center,
    ) {
        if (station.coverUrl.isNotBlank()) {
            AsyncImage(
                model = station.coverUrl,
                contentDescription = station.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = station.name.take(1).ifBlank { "FM" },
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        if (showPlayingOverlay) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                RadioEqBars(active = isPlaying)
            }
        }
    }
}

@Composable
private fun RadioEqBars(active: Boolean) {
    val transition = rememberInfiniteTransition(label = "radio_eq")
    val bar1 by transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq1",
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.9f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(340, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq2",
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(490, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq3",
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.height(16.dp),
    ) {
        listOf(
            if (active) bar1 else 0.45f,
            if (active) bar2 else 0.7f,
            if (active) bar3 else 0.45f,
        ).forEach { ratio ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight(ratio)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}

/**
 * 电台两页横滑全屏沉浸详情页（延续首页「封面 ⇄ 歌词」全屏双点交互，不再使用弹框样式）：
 * - 第 0 页：台标动态渐变流光播控页（首屏醒目展示当前正在直播的节目名称 + 回听态「回到直播」 + 定时 + 收藏）；
 * - 第 1 页：今日节目单时间轴（向右横滑直达，点播往期回听或切回实时直播）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RadioPlayerScreen(
    station: RadioStation,
    program: RadioProgram?,
    liveProgram: RadioProgram?,
    isPlaying: Boolean,
    positionMs: State<Long>,
    durationMs: State<Long>,
    backdropAlpha: Float,
    playButtonStyle: PlayButtonStyle,
    sleepRemainingMs: Long,
    radioError: String?,
    onTogglePlayback: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onBackToLive: () -> Unit,
    onPlayProgram: (RadioProgram) -> Unit,
    onStartSleepTimer: (Int) -> Unit,
    onCancelSleepTimer: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val scope = rememberCoroutineScope()

    var programs by remember { mutableStateOf<List<RadioProgram>>(emptyList()) }
    var programsLoading by remember { mutableStateOf(false) }
    var programsError by remember { mutableStateOf("") }
    var showTimerOptions by remember { mutableStateOf(false) }
    var tipMsg by remember { mutableStateOf("") }

    val favorites = RadioRepository.favorites
    val liked = favorites.any { it.id == station.id }
    val activeCover = program?.coverUrl?.takeIf { it.isNotBlank() } ?: station.coverUrl
    val isReplay = program != null
    val resolvedLiveProgram = remember(programs, liveProgram, station.id) {
        val nowMs = System.currentTimeMillis()
        liveProgram ?: programs.firstOrNull { it.isLiveAt(nowMs) }
    }

    LaunchedEffect(tipMsg) {
        if (tipMsg.isNotEmpty()) {
            delay(2_200)
            tipMsg = ""
        }
    }

    LaunchedEffect(station.id) {
        programsLoading = true
        programsError = ""
        RadioRepository.fetchTodayPrograms(station).fold(
            onSuccess = { list ->
                programs = list
                val nowMs = System.currentTimeMillis()
                val currentLive = list.firstOrNull { it.isLiveAt(nowMs) }
                if (currentLive != null && PlaybackHub.activeRadio?.id == station.id) {
                    PlaybackHub.liveProgram = currentLive
                }
            },
            onFailure = { programsError = it.message ?: "节目单加载失败" },
        )
        programsLoading = false
    }

    // 跨整点 / 当前节目结束时间到达时自动切换到下一档节目名
    LaunchedEffect(station.id, resolvedLiveProgram?.id, resolvedLiveProgram?.endTimeMs, programs.size) {
        val nowMs = System.currentTimeMillis()
        val endMs = resolvedLiveProgram?.endTimeMs ?: 0L
        val waitMs = if (endMs > nowMs) (endMs - nowMs + 1_500L).coerceIn(5_000L, 60 * 60_000L) else 60_000L
        delay(waitMs)
        val refreshedNow = System.currentTimeMillis()
        val nextLive = programs.firstOrNull { it.isLiveAt(refreshedNow) }
        if (nextLive != null && PlaybackHub.activeRadio?.id == station.id) {
            PlaybackHub.liveProgram = nextLive
        } else {
            RadioRepository.fetchTodayPrograms(station, force = true).onSuccess { freshList ->
                programs = freshList
                val freshLive = freshList.firstOrNull { it.isLiveAt(System.currentTimeMillis()) }
                if (PlaybackHub.activeRadio?.id == station.id) {
                    PlaybackHub.liveProgram = freshLive
                }
            }
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            AmbientCoverBackdrop(
                coverUrl = activeCover,
                intensity = backdropAlpha,
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                // 顶栏：返回键 + 双点翻页指示器 + 快捷切换节目单按钮
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .bounceClick(scaleDown = 0.9f, onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    // 极简双点页码指示器
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        repeat(2) { idx ->
                            val selected = pagerState.currentPage == idx
                            val w by animateDpAsState(if (selected) 18.dp else 6.dp, label = "rdot_w")
                            Box(
                                modifier = Modifier
                                    .width(w)
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
                                        },
                                    ),
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .bounceClick(scaleDown = 0.93f) {
                                val nextPage = if (pagerState.currentPage == 0) 1 else 0
                                scope.launch { pagerState.animateScrollToPage(nextPage) }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.List,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (pagerState.currentPage == 0) "节目单" else "播控",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { pageIndex ->
                    if (pageIndex == 0) {
                        // ---- Page 0：全屏沉浸播控页 ----
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Spacer(Modifier.height(12.dp))

                            Box(
                                modifier = Modifier
                                    .size(236.dp)
                                    .shadow(18.dp, RoundedCornerShape(30.dp))
                                    .clip(RoundedCornerShape(30.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (activeCover.isNotBlank()) {
                                    AsyncImage(
                                        model = activeCover,
                                        contentDescription = station.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_radio),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(76.dp),
                                    )
                                }
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            ) {
                                Text(
                                    text = program?.name ?: station.name,
                                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(8.dp))

                                val programHeadline = if (isReplay) {
                                    "回听 · ${station.name}"
                                } else {
                                    val liveTitle = (
                                        resolvedLiveProgram?.name?.takeIf { it.isNotBlank() }
                                            ?: station.subtitle.takeIf { it.isNotBlank() }
                                            ?: "在线广播"
                                        )
                                        .removePrefix("正在直播：")
                                        .removePrefix("正在直播:")
                                        .trim()
                                    val timeRange = resolvedLiveProgram?.let {
                                        if (it.startLabel.isNotBlank() && it.startLabel != "--:--") {
                                            "（${it.startLabel}-${it.endLabel}）"
                                        } else {
                                            ""
                                        }
                                    }.orEmpty()
                                    "正在直播：$liveTitle$timeRange"
                                }

                                Text(
                                    text = programHeadline,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = if (isReplay) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )

                                val detailChip = when {
                                    isReplay -> "节目回听"
                                    station.freqTag.startsWith("FM ") && station.freqTag != "FM 直播" -> {
                                        if (station.provinceName.isNotBlank()) {
                                            "${station.provinceName} · ${station.freqTag}"
                                        } else {
                                            station.freqTag
                                        }
                                    }
                                    station.provinceName.isNotBlank() -> station.provinceName
                                    else -> ""
                                }
                                if (detailChip.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                            .padding(horizontal = 10.dp, vertical = 3.dp),
                                    ) {
                                        Text(
                                            text = detailChip,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }

                                if (!radioError.isNullOrBlank()) {
                                    Text(
                                        text = radioError,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(top = 8.dp),
                                    )
                                }
                            }

                            // 中部进度区：直播声波条 vs 回听流体进度条（仅展示 FluidSeekBar 自带时间，不重复）
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                if (isReplay) {
                                    if (station.streamUrl.isNotBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .padding(bottom = 10.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                                .border(
                                                    0.8.dp,
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                                    RoundedCornerShape(14.dp),
                                                )
                                                .bounceClick(scaleDown = 0.94f, onClick = onBackToLive)
                                                .padding(horizontal = 12.dp, vertical = 5.dp),
                                        ) {
                                            Text(
                                                text = "● 回到实时直播",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    FluidSeekBar(
                                        positionMs = positionMs.value,
                                        durationMs = durationMs.value,
                                        enabled = durationMs.value > 0L,
                                        onSeek = onSeek,
                                    )
                                } else {
                                    RadioWaveStrip(active = isPlaying)
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = if (isPlaying) "● 实时广播直播中" else "已暂停直播",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                        color = if (isPlaying) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }

                            // 定时开关展开面板
                            AnimatedVisibility(visible = showTimerOptions) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                ) {
                                    if (sleepRemainingMs > 0L) {
                                        SelectablePill(
                                            label = "关闭定时",
                                            selected = false,
                                            onClick = {
                                                onCancelSleepTimer()
                                                showTimerOptions = false
                                                tipMsg = "已取消定时关闭"
                                            },
                                        )
                                    }
                                    listOf(15, 30, 45, 60).forEach { mins ->
                                        SelectablePill(
                                            label = "${mins} 分钟",
                                            selected = false,
                                            onClick = {
                                                onStartSleepTimer(mins)
                                                showTimerOptions = false
                                                tipMsg = "将在 ${mins} 分钟后停止播放"
                                            },
                                        )
                                    }
                                }
                            }

                            // 底部主控按钮行
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (sleepRemainingMs > 0L) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                            },
                                        )
                                        .bounceClick(scaleDown = 0.9f) { showTimerOptions = !showTimerOptions },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_timer),
                                        contentDescription = "定时关闭",
                                        tint = if (sleepRemainingMs > 0L) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.size(20.dp),
                                    )
                                }

                                IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_skip_previous),
                                        contentDescription = "上一台",
                                        modifier = Modifier.size(28.dp),
                                    )
                                }

                                val dur = durationMs.value
                                val ringProg = if (isReplay && dur > 0L) {
                                    (positionMs.value.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                                } else if (isPlaying) {
                                    1f
                                } else {
                                    0f
                                }
                                MorphingPlayButton(
                                    isPlaying = isPlaying,
                                    style = playButtonStyle,
                                    progress = ringProg,
                                    size = 62.dp,
                                    iconSize = 26.dp,
                                    onClick = onTogglePlayback,
                                )

                                IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_skip_next),
                                        contentDescription = "下一台",
                                        modifier = Modifier.size(28.dp),
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (liked) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                            },
                                        )
                                        .bounceClick(scaleDown = 0.88f) {
                                            val added = RadioRepository.toggleFavorite(station)
                                            tipMsg = if (added) "已收藏电台" else "已取消收藏"
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        painter = painterResource(
                                            if (liked) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
                                        ),
                                        contentDescription = if (liked) "取消收藏" else "收藏",
                                        tint = if (liked) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    } else {
                        // ---- Page 1：今日节目单时间轴 ----
                        val nowMs = System.currentTimeMillis()
                        Column(Modifier.fillMaxSize()) {
                            Text(
                                text = "${station.name} · 今日节目单",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.padding(vertical = 6.dp),
                            )

                            when {
                                programsLoading -> {
                                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator()
                                    }
                                }

                                programsError.isNotEmpty() -> {
                                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = programsError,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }

                                programs.isEmpty() -> {
                                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "今日暂无节目单信息",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }

                                else -> {
                                    LazyColumn(
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        contentPadding = PaddingValues(vertical = 8.dp),
                                    ) {
                                        itemsIndexed(programs, key = { idx, p -> "${p.id}_$idx" }) { _, item ->
                                            val liveNow = item.isLiveAt(nowMs)
                                            val upcoming = item.isUpcomingAt(nowMs)
                                            val canReplay = item.replayUrl.isNotBlank() && !liveNow
                                            val activeThisReplay = program?.id == item.id

                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .clickable(enabled = canReplay || (liveNow && station.streamUrl.isNotBlank())) {
                                                        if (liveNow) {
                                                            onBackToLive()
                                                            tipMsg = "已切换回实时直播"
                                                        } else if (canReplay) {
                                                            onPlayProgram(item)
                                                            tipMsg = "开始回听：${item.name}"
                                                        }
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                // 时间轴节点圆点
                                                Box(
                                                    modifier = Modifier
                                                        .size(9.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            when {
                                                                liveNow || activeThisReplay -> MaterialTheme.colorScheme.primary
                                                                upcoming -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
                                                                else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                                            },
                                                        ),
                                                )
                                                Spacer(Modifier.width(12.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        text = "${item.startLabel} - ${item.endLabel}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (liveNow || activeThisReplay) {
                                                            MaterialTheme.colorScheme.primary
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                    )
                                                    Text(
                                                        text = item.name,
                                                        style = MaterialTheme.typography.bodyMedium.copy(
                                                            fontWeight = if (liveNow || activeThisReplay) {
                                                                FontWeight.Bold
                                                            } else {
                                                                FontWeight.Medium
                                                            },
                                                        ),
                                                        color = if (upcoming) {
                                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f)
                                                        } else if (liveNow || activeThisReplay) {
                                                            MaterialTheme.colorScheme.primary
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurface
                                                        },
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.padding(top = 2.dp),
                                                    )
                                                }
                                                val tagText = when {
                                                    activeThisReplay -> "回听中"
                                                    liveNow -> "● 直播中"
                                                    canReplay -> "回听"
                                                    upcoming -> "未开播"
                                                    else -> null
                                                }
                                                if (tagText != null) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(
                                                                if (liveNow || activeThisReplay) {
                                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                                                } else {
                                                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                                                },
                                                            )
                                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                                    ) {
                                                        Text(
                                                            text = tagText,
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontWeight = FontWeight.SemiBold,
                                                            ),
                                                            color = if (liveNow || activeThisReplay) {
                                                                MaterialTheme.colorScheme.primary
                                                            } else {
                                                                MaterialTheme.colorScheme.onSurfaceVariant
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            FloatingStatusPill(
                message = tipMsg,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp),
            )
        }
    }
}

@Composable
private fun RadioWaveStrip(active: Boolean) {
    val transition = rememberInfiniteTransition(label = "radio_wave_strip")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "wave_phase",
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(26.dp),
    ) {
        val seeds = listOf(0.35f, 0.7f, 0.45f, 0.9f, 0.55f, 1.0f, 0.6f, 0.85f, 0.4f, 0.75f, 0.5f, 0.35f)
        seeds.forEachIndexed { idx, base ->
            val dynamic = if (!active) {
                0.24f
            } else {
                val shift = if (idx % 2 == 0) phase else 1f - phase
                (0.28f + base * 0.72f * (0.45f + 0.55f * shift)).coerceIn(0.22f, 1f)
            }
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight(dynamic)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(
                            alpha = if (active) 0.75f else 0.3f,
                        ),
                    ),
            )
        }
    }
}
