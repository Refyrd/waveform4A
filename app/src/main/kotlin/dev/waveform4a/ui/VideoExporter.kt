package dev.waveform4a.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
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
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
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

suspend fun exportWaveformVideoToFile(
    context: Context,
    audioUri: Uri,
    fileName: String,
    fallbackOutputUri: Uri?,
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
    testOutputFile: File? = null,
): String = withContext(Dispatchers.IO) {
    val safeDurationMs = durationMs.coerceAtLeast(1_000L)
    val (widthPx, heightPx) = computeVideoPixelSize(heightDp)
    val fps = 30
    val totalFrames = max(1, ((safeDurationMs / 1000.0) * fps).roundToInt())
    val stageWidthDp = 340f
    val scaleFactor = widthPx / stageWidthDp
    val clampedHeight = heightDp.coerceIn(120f, 280f)
    val stageHeightPx = 320f + ((clampedHeight - 120f) / 160f) * 360f
    val stageTopPx = (heightPx - stageHeightPx) * 0.5f
    val strokePx = lineThicknessDp * scaleFactor
    val padPx = 22f * scaleFactor
    val bgColor = if (includeBackground) backgroundColor else Color.Black

    val tempAudioFile = File(context.cacheDir, "wf_audio_${System.currentTimeMillis()}.m4a")
    val tempVideoFile = File(context.cacheDir, "wf_video_${System.currentTimeMillis()}.mp4")

    try {
        val preparedAudio = runCatching {
            prepareAacAudio(context, audioUri, tempAudioFile)
        }.getOrNull()

        val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, widthPx, heightPx).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // Baseline profile + 0 B-frames ensures strict PTS==DTS compatibility for mobile editors (Alight Motion).
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel31)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            }
        }

        val videoEncoder = createConfiguredAvcEncoder(videoFormat, widthPx, heightPx, fps)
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

        val audioBuffer = ByteBuffer.allocateDirect(256 * 1024)
        val audioInfo = MediaCodec.BufferInfo()
        var audioEof = preparedAudio == null
        var lastAudioPtsUs = -1L

        fun writeInterleavedAudioUpTo(limitPtsUs: Long) {
            val audio = preparedAudio ?: return
            if (!muxerStarted || audioTrackIndex < 0 || audioEof) return
            while (!audioEof) {
                val sampleTime = audio.extractor.sampleTime
                if (sampleTime < 0L) {
                    audioEof = true
                    break
                }
                if (sampleTime > limitPtsUs) break

                audioBuffer.clear()
                val size = audio.extractor.readSampleData(audioBuffer, 0)
                if (size < 0) {
                    audioEof = true
                    break
                }
                val pts = max(lastAudioPtsUs + 1L, sampleTime.coerceAtLeast(0L))
                lastAudioPtsUs = pts
                audioInfo.offset = 0
                audioInfo.size = size
                audioInfo.presentationTimeUs = pts
                audioInfo.flags = audio.extractor.sampleFlags and MediaCodec.BUFFER_FLAG_KEY_FRAME
                muxer.writeSampleData(audioTrackIndex, audioBuffer, audioInfo)
                audio.extractor.advance()
            }
        }

        try {
            inputSurface = videoEncoder.createInputSurface()
            videoEncoder.start()
            eglRenderer = EglBitmapBlitter(inputSurface, widthPx, heightPx)

            var lastVideoPtsUs = -1L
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
                                val pts = max(lastVideoPtsUs + 1L, bufferInfo.presentationTimeUs.coerceAtLeast(0L))
                                lastVideoPtsUs = pts
                                val normalizedInfo = MediaCodec.BufferInfo().apply {
                                    set(bufferInfo.offset, bufferInfo.size, pts, bufferInfo.flags)
                                }
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(videoTrackIndex, outBuf, normalizedInfo)
                                writeInterleavedAudioUpTo(pts)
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
                    drawRect(color = Color.Black)
                    if (includeBackground) {
                        drawRoundRect(
                            color = bgColor,
                            topLeft = androidx.compose.ui.geometry.Offset(0f, stageTopPx),
                            size = Size(widthPx.toFloat(), stageHeightPx),
                            cornerRadius = CornerRadius(24f * scaleFactor, 24f * scaleFactor),
                        )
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
                        overrideSize = Size(widthPx.toFloat(), stageHeightPx),
                        topOffsetPx = stageTopPx,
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
            writeInterleavedAudioUpTo(Long.MAX_VALUE)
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

        verifyReadableVideo(tempVideoFile)
        if (testOutputFile != null) {
            tempVideoFile.copyTo(testOutputFile, overwrite = true)
            testOutputFile.absolutePath
        } else {
            saveVideoOutput(context, tempVideoFile, fileName, fallbackOutputUri)
        }
    } finally {
        tempAudioFile.delete()
        tempVideoFile.delete()
    }
}

