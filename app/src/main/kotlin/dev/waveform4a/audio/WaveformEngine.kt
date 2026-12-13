package dev.waveform4a.audio

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class ParsedTrack(
    val title: String,
    val durationMs: Long,
    val sampleRate: Int,
    val channels: Int,
    val bars: List<Float>,
)

object WaveformEngine {
    private object NativeLoader {
        init {
            System.loadLibrary("waveform4a")
        }

        fun ensureLoaded() = Unit
    }

    @JvmStatic
    private external fun nativeParseFd(fd: Int, extHint: String, barCount: Int): FloatArray

    suspend fun parseUri(
        context: Context,
        uri: Uri,
        barCount: Int = 2048,
    ): ParsedTrack = withContext(Dispatchers.IO) {
        NativeLoader.ensureLoaded()
        val displayName = queryDisplayName(context, uri) ?: "Audio track"
        val extHint = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)

        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("Cannot open selected audio file")

        // detachFd() hands ownership to Rust; if detaching fails before JNI, close it cleanly.
        val rawFd = try {
            pfd.detachFd()
        } catch (t: Throwable) {
            pfd.close()
            throw t
        }

        val packed = nativeParseFd(rawFd, extHint, barCount)
        unpackWaveformResult(displayName, packed)
    }

    internal fun unpackWaveformResult(title: String, packed: FloatArray): ParsedTrack {
        require(packed.size >= 4) { "Invalid waveform buffer returned by native parser" }
        val durationMs = packed[0].toLong().coerceAtLeast(0L)
        val sampleRate = packed[1].toInt().coerceAtLeast(1)
        val channels = packed[2].toInt().coerceAtLeast(1)
        val bars = List(packed.size - 3) { idx -> packed[idx + 3].coerceIn(0f, 1f) }
        return ParsedTrack(
            title = title,
            durationMs = durationMs,
            sampleRate = sampleRate,
            channels = channels,
            bars = bars,
        )
    }

    fun resampleBars(bars: List<Float>, targetCount: Int): List<Float> {
        if (bars.isEmpty() || targetCount <= 0) return emptyList()
        if (bars.size == targetCount) return bars
        return List(targetCount) { i ->
            val start = (i * bars.size) / targetCount
            val end = (((i + 1) * bars.size) / targetCount).coerceAtLeast(start + 1).coerceAtMost(bars.size)
            var peak = 0f
            for (j in start until end) {
                if (bars[j] > peak) peak = bars[j]
            }
            peak.coerceIn(0f, 1f)
        }
    }

    fun formatDuration(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }
    }
}

class TrackPlayer(
    private val onCompletion: () -> Unit,
) {
    private var player: MediaPlayer? = null
    private var prepared = false

    val isPlaying: Boolean
        get() = prepared && (player?.isPlaying == true)

    fun load(context: Context, uri: Uri) {
        release()
        val mp = MediaPlayer()
        try {
            mp.setDataSource(context, uri)
            mp.prepare()
            mp.setOnCompletionListener {
                mp.seekTo(0)
                onCompletion()
            }
            player = mp
            prepared = true
        } catch (t: Throwable) {
            mp.release()
            prepared = false
            throw t
        }
    }

    fun toggle(): Boolean {
        val mp = player ?: return false
        if (!prepared) return false
        if (mp.isPlaying) {
            mp.pause()
        } else {
            mp.start()
        }
        return mp.isPlaying
    }

    fun seekToFraction(fraction: Float) {
        val mp = player ?: return
        if (!prepared) return
        val dur = mp.duration.takeIf { it > 0 } ?: return
        val target = (fraction.coerceIn(0f, 1f) * dur).toInt()
        mp.seekTo(target)
    }

    fun currentFraction(): Float {
        val mp = player ?: return 0f
        if (!prepared) return 0f
        val dur = mp.duration
        if (dur <= 0) return 0f
        return (mp.currentPosition.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
    }

    fun currentPositionMs(): Long {
        val mp = player ?: return 0L
        if (!prepared) return 0L
        return mp.currentPosition.toLong().coerceAtLeast(0L)
    }

    fun release() {
        prepared = false
        player?.release()
        player = null
    }
}
