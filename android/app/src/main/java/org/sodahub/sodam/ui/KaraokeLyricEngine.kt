package org.sodahub.sodam.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.isActive
import uniffi.sodam_ffi.LyricLine
import uniffi.sodam_ffi.LyricWord
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 词元布局描述：记录单字/单词预先测量后的居中绘制坐标与在整句连续扫光轴上的范围。
 */
internal data class KaraokeTokenGeom(
    val word: LyricWord,
    val layout: TextLayoutResult,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val preOverlapPx: Float,
)

internal data class KaraokeLineLayout(
    val tokens: List<KaraokeTokenGeom>,
    val totalHeightPx: Int,
    val fadeWidthPx: Float,
    val fontSizePx: Float,
    val lineStartMs: Long,
    val lineEndMs: Long,
)

/**
 * 预先按词测量并在限定宽度内自动居中折行，形成连续不中断、与非激活行布局完全一致的坐标轴。
 * 支持避标点行首策略（句号、逗号、顿号等不孤立折行到下一行开头）。
 */
@Composable
internal fun rememberKaraokeLineLayout(
    line: LyricLine,
    maxWidthPx: Int,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    fontWeight: FontWeight = FontWeight.Bold,
): KaraokeLineLayout? {
    if (line.words.isEmpty() || maxWidthPx <= 0) return null
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = remember(fontSize, lineHeight, fontWeight) {
        TextStyle(
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = fontWeight,
        )
    }
    return remember(line.startMs, line.text, line.words, maxWidthPx, style) {
        buildKaraokeLineLayout(
            measurer = measurer,
            line = line,
            style = style,
            maxWidthPx = maxWidthPx,
            fontSizePx = with(density) { fontSize.toPx() },
            lineHeightPx = with(density) { lineHeight.toPx() },
        )
    }
}

private fun buildKaraokeLineLayout(
    measurer: TextMeasurer,
    line: LyricLine,
    style: TextStyle,
    maxWidthPx: Int,
    fontSizePx: Float,
    lineHeightPx: Float,
): KaraokeLineLayout {
    val safeWidth = maxWidthPx.toFloat().coerceAtLeast(1f)
    val words = splitOverlongWords(measurer, style, line.words, safeWidth)

    val rowIndices = IntArray(words.size)
    val xOffsets = FloatArray(words.size)
    val rowWidths = ArrayList<Float>()
    val measured = ArrayList<TextLayoutResult>(words.size)

    var currentRow = 0
    var cursorX = 0f
    words.forEachIndexed { idx, word ->
        val result = measurer.measure(
            text = word.text,
            style = style,
            softWrap = false,
            maxLines = 1,
            constraints = Constraints(maxWidth = Int.MAX_VALUE),
        )
        measured += result
        val tokenWidth = result.size.width.toFloat()
        val isClosingPunc = isClosingPunctuation(word.text.trim())

        if (cursorX > 0f && !isClosingPunc && cursorX + tokenWidth > safeWidth) {
            rowWidths += cursorX
            currentRow++
            cursorX = 0f
        }
        rowIndices[idx] = currentRow
        xOffsets[idx] = cursorX
        cursorX += tokenWidth
    }
    rowWidths += cursorX

    val rowCount = rowWidths.size.coerceAtLeast(1)
    val fadeWidthPx = fontSizePx * 0.58f
    var maxLineEndMs = line.startMs

    val tokens = ArrayList<KaraokeTokenGeom>(words.size)
    for (i in words.indices) {
        val result = measured[i]
        val w = result.size.width.toFloat()
        val h = result.size.height.toFloat()
        val row = rowIndices[i]
        val centeredStart = ((safeWidth - rowWidths[row]) * 0.5f).coerceAtLeast(0f)
        val verticalCenterPad = ((lineHeightPx - h) * 0.5f).coerceAtLeast(0f)
        val y = row * lineHeightPx + verticalCenterPad

        val startMs = words[i].startMs
        val endMs = max(words[i].endMs, startMs + 1L)
        if (endMs > maxLineEndMs) maxLineEndMs = endMs

        // 若紧接上一字且同在连续行内无明显停顿，允许羽化边微幅搭桥；有停顿时严格从左边界起扫不提前点亮。
        val preOverlapPx = if (i > 0 && rowIndices[i - 1] == row) {
            val prevEnd = max(words[i - 1].endMs, words[i - 1].startMs + 1L)
            if (startMs - prevEnd in 0L..60L) fadeWidthPx * 0.2f else 0f
        } else {
            0f
        }

        tokens += KaraokeTokenGeom(
            word = words[i],
            layout = result,
            x = centeredStart + xOffsets[i],
            y = y,
            width = w,
            height = h,
            preOverlapPx = preOverlapPx,
        )
    }

    val totalHeightPx = ceil(rowCount * lineHeightPx).toInt().coerceAtLeast(1)
    return KaraokeLineLayout(
        tokens = tokens,
        totalHeightPx = totalHeightPx,
        fadeWidthPx = fadeWidthPx,
        fontSizePx = fontSizePx,
        lineStartMs = words.firstOrNull()?.startMs ?: line.startMs,
        lineEndMs = max(maxLineEndMs, line.startMs + line.durationMs),
    )
}

