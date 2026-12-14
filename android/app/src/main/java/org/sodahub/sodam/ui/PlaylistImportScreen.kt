package org.sodahub.sodam.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import uniffi.sodam_ffi.ImportedPlaylistSource
import uniffi.sodam_ffi.ImportedSourceTrack
import uniffi.sodam_ffi.PlaylistSummary
import uniffi.sodam_ffi.SodaClient
import uniffi.sodam_ffi.SodaException
import uniffi.sodam_ffi.Track

internal sealed interface PlaylistImportEvent {
    data class Notice(val message: String) : PlaylistImportEvent
    data object RefreshPlaylists : PlaylistImportEvent
}

internal enum class PlaylistImportStep {
    Input,
    Preview,
    Commit,
    Result,
}

internal enum class ImportFilter(val label: String) {
    All("全部"),
    Exact("精准"),
    Fuzzy("需核对"),
    Unmatched("未匹配"),
}

internal data class ImportTrackItem(
    val index: Int,
    val source: ImportedSourceTrack,
    val tier: String = "pending",
    val selectedTrack: Track? = null,
    val candidates: List<Track> = emptyList(),
    val checked: Boolean = false,
    val matching: Boolean = false,
)

@Stable
internal class PlaylistImportState {
    var step by mutableStateOf(PlaylistImportStep.Input)
    var inputModeIsText by mutableStateOf(false)
    var rawInput by mutableStateOf("")
    var parsing by mutableStateOf(false)
    var parseError by mutableStateOf("")

    var sourceName by mutableStateOf("")
    var suggestedTitle by mutableStateOf("")
    val items = mutableStateListOf<ImportTrackItem>()

    var matchingRunning by mutableStateOf(false)
    var matchedCount by mutableIntStateOf(0)
    var filter by mutableStateOf(ImportFilter.All)

    var createNewPlaylist by mutableStateOf(true)
    var targetPlaylistName by mutableStateOf("")
    var targetIsPrivate by mutableStateOf(false)
    var selectedExistingPlaylistId by mutableStateOf<String?>(null)

    var committing by mutableStateOf(false)
    var commitTotalBatches by mutableIntStateOf(0)
    var commitDoneBatches by mutableIntStateOf(0)
    var commitError by mutableStateOf("")

    var resultPlaylistId by mutableStateOf("")
    var resultPlaylistName by mutableStateOf("")
    var resultImportedCount by mutableIntStateOf(0)
    var parseJob: Job? = null
    var matchJob: Job? = null
    var commitJob: Job? = null
    val events = MutableSharedFlow<PlaylistImportEvent>(extraBufferCapacity = 8)

    val isRunning: Boolean
        get() = parsing || matchingRunning || committing

    val hasBanner: Boolean
        get() = isRunning || step != PlaylistImportStep.Input

    fun reset() {
        parseJob?.cancel()
        parseJob = null
        matchJob?.cancel()
        matchJob = null
        commitJob?.cancel()
        commitJob = null
        step = PlaylistImportStep.Input
        parsing = false
        parseError = ""
        sourceName = ""
        suggestedTitle = ""
        items.clear()
        matchingRunning = false
        matchedCount = 0
        filter = ImportFilter.All
        createNewPlaylist = true
        targetPlaylistName = ""
        targetIsPrivate = false
        selectedExistingPlaylistId = null
        committing = false
        commitTotalBatches = 0
        commitDoneBatches = 0
        commitError = ""
        resultPlaylistId = ""
        resultPlaylistName = ""
        resultImportedCount = 0
    }
}

