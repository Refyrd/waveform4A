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
import dev.waveform4a.ui.WaveformScreen
import dev.waveform4a.ui.WaveformUiState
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

                // Poll playback position at ~30 fps only while playing.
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
                    onSelectBackground = { idx ->
                        uiState = uiState.copy(backgroundIndex = idx)
                    },
                    onSelectWaveColor = { idx ->
                        uiState = uiState.copy(waveColorIndex = idx)
                    },
                    onChangeLineThickness = { thickness ->
                        uiState = uiState.copy(lineThicknessDp = thickness)
                    },
                )
            }
        }
    }
}
