package dev.waveform4a.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.waveform4a.audio.WaveformEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

enum class WaveAnimationStyle(val label: String) {
    Equalizer("Equalizer"),
    LoudnessPulse("Loudness"),
    MirrorWave("M3 Wave"),
    Ripple("Ripple"),
}

internal fun sampleLocalLoudness(bars: List<Float>, progress: Float): Float {
    if (bars.isEmpty()) return 0f
    val center = (progress.coerceIn(0f, 1f) * (bars.size - 1)).roundToInt()
    val from = (center - 1).coerceAtLeast(0)
    val to = (center + 1).coerceAtMost(bars.lastIndex)
    var sum = 0f
    for (i in from..to) sum += bars[i]
    return (sum / (to - from + 1)).coerceIn(0f, 1f)
}

internal fun computeExportPixelSize(heightDp: Float, exportWidthPx: Int = 2048): Pair<Int, Int> {
    val safeHeight = heightDp.coerceIn(120f, 280f)
    // Match typical ~340dp mobile card width ratio so line thickness & proportions stay consistent.
    val pxHeight = ((safeHeight / 340f) * exportWidthPx).roundToInt().coerceAtLeast(512)
    return exportWidthPx to pxHeight
}

fun DrawScope.drawWaveform(
    bars: List<Float>,
    progress: Float,
    isPlaying: Boolean,
    phase: Float,
    smoothedLoudness: Float,
    style: WaveAnimationStyle,
    waveColor: Color,
    strokePx: Float,
    contentPaddingPx: Float = 0f,
) {
    val drawWidth = (size.width - contentPaddingPx * 2f).coerceAtLeast(1f)
    val drawHeight = (size.height - contentPaddingPx * 2f).coerceAtLeast(1f)
    val centerY = size.height / 2f
    val maxHalfH = ((drawHeight - strokePx) * 0.48f).coerceAtLeast(strokePx)
    val minHalfH = (strokePx * 0.15f).coerceAtLeast(3f)

    if (style == WaveAnimationStyle.MirrorWave) {
        // Wide crest spacing keeps M3 Wave smooth and legible instead of a dense zigzag.
        val crestSlotPx = (strokePx * 3.8f).coerceAtLeast(drawWidth / 28f)
        val waveCount = (drawWidth / crestSlotPx).toInt().coerceIn(12, 28)
        val waveBars = WaveformEngine.resampleBars(bars, waveCount)
        drawSmoothWavePath(
            bars = waveBars,
            startX = contentPaddingPx,
            drawWidth = drawWidth,
            centerY = centerY,
            maxHalfH = maxHalfH,
            progress = progress,
            isPlaying = isPlaying,
            phase = phase,
            loudness = smoothedLoudness,
            waveColor = waveColor,
            strokePx = strokePx,
        )
        return
    }

    val minSlotPx = strokePx * 1.75f
    val targetCount = (drawWidth / minSlotPx).toInt().coerceIn(16, bars.size.coerceAtLeast(16))
    val visibleBars = WaveformEngine.resampleBars(bars, targetCount)
    val count = visibleBars.size
    if (count == 0) return

    val activeCutoff = progress.coerceIn(0f, 1f) * count
    val slot = drawWidth / count

    for (i in 0 until count) {
        val baseAmp = visibleBars[i]
        val dist = abs(i - activeCutoff)
        val scale = when (style) {
            WaveAnimationStyle.Equalizer -> {
                if (isPlaying && dist < 5f) {
                    val wave = 0.5f + 0.5f * sin(phase + i * 0.7f)
                    1f + (1f - dist / 5f) * (0.10f + 0.18f * smoothedLoudness) * wave
                } else {
                    1f
                }
            }

            WaveAnimationStyle.LoudnessPulse -> {
                if (isPlaying) {
                    0.35f + 0.75f * smoothedLoudness
                } else {
                    1f
                }
            }

            WaveAnimationStyle.Ripple -> {
                if (isPlaying) {
                    val ripple = 0.5f + 0.5f * sin(phase * 1.4f - dist * 0.35f)
                    val falloff = (1f - (dist / (count * 0.5f))).coerceIn(0f, 1f)
                    0.78f + (0.36f * smoothedLoudness * ripple * falloff)
                } else {
                    1f
                }
            }

            WaveAnimationStyle.MirrorWave -> 1f
        }

        val halfH = (maxHalfH * baseAmp * scale).coerceIn(minHalfH, maxHalfH)
        val x = contentPaddingPx + slot * (i + 0.5f)
        val isActive = i <= activeCutoff

        drawLine(
            color = if (isActive) waveColor else waveColor.copy(alpha = 0.28f),
            start = Offset(x, centerY - halfH),
            end = Offset(x, centerY + halfH),
            strokeWidth = strokePx,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawSmoothWavePath(
    bars: List<Float>,
    startX: Float,
    drawWidth: Float,
    centerY: Float,
    maxHalfH: Float,
    progress: Float,
    isPlaying: Boolean,
    phase: Float,
    loudness: Float,
    waveColor: Color,
    strokePx: Float,
) {
    val count = bars.size
    if (count < 2) return
    val slot = drawWidth / count

    val loudnessScale = if (isPlaying) 0.62f + 0.48f * loudness else 1f
    val points = List(count) { i ->
        val sign = if (i % 2 == 0) -1f else 1f
        val waveShift = if (isPlaying) 0.92f + 0.08f * sin(phase + i * 0.5f) else 1f
        val amp = (bars[i] * loudnessScale * waveShift).coerceIn(0.10f, 1f)
        Offset(
            x = startX + slot * (i + 0.5f),
            y = centerY + sign * maxHalfH * amp,
        )
    }

    val fullPath = Path().apply {
        moveTo(points.first().x, points.first().y)
        for (i in 0 until points.lastIndex) {
            val p0 = points[i]
            val p1 = points[i + 1]
            quadraticTo(p0.x, p0.y, (p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f)
        }
        lineTo(points.last().x, points.last().y)
    }

    val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(path = fullPath, color = waveColor.copy(alpha = 0.28f), style = stroke)

    val clampedProgress = progress.coerceIn(0f, 1f)
    if (clampedProgress > 0.002f) {
        val activePath = Path()
        val measure = PathMeasure().apply { setPath(fullPath, false) }
        measure.getSegment(0f, measure.length * clampedProgress, activePath, startWithMoveTo = true)
        drawPath(path = activePath, color = waveColor, style = stroke)
    }
}

suspend fun exportWaveformPng(
    context: Context,
    outputUri: Uri,
    bars: List<Float>,
    progress: Float,
    style: WaveAnimationStyle,
    waveColor: Color,
    backgroundColor: Color,
    includeBackground: Boolean,
    lineThicknessDp: Float,
    heightDp: Float,
) = withContext(Dispatchers.IO) {
    val (widthPx, heightPx) = computeExportPixelSize(heightDp)
    val scaleFactor = widthPx / 340f
    val strokePx = lineThicknessDp * scaleFactor
    val padPx = if (includeBackground) 24f * scaleFactor else 12f * scaleFactor

    val imageBitmap = ImageBitmap(widthPx, heightPx, ImageBitmapConfig.Argb8888)
    val canvas = Canvas(imageBitmap)
    val drawScope = CanvasDrawScope()

    drawScope.draw(
        density = Density(scaleFactor),
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = Size(widthPx.toFloat(), heightPx.toFloat()),
    ) {
        if (includeBackground) {
            val radius = 28f * scaleFactor
            drawRoundRect(
                color = backgroundColor,
                cornerRadius = CornerRadius(radius, radius),
            )
        }
        drawWaveform(
            bars = bars,
            progress = if (progress <= 0.005f) 1f else progress,
            isPlaying = false,
            phase = 0f,
            smoothedLoudness = 1f,
            style = style,
            waveColor = waveColor,
            strokePx = strokePx,
            contentPaddingPx = padPx,
        )
    }

    val androidBitmap = imageBitmap.asAndroidBitmap()
    try {
        context.contentResolver.openOutputStream(outputUri)?.use { stream ->
            if (!androidBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                error("Failed to encode PNG image")
            }
        } ?: error("Cannot open output destination")
    } finally {
        androidBitmap.recycle()
    }
}
