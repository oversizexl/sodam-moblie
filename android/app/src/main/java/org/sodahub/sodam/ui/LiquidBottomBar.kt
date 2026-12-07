package org.sodahub.sodam.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 基于 `AndroidLiquidGlass` (`io.github.kyant0:backdrop`) 官方架构实现的紧凑型液态玻璃悬浮底栏：
 * - 外层底座与上层水滴滑块采用同级兄弟挂载于无裁剪根容器，确保长按/滑动时水滴饱满膨胀至
 *   超出底栏自身高度而不被任何父容器裁切；
 * - Android 13+ (API 33+) 走原生 `vibrancy` + `blur` + AGSL `lens` 折射色散；
 * - Android 12 (API 31–32) 在 `RenderEffect` 实时背景模糊基础上，对水滴内部采样施加凸透镜微距放大与斜角高光边。
 */
@Composable
internal fun <T> LiquidGlassBottomBar(
    items: List<T>,
    selectedIndex: Int,
    backdrop: Backdrop,
    labelOf: (T) -> String,
    onSelect: (Int) -> Unit,
    icon: @Composable (item: T, tint: Color, modifier: Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return

    val safeSelectedIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val hasBlurSupport = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val hasRuntimeShader = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    val panelBackdrop = rememberLayerBackdrop()
    val tabsBackdrop = rememberLayerBackdrop()
    val dropletBackdrop = rememberCombinedBackdrop(panelBackdrop, tabsBackdrop)

    // 完全对齐 c001apk 的容器透底比例：surfaceContainer.copy(alpha = 0.32f)，保持清澈通透不发雾
    val containerColor = if (hasBlurSupport) {
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.32f)
    } else {
        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f)
    }

    var barWidthPx by remember { mutableIntStateOf(1) }
    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var previewHoverIndex by remember { mutableIntStateOf(safeSelectedIndex) }
    var dragVelocityStretch by remember { mutableFloatStateOf(0f) }

    val latestSelectedIndex by rememberUpdatedState(safeSelectedIndex)
    val latestOnSelect by rememberUpdatedState(onSelect)

    val tabProgress = remember { Animatable(safeSelectedIndex.toFloat()) }

    LaunchedEffect(safeSelectedIndex, items.size, isDragging) {
        if (!isDragging) {
            previewHoverIndex = safeSelectedIndex
            tabProgress.animateTo(
                targetValue = safeSelectedIndex.toFloat(),
                animationSpec = spring(
                    dampingRatio = 0.68f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    LaunchedEffect(isPressed) {
        if (isPressed) {
            delay(110L)
            if (isPressed && !isDragging) {
                isDragging = true
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
    }

    val pressProgress by animateFloatAsState(
        targetValue = if (isPressed || isDragging) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.56f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "liquid_press_progress",
    )

    val currentPos = tabProgress.value.coerceIn(0f, items.lastIndex.toFloat())
    val travelFactor = (abs(currentPos - currentPos.roundToInt()) * 2f).coerceIn(0f, 1f)
    val liquidFactor = maxOf(pressProgress, travelFactor)

    val animatedStretch by animateFloatAsState(
        targetValue = if (isDragging) dragVelocityStretch else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "liquid_stretch",
    )

    // 紧凑悬浮尺寸：3 项约 236dp（每项 ~76dp），4 项约 288dp（每项 ~70dp），5 项约 328dp（适配窄屏调试模式）
    val barWidth = when {
        items.size <= 3 -> items.size * 76 + 8
        items.size == 4 -> 288
        else -> items.size * 64 + 8
    }.dp

    // 根容器不设 clip，允许长按/拖拽时水滴滑块突破底栏 62dp 高度向外鼓起
    Box(
        modifier = modifier
            .widthIn(max = barWidth)
            .width(barWidth)
            .height(60.dp),
    ) {
        // 1. 外层液态玻璃底座作为独立底层（matchParentSize），避免子图层缩放被底座裁切
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(4f.dp.toPx())
                        lens(
                            refractionHeight = 24f.dp.toPx(),
                            refractionAmount = 24f.dp.toPx(),
                            depthEffect = false,
                            chromaticAberration = false,
                        )
                    },
                    highlight = {
                        if (hasRuntimeShader) {
                            Highlight.Default.copy(
                                width = 0.65.dp,
                                alpha = if (isDark) 0.36f else 0.48f,
                            )
                        } else {
                            null
                        }
                    },
                    shadow = {
                        Shadow.Default.copy(
                            radius = 14.dp,
                            alpha = if (isDark) 0.30f else 0.16f,
                        )
                    },
                    exportedBackdrop = panelBackdrop,
                    onDrawSurface = {
                        drawRect(containerColor)
                    },
                    onDrawFront = {
                        drawGlassBevelBorder(
                            isDark = isDark,
                            hasRuntimeShader = hasRuntimeShader,
                        )
                    },
                ),
        )

        // 2. Tab 内容轨道 + 上层自由溢出的移动液态水滴滑块
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp)
                .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) }
                // key 仅绑定 items.size，手势过程绝不被重建打断
                .pointerInput(items.size) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startX = down.position.x
                        var prevX = startX
                        var prevTime = down.uptimeMillis
                        previewHoverIndex = latestSelectedIndex
                        isPressed = true
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    // 仅在松手瞬间按当前落点切换 Tab，滑动途中不中途乱跳页面
                                    val clampedReleaseX = change.position.x.coerceIn(0f, barWidthPx.toFloat())
                                    val targetIdx = ((clampedReleaseX / barWidthPx.toFloat()) * items.size)
                                        .toInt()
                                        .coerceIn(0, items.lastIndex)
                                    if (targetIdx != latestSelectedIndex) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        latestOnSelect(targetIdx)
                                    }
                                    break
                                }
                                val dx = abs(change.position.x - startX)
                                val heldMs = change.uptimeMillis - down.uptimeMillis
                                if (isDragging || dx > 6f || heldMs > 110L) {
                                    if (!isDragging) {
                                        isDragging = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                    val dt = (change.uptimeMillis - prevTime).coerceAtLeast(1L)
                                    val vx = (change.position.x - prevX) / dt.toFloat()
                                    dragVelocityStretch = (abs(vx) * 0.06f).coerceIn(0f, 0.18f)
                                    prevX = change.position.x
                                    prevTime = change.uptimeMillis

                                    val clampedX = change.position.x.coerceIn(0f, barWidthPx.toFloat())
                                    val continuousPos = ((clampedX / barWidthPx.toFloat()) * items.size - 0.5f)
                                        .coerceIn(0f, items.lastIndex.toFloat())
                                    scope.launch { tabProgress.snapTo(continuousPos) }

                                    val hoverIdx = ((clampedX / barWidthPx.toFloat()) * items.size)
                                        .toInt()
                                        .coerceIn(0, items.lastIndex)
                                    if (hoverIdx != previewHoverIndex) {
                                        previewHoverIndex = hoverIdx
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    change.consume()
                                }
                            }
                        } finally {
                            isPressed = false
                            isDragging = false
                            dragVelocityStretch = 0f
                            previewHoverIndex = latestSelectedIndex
                        }
                    }
                },
        ) {
            val slotWidth = maxWidth / items.size
            val slotWidthPx = with(density) { slotWidth.toPx() }
            val indicatorOffset = slotWidth * currentPos
            val displaySelectedIndex = if (isDragging) previewHoverIndex else safeSelectedIndex

            val primary = MaterialTheme.colorScheme.primary
            val selectedContentColor = if (!isDark && primary.luminance() > 0.35f) {
                lerp(primary, Color.Black, 0.36f)
            } else {
                primary
            }
            val unselectedContentColor = MaterialTheme.colorScheme.onSurface.copy(
                alpha = if (isDark) 0.78f else 0.74f,
            )

            // 底层 Tab 图标与文字轨道，记录至 tabsBackdrop 供上方水滴折射采样
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(tabsBackdrop),
            ) {
                items.forEachIndexed { index, item ->
                    val selected = index == displaySelectedIndex
                    val tint by animateColorAsState(
                        targetValue = if (selected) selectedContentColor else unselectedContentColor,
                        label = "liquid_tab_tint",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        icon(item, tint, Modifier.size(20.dp))
                        Spacer(Modifier.height(1.dp))
                        Text(
                            text = labelOf(item),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = tint,
                        )
                    }
                }
            }

            // 上层清透水滴玻璃滑块：长按/拖动时整体放大至 1.42x（52dp * 1.42 ≈ 74dp > 底栏 60dp 高度）
            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .width(slotWidth)
                    .fillMaxHeight()
                    .drawBackdrop(
                        backdrop = dropletBackdrop,
                        shape = { CircleShape },
                        effects = {
                            lens(
                                refractionHeight = (10f.dp.toPx() * liquidFactor).coerceAtMost(slotWidthPx * 0.45f),
                                refractionAmount = 14f.dp.toPx() * liquidFactor,
                                depthEffect = true,
                                chromaticAberration = liquidFactor > 0.05f,
                            )
                        },
                        highlight = {
                            if (hasRuntimeShader && liquidFactor > 0.02f) {
                                Highlight.Default.copy(
                                    width = 0.65.dp,
                                    alpha = 0.65f * liquidFactor,
                                )
                            } else {
                                null
                            }
                        },
                        shadow = {
                            if (liquidFactor > 0.02f) {
                                Shadow.Default.copy(
                                    radius = 10.dp * liquidFactor,
                                    alpha = (if (isDark) 0.24f else 0.12f) * liquidFactor,
                                )
                            } else {
                                null
                            }
                        },
                        innerShadow = {
                            if (liquidFactor > 0.02f) {
                                InnerShadow.Default.copy(
                                    radius = 8.dp * liquidFactor,
                                    alpha = 0.15f * liquidFactor,
                                )
                            } else {
                                null
                            }
                        },
                        layerBlock = {
                            // 按下与滑动旅途中按 (tabHeight + 22dp) / tabHeight 比例膨胀突破底栏上下边界（~1.42x）
                            val baseScale = 1f + 0.42f * liquidFactor
                            scaleX = baseScale + animatedStretch
                            scaleY = baseScale - animatedStretch * 0.42f
                        },
                        onDrawBackdrop = { drawBackdrop ->
                            if (hasRuntimeShader) {
                                drawBackdrop()
                            } else {
                                // Android 12 (API 31-32) 对水滴内部采样区域施加清澈凸透镜缩放（按下/拖拽突出放大感）
                                val zoom = 1f + 0.28f * liquidFactor
                                scale(scale = zoom, pivot = center) {
                                    drawBackdrop()
                                }
                            }
                        },
                        onDrawSurface = {
                            // 完全对齐 c001apk：静止为 0.10f 轻柔胶囊底，按下/滑动淡出为 0.03f 清澈全透水滴
                            drawRect(
                                color = if (!isDark) {
                                    Color.Black.copy(alpha = 0.10f * (1f - liquidFactor))
                                } else {
                                    Color.White.copy(alpha = 0.10f * (1f - liquidFactor))
                                },
                            )
                            drawRect(Color.Black.copy(alpha = 0.03f * liquidFactor))
                        },
                        onDrawFront = {
                            drawDropletRim(
                                isDark = isDark,
                                hasRuntimeShader = hasRuntimeShader,
                                liquidFactor = liquidFactor,
                            )
                        },
                    ),
            )
        }
    }
}

