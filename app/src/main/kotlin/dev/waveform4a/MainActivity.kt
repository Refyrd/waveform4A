package dev.waveform4a

import android.net.Uri
import android.os.Build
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
import dev.waveform4a.ui.exportWaveformVideoToFile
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
                var pendingFileName by remember { mutableStateOf("waveform.mp4") }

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

                fun launchExport(colors: ResolvedStageColors, fileName: String, fallbackUri: Uri?) {
                    val track = uiState.track ?: return
                    val audioUri = selectedAudioUri ?: return
                    scope.launch {
                        uiState = uiState.copy(isExporting = true, exportProgress = 0f)
                        runCatching {
                            exportWaveformVideoToFile(
                                context = context,
                                audioUri = audioUri,
                                fileName = fileName,
                                fallbackOutputUri = fallbackUri,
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
                        }.onSuccess { savedWhere ->
                            uiState = uiState.copy(isExporting = false, exportProgress = 0f)
                            snackbarHostState.showSnackbar("Saved MP4: $savedWhere")
                        }.onFailure { err ->
                            uiState = uiState.copy(isExporting = false, exportProgress = 0f)
                            snackbarHostState.showSnackbar(err.message ?: "Failed to export MP4 video")
                        }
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

                val exportVideoLegacyLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("video/mp4"),
                ) { uri: Uri? ->
                    val colors = pendingExportColors
                    val name = pendingFileName
                    pendingExportColors = null
                    if (uri != null && colors != null) {
                        launchExport(colors, name, uri)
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
                    onSetCustomBackground = { color ->
                        uiState = uiState.copy(backgroundIndex = 5, customBackgroundColor = color)
                    },
                    onSetCustomWaveColor = { color ->
                        uiState = uiState.copy(waveColorIndex = 5, customWaveColor = color)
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
                        val fileName = "${baseName}_waveform.mp4"
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            launchExport(colors, fileName, fallbackUri = null)
                        } else {
                            pendingExportColors = colors
                            pendingFileName = fileName
                            exportVideoLegacyLauncher.launch(fileName)
                        }
                    },
                )
            }
        }
    }
}
