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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class WaveAnimationStyle(val label: String) {
    Equalizer("Equalizer"),
    LiveLine("Live line"),
    LiveBars("Live bars"),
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
    val pxHeight = ((safeHeight / 340f) * exportWidthPx).roundToInt().coerceAtLeast(512)
    return exportWidthPx to pxHeight
}

fun DrawScope.drawWaveform(
    bars: List<Float>,
    progress: Float,
    reactivePower: Float,
    phase: Float,
    style: WaveAnimationStyle,
    waveColor: Color,
    strokePx: Float,
    contentPaddingPx: Float = 0f,
    isExport: Boolean = false,
) {
    val drawWidth = (size.width - contentPaddingPx * 2f).coerceAtLeast(1f)
    val drawHeight = (size.height - contentPaddingPx * 2f).coerceAtLeast(1f)
    val centerY = size.height / 2f
    val maxHalfH = ((drawHeight - strokePx) * 0.48f).coerceAtLeast(strokePx)

    if (style == WaveAnimationStyle.LiveLine) {
        drawLiveReactiveLine(
            bars = bars,
            startX = contentPaddingPx,
            drawWidth = drawWidth,
            centerY = centerY,
            maxHalfH = maxHalfH,
            progress = progress,
            power = if (isExport) 1f else reactivePower.coerceIn(0f, 1f),
            phase = phase,
            waveColor = waveColor,
            strokePx = strokePx,
            isExport = isExport,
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
    val power = if (isExport) 1f else reactivePower.coerceIn(0f, 1f)

    for (i in 0 until count) {
        val baseAmp = visibleBars[i]
        val halfH = when (style) {
            WaveAnimationStyle.Equalizer -> {
                (maxHalfH * baseAmp).coerceIn((strokePx * 0.15f).coerceAtLeast(2f), maxHalfH)
            }

            WaveAnimationStyle.LiveBars -> {
                // Flat baseline when silent/paused (halfH = 0), jumps proportional to loudness when playing.
                val jitter = if (isExport) 1f else 0.72f + 0.28f * sin(phase * 2.2f + i * 1.1f)
                (maxHalfH * baseAmp * power * jitter).coerceIn(0f, maxHalfH)
            }

            WaveAnimationStyle.LiveLine -> 0f
        }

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

private fun DrawScope.drawLiveReactiveLine(
    bars: List<Float>,
    startX: Float,
    drawWidth: Float,
    centerY: Float,
    maxHalfH: Float,
    progress: Float,
    power: Float,
    phase: Float,
    waveColor: Color,
    strokePx: Float,
    isExport: Boolean,
) {
    val clampedProgress = progress.coerceIn(0f, 1f)
    val endX = startX + drawWidth

    // Completely flat Material line when paused or silent.
    if (!isExport && power <= 0.01f) {
        val splitX = startX + drawWidth * clampedProgress
        drawLine(
            color = waveColor.copy(alpha = 0.28f),
            start = Offset(startX, centerY),
            end = Offset(endX, centerY),
            strokeWidth = strokePx,
            cap = StrokeCap.Round,
        )
        if (clampedProgress > 0.002f) {
            drawLine(
                color = waveColor,
                start = Offset(startX, centerY),
                end = Offset(splitX, centerY),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
        }
        return
    }

    val segments = 72
    val fullPath = Path()
    for (i in 0..segments) {
        val u = i / segments.toFloat()
        val x = startX + drawWidth * u
        // Anchor both ends smoothly to the centerline.
        val edgeTaper = sin(PI * u).toFloat()
        val yOffset = if (isExport) {
            val idx = (u * (bars.size - 1).coerceAtLeast(0)).roundToInt().coerceIn(0, bars.lastIndex.coerceAtLeast(0))
            val amp = bars.getOrElse(idx) { 0f }
            val carrier = sin(u * PI * 14f).toFloat()
            maxHalfH * amp * carrier * edgeTaper
        } else {
            val carrier = sin(u * PI * 10f - phase * 2f).toFloat()
            val kick = 0.65f + 0.35f * cos(u * PI * 18f + phase * 3f).toFloat()
            maxHalfH * power * carrier * kick * edgeTaper
        }
        val y = centerY + yOffset
        if (i == 0) fullPath.moveTo(x, y) else fullPath.lineTo(x, y)
    }

    val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(path = fullPath, color = waveColor.copy(alpha = 0.28f), style = stroke)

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
            reactivePower = 1f,
            phase = 0f,
            style = style,
            waveColor = waveColor,
            strokePx = strokePx,
            contentPaddingPx = padPx,
            isExport = true,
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
