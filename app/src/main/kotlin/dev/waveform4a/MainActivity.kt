package dev.waveform4a

import android.app.Application
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.waveform4a.audio.TrackPlayer
import dev.waveform4a.audio.WaveformEngine
import dev.waveform4a.ui.ResolvedStageColors
import dev.waveform4a.ui.WaveformScreen
import dev.waveform4a.ui.WaveformUiState
import dev.waveform4a.ui.exportWaveformVideoToFile
import dev.waveform4a.ui.theme.WaveformTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

class WaveformViewModel(app: Application) : AndroidViewModel(app) {
    var uiState by mutableStateOf(WaveformUiState())
        private set
    var selectedAudioUri: Uri? = null
        private set
    var seekEpoch by mutableIntStateOf(0)
        private set
    var seekHoldUntilWallMs: Long = 0L
        private set

    val player = TrackPlayer(
        onCompletion = {
            uiState = uiState.copy(isPlaying = false, progress = 0f, positionMs = 0L)
        },
    )

    private var parseJob: Job? = null
    private var exportJob: Job? = null

    fun openTrack(uri: Uri, onError: (String) -> Unit) {
        parseJob?.cancel()
        selectedAudioUri = uri
        player.release()
        uiState = uiState.copy(
            isParsing = true,
            isPlaying = false,
            progress = 0f,
            positionMs = 0L,
        )
        parseJob = viewModelScope.launch {
            runCatching {
                val ctx = getApplication<Application>()
                val parsed = WaveformEngine.parseUri(ctx, uri, barCount = 2048)
                player.load(ctx, uri)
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
                if (err is CancellationException) throw err
                uiState = uiState.copy(isParsing = false, isPlaying = false)
                onError(err.message ?: "Failed to decode selected audio file")
            }
        }
    }

    fun togglePlay() {
        val playing = player.toggle()
        uiState = uiState.copy(isPlaying = playing)
    }

    fun seekTo(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        player.seekToFraction(clamped)
        val dur = uiState.track?.durationMs ?: 0L
        seekHoldUntilWallMs = System.currentTimeMillis() + 200L
        seekEpoch++
        uiState = uiState.copy(
            progress = clamped,
            positionMs = (dur * clamped).toLong(),
        )
    }

    fun updatePositionFromClock(positionMs: Long, progress: Float) {
        uiState = uiState.copy(positionMs = positionMs, progress = progress)
    }

    fun updateStyle(transform: (WaveformUiState) -> WaveformUiState) {
        uiState = transform(uiState)
    }

    fun launchExport(
        colors: ResolvedStageColors,
        fileName: String,
        fallbackUri: Uri?,
        onMessage: (String) -> Unit,
    ) {
        val track = uiState.track ?: return
        val audioUri = selectedAudioUri ?: return
        if (exportJob?.isActive == true) return
        exportJob = viewModelScope.launch {
            uiState = uiState.copy(isExporting = true, exportProgress = 0f)
            runCatching {
                exportWaveformVideoToFile(
                    context = getApplication<Application>(),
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
                onMessage("Saved MP4: $savedWhere")
            }.onFailure { err ->
                if (err is CancellationException) throw err
                uiState = uiState.copy(isExporting = false, exportProgress = 0f)
                onMessage(err.message ?: "Failed to export MP4 video")
            }
        }
    }

    override fun onCleared() {
        parseJob?.cancel()
        exportJob?.cancel()
        player.release()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val vm = ViewModelProvider(this)[WaveformViewModel::class.java]

        setContent {
            WaveformTheme {
                val snackbarHostState = remember { SnackbarHostState() }
                val uiScope = rememberCoroutineScope()
                var pendingExportColors by remember { mutableStateOf<ResolvedStageColors?>(null) }
                var pendingFileName by remember { mutableStateOf("waveform.mp4") }

                fun showMessage(msg: String) {
                    uiScope.launch {
                        snackbarHostState.showSnackbar(msg)
                    }
                }

                // Frame-synced clock; re-syncs cleanly when seekEpoch increments.
                LaunchedEffect(vm.uiState.isPlaying, vm.seekEpoch) {
                    if (!vm.uiState.isPlaying) return@LaunchedEffect
                    var lastFrameMs = withFrameMillis { it }
                    var smoothPosMs = vm.uiState.positionMs.toDouble()
                    while (vm.uiState.isPlaying) {
                        val nowMs = withFrameMillis { it }
                        val dtMs = (nowMs - lastFrameMs).coerceIn(0L, 100L)
                        lastFrameMs = nowMs

                        smoothPosMs += dtMs
                        if (System.currentTimeMillis() >= vm.seekHoldUntilWallMs) {
                            val actualPosMs = vm.player.currentPositionMs()
                            if (abs(smoothPosMs - actualPosMs) > 90.0) {
                                smoothPosMs = actualPosMs.toDouble()
                            }
                        }

                        val dur = vm.uiState.track?.durationMs?.coerceAtLeast(1L) ?: 1L
                        val posLong = smoothPosMs.toLong().coerceIn(0L, dur)
                        vm.updatePositionFromClock(
                            positionMs = posLong,
                            progress = (posLong.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                        )
                    }
                }

                val openTrackLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri: Uri? ->
                    if (uri != null) {
                        vm.openTrack(uri, ::showMessage)
                    }
                }

                val exportVideoLegacyLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("video/mp4"),
                ) { uri: Uri? ->
                    val colors = pendingExportColors
                    val name = pendingFileName
                    pendingExportColors = null
                    if (uri != null && colors != null) {
                        vm.launchExport(colors, name, uri, ::showMessage)
                    }
                }

                WaveformScreen(
                    state = vm.uiState,
                    snackbarHostState = snackbarHostState,
                    onPickTrack = { openTrackLauncher.launch(arrayOf("audio/*")) },
                    onTogglePlay = { vm.togglePlay() },
                    onSeek = { fraction -> vm.seekTo(fraction) },
                    onSelectStyle = { style -> vm.updateStyle { it.copy(animationStyle = style) } },
                    onSelectBackground = { idx -> vm.updateStyle { it.copy(backgroundIndex = idx) } },
                    onSelectWaveColor = { idx -> vm.updateStyle { it.copy(waveColorIndex = idx) } },
                    onSetCustomBackground = { color ->
                        vm.updateStyle { it.copy(backgroundIndex = 5, customBackgroundColor = color) }
                    },
                    onSetCustomWaveColor = { color ->
                        vm.updateStyle { it.copy(waveColorIndex = 5, customWaveColor = color) }
                    },
                    onChangeLineThickness = { thickness ->
                        vm.updateStyle { it.copy(lineThicknessDp = thickness) }
                    },
                    onChangeHeight = { height ->
                        vm.updateStyle { it.copy(heightDp = height) }
                    },
                    onChangeIntensity = { intensity ->
                        vm.updateStyle { it.copy(intensity = intensity) }
                    },
                    onChangeSmoothness = { smoothness ->
                        vm.updateStyle { it.copy(smoothness = smoothness) }
                    },
                    onToggleExportBackground = { withBg ->
                        vm.updateStyle { it.copy(exportWithBackground = withBg) }
                    },
                    onExportVideo = { colors ->
                        val baseName = (vm.uiState.track?.title ?: "waveform")
                            .substringBeforeLast('.')
                            .replace(Regex("[^A-Za-z0-9._-]"), "_")
                            .ifBlank { "waveform" }
                        val fileName = "${baseName}_waveform.mp4"
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            vm.launchExport(colors, fileName, fallbackUri = null, ::showMessage)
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
