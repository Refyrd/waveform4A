package dev.waveform4a.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

enum class WaveAnimationStyle(val label: String) {
    Wave("Wave"),
    Bars("Bars"),
}

internal fun sampleInterpolated(bars: List<Float>, position: Float, smoothRadius: Int = 0): Float {
    if (bars.isEmpty() || position < 0f || position > 1f) return 0f
    val exact = position * (bars.size - 1)
    if (smoothRadius <= 0) {
        val lo = exact.toInt().coerceIn(0, bars.lastIndex)
        val hi = (lo + 1).coerceAtMost(bars.lastIndex)
        val frac = exact - lo
        return bars[lo] * (1f - frac) + bars[hi] * frac
    }
    val center = exact.roundToInt().coerceIn(0, bars.lastIndex)
    val from = (center - smoothRadius).coerceAtLeast(0)
    val to = (center + smoothRadius).coerceAtMost(bars.lastIndex)
    var sum = 0f
    for (i in from..to) sum += bars[i]
    return (sum / (to - from + 1)).coerceIn(0f, 1f)
}

internal fun computeWindowSpan(durationMs: Long): Float {
    if (durationMs <= 0L) return 0.08f
    return (2_400f / durationMs.toFloat()).coerceIn(0.015f, 0.35f)
}

internal fun computeVideoPixelSize(heightDp: Float, widthPx: Int = 1088): Pair<Int, Int> {
    val safeHeight = heightDp.coerceIn(120f, 280f)
    val rawH = ((safeHeight / 340f) * widthPx).roundToInt().coerceIn(384, 960)
    // H.264 encoders require even dimensions (multiple of 16 is safest across chipsets).
    val alignedH = ((rawH + 8) / 16) * 16
    return widthPx to alignedH
}

fun DrawScope.drawWaveform(
    bars: List<Float>,
    progress: Float,
    durationMs: Long,
    activeEnvelope: Float,
    intensity: Float,
    smoothness: Float,
    style: WaveAnimationStyle,
    waveColor: Color,
    strokePx: Float,
    contentPaddingPx: Float = 0f,
) {
    val drawWidth = (size.width - contentPaddingPx * 2f).coerceAtLeast(1f)
    val drawHeight = (size.height - contentPaddingPx * 2f).coerceAtLeast(1f)
    val centerY = size.height / 2f
    val maxHalfH = ((drawHeight - strokePx) * 0.48f).coerceAtLeast(strokePx)
    val startX = contentPaddingPx
    val endX = startX + drawWidth
    val clampedEnv = activeEnvelope.coerceIn(0f, 1f)

    // Flat horizontal Material line when paused or silent.
    if (clampedEnv <= 0.01f || bars.isEmpty()) {
        drawLine(
            color = waveColor.copy(alpha = 0.35f),
            start = Offset(startX, centerY),
            end = Offset(endX, centerY),
            strokeWidth = strokePx,
            cap = StrokeCap.Round,
        )
        val splitX = startX + drawWidth * progress.coerceIn(0f, 1f)
        if (progress > 0.002f) {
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

    val windowSpan = computeWindowSpan(durationMs)
    val smoothRadius = (smoothness.coerceIn(0f, 1f) * 5f).roundToInt()
    val gain = intensity.coerceIn(0.3f, 2.5f)

    if (style == WaveAnimationStyle.Wave) {
        drawSlidingRealWave(
            bars = bars,
            progress = progress,
            windowSpan = windowSpan,
            smoothRadius = smoothRadius,
            envelope = clampedEnv,
            gain = gain,
            startX = startX,
            drawWidth = drawWidth,
            centerY = centerY,
            maxHalfH = maxHalfH,
            waveColor = waveColor,
            strokePx = strokePx,
        )
        return
    }

    // Bars mode: real sliding window of audio bars centered at the current playback millisecond.
    val minSlotPx = strokePx * 1.85f
    val count = (drawWidth / minSlotPx).toInt().coerceIn(18, 64)
    val slot = drawWidth / count

    for (i in 0 until count) {
        val u = (i + 0.5f) / count
        val samplePos = progress + (u - 0.5f) * windowSpan
        val amp = sampleInterpolated(bars, samplePos, smoothRadius)
        val taper = sin(PI * u).toFloat().pow(0.55f)
        val halfH = (maxHalfH * amp * gain * clampedEnv * taper).coerceIn(0f, maxHalfH)
        val x = startX + slot * (i + 0.5f)
        val isPast = u <= 0.5f

        drawLine(
            color = if (isPast) waveColor else waveColor.copy(alpha = 0.30f),
            start = Offset(x, centerY - halfH),
            end = Offset(x, centerY + halfH),
            strokeWidth = strokePx,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawSlidingRealWave(
    bars: List<Float>,
    progress: Float,
    windowSpan: Float,
    smoothRadius: Int,
    envelope: Float,
    gain: Float,
    startX: Float,
    drawWidth: Float,
    centerY: Float,
    maxHalfH: Float,
    waveColor: Color,
    strokePx: Float,
) {
    // Sample real audio amplitudes from the sliding window so peaks move across the screen with the beat.
    val crestCount = (drawWidth / (strokePx * 3.4f).coerceAtLeast(18f)).toInt().coerceIn(16, 40)
    val slot = drawWidth / crestCount

    val points = List(crestCount + 1) { i ->
        val u = i / crestCount.toFloat()
        val samplePos = progress + (u - 0.5f) * windowSpan
        val amp = sampleInterpolated(bars, samplePos, smoothRadius)
        val taper = sin(PI * u).toFloat().pow(0.7f)
        // Lock wave phase to track position so crests glide smoothly across screen with the beat.
        val carrier = sin(samplePos * bars.size * 0.55f * PI).toFloat()
        val displacement = (maxHalfH * amp * gain * envelope * taper).coerceIn(0f, maxHalfH)
        Offset(
            x = startX + i * slot,
            y = centerY + carrier * displacement,
        )
    }

    val fullPath = Path().apply {
        moveTo(points.first().x, centerY)
        for (i in 0 until points.lastIndex) {
            val p0 = points[i]
            val p1 = points[i + 1]
            quadraticTo(p0.x, p0.y, (p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f)
        }
        lineTo(points.last().x, centerY)
    }

    val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(path = fullPath, color = waveColor.copy(alpha = 0.30f), style = stroke)

    val activePath = Path()
    val measure = PathMeasure().apply { setPath(fullPath, false) }
    measure.getSegment(0f, measure.length * 0.5f, activePath, startWithMoveTo = true)
    drawPath(path = activePath, color = waveColor, style = stroke)
}