private fun DrawScope.drawGlassBevelBorder(
    isDark: Boolean,
    hasRuntimeShader: Boolean,
) {
    val radius = size.height * 0.5f
    if (hasRuntimeShader) {
        // Android 13+ 已有 backdrop 原生 Highlight，此处仅补极细极淡的外轮廓防止融底，避免多重叠加发硬
        drawRoundRect(
            color = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.07f),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = 0.6.dp.toPx()),
        )
        return
    }

    val outerStroke = 0.65.dp.toPx()
    val bevelInset = 0.7.dp.toPx()

    // Android 12 及以下缺少原生 Highlight，使用轻柔细外框 + 低饱和斜角高光模拟玻璃边缘
    drawRoundRect(
        color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f),
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = outerStroke),
    )

    val innerBrush = Brush.linearGradient(
        colors = if (isDark) {
            listOf(
                Color.White.copy(alpha = 0.24f),
                Color.White.copy(alpha = 0.06f),
                Color.White.copy(alpha = 0.16f),
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.72f),
                Color.Black.copy(alpha = 0.06f),
                Color.White.copy(alpha = 0.52f),
            )
        },
        start = Offset.Zero,
        end = Offset(size.width, size.height),
    )
    drawRoundRect(
        brush = innerBrush,
        topLeft = Offset(bevelInset, bevelInset),
        size = Size(
            (size.width - bevelInset * 2f).coerceAtLeast(0f),
            (size.height - bevelInset * 2f).coerceAtLeast(0f),
        ),
        cornerRadius = CornerRadius((radius - bevelInset).coerceAtLeast(0f), (radius - bevelInset).coerceAtLeast(0f)),
        style = Stroke(width = 0.75.dp.toPx()),
    )
}

