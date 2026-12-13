package dev.waveform4a.ui

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.view.Surface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

suspend fun exportWaveformVideo(
    context: Context,
    audioUri: Uri,
    outputUri: Uri,
    bars: List<Float>,
    durationMs: Long,
    style: WaveAnimationStyle,
    waveColor: Color,
    backgroundColor: Color,
    includeBackground: Boolean,
    lineThicknessDp: Float,
    heightDp: Float,
    intensity: Float,
    smoothness: Float,
    onProgress: (Float) -> Unit,
) = withContext(Dispatchers.IO) {
    val safeDurationMs = durationMs.coerceAtLeast(1_000L)
    val (widthPx, heightPx) = computeVideoPixelSize(heightDp)
    val fps = 30
    val totalFrames = max(1, ((safeDurationMs / 1000.0) * fps).roundToInt())
    val scaleFactor = widthPx / 340f
    val strokePx = lineThicknessDp * scaleFactor
    val padPx = 22f * scaleFactor
    val bgColor = if (includeBackground) backgroundColor else Color.Black

    val tempAudioFile = File(context.cacheDir, "wf_audio_${System.currentTimeMillis()}.m4a")
    val tempVideoFile = File(context.cacheDir, "wf_video_${System.currentTimeMillis()}.mp4")

    try {
        // Prepare AAC audio track if possible; fall back to video-only on unsupported codecs.
        val preparedAudio = runCatching {
            prepareAacAudio(context, audioUri, tempAudioFile)
        }.getOrNull()

        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, widthPx, heightPx).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val videoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var inputSurface: Surface? = null
        var eglRenderer: EglBitmapBlitter? = null
        val muxer = MediaMuxer(tempVideoFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var videoTrackIndex = -1
        var audioTrackIndex = -1

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val imageBitmap = bitmap.asImageBitmap()
        val composeCanvas = Canvas(imageBitmap)
        val drawScope = CanvasDrawScope()
        val bufferInfo = MediaCodec.BufferInfo()

        try {
            videoEncoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = videoEncoder.createInputSurface()
            videoEncoder.start()
            eglRenderer = EglBitmapBlitter(inputSurface, widthPx, heightPx)

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) videoEncoder.signalEndOfInputStream()
                while (true) {
                    val outIdx = videoEncoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) break
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            check(!muxerStarted) { "Video format changed after muxer started" }
                            videoTrackIndex = muxer.addTrack(videoEncoder.outputFormat)
                            if (preparedAudio != null) {
                                audioTrackIndex = muxer.addTrack(preparedAudio.format)
                            }
                            muxer.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val outBuf = videoEncoder.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0 && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(videoTrackIndex, outBuf, bufferInfo)
                            }
                            videoEncoder.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            for (frame in 0 until totalFrames) {
                coroutineContext.ensureActive()
                val progress = frame.toFloat() / totalFrames.toFloat()
                val localLoudness = sampleInterpolated(bars, progress, smoothRadius = 1)
                val envelope = if (localLoudness <= 0.01f) 0f else 1f

                drawScope.draw(
                    density = Density(scaleFactor),
                    layoutDirection = LayoutDirection.Ltr,
                    canvas = composeCanvas,
                    size = Size(widthPx.toFloat(), heightPx.toFloat()),
                ) {
                    if (includeBackground) {
                        drawRoundRect(
                            color = bgColor,
                            cornerRadius = CornerRadius(24f * scaleFactor, 24f * scaleFactor),
                        )
                    } else {
                        drawRect(color = Color.Black)
                    }
                    drawWaveform(
                        bars = bars,
                        progress = progress,
                        durationMs = safeDurationMs,
                        activeEnvelope = envelope,
                        intensity = intensity,
                        smoothness = smoothness,
                        style = style,
                        waveColor = waveColor,
                        strokePx = strokePx,
                        contentPaddingPx = padPx,
                    )
                }

                val ptsNs = (frame * 1_000_000_000L) / fps
                eglRenderer.drawBitmap(bitmap, ptsNs)
                drainEncoder(endOfStream = false)

                if (frame % 6 == 0 || frame == totalFrames - 1) {
                    onProgress((frame + 1).toFloat() / (totalFrames * 1.05f))
                }
            }

            drainEncoder(endOfStream = true)

            if (muxerStarted && preparedAudio != null && audioTrackIndex >= 0) {
                copyAudioSamples(preparedAudio.extractor, muxer, audioTrackIndex)
            }
            onProgress(1f)
        } finally {
            preparedAudio?.extractor?.release()
            bitmap.recycle()
            eglRenderer?.release()
            inputSurface?.release()
            runCatching { videoEncoder.stop() }
            videoEncoder.release()
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            muxer.release()
        }

        context.contentResolver.openOutputStream(outputUri)?.use { out ->
            tempVideoFile.inputStream().use { input -> input.copyTo(out) }
        } ?: error("Cannot open output video destination")
    } finally {
        tempAudioFile.delete()
        tempVideoFile.delete()
    }
}

