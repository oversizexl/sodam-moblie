package org.sodahub.sodam.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.sodam_ffi.SodaClient
import uniffi.sodam_ffi.SodaException

private enum class LogFilter(val label: String, val level: DebugLogLevel?) {
    All("全部", null),
    Info("INFO", DebugLogLevel.Info),
    Warn("WARN", DebugLogLevel.Warn),
    Error("ERROR", DebugLogLevel.Error),
}

/**
 * 调试 Tab 页面：
 * - 顶部提供“关闭调试模式”按钮（重启持久化）；
 * - 收纳“启动时显示滑动引导”开关、本地日志开关、复制汽水 Cookie；
 * - 提供推荐歌曲 / 推荐歌单 / 搜索三个接口实测与耗时/结构化响应/堆栈展示；
 * - 提供日志实时预览、按级别筛选、清空及系统分享导出。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DebugScreen(
    client: SodaClient,
    cookieFile: String,
    guideDebug: Boolean,
    loggingEnabled: Boolean,
    mockNonVip: Boolean,
    bottomInset: Dp = 96.dp,
    onGuideDebugChange: (Boolean) -> Unit,
    onLoggingEnabledChange: (Boolean) -> Unit,
    onMockNonVipChange: (Boolean) -> Unit,
    onDisableDebugMode: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allLogs by DebugLogger.entriesFlow.collectAsState()

    var status by remember { mutableStateOf("") }
    var searchKeyword by remember { mutableStateOf("周杰伦") }
    var sceneModeInput by remember { mutableStateOf("-1") }
    var subQueueInput by remember { mutableStateOf("") }
    var apiBusy by remember { mutableStateOf(false) }
    var apiOutput by remember { mutableStateOf("点击下方任意汽水音乐接口按钮发送请求…") }
    var biliKeyword by remember { mutableStateOf("周杰伦 晴天") }
    var biliBvid by remember { mutableStateOf("BV1fx411M7K1") }
    var biliBusy by remember { mutableStateOf(false) }
    var biliOutput by remember { mutableStateOf("点击下方任意 Bilibili 接口按钮发送请求…") }
    var logFilter by remember { mutableStateOf(LogFilter.All) }

    LaunchedEffect(status) {
        if (status.isNotEmpty()) {
            delay(2_800)
            status = ""
        }
    }

    val filteredLogs = remember(allLogs, logFilter) {
        val target = logFilter.level
        if (target == null) allLogs else allLogs.filter { it.level == target }
    }

    fun copyToClipboard(label: String, text: String, toastMessage: String) {
        val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (mgr == null) {
            status = "剪贴板服务不可用"
            return
        }
        mgr.setPrimaryClip(ClipData.newPlainText(label, text))
        status = toastMessage
    }

    fun runApiProbe(name: String, block: suspend () -> String) {
        if (apiBusy) return
        apiBusy = true
        apiOutput = "正在请求 [$name]…"
        scope.launch {
            val startMs = System.currentTimeMillis()
            val resultText = try {
                val payload = withContext(Dispatchers.IO) { block() }
                val elapsed = System.currentTimeMillis() - startMs
                DebugLogger.i("ApiProbe", "$name 成功 (${elapsed}ms)")
                "接口: $name\n状态: OK (HTTP/FFI 调用成功)\n耗时: ${elapsed} ms\n\n$payload"
            } catch (t: Throwable) {
                val elapsed = System.currentTimeMillis() - startMs
                val errKind = when (t) {
                    is SodaException.Auth -> "SodaException.Auth"
                    is SodaException.Network -> "SodaException.Network"
                    is SodaException.Internal -> "SodaException.Internal"
                    else -> t::class.java.simpleName
                }
                val readable = (t as? SodaException)?.readable(notifyAuth = false) ?: t.message.orEmpty()
                DebugLogger.e("ApiProbe", "$name 失败 ($errKind, ${elapsed}ms): $readable", t)
                buildString {
                    appendLine("接口: $name")
                    appendLine("状态: FAILED ($errKind)")
                    appendLine("耗时: $elapsed ms")
                    appendLine("原因: $readable")
                    appendLine()
                    appendLine("---- 异常堆栈 ----")
                    append(t.stackTraceToString())
                }
            } finally {
                apiBusy = false
            }
            apiOutput = resultText
        }
    }

    fun runBiliProbe(
        name: String,
        block: suspend () -> Pair<String?, String>,
    ) {
        if (biliBusy) return
        biliBusy = true
        biliOutput = "正在请求 [$name]…"
        scope.launch {
            val startMs = System.currentTimeMillis()
            val resultText = try {
                val (autoBvid, payload) = withContext(Dispatchers.IO) { block() }
                if (!autoBvid.isNullOrBlank()) {
                    biliBvid = autoBvid
                }
                val elapsed = System.currentTimeMillis() - startMs
                DebugLogger.i("BiliProbe", "$name 成功 (${elapsed}ms)")
                "接口: $name\n状态: OK\n耗时: ${elapsed} ms\n\n$payload"
            } catch (t: Throwable) {
                val elapsed = System.currentTimeMillis() - startMs
                val errMsg = t.message ?: t::class.java.simpleName
                DebugLogger.e("BiliProbe", "$name 失败 (${elapsed}ms): $errMsg", t)
                buildString {
                    appendLine("接口: $name")
                    appendLine("状态: FAILED (${t::class.java.simpleName})")
                    appendLine("耗时: $elapsed ms")
                    appendLine("原因: $errMsg")
                    appendLine()
                    appendLine("---- 异常堆栈 ----")
                    append(t.stackTraceToString())
                }
            } finally {
                biliBusy = false
            }
            biliOutput = resultText
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "调试",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                )
                OutlinedButton(
                    onClick = onDisableDebugMode,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("关闭调试模式", style = MaterialTheme.typography.labelLarge)
                }
            }

            // 1. 常规调试开关 & 快捷工具
            SectionLabel("调试选项", subtitle = "重启后仍保持启用")
            IslandCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onGuideDebugChange(!guideDebug) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "启动时显示滑动引导",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        )
                        Text(
                            text = "每次冷启动都弹出上下滑动切歌引导层",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Switch(checked = guideDebug, onCheckedChange = onGuideDebugChange)
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onLoggingEnabledChange(!loggingEnabled) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "本地调试日志记录",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        )
                        Text(
                            text = "记录网络、播放与鉴权事件到本地日志文件（敏感凭据自动脱敏）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Switch(checked = loggingEnabled, onCheckedChange = onLoggingEnabledChange)
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onMockNonVipChange(!mockNonVip) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "测试非 VIP（Mock 非 VIP）",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        )
                        Text(
                            text = "开启后前端模拟为非 VIP 账号，切播 VIP 歌曲时直接测试 Bilibili 音源兜底",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Switch(checked = mockNonVip, onCheckedChange = onMockNonVipChange)
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "汽水音乐凭据",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        )
                        Text(
                            text = "复制本机已登录的汽水 Cookie 用于抓包或接口排查",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                val cookie = withContext(Dispatchers.IO) { readCookie(cookieFile) }
                                if (cookie.isNullOrBlank()) {
                                    status = "尚未登录，本地无可用汽水 Cookie"
                                } else {
                                    copyToClipboard(
                                        label = "SodaM Cookie",
                                        text = cookie,
                                        toastMessage = "已复制汽水 Cookie（长度 ${cookie.length} 字符）",
                                    )
                                }
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text("复制 汽水Cookie")
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // 2. 汽水音乐接口调试卡片
            SectionLabel("汽水音乐接口调试", subtitle = "FFI 结构化返回值、耗时与错误堆栈")
            IslandCard {
                OutlinedTextField(
                    value = searchKeyword,
                    onValueChange = { searchKeyword = it },
                    label = { Text("搜索关键词（用于搜索接口）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = sceneModeInput,
                        onValueChange = { sceneModeInput = it },
                        label = { Text("sceneModeId") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = subQueueInput,
                        onValueChange = { subQueueInput = it },
                        label = { Text("subQueueType（可选）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(12.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        enabled = !apiBusy,
                        onClick = {
                            val sceneId = sceneModeInput.trim().toLongOrNull() ?: -1L
                            val subQueue = subQueueInput.trim()
                            runApiProbe("推荐歌曲 recommend($sceneId, \"$subQueue\")") {
                                val tracks = client.recommend(sceneId, subQueue)
                                buildString {
                                    appendLine("返回曲目总数: ${tracks.size}")
                                    tracks.forEachIndexed { idx, t ->
                                        appendLine("${idx + 1}. [${t.id}] ${t.name} - ${t.artist} | 专辑=${t.album} | 时长=${t.duration}s | VIP=${t.vip}")
                                    }
                                }
                            }
                        },
                    ) { Text("推荐歌曲") }

                    Button(
                        enabled = !apiBusy,
                        onClick = {
                            runApiProbe("推荐歌单 discoverPlaylists()") {
                                val groups = client.discoverPlaylists()
                                val totalPlaylists = groups.sumOf { it.playlists.size }
                                buildString {
                                    appendLine("返回分组数: ${groups.size} | 歌单总数: $totalPlaylists")
                                    groups.forEachIndexed { gIdx, g ->
                                        appendLine("\n[分组 ${gIdx + 1}] ${g.title} (${g.playlists.size} 项)")
                                        g.playlists.forEachIndexed { pIdx, p ->
                                            appendLine("  ${pIdx + 1}. [${p.id}] ${p.name} · ${p.trackCount}首 · 创建者=${p.creator}")
                                        }
                                    }
                                }
                            }
                        },
                    ) { Text("推荐歌单") }

                    Button(
                        enabled = !apiBusy,
                        onClick = {
                            val kw = searchKeyword.trim().ifBlank { "周杰伦" }
                            runApiProbe("综合搜索 searchAll(\"$kw\")") {
                                val res = client.searchAll(kw)
                                buildString {
                                    appendLine(
                                        "歌曲: ${res.tracks.size} | 歌手: ${res.artists.size} | " +
                                            "精选歌手: ${res.topArtists.size} | 专辑: ${res.albums.size} | 歌单: ${res.playlists.size}",
                                    )
                                    if (res.tracks.isNotEmpty()) {
                                        appendLine("\n-- 歌曲 --")
                                        res.tracks.take(20).forEachIndexed { idx, t ->
                                            appendLine("${idx + 1}. [${t.id}] ${t.name} - ${t.artist} (${t.duration}s, VIP=${t.vip})")
                                        }
                                    }
                                    if (res.playlists.isNotEmpty()) {
                                        appendLine("\n-- 歌单 --")
                                        res.playlists.take(10).forEachIndexed { idx, p ->
                                            appendLine("${idx + 1}. [${p.id}] ${p.name} (${p.trackCount}首)")
                                        }
                                    }
                                    if (res.albums.isNotEmpty()) {
                                        appendLine("\n-- 专辑 --")
                                        res.albums.take(10).forEachIndexed { idx, a ->
                                            appendLine("${idx + 1}. [${a.id}] ${a.name} - ${a.artist}")
                                        }
                                    }
                                }
                            }
                        },
                    ) { Text("搜索接口") }

                    Button(
                        enabled = !apiBusy,
                        onClick = {
                            runApiProbe("最近播放 recentlyPlayedProbe(40)") {
                                val probe = client.recentlyPlayedProbe(40)
                                val wall = runCatching { client.musicWallStats() }.getOrNull()
                                buildString {
                                    appendLine(probe)
                                    if (wall != null) {
                                        appendLine("\n听歌统计: 本周 ${wall.weekSeconds}s · 累计 ${wall.totalSeconds}s")
                                    }
                                }
                            }
                        },
                    ) { Text("最近播放") }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "响应输出",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row {
                        TextButton(onClick = { copyToClipboard("SodaM API Probe", apiOutput, "已复制接口响应内容") }) {
                            Text("复制响应")
                        }
                        TextButton(onClick = { apiOutput = "" }) {
                            Text("清空")
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 260.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                        .border(
                            0.6.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            RoundedCornerShape(12.dp),
                        )
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp),
                ) {
                    Text(
                        text = apiOutput.ifBlank { "（空）" },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                        ),
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            // 3. Bilibili 接口调试卡片
            SectionLabel("Bilibili 接口调试", subtitle = "WBI / 搜索 / 音频取流 / 字幕解析实测")
            IslandCard {
                OutlinedTextField(
                    value = biliKeyword,
                    onValueChange = { biliKeyword = it },
                    label = { Text("B站搜索关键词（歌名 歌手）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = biliBvid,
                    onValueChange = { biliBvid = it },
                    label = { Text("BV 号（用于取流与字幕接口，搜索成功会自动回填首条）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(12.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        enabled = !biliBusy,
                        onClick = {
                            runBiliProbe("B站 Nav / WBI (finger/spi + nav)") {
                                null to BilibiliAudioRepository.debugNavAndSpiBlocking()
                            }
                        },
                    ) { Text("Nav / WBI") }

                    Button(
                        enabled = !biliBusy,
                        onClick = {
                            val kw = biliKeyword.trim().ifBlank { "周杰伦 晴天" }
                            runBiliProbe("B站搜索 (wbi/search/type: \"$kw\")") {
                                BilibiliAudioRepository.debugSearchBlocking(kw)
                            }
                        },
                    ) { Text("B站搜索") }

                    Button(
                        enabled = !biliBusy,
                        onClick = {
                            val bv = biliBvid.trim()
                            runBiliProbe("B站取流 (wbi/playurl: $bv)") {
                                null to BilibiliAudioRepository.debugPlayUrlBlocking(bv)
                            }
                        },
                    ) { Text("B站取流") }

                    Button(
                        enabled = !biliBusy,
                        onClick = {
                            val bv = biliBvid.trim()
                            runBiliProbe("B站字幕 (wbi/v2: $bv)") {
                                null to BilibiliAudioRepository.debugSubtitleBlocking(bv)
                            }
                        },
                    ) { Text("B站字幕") }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "B站响应输出",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row {
                        TextButton(onClick = { copyToClipboard("SodaM Bilibili Probe", biliOutput, "已复制 B站接口响应") }) {
                            Text("复制响应")
                        }
                        TextButton(onClick = { biliOutput = "" }) {
                            Text("清空")
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 260.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                        .border(
                            0.6.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            RoundedCornerShape(12.dp),
                        )
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp),
                ) {
                    Text(
                        text = biliOutput.ifBlank { "（空）" },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                        ),
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            // 4. 运行日志查看、筛选、清空与导出
            SectionLabel("运行日志", subtitle = "共 ${allLogs.size} 条（当前筛选 ${filteredLogs.size} 条）")
            IslandCard {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    LogFilter.entries.forEach { item ->
                        SelectablePill(
                            label = item.label,
                            selected = logFilter == item,
                            onClick = { logFilter = item },
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            DebugLogger.shareLogs(context).onFailure { err ->
                                status = "导出失败：${err.message.orEmpty()}"
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("导出 / 分享日志") }

                    OutlinedButton(
                        onClick = {
                            val dump = if (filteredLogs.isEmpty()) {
                                "暂无日志"
                            } else {
                                filteredLogs.joinToString("\n") { it.formatLine() }
                            }
                            copyToClipboard("SodaM Logs", dump, "已复制筛选日志")
                        },
                    ) { Text("复制") }

                    OutlinedButton(
                        onClick = {
                            DebugLogger.clear()
                            status = "日志已清空"
                        },
                    ) { Text("清空") }
                }

                val logScroll = rememberScrollState()
                LaunchedEffect(filteredLogs.size) {
                    if (logScroll.maxValue > 0) {
                        logScroll.scrollTo(logScroll.maxValue)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 320.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                        .border(
                            0.6.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            RoundedCornerShape(12.dp),
                        )
                        .verticalScroll(logScroll)
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp),
                ) {
                    if (filteredLogs.isEmpty()) {
                        Text(
                            text = if (loggingEnabled) "等待日志输出…" else "日志记录尚未开启，可打开上方「本地调试日志记录」开关",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            filteredLogs.forEach { entry ->
                                val tint = when (entry.level) {
                                    DebugLogLevel.Error -> MaterialTheme.colorScheme.error
                                    DebugLogLevel.Warn -> Color(0xFFE08B2B)
                                    DebugLogLevel.Info -> MaterialTheme.colorScheme.onSurface
                                }
                                Text(
                                    text = entry.formatLine(),
                                    color = tint,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(bottomInset))
        }

        FloatingStatusPill(
            message = status,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomInset + 8.dp),
        )
    }
}
