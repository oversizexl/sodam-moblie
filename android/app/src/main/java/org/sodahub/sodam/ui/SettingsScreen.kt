package org.sodahub.sodam.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.sodam_ffi.AccountInfo
import uniffi.sodam_ffi.SodaClient

enum class SettingsSection(val title: String) {
    SignerService("签名服务"),
    AudioAndFeed("音频与刷新"),
    DownloadAndCache("下载与缓存"),
    AppearanceAndHaptic("外观与交互"),
    BilibiliFallback("Bilibili 音源兜底"),
}

/**
 * 一级「设置」Tab：只展示账户卡片与精简后的分类标题入口，具体调整全部收进对应二级页面。
 */
@Composable
fun SettingsScreen(
    client: SodaClient,
    account: AccountInfo?,
    qualityFile: String,
    cacheLimitFile: String,
    pageCount: Int,
    signerSummary: String = "内置默认服务",
    themeSummary: String,
    bilibiliFallbackEnabled: Boolean = true,
    bilibiliCookieConfigured: Boolean = false,
    backdropAlpha: Float = DEFAULT_BACKDROP_ALPHA,
    hapticLevel: HapticLevel = HapticLevel.Light,
    playButtonStyle: PlayButtonStyle = DEFAULT_PLAY_BUTTON_STYLE,
    appVersion: String = "0.1.0",
    bottomInset: Dp = 96.dp,
    onOpenSection: (SettingsSection) -> Unit = {},
    onOpenLogin: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenAbout: () -> Unit = {},
    onLogout: () -> Unit,
) {
    var cacheUsed by remember { mutableLongStateOf(0L) }
    val qualityTier = remember(qualityFile) { readQuality(qualityFile) }
    val qualityLabel = remember(qualityTier) {
        QUALITY_OPTIONS.firstOrNull { it.first == qualityTier }?.second ?: "流畅"
    }
    val cacheLimit = remember(cacheLimitFile) { readCacheLimit(cacheLimitFile) }
    val customDir = TrackDownloader.customDirUri

    LaunchedEffect(Unit) {
        cacheUsed = withContext(Dispatchers.IO) { client.cacheSizeBytes() }
    }

    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
    val scrollState = rememberScrollState()

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        ScreenHeader(
            title = "设置",
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (scrollState.value > 0) {
            HorizontalDivider(color = dividerColor)
        }

        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(4.dp))

            // 1. 个人账户卡片
            AccountIslandCard(
                account = account,
                onOpenLogin = onOpenLogin,
                onLogout = onLogout,
            )

            Spacer(Modifier.height(18.dp))

        // 2. 播放与内容
        SectionLabel("播放与内容")
        IslandCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
            IslandNavRow(
                title = "签名服务",
                subtitle = signerSummary,
                onClick = { onOpenSection(SettingsSection.SignerService) },
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = dividerColor)
            IslandNavRow(
                title = "音频与刷新",
                subtitle = "$qualityLabel · 每次刷新加载 $pageCount 页",
                onClick = { onOpenSection(SettingsSection.AudioAndFeed) },
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = dividerColor)
            IslandNavRow(
                title = "Bilibili 音源兜底",
                subtitle = buildString {
                    append(if (bilibiliFallbackEnabled) "已开启" else "已关闭")
                    append(" · ")
                    append(if (bilibiliCookieConfigured) "已配置 B站 Cookie" else "免登录模式")
                },
                onClick = { onOpenSection(SettingsSection.BilibiliFallback) },
            )
        }

        Spacer(Modifier.height(18.dp))

        // 3. 存储与个性化
        SectionLabel("存储与个性化")
        IslandCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
            IslandNavRow(
                title = "下载与缓存",
                subtitle = "已用 ${formatBytes(cacheUsed)} / ${formatBytes(cacheLimit)} · ${
                    if (customDir.isNullOrBlank()) "默认下载目录" else "自定义下载目录"
                }",
                onClick = { onOpenSection(SettingsSection.DownloadAndCache) },
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = dividerColor)
            IslandNavRow(
                title = "主题与界面风格",
                subtitle = themeSummary,
                onClick = onOpenTheme,
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = dividerColor)
            IslandNavRow(
                title = "外观与交互",
                subtitle = "流光 ${
                    if (backdropAlpha <= 0.01f) "关闭" else "${(backdropAlpha * 100).toInt()}%"
                } · ${playButtonStyle.label} · ${hapticLevel.label}触感",
                onClick = { onOpenSection(SettingsSection.AppearanceAndHaptic) },
            )
        }

        Spacer(Modifier.height(18.dp))

        // 4. 关于与更新
        SectionLabel("其他")
        IslandCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
            IslandNavRow(
                title = "关于 SodaM Mobile",
                subtitle = "当前版本 v${appVersion.removePrefix("v")} · 仓库地址、检查更新与代理",
                onClick = onOpenAbout,
            )
        }

        Spacer(Modifier.height(bottomInset))
        }
    }
}

