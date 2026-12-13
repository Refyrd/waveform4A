package dev.waveform4a

import dev.waveform4a.audio.WaveformEngine
import dev.waveform4a.ui.computeVideoPixelSize
import dev.waveform4a.ui.computeWindowSpan
import dev.waveform4a.ui.sampleInterpolated
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveformEngineTest {
    @Test
    fun unpacksAndClampsWaveformResult() {
        val packed = floatArrayOf(125_000f, 48_000f, 2f, -0.2f, 0.5f, 1.4f, 0.25f)
        val track = WaveformEngine.unpackWaveformResult("demo.flac", packed)

        assertEquals("demo.flac", track.title)
        assertEquals(125_000L, track.durationMs)
        assertEquals(48_000, track.sampleRate)
        assertEquals(2, track.channels)
        assertEquals(listOf(0f, 0.5f, 1f, 0.25f), track.bars)
    }

    @Test
    fun resamplesBarsPreservingPeaks() {
        val bars = listOf(0.1f, 0.9f, 0.2f, 0.4f)
        assertEquals(listOf(0.9f, 0.4f), WaveformEngine.resampleBars(bars, 2))
        assertEquals(emptyList<Float>(), WaveformEngine.resampleBars(emptyList(), 10))
    }

    @Test
    fun formatsDurationAsMinutesAndSeconds() {
        assertEquals("00:00", WaveformEngine.formatDuration(0L))
        assertEquals("03:45", WaveformEngine.formatDuration(225_000L))
        assertEquals("00:00", WaveformEngine.formatDuration(-500L))
    }

    @Test
    fun interpolatesWindowAndAlignsVideoDimensions() {
        val bars = listOf(0f, 0.2f, 0.8f, 1f, 0.4f)
        assertEquals(0f, sampleInterpolated(bars, -0.1f), 1e-5f)
        assertEquals(0f, sampleInterpolated(bars, 1.1f), 1e-5f)
        assertTrue(sampleInterpolated(bars, 0.75f) > sampleInterpolated(bars, 0.25f))
        assertTrue(computeWindowSpan(180_000L) < computeWindowSpan(10_000L))

        val (w, h) = computeVideoPixelSize(200f)
        assertEquals(1088, w)
        assertEquals(0, w % 16)
        assertEquals(0, h % 16)
    }
}
