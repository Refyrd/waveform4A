package dev.waveform4a

import dev.waveform4a.audio.WaveformEngine
import org.junit.Assert.assertEquals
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
}
