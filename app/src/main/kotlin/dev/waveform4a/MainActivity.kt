package dev.waveform4a

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.platform.LocalContext
import dev.waveform4a.audio.TrackPlayer
import dev.waveform4a.audio.WaveformEngine
import dev.waveform4a.ui.ResolvedStageColors
import dev.waveform4a.ui.WaveformScreen
import dev.waveform4a.ui.WaveformUiState
import dev.waveform4a.ui.exportWaveformVideo
import dev.waveform4a.ui.theme.WaveformTheme
import kotlinx.coroutines.launch
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            WaveformTheme {
                val context = LocalContext.current
                val scope = rememberCoroutineScope()
                val snackbarHostState = remember { SnackbarHostState() }
                var uiState by remember { mutableStateOf(WaveformUiState()) }
                var selectedAudioUri by remember { mutableStateOf<Uri?>(null) }
                var pendingExportColors by remember { mutableStateOf<ResolvedStageColors?>(null) }

                val player = remember {
                    TrackPlayer(
                        onCompletion = {
                            uiState = uiState.copy(isPlaying = false, progress = 0f, positionMs = 0L)
                        },
                    )
                }

                DisposableEffect(Unit) {
                    onDispose { player.release() }
                }

                // Frame-synced clock so sliding waveform runs at full 60/120 Hz without MediaPlayer jitter.
                LaunchedEffect(uiState.isPlaying) {
                    if (!uiState.isPlaying) return@LaunchedEffect
                    var lastFrameMs = withFrameMillis { it }
                    var smoothPosMs = player.currentPositionMs().toDouble()
                    while (uiState.isPlaying) {
                        val nowMs = withFrameMillis { it }
                        val dtMs = (nowMs - lastFrameMs).coerceIn(0L, 100L)
                        lastFrameMs = nowMs

                        smoothPosMs += dtMs
                        val actualPosMs = player.currentPositionMs()
                        if (abs(smoothPosMs - actualPosMs) > 90.0) {
                            smoothPosMs = actualPosMs.toDouble()
                        }

                        val dur = uiState.track?.durationMs?.coerceAtLeast(1L) ?: 1L
                        val posLong = smoothPosMs.toLong().coerceIn(0L, dur)
                        uiState = uiState.copy(
                            positionMs = posLong,
                            progress = (posLong.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                        )
                    }
                }

                val openTrackLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri: Uri? ->
                    if (uri == null) return@rememberLauncherForActivityResult
                    selectedAudioUri = uri
                    scope.launch {
                        player.release()
                        uiState = uiState.copy(
                            isParsing = true,
                            isPlaying = false,
                            progress = 0f,
                            positionMs = 0L,
                        )
                        runCatching {
                            val parsed = WaveformEngine.parseUri(context, uri, barCount = 2048)
                            player.load(context, uri)
                            parsed
                        }.onSuccess { parsed ->
                            uiState = uiState.copy(
                                track = parsed,
                                isParsing = false,
                                isPlaying = false,
                                progress = 0f,
                                positionMs = 0L,
                            )
                        }.onFailure { err ->
                            uiState = uiState.copy(isParsing = false, isPlaying = false)
                            snackbarHostState.showSnackbar(
                                err.message ?: "Failed to decode selected audio file",
                            )
                        }
                    }
                }

                val exportVideoLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("video/mp4"),
                ) { uri: Uri? ->
                    val track = uiState.track
                    val audioUri = selectedAudioUri
                    val colors = pendingExportColors
                    pendingExportColors = null
                    if (uri == null || track == null || audioUri == null || colors == null) {
                        return@rememberLauncherForActivityResult
                    }

                    scope.launch {
                        uiState = uiState.copy(isExporting = true, exportProgress = 0f)
                        runCatching {
                            exportWaveformVideo(
                                context = context,
                                audioUri = audioUri,
                                outputUri = uri,
                                bars = track.bars,
                                durationMs = track.durationMs,
                                style = uiState.animationStyle,
                                waveColor = colors.wave,
                                backgroundColor = colors.background,
                                includeBackground = uiState.exportWithBackground,
                                lineThicknessDp = uiState.lineThicknessDp,
                                heightDp = uiState.heightDp,
                                intensity = uiState.intensity,
                                smoothness = uiState.smoothness,
                                onProgress = { p ->
                                    uiState = uiState.copy(exportProgress = p)
                                },
                            )
                        }.onSuccess {
                            uiState = uiState.copy(isExporting = false, exportProgress = 0f)
                            snackbarHostState.showSnackbar("Waveform MP4 video exported")
                        }.onFailure { err ->
                            uiState = uiState.copy(isExporting = false, exportProgress = 0f)
                            snackbarHostState.showSnackbar(err.message ?: "Failed to export MP4 video")
                        }
                    }
                }

                WaveformScreen(
                    state = uiState,
                    snackbarHostState = snackbarHostState,
                    onPickTrack = { openTrackLauncher.launch(arrayOf("audio/*")) },
                    onTogglePlay = {
                        val playing = player.toggle()
                        uiState = uiState.copy(isPlaying = playing)
                    },
                    onSeek = { fraction ->
                        player.seekToFraction(fraction)
                        val dur = uiState.track?.durationMs ?: 0L
                        uiState = uiState.copy(
                            progress = fraction,
                            positionMs = (dur * fraction).toLong(),
                        )
                    },
                    onSelectStyle = { style ->
                        uiState = uiState.copy(animationStyle = style)
                    },
                    onSelectBackground = { idx ->
                        uiState = uiState.copy(backgroundIndex = idx)
                    },
                    onSelectWaveColor = { idx ->
                        uiState = uiState.copy(waveColorIndex = idx)
                    },
                    onChangeLineThickness = { thickness ->
                        uiState = uiState.copy(lineThicknessDp = thickness)
                    },
                    onChangeHeight = { height ->
                        uiState = uiState.copy(heightDp = height)
                    },
                    onChangeIntensity = { intensity ->
                        uiState = uiState.copy(intensity = intensity)
                    },
                    onChangeSmoothness = { smoothness ->
                        uiState = uiState.copy(smoothness = smoothness)
                    },
                    onToggleExportBackground = { withBg ->
                        uiState = uiState.copy(exportWithBackground = withBg)
                    },
                    onExportVideo = { colors ->
                        val baseName = (uiState.track?.title ?: "waveform")
                            .substringBeforeLast('.')
                            .replace(Regex("[^A-Za-z0-9._-]"), "_")
                            .ifBlank { "waveform" }
                        pendingExportColors = colors
                        exportVideoLauncher.launch("${baseName}_waveform.mp4")
                    },
                )
            }
        }
    }
}