private data class PreparedAudio(
    val extractor: MediaExtractor,
    val format: MediaFormat,
)

private fun prepareAacAudio(context: Context, audioUri: Uri, tempM4a: File): PreparedAudio? {
    val srcExtractor = MediaExtractor()
    srcExtractor.setDataSource(context, audioUri, null)
    val trackIdx = (0 until srcExtractor.trackCount).firstOrNull { idx ->
        srcExtractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
    } ?: run {
        srcExtractor.release()
        return null
    }

    srcExtractor.selectTrack(trackIdx)
    val srcFormat = srcExtractor.getTrackFormat(trackIdx)
    val srcMime = srcFormat.getString(MediaFormat.KEY_MIME) ?: ""

    if (srcMime == MediaFormat.MIMETYPE_AUDIO_AAC) {
        return PreparedAudio(srcExtractor, srcFormat)
    }

    // Transcode non-AAC audio (MP3/FLAC/WAV/OGG) into a temporary M4A for MP4 muxing.
    val decoder = MediaCodec.createDecoderByType(srcMime)
    var encoder: MediaCodec? = null
    var muxer: MediaMuxer? = null
    var muxerTrack = -1
    var muxerStarted = false

    try {
        decoder.configure(srcFormat, null, null, 0)
        decoder.start()

        val decInfo = MediaCodec.BufferInfo()
        val encInfo = MediaCodec.BufferInfo()
        var inputDone = false
        var decoderDone = false
        var encoderDone = false
        var pendingPcm = ByteArray(0)
        var pcmOffset = 0
        var pcmPtsUs = 0L

        while (!encoderDone) {
            if (!inputDone) {
                val inIdx = decoder.dequeueInputBuffer(5_000L)
                if (inIdx >= 0) {
                    val inBuf = decoder.getInputBuffer(inIdx)!!
                    val size = srcExtractor.readSampleData(inBuf, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(inIdx, 0, size, srcExtractor.sampleTime, 0)
                        srcExtractor.advance()
                    }
                }
            }

            if (!decoderDone && pcmOffset >= pendingPcm.size) {
                val outIdx = decoder.dequeueOutputBuffer(decInfo, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (encoder == null) {
                            val pcmFmt = decoder.outputFormat
                            val rate = pcmFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 48_000)
                            val ch = pcmFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                            val aacFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, ch).apply {
                                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32_768)
                            }
                            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                                configure(aacFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                                start()
                            }
                            muxer = MediaMuxer(tempM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && decInfo.size > 0) {
                            outBuf.position(decInfo.offset)
                            outBuf.limit(decInfo.offset + decInfo.size)
                            pendingPcm = ByteArray(decInfo.size)
                            outBuf.get(pendingPcm)
                            pcmOffset = 0
                            pcmPtsUs = decInfo.presentationTimeUs
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decoderDone = true
                        }
                    }
                }
            }

            val enc = encoder ?: continue
            if (pcmOffset < pendingPcm.size || decoderDone) {
                val encInIdx = enc.dequeueInputBuffer(5_000L)
                if (encInIdx >= 0) {
                    val encInBuf = enc.getInputBuffer(encInIdx)!!
                    encInBuf.clear()
                    if (pcmOffset < pendingPcm.size) {
                        val toCopy = minOf(encInBuf.remaining(), pendingPcm.size - pcmOffset)
                        encInBuf.put(pendingPcm, pcmOffset, toCopy)
                        pcmOffset += toCopy
                        enc.queueInputBuffer(encInIdx, 0, toCopy, pcmPtsUs, 0)
                    } else if (decoderDone) {
                        enc.queueInputBuffer(encInIdx, 0, 0, pcmPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    }
                }
            }

            while (true) {
                val encOutIdx = enc.dequeueOutputBuffer(encInfo, 0L)
                when {
                    encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                    encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        muxerTrack = muxer!!.addTrack(enc.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    encOutIdx >= 0 -> {
                        val outBuf = enc.getOutputBuffer(encOutIdx)
                        if (outBuf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                            outBuf.position(encInfo.offset)
                            outBuf.limit(encInfo.offset + encInfo.size)
                            muxer!!.writeSampleData(muxerTrack, outBuf, encInfo)
                        }
                        enc.releaseOutputBuffer(encOutIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encoderDone = true
                            break
                        }
                    }
                }
            }
        }
    } finally {
        srcExtractor.release()
        runCatching { decoder.stop() }
        decoder.release()
        runCatching { encoder?.stop() }
        encoder?.release()
        if (muxerStarted) runCatching { muxer?.stop() }
        muxer?.release()
    }

    val m4aExtractor = MediaExtractor()
    m4aExtractor.setDataSource(tempM4a.absolutePath)
    if (m4aExtractor.trackCount == 0) {
        m4aExtractor.release()
        return null
    }
    m4aExtractor.selectTrack(0)
    return PreparedAudio(m4aExtractor, m4aExtractor.getTrackFormat(0))
}

