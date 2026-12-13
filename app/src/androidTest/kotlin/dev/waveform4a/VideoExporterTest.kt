package dev.waveform4a

import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.waveform4a.ui.WaveAnimationStyle
import dev.waveform4a.ui.exportWaveformVideoToFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class VideoExporterTest {
    @Test
    fun exportsReadableMp4WithVideoAndAacAudio() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val wavFile = File(context.cacheDir, "test_tone.wav")
        val mp4File = File(context.cacheDir, "test_export.mp4")

        try {
            writeTestWav(wavFile, sampleRate = 44_100, seconds = 1)
            val bars = List(64) { i -> 0.25f + 0.65f * ((i % 8) / 7f) }

            runBlocking {
                exportWaveformVideoToFile(
                    context = context,
                    audioUri = Uri.fromFile(wavFile),
                    fileName = "test_export.mp4",
                    fallbackOutputUri = null,
                    bars = bars,
                    durationMs = 1_000L,
                    style = WaveAnimationStyle.Wave,
                    waveColor = Color(0xFFD0BCFF),
                    backgroundColor = Color(0xFF211F26),
                    includeBackground = true,
                    lineThicknessDp = 6f,
                    heightDp = 200f,
                    intensity = 1.2f,
                    smoothness = 0.35f,
                    onProgress = {},
                    testOutputFile = mp4File,
                )
            }

            assertTrue(mp4File.exists() && mp4File.length() > 4096L)
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(mp4File.absolutePath)
                val mimes = (0 until extractor.trackCount).mapNotNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                }
                assertTrue("Expected video/avc in $mimes", mimes.any { it == MediaFormat.MIMETYPE_VIDEO_AVC })
                assertTrue("Expected audio/mp4a-latm in $mimes", mimes.any { it == MediaFormat.MIMETYPE_AUDIO_AAC })
            } finally {
                extractor.release()
            }
        } finally {
            wavFile.delete()
            mp4File.delete()
        }
    }

    private fun writeTestWav(file: File, sampleRate: Int, seconds: Int) {
        val numSamples = sampleRate * seconds
        val dataBytes = numSamples * 2
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray())
        buf.putInt(36 + dataBytes)
        buf.put("WAVEfmt ".toByteArray())
        buf.putInt(16)
        buf.putShort(1) // PCM
        buf.putShort(1) // mono
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 2)
        buf.putShort(2)
        buf.putShort(16)
        buf.put("data".toByteArray())
        buf.putInt(dataBytes)
        for (i in 0 until numSamples) {
            buf.putShort((sin(i * 0.06) * 18_000.0).toInt().toShort())
        }
        FileOutputStream(file).use { it.write(buf.array()) }
    }
}