/**
 * 二级设置详情页：根据 [section] 展示对应分类的完整设置项。
 */
@Composable
internal fun SettingsDetailScreen(
    section: SettingsSection,
    client: SodaClient,
    qualityFile: String,
    cacheLimitFile: String,
    pageCount: Int,
    signers: List<SignerEntry>,
    activeSignerId: String,
    signerProbeStates: Map<String, SignerProbeState>,
    probingAllSigners: Boolean,
    bilibiliFallbackEnabled: Boolean,
    bilibiliCookieConfigured: Boolean,
    backdropAlpha: Float,
    hapticLevel: HapticLevel,
    playButtonStyle: PlayButtonStyle,
    onSelectSigner: (SignerEntry, (String) -> Unit) -> Unit,
    onProbeSigner: (SignerEntry) -> Unit,
    onProbeAllSigners: () -> Unit,
    onAddCustomSigner: (url: String, token: String, onStatus: (String) -> Unit) -> Boolean,
    onDeleteCustomSigner: (SignerEntry, (String) -> Unit) -> Unit,
    onQualityChanged: () -> Unit,
    onPageCountChange: (Int) -> Unit,
    onBilibiliFallbackChange: (Boolean) -> Unit,
    onReadBilibiliCookie: () -> String,
    onSaveBilibiliCookie: (String) -> Unit,
    onBackdropAlphaChange: (Float) -> Unit,
    onHapticLevelChange: (HapticLevel) -> Unit,
    onPlayButtonStyleChange: (PlayButtonStyle) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var status by remember { mutableStateOf("") }
    LaunchedEffect(status) {
        if (status.isNotEmpty()) {
            delay(2_800)
            status = ""
        }
    }
    LaunchedEffect(Unit) {
        TrackDownloader.events.collect { status = it }
    }

    val detailScrollState = rememberScrollState()

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            ScreenHeader(
                title = section.title,
                onBack = onBack,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (detailScrollState.value > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(detailScrollState)
                    .padding(horizontal = 16.dp),
            ) {
                Spacer(Modifier.height(6.dp))

            when (section) {
                SettingsSection.SignerService -> SignerServiceDetail(
                    signers = signers,
                    activeSignerId = activeSignerId,
                    probeStates = signerProbeStates,
                    probingAll = probingAllSigners,
                    onSelectSigner = { entry -> onSelectSigner(entry) { status = it } },
                    onProbeSigner = onProbeSigner,
                    onProbeAllSigners = onProbeAllSigners,
                    onAddCustomSigner = { url, token ->
                        onAddCustomSigner(url, token) { status = it }
                    },
                    onDeleteCustomSigner = { entry -> onDeleteCustomSigner(entry) { status = it } },
                    onStatus = { status = it },
                )

                SettingsSection.AudioAndFeed -> AudioAndFeedDetail(
                    client = client,
                    qualityFile = qualityFile,
                    pageCount = pageCount,
                    onQualityChanged = onQualityChanged,
                    onPageCountChange = onPageCountChange,
                    onStatus = { status = it },
                )

                SettingsSection.DownloadAndCache -> DownloadAndCacheDetail(
                    client = client,
                    cacheLimitFile = cacheLimitFile,
                    onStatus = { status = it },
                )

                SettingsSection.AppearanceAndHaptic -> AppearanceAndHapticDetail(
                    backdropAlpha = backdropAlpha,
                    hapticLevel = hapticLevel,
                    playButtonStyle = playButtonStyle,
                    onBackdropAlphaChange = onBackdropAlphaChange,
                    onHapticLevelChange = onHapticLevelChange,
                    onPlayButtonStyleChange = onPlayButtonStyleChange,
                    onStatus = { status = it },
                )

                SettingsSection.BilibiliFallback -> BilibiliFallbackDetail(
                    bilibiliFallbackEnabled = bilibiliFallbackEnabled,
                    bilibiliCookieConfigured = bilibiliCookieConfigured,
                    onBilibiliFallbackChange = onBilibiliFallbackChange,
                    onReadBilibiliCookie = onReadBilibiliCookie,
                    onSaveBilibiliCookie = onSaveBilibiliCookie,
                    onStatus = { status = it },
                )
            }

            Spacer(Modifier.height(28.dp))
            }
        }

        FloatingStatusPill(
            message = status,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        )
    }
}