private fun copyAudioSamples(extractor: MediaExtractor, muxer: MediaMuxer, trackIndex: Int) {
    val buffer = ByteBuffer.allocateDirect(256 * 1024)
    val info = MediaCodec.BufferInfo()
    while (true) {
        buffer.clear()
        val size = extractor.readSampleData(buffer, 0)
        if (size < 0) break
        info.offset = 0
        info.size = size
        info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
        info.flags = extractor.sampleFlags
        muxer.writeSampleData(trackIndex, buffer, info)
        extractor.advance()
    }
}

private class EglBitmapBlitter(
    surface: Surface,
    private val width: Int,
    private val height: Int,
) {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val context: EGLContext
    private val eglSurface: EGLSurface
    private val program: Int
    private val textureId: Int
    private val posLoc: Int
    private val uvLoc: Int
    private val texLoc: Int
    private var textureInitialized = false

    private val posBuf = floatBufferOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    // Flip V coordinate so Android top-left Bitmap aligns upright in OpenGL.
    private val uvBuf = floatBufferOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f)

    init {
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }

        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            0x3142, 1, // EGL_RECORDABLE_ANDROID
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        check(EGL14.eglChooseConfig(display, attribList, 0, configs, 0, 1, numConfigs, 0)) {
            "eglChooseConfig failed"
        }

        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        eglSurface = EGL14.eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "eglMakeCurrent failed" }

        val vs = compileShader(
            GLES20.GL_VERTEX_SHADER,
            "attribute vec2 aPos; attribute vec2 aUv; varying vec2 vUv; void main() { gl_Position = vec4(aPos, 0.0, 1.0); vUv = aUv; }",
        )
        val fs = compileShader(
            GLES20.GL_FRAGMENT_SHADER,
            "precision mediump float; varying vec2 vUv; uniform sampler2D uTex; void main() { gl_FragColor = texture2D(uTex, vUv); }",
        )
        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vs)
            GLES20.glAttachShader(it, fs)
            GLES20.glLinkProgram(it)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
        }
        posLoc = GLES20.glGetAttribLocation(program, "aPos")
        uvLoc = GLES20.glGetAttribLocation(program, "aUv")
        texLoc = GLES20.glGetUniformLocation(program, "uTex")

        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        textureId = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    fun drawBitmap(bitmap: Bitmap, ptsNs: Long) {
        GLES20.glViewport(0, 0, width, height)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        if (!textureInitialized) {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            textureInitialized = true
        } else {
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
        }
        GLES20.glUniform1i(texLoc, 0)

        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, posBuf)
        GLES20.glEnableVertexAttribArray(uvLoc)
        GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 0, uvBuf)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        EGLExt.eglPresentationTimeANDROID(display, eglSurface, ptsNs)
        EGL14.eglSwapBuffers(display, eglSurface)
    }

    fun release() {
        GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
        GLES20.glDeleteProgram(program)
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, eglSurface)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglTerminate(display)
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }

    private fun floatBufferOf(vararg values: Float) =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(values)
            position(0)
        }
}