private fun DrawScope.drawDropletRim(
    isDark: Boolean,
    hasRuntimeShader: Boolean,
    liquidFactor: Float,
) {
    // 静止态使用极轻柔和的 0.6dp 玻璃微光边；交互态在已有原生 Highlight 时仅克制补边，不叠厚框
    val radius = size.height * 0.5f
    val mainStroke = (0.6.dp.toPx() + 0.35.dp.toPx() * liquidFactor)
    val rimAlphaScale = if (hasRuntimeShader) 1f - 0.35f * liquidFactor else 1f

    val rimBrush = Brush.linearGradient(
        colors = if (isDark) {
            listOf(
                Color.White.copy(alpha = (0.20f + 0.28f * liquidFactor) * rimAlphaScale),
                Color.White.copy(alpha = (0.06f + 0.10f * liquidFactor) * rimAlphaScale),
                Color.White.copy(alpha = (0.14f + 0.22f * liquidFactor) * rimAlphaScale),
            )
        } else {
            listOf(
                Color.White.copy(alpha = (0.56f + 0.26f * liquidFactor) * rimAlphaScale),
                Color.Black.copy(alpha = (0.05f + 0.04f * liquidFactor) * rimAlphaScale),
                Color.White.copy(alpha = (0.38f + 0.26f * liquidFactor) * rimAlphaScale),
            )
        },
        start = Offset(0f, 0f),
        end = Offset(size.width * 0.65f, size.height),
    )
    drawRoundRect(
        brush = rimBrush,
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = mainStroke),
    )
}