/** 仅当单个英文长词超过整行宽度时才拆成字符级时间片，确保永不溢出屏幕。 */
private fun splitOverlongWords(
    measurer: TextMeasurer,
    style: TextStyle,
    words: List<LyricWord>,
    maxWidthPx: Float,
): List<LyricWord> {
    val out = ArrayList<LyricWord>(words.size)
    for (word in words) {
        if (word.text.length <= 1) {
            out += word
            continue
        }
        val fullWidth = measurer.measure(
            text = word.text,
            style = style,
            softWrap = false,
            maxLines = 1,
        ).size.width.toFloat()
        if (fullWidth <= maxWidthPx) {
            out += word
            continue
        }
        val chars = word.text.length
        val totalDur = (word.endMs - word.startMs).coerceAtLeast(chars.toLong())
        for (k in 0 until chars) {
            val s = word.startMs + (totalDur * k) / chars
            val e = word.startMs + (totalDur * (k + 1)) / chars
            out += LyricWord(
                text = word.text[k].toString(),
                startMs = s,
                endMs = e,
            )
        }
    }
    return out
}

private fun isClosingPunctuation(text: String): Boolean {
    if (text.isEmpty()) return false
    return text.all { ch ->
        when (Character.getType(ch).toByte()) {
            Character.END_PUNCTUATION,
            Character.FINAL_QUOTE_PUNCTUATION,
            Character.OTHER_PUNCTUATION,
            -> true
            else -> false
        }
    }
}

/**
 * 纯平滑逐字扫光渲染控件（零单字弹跳/缩放偏移）：
 * - [isActiveLine] 为 false 时静态以 [unlitColor] 绘制整行，既省电又保证切行前后字形与换行位置 100% 重合；
 * - [isActiveLine] 为 true 时仅推进水平柔光梯度渐变，绝不制造基线起伏与字形跳动。
 */
@Composable
internal fun KaraokeSweepLineCanvas(
    geom: KaraokeLineLayout,
    isActiveLine: Boolean,
    smoothPosMs: State<Long>,
    litColor: Color,
    unlitColor: Color,
    textShadow: Shadow = Shadow.None,
    modifier: Modifier = Modifier,
) {
    val heightDp = with(LocalDensity.current) { geom.totalHeightPx.toDp() }
    val glowRadiusPx = with(LocalDensity.current) { 3.5.dp.toPx() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp),
    ) {
        if (!isActiveLine) {
            for (token in geom.tokens) {
                drawText(
                    textLayoutResult = token.layout,
                    color = unlitColor,
                    topLeft = Offset(token.x, token.y),
                    shadow = textShadow,
                )
            }
            return@Canvas
        }

        val posMs = smoothPosMs.value
        val fade = geom.fadeWidthPx.coerceAtLeast(1f)

        for (token in geom.tokens) {
            val wordDur = (token.word.endMs - token.word.startMs).coerceAtLeast(1L)
            val wordFrac = ((posMs - token.word.startMs).toFloat() / wordDur.toFloat())
                .coerceIn(0f, 1f)

            val gradEnd = token.preOverlapPx + wordFrac * (token.width + fade - token.preOverlapPx)
            val gradStart = gradEnd - fade
            val topLeft = Offset(token.x, token.y)

            when {
                // 未到达本字起始时间前一律走纯静态单色路径，防止同句后续未唱字提前进渐变分支引起闪烁。
                posMs <= token.word.startMs -> {
                    drawText(
                        textLayoutResult = token.layout,
                        color = unlitColor,
                        topLeft = topLeft,
                        shadow = textShadow,
                    )
                }
                gradStart >= token.width -> {
                    drawText(
                        textLayoutResult = token.layout,
                        color = litColor,
                        topLeft = topLeft,
                        shadow = textShadow,
                    )
                }
                else -> {
                    val glowAlpha = 0.20f * sin(wordFrac * PI).toFloat().coerceIn(0f, 1f)
                    val shadow = if (glowAlpha > 0.01f) {
                        Shadow(
                            color = litColor.copy(alpha = glowAlpha),
                            offset = Offset.Zero,
                            blurRadius = glowRadiusPx,
                        )
                    } else {
                        textShadow
                    }
                    drawText(
                        textLayoutResult = token.layout,
                        brush = Brush.horizontalGradient(
                            colors = listOf(litColor, unlitColor),
                            startX = gradStart,
                            endX = gradEnd,
                        ),
                        topLeft = topLeft,
                        alpha = 1f,
                        shadow = shadow,
                    )
                }
            }
        }
    }
}