private const val IMPORT_MATCH_CONCURRENCY = 4
private const val IMPORT_APPEND_BATCH_SIZE = 50

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistImportScreen(
    importState: PlaylistImportState,
    client: SodaClient,
    scope: CoroutineScope,
    existingPlaylists: List<PlaylistSummary>,
    bottomInset: Dp,
    onBack: () -> Unit,
    onToast: (String) -> Unit,
    onOpenImportedPlaylist: (PlaylistSummary) -> Unit,
    onRefreshPlaylists: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var candidateSheetIndex by mutableStateOf<Int?>(null)
    var manualSearchIndex by mutableStateOf<Int?>(null)
    var manualQuery by mutableStateOf("")
    var manualSearching by mutableStateOf(false)
    var manualResults by mutableStateOf<List<Track>>(emptyList())
    var manualError by mutableStateOf("")

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val content = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            if (content.isNullOrBlank()) {
                onToast("未能读取到有效文本内容")
            } else {
                importState.inputModeIsText = true
                importState.rawInput = content
                importState.parseError = ""
            }
        }
    }

    fun startMatchingAll() {
        importState.matchJob?.cancel()
        val snapshot = importState.items.toList()
        if (snapshot.isEmpty()) return
        importState.matchingRunning = true
        importState.matchedCount = snapshot.count { it.tier != "pending" }
        importState.matchJob = scope.launch {
            try {
                val limiter = Semaphore(IMPORT_MATCH_CONCURRENCY)
                coroutineScope {
                    snapshot.map { item ->
                        async {
                            if (item.tier != "pending") return@async
                            limiter.withPermit {
                                val cur = importState.items.getOrNull(item.index) ?: return@withPermit
                                importState.items[item.index] = cur.copy(matching = true)
                                val matched = runCatching {
                                    withContext(Dispatchers.IO) {
                                        client.matchImportedTrack(
                                            item.source.title,
                                            item.source.artists,
                                            item.source.durationMs,
                                        )
                                    }
                                }.getOrNull()
                                val updated = if (matched != null) {
                                    val best = matched.best
                                    // 仅“精准”默认勾选；“需核对”保留候选供用户确认，避免纯音乐/同名歌误导入。
                                    cur.copy(
                                        tier = matched.tier,
                                        selectedTrack = best,
                                        candidates = matched.candidates,
                                        checked = matched.tier == "exact" && best != null,
                                        matching = false,
                                    )
                                } else {
                                    cur.copy(
                                        tier = "none",
                                        selectedTrack = null,
                                        candidates = emptyList(),
                                        checked = false,
                                        matching = false,
                                    )
                                }
                                if (item.index in importState.items.indices) {
                                    importState.items[item.index] = updated
                                }
                                importState.matchedCount = importState.items.count { it.tier != "pending" }
                            }
                        }
                    }.awaitAll()
                }
                val exactDone = importState.items.count { it.tier == "exact" }
                importState.events.tryEmit(
                    PlaylistImportEvent.Notice(
                        "《${importState.suggestedTitle}》匹配完成：精准 $exactDone / ${importState.items.size} 首",
                    ),
                )
            } catch (ce: CancellationException) {
                // 取消时把还在转圈的条目标回 pending / none，保持页面可编辑状态。
                for (idx in importState.items.indices) {
                    val cur = importState.items[idx]
                    if (cur.matching) {
                        importState.items[idx] = cur.copy(matching = false)
                    }
                }
                throw ce
            } finally {
                importState.matchingRunning = false
            }
        }
    }

    fun startParseAndMatch() {
        val text = importState.rawInput.trim()
        if (text.isEmpty() || importState.parsing) return
        importState.parseJob?.cancel()
        importState.parsing = true
        importState.parseError = ""
        importState.parseJob = scope.launch {
            try {
                val parsed: ImportedPlaylistSource = withContext(Dispatchers.IO) {
                    client.parsePlaylistImportInput(text)
                }
                importState.sourceName = parsed.sourceName
                val cleanTitle = parsed.playlistTitle.trim().take(PLAYLIST_NAME_MAX_CHARS)
                    .ifBlank { "导入歌单" }
                importState.suggestedTitle = cleanTitle
                importState.targetPlaylistName = cleanTitle
                importState.createNewPlaylist = true
                importState.selectedExistingPlaylistId = existingPlaylists.firstOrNull()?.id
                importState.items.clear()
                parsed.tracks.forEachIndexed { idx, src ->
                    importState.items += ImportTrackItem(index = idx, source = src)
                }
                importState.matchedCount = 0
                importState.filter = ImportFilter.All
                importState.step = PlaylistImportStep.Preview
                startMatchingAll()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: SodaException) {
                val msg = e.readable()
                importState.parseError = msg
                importState.events.tryEmit(PlaylistImportEvent.Notice("歌单解析失败：$msg"))
            } finally {
                importState.parsing = false
            }
        }
    }

    fun executeCommit() {
        if (importState.committing) return
        val selectedIds = importState.items
            .asSequence()
            .filter { it.checked && it.selectedTrack != null }
            .mapNotNull { it.selectedTrack?.id }
            .distinct()
            .toList()
        if (selectedIds.isEmpty()) {
            importState.commitError = "请先至少选择一首已匹配的歌曲"
            return
        }

        val creatingNew = importState.createNewPlaylist
        val targetName = importState.targetPlaylistName.trim()
        if (creatingNew) {
            if (targetName.isEmpty()) {
                importState.commitError = "请输入歌单名称"
                return
            }
            if (targetName.length > PLAYLIST_NAME_MAX_CHARS) {
                importState.commitError = "歌单名称不能超过 $PLAYLIST_NAME_MAX_CHARS 个字符"
                return
            }
        }
        val existingTarget = if (!creatingNew) {
            existingPlaylists.firstOrNull { it.id == importState.selectedExistingPlaylistId }
        } else {
            null
        }
        if (!creatingNew && existingTarget == null) {
            importState.commitError = "请选择一个已有自建歌单"
            return
        }

        val batches = selectedIds.chunked(IMPORT_APPEND_BATCH_SIZE)
        importState.commitJob?.cancel()
        importState.committing = true
        importState.commitError = ""
        importState.commitTotalBatches = batches.size
        importState.commitDoneBatches = 0

        importState.commitJob = scope.launch {
            var writtenCount = 0
            var resolvedPlaylistId = existingTarget?.id.orEmpty()
            val resolvedName = if (creatingNew) targetName else existingTarget!!.name
            try {
                if (creatingNew) {
                    resolvedPlaylistId = withContext(Dispatchers.IO) {
                        client.createPlaylist(targetName, importState.targetIsPrivate, emptyList())
                    }
                    if (resolvedPlaylistId.isBlank()) {
                        // 个别情况下创建回包未带 id 时从我的歌单按名字反查
                        val mine = withContext(Dispatchers.IO) { client.myPlaylists() }
                        resolvedPlaylistId = mine.firstOrNull { it.name == targetName }?.id.orEmpty()
                    }
                }
                if (resolvedPlaylistId.isBlank()) {
                    val msg = "未能获取目标歌单 ID，请稍后到「我的歌单」查看"
                    importState.commitError = msg
                    importState.events.tryEmit(PlaylistImportEvent.Notice(msg))
                    return@launch
                }

                for ((batchIdx, batch) in batches.withIndex()) {
                    withContext(Dispatchers.IO) {
                        client.appendPlaylistTracks(resolvedPlaylistId, batch)
                    }
                    writtenCount += batch.size
                    importState.commitDoneBatches = batchIdx + 1
                }

                importState.events.tryEmit(PlaylistImportEvent.RefreshPlaylists)
                onRefreshPlaylists()
                importState.resultPlaylistId = resolvedPlaylistId
                importState.resultPlaylistName = resolvedName
                importState.resultImportedCount = writtenCount
                importState.step = PlaylistImportStep.Result
                importState.events.tryEmit(
                    PlaylistImportEvent.Notice("歌单《$resolvedName》已导入 $writtenCount 首歌曲"),
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: SodaException) {
                val msg = if (writtenCount > 0) {
                    "已写入 $writtenCount 首，后续批次失败：${e.readable()}"
                } else {
                    e.readable()
                }
                importState.commitError = msg
                importState.events.tryEmit(PlaylistImportEvent.Notice(msg))
                if (writtenCount > 0 || creatingNew) {
                    importState.events.tryEmit(PlaylistImportEvent.RefreshPlaylists)
                    onRefreshPlaylists()
                }
            } finally {
                importState.committing = false
            }
        }
    }

    fun minimizeToBackground() {
        if (importState.isRunning) {
            onToast("已在后台继续导入，可在发现页顶部随时查看")
        }
        onBack()
    }

    fun handleBackPress() {
        if (importState.isRunning) {
            minimizeToBackground()
            return
        }
        when (importState.step) {
            PlaylistImportStep.Input -> onBack()
            PlaylistImportStep.Preview -> importState.step = PlaylistImportStep.Input
            PlaylistImportStep.Commit -> importState.step = PlaylistImportStep.Preview
            PlaylistImportStep.Result -> {
                importState.reset()
                onBack()
            }
        }
    }

    BackHandler { handleBackPress() }

    val exactCount = importState.items.count { it.tier == "exact" }
    val fuzzyCount = importState.items.count { it.tier == "fuzzy" }
    val noneCount = importState.items.count { it.tier == "none" }
    val selectedCount = importState.items.count { it.checked && it.selectedTrack != null }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        ScreenHeader(
            title = when (importState.step) {
                PlaylistImportStep.Input -> "导入歌单"
                PlaylistImportStep.Preview -> "匹配与校对 (${importState.matchedCount}/${importState.items.size})"
                PlaylistImportStep.Commit -> "确认目标歌单"
                PlaylistImportStep.Result -> "导入完成"
            },
            onBack = { handleBackPress() },
            actions = {
                if (importState.isRunning) {
                    TextButton(onClick = { minimizeToBackground() }) {
                        Text("后台运行")
                    }
                } else if (importState.step != PlaylistImportStep.Input && importState.step != PlaylistImportStep.Result) {
                    TextButton(onClick = { importState.reset() }) {
                        Text("重新输入")
                    }
                }
            },
        )

        when (importState.step) {
            PlaylistImportStep.Input -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectablePill(
                            label = "链接 / 口令",
                            selected = !importState.inputModeIsText,
                            onClick = { importState.inputModeIsText = false },
                        )
                        SelectablePill(
                            label = "纯文本 / 文件",
                            selected = importState.inputModeIsText,
                            onClick = { importState.inputModeIsText = true },
                        )
                    }

                    IslandCard(contentPadding = PaddingValues(14.dp)) {
                        OutlinedTextField(
                            value = importState.rawInput,
                            onValueChange = {
                                importState.rawInput = it
                                importState.parseError = ""
                            },
                            label = {
                                Text(if (importState.inputModeIsText) "每行一首：歌名 - 歌手" else "歌单链接、分享文案或歌单 ID")
                            },
                            placeholder = {
                                Text(
                                    if (importState.inputModeIsText) {
                                        "例如：\n晴天 - 周杰伦\nOcean Dreams - David Arkenstone"
                                    } else {
                                        "粘贴网易云 / QQ音乐歌单链接或分享口令..."
                                    },
                                )
                            },
                            minLines = 5,
                            maxLines = 9,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val text = clipboard.getText()?.text.orEmpty()
                                    if (text.isBlank()) {
                                        onToast("剪贴板里没有文本")
                                    } else {
                                        importState.rawInput = text
                                        importState.parseError = ""
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text("粘贴剪贴板")
                            }
                            OutlinedButton(
                                onClick = { filePicker.launch(arrayOf("text/*", "application/json", "*/*")) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text("选择文件")
                            }
                            if (importState.rawInput.isNotEmpty()) {
                                TextButton(
                                    onClick = {
                                        importState.rawInput = ""
                                        importState.parseError = ""
                                    },
                                ) {
                                    Text("清空")
                                }
                            }
                        }
                    }

                    if (importState.parseError.isNotEmpty()) {
                        Text(
                            text = importState.parseError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }

                    IslandCard(contentPadding = PaddingValues(14.dp)) {
                        Text(
                            text = "导入说明",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "• 网易云公开歌单会自动补全全部曲目，不受首屏 10 首截断限制。\n• 为避免把纯音乐误匹配成翻唱，同名但歌手/时长不符的条目会标为「需核对」，支持在预览页手动切换版本或改词重搜。\n• 若外站链接因私密或风控无法读取，可改用「纯文本 / 文件」每行输入「歌名 - 歌手」。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 19.sp,
                        )
                    }

                    Button(
                        onClick = { startParseAndMatch() },
                        enabled = importState.rawInput.isNotBlank() && !importState.parsing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        if (importState.parsing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("正在解析歌单…")
                        } else {
                            Text("解析并匹配汽水曲库")
                        }
                    }

                    Spacer(Modifier.height(bottomInset))
                }
            }

            PlaylistImportStep.Preview -> {
                val filteredItems = remember(
                    importState.items.toList(),
                    importState.filter,
                ) {
                    when (importState.filter) {
                        ImportFilter.All -> importState.items.toList()
                        ImportFilter.Exact -> importState.items.filter { it.tier == "exact" }
                        ImportFilter.Fuzzy -> importState.items.filter { it.tier == "fuzzy" }
                        ImportFilter.Unmatched -> importState.items.filter { it.tier == "none" }
                    }
                }

                IslandCard(contentPadding = PaddingValues(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "${importState.sourceName} · ${importState.suggestedTitle}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "精准 $exactCount · 需核对 $fuzzyCount · 未找到 $noneCount",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (importState.matchingRunning) {
                            TextButton(onClick = { importState.matchJob?.cancel() }) {
                                Text("停止匹配")
                            }
                        } else if (importState.matchedCount < importState.items.size) {
                            TextButton(onClick = { startMatchingAll() }) {
                                Text("继续匹配")
                            }
                        }
                    }
                    if (importState.matchingRunning && importState.items.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = {
                                (importState.matchedCount.toFloat() / importState.items.size.toFloat()).coerceIn(0f, 1f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ImportFilter.entries.forEach { tab ->
                        val count = when (tab) {
                            ImportFilter.All -> importState.items.size
                            ImportFilter.Exact -> exactCount
                            ImportFilter.Fuzzy -> fuzzyCount
                            ImportFilter.Unmatched -> noneCount
                        }
                        SelectablePill(
                            label = "${tab.label}($count)",
                            selected = importState.filter == tab,
                            onClick = { importState.filter = tab },
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filteredItems, key = { it.index }) { item ->
                        ImportTrackRow(
                            item = item,
                            onToggleCheck = {
                                if (item.selectedTrack != null) {
                                    importState.items[item.index] = item.copy(checked = !item.checked)
                                }
                            },
                            onSwitchCandidate = { candidateSheetIndex = item.index },
                            onManualSearch = {
                                manualSearchIndex = item.index
                                manualQuery = "${item.source.title} ${item.source.artists.firstOrNull().orEmpty()}".trim()
                                manualResults = item.candidates
                                manualError = ""
                            },
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = bottomInset + 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "已选 $selectedCount 首",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = {
                                    for (i in importState.items.indices) {
                                        val cur = importState.items[i]
                                        if (cur.selectedTrack != null) {
                                            importState.items[i] = cur.copy(checked = cur.tier == "exact")
                                        }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) {
                                Text("仅选精准")
                            }
                            TextButton(
                                onClick = {
                                    val anyUncheckedMatched = importState.items.any { it.selectedTrack != null && !it.checked }
                                    for (i in importState.items.indices) {
                                        val cur = importState.items[i]
                                        if (cur.selectedTrack != null) {
                                            importState.items[i] = cur.copy(checked = anyUncheckedMatched)
                                        }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) {
                                Text("全选可匹配")
                            }
                        }
                    }
                    Button(
                        onClick = {
                            importState.commitError = ""
                            importState.step = PlaylistImportStep.Commit
                        },
                        enabled = selectedCount > 0,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("下一步：确认导入 ($selectedCount 首)")
                    }
                }
            }

            PlaylistImportStep.Commit -> {
                val ownedTargets = remember(existingPlaylists) {
                    existingPlaylists.filterNot { it.name.contains("我喜欢的音乐") }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IslandCard(contentPadding = PaddingValues(14.dp)) {
                        Text(
                            text = "本次将导入 $selectedCount 首已选曲目",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !importState.committing) {
                                    importState.createNewPlaylist = true
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = importState.createNewPlaylist,
                                onClick = { if (!importState.committing) importState.createNewPlaylist = true },
                            )
                            Text("创建新歌单", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                        }

                        if (importState.createNewPlaylist) {
                            val nameTrimmed = importState.targetPlaylistName.trim()
                            val over = nameTrimmed.length > PLAYLIST_NAME_MAX_CHARS
                            OutlinedTextField(
                                value = importState.targetPlaylistName,
                                onValueChange = {
                                    importState.targetPlaylistName = it
                                    importState.commitError = ""
                                },
                                label = { Text("歌单名称") },
                                singleLine = true,
                                enabled = !importState.committing,
                                isError = over,
                                supportingText = {
                                    Text("${nameTrimmed.length} / $PLAYLIST_NAME_MAX_CHARS")
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("设为私密歌单", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = importState.targetIsPrivate,
                                    onCheckedChange = { importState.targetIsPrivate = it },
                                    enabled = !importState.committing,
                                )
                            }
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 10.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !importState.committing && ownedTargets.isNotEmpty()) {
                                    importState.createNewPlaylist = false
                                    if (importState.selectedExistingPlaylistId == null) {
                                        importState.selectedExistingPlaylistId = ownedTargets.firstOrNull()?.id
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = !importState.createNewPlaylist,
                                enabled = ownedTargets.isNotEmpty() && !importState.committing,
                                onClick = {
                                    if (ownedTargets.isNotEmpty() && !importState.committing) {
                                        importState.createNewPlaylist = false
                                        if (importState.selectedExistingPlaylistId == null) {
                                            importState.selectedExistingPlaylistId = ownedTargets.firstOrNull()?.id
                                        }
                                    }
                                },
                            )
                            Text(
                                text = if (ownedTargets.isEmpty()) "追加到已有歌单（暂无可用自建歌单）" else "追加到已有歌单",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = if (ownedTargets.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            )
                        }

                        if (!importState.createNewPlaylist && ownedTargets.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                ownedTargets.forEach { pl ->
                                    val chosen = importState.selectedExistingPlaylistId == pl.id
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (chosen) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
                                            )
                                            .clickable(enabled = !importState.committing) {
                                                importState.selectedExistingPlaylistId = pl.id
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = chosen,
                                            onClick = { if (!importState.committing) importState.selectedExistingPlaylistId = pl.id },
                                        )
                                        Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                            Text(pl.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${pl.trackCount} 首",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (importState.committing) {
                        IslandCard(contentPadding = PaddingValues(14.dp)) {
                            Text(
                                text = "正在写入第 ${importState.commitDoneBatches} / ${importState.commitTotalBatches} 批曲目…",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = {
                                    if (importState.commitTotalBatches > 0) {
                                        importState.commitDoneBatches.toFloat() / importState.commitTotalBatches.toFloat()
                                    } else {
                                        0f
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    if (importState.commitError.isNotEmpty()) {
                        Text(
                            text = importState.commitError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    Button(
                        onClick = { executeCommit() },
                        enabled = !importState.committing,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(if (importState.committing) "正在导入…" else "确认并写入歌单")
                    }

                    Spacer(Modifier.height(bottomInset))
                }
            }

            PlaylistImportStep.Result -> {
                val unmatchedLines = remember(importState.items.toList()) {
                    importState.items
                        .filter { !it.checked || it.selectedTrack == null }
                        .map { item ->
                            val artist = item.source.artists.joinToString("/")
                            if (artist.isBlank()) item.source.title else "${item.source.title} - $artist"
                        }
                }
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = bottomInset),
                    contentAlignment = Alignment.Center,
                ) {
                    IslandCard(contentPadding = PaddingValues(20.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Text(
                                text = "已成功导入 ${importState.resultImportedCount} 首歌曲",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            )
                            Text(
                                text = "歌单《${importState.resultPlaylistName}》已保存",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (unmatchedLines.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(unmatchedLines.joinToString("\n")))
                                        onToast("已复制 ${unmatchedLines.size} 首未导入曲目名单")
                                    },
                                ) {
                                    Text("复制未导入清单 (${unmatchedLines.size} 首)")
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        importState.reset()
                                        onBack()
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("返回发现页")
                                }
                                Button(
                                    onClick = {
                                        val pl = PlaylistSummary(
                                            id = importState.resultPlaylistId,
                                            name = importState.resultPlaylistName,
                                            cover = importState.items.firstOrNull { it.checked && it.selectedTrack != null }?.selectedTrack?.cover.orEmpty(),
                                            trackCount = importState.resultImportedCount.toLong(),
                                            creator = "",
                                            isPrivate = importState.targetIsPrivate,
                                        )
                                        importState.reset()
                                        onOpenImportedPlaylist(pl)
                                    },
                                    enabled = importState.resultPlaylistId.isNotBlank(),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("打开歌单")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 候选版本切换底部弹窗
    candidateSheetIndex?.let { itemIdx ->
        val item = importState.items.getOrNull(itemIdx)
        if (item == null) {
            candidateSheetIndex = null
        } else {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { candidateSheetIndex = null },
                sheetState = sheetState,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "选择匹配版本",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        text = "原曲：${item.source.title} - ${item.source.artists.joinToString("/")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(item.candidates, key = { it.id }) { cand ->
                            val isChosen = item.selectedTrack?.id == cand.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (isChosen) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                    )
                                    .clickable {
                                        importState.items[itemIdx] = item.copy(
                                            selectedTrack = cand,
                                            checked = true,
                                            tier = if (item.tier == "none") "fuzzy" else item.tier,
                                        )
                                        candidateSheetIndex = null
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AsyncImage(
                                    model = cand.cover.ifBlank { null },
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                )
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Text(
                                        text = cand.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = buildString {
                                            append(cand.artist)
                                            if (cand.duration > 0) append(" · ${formatDuration(cand.duration * 1000)}")
                                            if (cand.vip) append(" · VIP")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (isChosen) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = "当前选中",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }

    // 手动改关键词重搜弹窗
    manualSearchIndex?.let { itemIdx ->
        val item = importState.items.getOrNull(itemIdx)
        if (item == null) {
            manualSearchIndex = null
        } else {
            AlertDialog(
                onDismissRequest = { manualSearchIndex = null },
                shape = RoundedCornerShape(22.dp),
                title = { Text("手动搜索替换") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "原曲：${item.source.title} - ${item.source.artists.joinToString("/")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedTextField(
                                value = manualQuery,
                                onValueChange = { manualQuery = it },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("输入歌名或歌手") },
                            )
                            IconButton(
                                enabled = manualQuery.isNotBlank() && !manualSearching,
                                onClick = {
                                    manualSearching = true
                                    manualError = ""
                                    scope.launch {
                                        try {
                                            val page = withContext(Dispatchers.IO) {
                                                client.searchAllPage(manualQuery.trim(), 1L)
                                            }
                                            manualResults = page.results.tracks.take(15)
                                            if (manualResults.isEmpty()) manualError = "未搜索到相关曲目"
                                        } catch (e: SodaException) {
                                            manualError = e.readable()
                                        } finally {
                                            manualSearching = false
                                        }
                                    }
                                },
                            ) {
                                if (manualSearching) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Filled.Search, contentDescription = "搜索")
                                }
                            }
                        }
                        if (manualError.isNotEmpty()) {
                            Text(manualError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                            items(manualResults, key = { it.id }) { cand ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            val mergedCands = (listOf(cand) + item.candidates).distinctBy { it.id }.take(6)
                                            importState.items[itemIdx] = item.copy(
                                                selectedTrack = cand,
                                                candidates = mergedCands,
                                                checked = true,
                                                tier = "fuzzy",
                                            )
                                            manualSearchIndex = null
                                        }
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(cand.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${cand.artist}${if (cand.duration > 0) " · ${formatDuration(cand.duration * 1000)}" else ""}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { manualSearchIndex = null }) {
                        Text("关闭")
                    }
                },
            )
        }
    }
}

@Composable
private fun ImportTrackRow(
    item: ImportTrackItem,
    onToggleCheck: () -> Unit,
    onSwitchCandidate: () -> Unit,
    onManualSearch: () -> Unit,
) {
    val badgeText: String
    val badgeColor: Color
    when (item.tier) {
        "exact" -> {
            badgeText = "精准"
            badgeColor = MaterialTheme.colorScheme.primary
        }
        "fuzzy" -> {
            badgeText = "需核对"
            badgeColor = Color(0xFFE68A00)
        }
        "none" -> {
            badgeText = "未找到"
            badgeColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
        else -> {
            badgeText = if (item.matching) "匹配中" else "待匹配"
            badgeColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    IslandCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = item.checked,
                enabled = item.selectedTrack != null,
                onCheckedChange = { onToggleCheck() },
            )
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "${item.index + 1}. ${item.source.title}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeColor.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = badgeColor,
                        )
                    }
                }
                val srcMeta = buildString {
                    if (item.source.artists.isNotEmpty()) append(item.source.artists.joinToString("/"))
                    if (item.source.durationMs > 0) {
                        if (isNotEmpty()) append(" · ")
                        append(formatDuration(item.source.durationMs))
                    }
                }
                if (srcMeta.isNotEmpty()) {
                    Text(
                        text = srcMeta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val matched = item.selectedTrack
                if (matched != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "-> 汽水：${matched.name} - ${matched.artist}" +
                            if (matched.duration > 0) " (${formatDuration(matched.duration * 1000)})" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (item.candidates.size > 1 || (item.candidates.isNotEmpty() && item.selectedTrack == null)) {
                    TextButton(
                        onClick = onSwitchCandidate,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text("候选", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (item.tier != "pending") {
                    TextButton(
                        onClick = onManualSearch,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text("重搜", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