private fun createConfiguredAvcEncoder(
    preferredFormat: MediaFormat,
    width: Int,
    height: Int,
    fps: Int,
): MediaCodec {
    val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    return try {
        encoder.configure(preferredFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder
    } catch (_: Throwable) {
        encoder.release()
        val fallback = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
            configure(fallback, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
    }
}

private fun verifyReadableVideo(file: File) {
    check(file.exists() && file.length() > 1024L) { "Generated MP4 is empty" }
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(file.absolutePath)
        val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
        check(hasVideo == "yes") { "Generated MP4 has no readable video track" }
    } finally {
        retriever.release()
    }
}

private fun saveVideoOutput(
    context: Context,
    tempVideoFile: File,
    fileName: String,
    fallbackOutputUri: Uri?,
): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Waveform4A")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val itemUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Failed to create MediaStore video entry")
        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                tempVideoFile.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Cannot write MediaStore video")
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(itemUri, values, null, null)
            return "Movies/Waveform4A/$fileName"
        } catch (t: Throwable) {
            resolver.delete(itemUri, null, null)
            throw t
        }
    }

    val uri = fallbackOutputUri ?: error("Output URI required on Android < 10")
    context.contentResolver.openOutputStream(uri)?.use { out ->
        tempVideoFile.inputStream().use { input -> input.copyTo(out) }
    } ?: error("Cannot open output video destination")
    return fileName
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

    if (srcMime == MediaFormat.MIMETYPE_AUDIO_AAC && srcFormat.containsKey("csd-0")) {
        return PreparedAudio(srcExtractor, srcFormat)
    }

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
        var encoderInputDone = false
        var encoderDone = false
        var pendingPcm = ByteArray(0)
        var pcmOffset = 0
        var pcmRate = 44_100
        var pcmChannels = 2
        var totalSamplesBytes = 0L
        var lastEncOutPtsUs = -1L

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
                        decoder.queueInputBuffer(inIdx, 0, size, srcExtractor.sampleTime.coerceAtLeast(0L), 0)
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
                            pcmRate = pcmFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 48_000)
                            pcmChannels = pcmFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                            val aacFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, pcmRate, pcmChannels).apply {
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
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decoderDone = true
                        }
                    }
                }
            }

            val enc = encoder ?: if (decoderDone) {
                return null
            } else {
                continue
            }
            if (!encoderInputDone && (pcmOffset < pendingPcm.size || decoderDone)) {
                val encInIdx = enc.dequeueInputBuffer(5_000L)
                if (encInIdx >= 0) {
                    val encInBuf = enc.getInputBuffer(encInIdx)!!
                    encInBuf.clear()
                    val ptsUs = (totalSamplesBytes * 1_000_000L) / (pcmRate.toLong() * pcmChannels.toLong() * 2L)
                    if (pcmOffset < pendingPcm.size) {
                        val toCopy = minOf(encInBuf.remaining(), pendingPcm.size - pcmOffset)
                        encInBuf.put(pendingPcm, pcmOffset, toCopy)
                        pcmOffset += toCopy
                        totalSamplesBytes += toCopy
                        enc.queueInputBuffer(encInIdx, 0, toCopy, ptsUs, 0)
                    } else if (decoderDone) {
                        enc.queueInputBuffer(encInIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        encoderInputDone = true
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
                            val pts = max(lastEncOutPtsUs + 1L, encInfo.presentationTimeUs.coerceAtLeast(0L))
                            lastEncOutPtsUs = pts
                            val norm = MediaCodec.BufferInfo().apply {
                                set(encInfo.offset, encInfo.size, pts, encInfo.flags)
                            }
                            outBuf.position(encInfo.offset)
                            outBuf.limit(encInfo.offset + encInfo.size)
                            muxer!!.writeSampleData(muxerTrack, outBuf, norm)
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
