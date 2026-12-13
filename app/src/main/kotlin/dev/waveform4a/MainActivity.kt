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
import androidx.compose.ui.platform.LocalContext
import dev.waveform4a.audio.TrackPlayer
import dev.waveform4a.audio.WaveformEngine
import dev.waveform4a.ui.ResolvedStageColors
import dev.waveform4a.ui.WaveformScreen
import dev.waveform4a.ui.WaveformUiState
import dev.waveform4a.ui.exportWaveformPng
import dev.waveform4a.ui.theme.WaveformTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

                LaunchedEffect(uiState.isPlaying) {
                    while (uiState.isPlaying) {
                        uiState = uiState.copy(
                            progress = player.currentFraction(),
                            positionMs = player.currentPositionMs(),
                        )
                        delay(33L)
                    }
                }

                val openTrackLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri: Uri? ->
                    if (uri == null) return@rememberLauncherForActivityResult
                    scope.launch {
                        player.release()
                        uiState = uiState.copy(
                            isParsing = true,
                            isPlaying = false,
                            progress = 0f,
                            positionMs = 0L,
                        )
                        runCatching {
                            val parsed = WaveformEngine.parseUri(context, uri, barCount = 96)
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

                val exportPngLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("image/png"),
                ) { uri: Uri? ->
                    val track = uiState.track
                    val colors = pendingExportColors
                    pendingExportColors = null
                    if (uri == null || track == null || colors == null) return@rememberLauncherForActivityResult

                    scope.launch {
                        uiState = uiState.copy(isExporting = true)
                        runCatching {
                            exportWaveformPng(
                                context = context,
                                outputUri = uri,
                                bars = track.bars,
                                progress = uiState.progress,
                                style = uiState.animationStyle,
                                waveColor = colors.wave,
                                backgroundColor = colors.background,
                                includeBackground = uiState.exportWithBackground,
                                lineThicknessDp = uiState.lineThicknessDp,
                                heightDp = uiState.heightDp,
                            )
                        }.onSuccess {
                            uiState = uiState.copy(isExporting = false)
                            snackbarHostState.showSnackbar("Waveform PNG exported")
                        }.onFailure { err ->
                            uiState = uiState.copy(isExporting = false)
                            snackbarHostState.showSnackbar(err.message ?: "Failed to export PNG")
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
                    onSelectAnimation = { style ->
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
                    onToggleExportBackground = { withBg ->
                        uiState = uiState.copy(exportWithBackground = withBg)
                    },
                    onExportPng = { colors ->
                        val baseName = (uiState.track?.title ?: "waveform")
                            .substringBeforeLast('.')
                            .replace(Regex("[^A-Za-z0-9._-]"), "_")
                            .ifBlank { "waveform" }
                        val suffix = if (uiState.exportWithBackground) "bg" else "transparent"
                        pendingExportColors = colors
                        exportPngLauncher.launch("${baseName}_$suffix.png")
                    },
                )
            }
        }
    }
}