/**
 * 歌词首行前奏三点呼吸 loading 动画：
 * - 固定占用 [rowHeightDp]，通过透明渐隐进出而不顶跳下方歌词；
 * - 播放中呈现 2.4s 舒缓连续余弦波浪呼吸（柔光晕 + 错峰轻漂 + 尺寸微放），暂停时安静停留。
 */
@Composable
internal fun InterludeDotsRow(
    active: Boolean,
    isPlaying: Boolean,
    litColor: Color,
    unlitColor: Color,
    rowHeightDp: Dp = 44.dp,
    dotRadiusDp: Dp = 4.6.dp,
    dotSpacingDp: Dp = 16.dp,
    modifier: Modifier = Modifier,
) {
    val visibilityAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(durationMillis = 360),
        label = "interlude_dots_alpha",
    )
    var wavePhase by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(active, isPlaying) {
        if (!active) {
            wavePhase = 0f
            return@LaunchedEffect
        }
        if (!isPlaying) return@LaunchedEffect
        var lastFrame = -1L
        while (isActive) {
            withFrameMillis { frame ->
                if (lastFrame < 0L) {
                    lastFrame = frame
                } else {
                    val dt = (frame - lastFrame).coerceIn(0L, 64L)
                    lastFrame = frame
                    wavePhase = (wavePhase + dt / 2400f) % 1f
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(rowHeightDp)
            .graphicsLayer { alpha = visibilityAlpha },
        contentAlignment = Alignment.Center,
    ) {
        if (visibilityAlpha > 0.01f) {
            val canvasWidth = dotSpacingDp * 2 + dotRadiusDp * 6
            val canvasHeight = dotRadiusDp * 6
            Canvas(modifier = Modifier.size(width = canvasWidth, height = canvasHeight)) {
                val baseRadius = dotRadiusDp.toPx()
                val spacing = dotSpacingDp.toPx()
                val startX = (size.width - spacing * 2f) * 0.5f
                val baseCy = size.height * 0.5f
                val floatAmpPx = baseRadius * 0.55f

                for (k in 0..2) {
                    val t = (((wavePhase - k * 0.25f) % 1f) + 1f) % 1f
                    val breath = ((1.0 - cos(t * 2.0 * PI)) * 0.5).toFloat().coerceIn(0f, 1f)
                    val radius = baseRadius * (0.76f + 0.34f * breath)
                    val cy = baseCy - (breath - 0.5f) * floatAmpPx
                    val center = Offset(startX + k * spacing, cy)

                    if (breath > 0.08f) {
                        val glowRadius = radius * 2.1f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    litColor.copy(alpha = 0.26f * breath),
                                    Color.Transparent,
                                ),
                                center = center,
                                radius = glowRadius,
                            ),
                            radius = glowRadius,
                            center = center,
                        )
                    }

                    val dotColor = lerp(unlitColor.copy(alpha = 0.50f), litColor, breath)
                    drawCircle(
                        color = dotColor,
                        radius = radius,
                        center = center,
                    )
                }
            }
        }
    }
}