@Composable
private fun SignerServiceDetail(
    signers: List<SignerEntry>,
    activeSignerId: String,
    probeStates: Map<String, SignerProbeState>,
    probingAll: Boolean,
    onSelectSigner: (SignerEntry) -> Unit,
    onProbeSigner: (SignerEntry) -> Unit,
    onProbeAllSigners: () -> Unit,
    onAddCustomSigner: (url: String, token: String) -> Boolean,
    onDeleteCustomSigner: (SignerEntry) -> Unit,
    onStatus: (String) -> Unit,
) {
    var urlInput by remember { mutableStateOf("") }
    var tokenInput by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }

    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)

    // 1. 签名服务选择列表（标题右侧带「全部测速」按钮）
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "签名服务列表",
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.4.sp,
            ),
            color = MaterialTheme.colorScheme.primary,
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                .border(
                    width = 0.8.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(14.dp),
                )
                .clickable(enabled = !probingAll && signers.isNotEmpty(), onClick = onProbeAllSigners)
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (probingAll) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.6.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = if (probingAll) "测速中…" else "全部测速",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }

    IslandCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        if (signers.isEmpty()) {
            Text(
                text = "暂无可用签名服务，请在下方添加。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp),
            )
        } else {
            signers.forEachIndexed { index, entry ->
                val isCurrent = entry.id == activeSignerId
                val probe = probeStates[entry.id] ?: SignerProbeState.Idle
                SignerServiceRow(
                    entry = entry,
                    isCurrent = isCurrent,
                    probeState = probe,
                    onSelect = { onSelectSigner(entry) },
                    onProbe = { onProbeSigner(entry) },
                    onDelete = if (!entry.builtin) ({ onDeleteCustomSigner(entry) }) else null,
                )
                if (index != signers.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = dividerColor,
                    )
                }
            }
        }
    }

    Text(
        text = "点击列表项即可切换；当前服务异常时会自动使用下一个服务重试。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
    )

    Spacer(Modifier.height(10.dp))

    // 2. 添加自定义签名服务
    SectionLabel("添加自定义服务")
    IslandCard {
        OutlinedTextField(
            value = urlInput,
            onValueChange = { urlInput = it },
            label = { Text("服务地址") },
            placeholder = { Text("https://signer.example.com/sign") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = tokenInput,
            onValueChange = { tokenInput = it },
            label = { Text("Token") },
            placeholder = { Text("请输入签名服务 Token（选填）") },
            singleLine = true,
            visualTransformation = if (showToken) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailingIcon = {
                TextButton(onClick = { showToken = !showToken }) {
                    Text(
                        text = if (showToken) "隐藏" else "显示",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                val trimmedUrl = urlInput.trim()
                if (trimmedUrl.isEmpty()) {
                    onStatus("请输入签名服务地址")
                    return@Button
                }
                val added = onAddCustomSigner(trimmedUrl, tokenInput.trim())
                if (added) {
                    urlInput = ""
                    tokenInput = ""
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("添加")
        }
    }
}

@Composable
private fun SignerServiceRow(
    entry: SignerEntry,
    isCurrent: Boolean,
    probeState: SignerProbeState,
    onSelect: () -> Unit,
    onProbe: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val rowBg = if (isCurrent) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    } else {
        Color.Transparent
    }
    val isTesting = probeState is SignerProbeState.Testing
    val probeText = when (probeState) {
        SignerProbeState.Idle -> "未测速"
        SignerProbeState.Testing -> "测速中…"
        is SignerProbeState.Success -> "${probeState.latencyMs} ms"
        is SignerProbeState.Failed -> probeState.reason
    }
    val probeColor = when (probeState) {
        SignerProbeState.Idle -> MaterialTheme.colorScheme.onSurfaceVariant
        SignerProbeState.Testing -> MaterialTheme.colorScheme.primary
        is SignerProbeState.Success -> Color(0xFF1F9D6B)
        is SignerProbeState.Failed -> MaterialTheme.colorScheme.error
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg)
            .clickable(onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左侧对勾选中状态指示
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(
                    if (isCurrent) MaterialTheme.colorScheme.primary else Color.Transparent,
                )
                .border(
                    width = 1.4.dp,
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (isCurrent) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "当前选中",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = signerHostLabel(entry.url),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                SignerBadge(
                    label = if (entry.builtin) "内置" else "自定义",
                    highlighted = entry.builtin,
                )
            }

            Spacer(Modifier.height(3.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = maskSignerToken(entry.token),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Text(
                    text = "·",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = probeText,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (probeState is SignerProbeState.Success) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Normal
                        },
                    ),
                    color = probeColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f))
                .border(
                    width = 0.8.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                )
                .clickable(enabled = !isTesting, onClick = onProbe)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (isTesting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 1.8.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Text(
                    text = "测速",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        if (onDelete != null) {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "删除自定义服务",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun SignerBadge(
    label: String,
    highlighted: Boolean,
) {
    val bg = if (highlighted) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
    }
    val fg = if (highlighted) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(
                width = if (highlighted) 0.dp else 0.7.dp,
                color = if (highlighted) Color.Transparent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(6.dp),
            )
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = fg,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioAndFeedDetail(
    client: SodaClient,
    qualityFile: String,
    pageCount: Int,
    onQualityChanged: () -> Unit,
    onPageCountChange: (Int) -> Unit,
    onStatus: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var quality by remember { mutableStateOf(readQuality(qualityFile)) }

    SectionLabel("播放音质", subtitle = "切换后下一首立即生效")
    IslandCard {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            QUALITY_OPTIONS.forEach { (tier, label) ->
                SelectablePill(
                    label = label,
                    selected = quality == tier,
                    onClick = {
                        quality = tier
                        writeQuality(qualityFile, tier)
                        scope.launch {
                            withContext(Dispatchers.IO) { client.setQualityPreference(tier) }
                            onQualityChanged()
                            onStatus("音质已切换为：$label（立即生效）")
                        }
                    },
                )
            }
        }
        val hint = QUALITY_HINTS[quality].orEmpty()
        if (hint.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    Spacer(Modifier.height(18.dp))

    SectionLabel("推荐加载", subtitle = "控制每次推荐/续播拉取的数量")
    IslandCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "首页每次刷新加载",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                )
                Text(
                    text = "单页 $TRACKS_PER_PAGE 首，每次约加载 ${pageCount * TRACKS_PER_PAGE} 首",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            StepperControl(
                valueText = "$pageCount 页",
                canDecrease = pageCount > 1,
                canIncrease = pageCount < MAX_PAGE_COUNT,
                onDecrease = {
                    val next = (pageCount - 1).coerceAtLeast(1)
                    onPageCountChange(next)
                    onStatus("已设为每次加载 $next 页（约 ${next * TRACKS_PER_PAGE} 首）")
                },
                onIncrease = {
                    val next = (pageCount + 1).coerceAtMost(MAX_PAGE_COUNT)
                    onPageCountChange(next)
                    onStatus("已设为每次加载 $next 页（约 ${next * TRACKS_PER_PAGE} 首）")
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadAndCacheDetail(
    client: SodaClient,
    cacheLimitFile: String,
    onStatus: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cacheLimit by remember { mutableLongStateOf(readCacheLimit(cacheLimitFile)) }
    var cacheUsed by remember { mutableLongStateOf(0L) }
    var cacheBusy by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val isPresetLimit = remember(cacheLimit) { CACHE_LIMITS.any { it.first == cacheLimit } }
    var showCustomLimit by remember { mutableStateOf(!isPresetLimit) }
    var customMbInput by remember {
        mutableStateOf(if (isPresetLimit) "" else (cacheLimit / (1024 * 1024)).toString())
    }
    var cacheError by remember { mutableStateOf("") }

    val dirPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            TrackDownloader.updateCustomDir(uri.toString())
            onStatus("下载目录已更新")
        }
    }

    LaunchedEffect(Unit) {
        cacheUsed = withContext(Dispatchers.IO) { client.cacheSizeBytes() }
    }

    LaunchedEffect(cacheLimit) {
        withContext(Dispatchers.IO) { client.setCacheLimit(cacheLimit) }
    }

    LaunchedEffect(confirmClear) {
        if (confirmClear) {
            delay(3_500)
            confirmClear = false
        }
    }

    val customDir = TrackDownloader.customDirUri
    SectionLabel("歌曲下载", subtitle = "导出解密音频至本地目录")
    IslandCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        IslandNavRow(
            title = "下载保存位置",
            subtitle = formatDownloadDirLabel(customDir),
            onClick = { dirPickerLauncher.launch(null) },
        )
        if (!customDir.isNullOrBlank()) {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 6.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "已使用自定义文件夹",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                SelectablePill(
                    label = "恢复默认",
                    selected = false,
                    onClick = {
                        TrackDownloader.updateCustomDir(null)
                        onStatus("已恢复默认下载目录 (Music/Sodam)")
                    },
                )
            }
        }
    }

    Spacer(Modifier.height(18.dp))

    val usageRatio = if (cacheLimit > 0L) {
        (cacheUsed.toFloat() / cacheLimit.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedRatio by animateFloatAsState(targetValue = usageRatio, label = "cache_ratio")
    val barColor by animateColorAsState(
        targetValue = if (usageRatio >= 0.85f) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.primary
        },
        label = "cache_bar_color",
    )

    SectionLabel(
        title = "存储与缓存",
        subtitle = "已用 ${formatBytes(cacheUsed)} / ${formatBytes(cacheLimit)}",
    )
    IslandCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "本地试听缓存占用",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            )
            Text(
                text = "${(usageRatio * 100).toInt()}%",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = barColor,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 14.dp)
                .height(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedRatio.coerceAtLeast(0.02f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(barColor),
            )
        }

        Text(
            text = "缓存上限（超出后自动清理较早歌曲）",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            CACHE_LIMITS.forEach { (bytes, label) ->
                SelectablePill(
                    label = label,
                    selected = !showCustomLimit && cacheLimit == bytes,
                    onClick = {
                        showCustomLimit = false
                        cacheError = ""
                        cacheLimit = bytes
                        writeCacheLimit(cacheLimitFile, bytes)
                        onStatus("缓存上限已设为 $label")
                    },
                )
            }
            SelectablePill(
                label = if (!isPresetLimit) {
                    "自定义 (${cacheLimit / (1024 * 1024)} MB)"
                } else {
                    "自定义"
                },
                selected = showCustomLimit || !isPresetLimit,
                onClick = { showCustomLimit = !showCustomLimit },
            )
        }

        AnimatedVisibility(visible = showCustomLimit) {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = customMbInput,
                        onValueChange = { customMbInput = it },
                        label = { Text("上限（MB）") },
                        singleLine = true,
                        isError = cacheError.isNotEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        shape = RoundedCornerShape(14.dp),
                        onClick = {
                            val mb = customMbInput.trim().toLongOrNull()
                            if (mb == null || mb !in MIN_CACHE_LIMIT_MB..MAX_CACHE_LIMIT_MB) {
                                cacheError = "请输入 ${MIN_CACHE_LIMIT_MB}-${MAX_CACHE_LIMIT_MB} MB"
                            } else {
                                cacheError = ""
                                val bytes = mb * 1024 * 1024
                                cacheLimit = bytes
                                writeCacheLimit(cacheLimitFile, bytes)
                                showCustomLimit = false
                                onStatus("缓存上限已设为 $mb MB")
                            }
                        },
                    ) {
                        Text("应用")
                    }
                }
                if (cacheError.isNotEmpty()) {
                    Text(
                        text = cacheError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        val clearBg by animateColorAsState(
            targetValue = if (confirmClear) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
            } else {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
            },
            label = "clear_bg",
        )
        val clearFg by animateColorAsState(
            targetValue = if (confirmClear) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            label = "clear_fg",
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(clearBg)
                .border(
                    width = 0.8.dp,
                    color = if (confirmClear) {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    },
                    shape = RoundedCornerShape(14.dp),
                )
                .bounceClick(enabled = !cacheBusy, scaleDown = 0.97f) {
                    if (!confirmClear) {
                        confirmClear = true
                    } else {
                        confirmClear = false
                        cacheBusy = true
                        scope.launch {
                            val freed = withContext(Dispatchers.IO) { client.clearCache() }
                            cacheUsed = withContext(Dispatchers.IO) { client.cacheSizeBytes() }
                            cacheBusy = false
                            onStatus("已清空缓存（释放 ${formatBytes(freed)}）")
                        }
                    }
                }
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = when {
                    cacheBusy -> "正在清理缓存…"
                    confirmClear -> "再点一次确认清空本地缓存"
                    else -> "清空本地缓存"
                },
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = clearFg,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceAndHapticDetail(
    backdropAlpha: Float,
    hapticLevel: HapticLevel,
    playButtonStyle: PlayButtonStyle,
    onBackdropAlphaChange: (Float) -> Unit,
    onHapticLevelChange: (HapticLevel) -> Unit,
    onPlayButtonStyleChange: (PlayButtonStyle) -> Unit,
    onStatus: (String) -> Unit,
) {
    val context = LocalContext.current

    SectionLabel("播放页视觉", subtitle = "调节流光浓度与播放按钮动效")
    IslandCard {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "播放页动态取色浓度",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                )
                Text(
                    text = if (backdropAlpha <= 0.01f) "关闭" else "${(backdropAlpha * 100).toInt()}%",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = "调节首页动态封面流光背景与高斯模糊的融合透明度",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            Slider(
                value = backdropAlpha,
                onValueChange = onBackdropAlphaChange,
                valueRange = 0f..1f,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 10.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        )

        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            var previewPlaying by remember { mutableStateOf(true) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "播放按钮动效样式",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    )
                    Text(
                        text = playButtonStyle.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                MorphingPlayButton(
                    isPlaying = previewPlaying,
                    style = playButtonStyle,
                    progress = 0.65f,
                    size = 44.dp,
                    iconSize = 19.dp,
                    onClick = { previewPlaying = !previewPlaying },
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            ) {
                PlayButtonStyle.entries.forEach { styleItem ->
                    SelectablePill(
                        label = styleItem.label,
                        selected = playButtonStyle == styleItem,
                        onClick = {
                            onPlayButtonStyleChange(styleItem)
                            onStatus("播放按钮已切换：${styleItem.label}")
                        },
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(18.dp))

    SectionLabel("触感反馈")
    IslandCard {
        Text(
            text = "切歌震动触感",
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
        )
        Text(
            text = "上下滑动切换曲目落定时的微震反馈强度",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            HapticLevel.entries.forEach { level ->
                SelectablePill(
                    label = level.label,
                    selected = hapticLevel == level,
                    onClick = {
                        onHapticLevelChange(level)
                        performSodamHaptic(context, level)
                        onStatus("切歌触感已设为：${level.label}")
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun BilibiliFallbackDetail(
    bilibiliFallbackEnabled: Boolean,
    bilibiliCookieConfigured: Boolean,
    onBilibiliFallbackChange: (Boolean) -> Unit,
    onReadBilibiliCookie: () -> String,
    onSaveBilibiliCookie: (String) -> Unit,
    onStatus: (String) -> Unit,
) {
    var cookieInput by remember { mutableStateOf(onReadBilibiliCookie()) }

    SectionLabel("兜底策略", subtitle = "非 VIP 账号听 VIP 曲目时自动生效")
    IslandCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { onBilibiliFallbackChange(!bilibiliFallbackEnabled) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "非 VIP 自动使用 B站音源",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                )
                Text(
                    text = "当账号非 VIP 且曲目为 VIP 歌曲时，起播前跳过汽水试听片段，直接匹配 B站完整音频",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Switch(
                checked = bilibiliFallbackEnabled,
                onCheckedChange = {
                    onBilibiliFallbackChange(it)
                    onStatus(if (it) "已开启 Bilibili 音源兜底" else "已关闭 Bilibili 音源兜底")
                },
            )
        }
    }

    Spacer(Modifier.height(18.dp))

    SectionLabel(
        title = "Bilibili Cookie（可选）",
        subtitle = if (bilibiliCookieConfigured) "已配置 · 可降低搜索风控并获取高码率音轨" else "未配置 · 默认使用免登录 WBI 公开音频流",
    )
    IslandCard {
        Text(
            text = "粘贴包含 SESSDATA 的 B站网页 Cookie（留空则走免登录匿名模式）。Cookie 仅保存于本机私有目录。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = cookieInput,
            onValueChange = { cookieInput = it },
            label = { Text("Bilibili Cookie") },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    val clean = cookieInput.trim()
                    onSaveBilibiliCookie(clean)
                    onStatus(if (clean.isEmpty()) "已清空 B站 Cookie" else "已保存 B站 Cookie")
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("保存 Cookie")
            }
            OutlinedButton(
                onClick = {
                    cookieInput = ""
                    onSaveBilibiliCookie("")
                    onStatus("已清空 B站 Cookie")
                },
            ) {
                Text("清除")
            }
        }
    }
}

@Composable
private fun AccountIslandCard(
    account: AccountInfo?,
    onOpenLogin: () -> Unit,
    onLogout: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val gradient = Brush.linearGradient(
        colors = listOf(
            primary.copy(alpha = 0.16f),
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        ),
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(gradient)
            .border(
                width = 0.9.dp,
                color = primary.copy(alpha = 0.25f),
                shape = RoundedCornerShape(24.dp),
            )
            .padding(16.dp),
    ) {
        if (account != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .border(2.dp, primary.copy(alpha = 0.55f), CircleShape)
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center,
                ) {
                    if (account.avatar.isNotBlank()) {
                        AsyncImage(
                            model = account.avatar,
                            contentDescription = "头像",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(CircleShape),
                        )
                    } else {
                        Text(
                            text = account.nickname.take(1).ifBlank { "S" },
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = primary,
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 14.dp),
                ) {
                    Text(
                        text = account.nickname.ifBlank { "已登录账号" },
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                        ),
                    )
                    Spacer(Modifier.height(4.dp))
                    val vipColors = if (account.vip) {
                        rememberAdaptiveBadgeColors(Color(0xFFFFB300))
                    } else {
                        BadgeColors(
                            container = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                            content = MaterialTheme.colorScheme.onSurfaceVariant,
                            border = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(vipColors.container)
                            .border(0.7.dp, vipColors.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (account.vip) "VIP" else "标准用户",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = vipColors.content,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f))
                        .border(
                            0.8.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            RoundedCornerShape(14.dp),
                        )
                        .bounceClick(scaleDown = 0.94f, onClick = onLogout)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = "退出",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(primary.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "S",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = primary,
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 14.dp),
                ) {
                    Text(
                        text = "未登录",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        text = "登录后同步歌单、收藏与无损音质",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Button(
                    onClick = onOpenLogin,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = primary),
                ) {
                    Text("登录", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
