package dev.waveform4a.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.waveform4a.audio.ParsedTrack
import dev.waveform4a.audio.WaveformEngine
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

data class WaveformUiState(
    val track: ParsedTrack? = null,
    val isParsing: Boolean = false,
    val isPlaying: Boolean = false,
    val progress: Float = 0f,
    val positionMs: Long = 0L,
    val backgroundIndex: Int = 0,
    val waveColorIndex: Int = 0,
    val lineThicknessDp: Float = 6f,
)

private data class SwatchOption(
    val label: String,
    val container: Color,
    val content: Color,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WaveformScreen(
    state: WaveformUiState,
    snackbarHostState: SnackbarHostState,
    onPickTrack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Float) -> Unit,
    onSelectBackground: (Int) -> Unit,
    onSelectWaveColor: (Int) -> Unit,
    onChangeLineThickness: (Float) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme

    val backgroundOptions = listOf(
        SwatchOption("Surface", scheme.surfaceContainerHigh, scheme.onSurface),
        SwatchOption("Primary", scheme.primaryContainer, scheme.onPrimaryContainer),
        SwatchOption("Secondary", scheme.secondaryContainer, scheme.onSecondaryContainer),
        SwatchOption("Tertiary", scheme.tertiaryContainer, scheme.onTertiaryContainer),
        SwatchOption("Contrast", scheme.inverseSurface, scheme.inverseOnSurface),
    )
    val selectedBg = backgroundOptions[state.backgroundIndex.coerceIn(backgroundOptions.indices)]

    val waveColorOptions = listOf(
        SwatchOption("Primary", scheme.primary, scheme.onPrimary),
        SwatchOption("Secondary", scheme.secondary, scheme.onSecondary),
        SwatchOption("Tertiary", scheme.tertiary, scheme.onTertiary),
        SwatchOption("Accent", scheme.error, scheme.onError),
        SwatchOption("Ink", selectedBg.content, selectedBg.container),
    )
    val selectedWave = waveColorOptions[state.waveColorIndex.coerceIn(waveColorOptions.indices)]

    val stageBg by animateColorAsState(
        targetValue = selectedBg.container,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "stageBackground",
    )
    val stageContent by animateColorAsState(
        targetValue = selectedBg.content,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "stageContent",
    )
    val waveColor by animateColorAsState(
        targetValue = selectedWave.container,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "waveColor",
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = scheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Waveform",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                },
                actions = {
                    FilledTonalButton(
                        onClick = onPickTrack,
                        shape = CircleShape,
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                        modifier = Modifier.padding(end = 12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AudioFile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Open track")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = scheme.surface,
                    titleContentColor = scheme.onSurface,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Hero Waveform Stage
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = stageBg,
                contentColor = stageContent,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    TrackHeader(
                        track = state.track,
                        contentColor = stageContent,
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            state.isParsing -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CircularWavyProgressIndicator(
                                        color = waveColor,
                                        trackColor = waveColor.copy(alpha = 0.22f),
                                    )
                                    Text(
                                        text = "Decoding audio in Rust...",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = stageContent.copy(alpha = 0.8f),
                                    )
                                }
                            }

                            state.track == null -> {
                                EmptyWaveformState(
                                    waveColor = waveColor,
                                    contentColor = stageContent,
                                    onPickTrack = onPickTrack,
                                )
                            }

                            else -> {
                                MaterialEqualizerCanvas(
                                    bars = state.track.bars,
                                    progress = state.progress,
                                    isPlaying = state.isPlaying,
                                    waveColor = waveColor,
                                    lineThicknessDp = state.lineThicknessDp,
                                    onSeek = onSeek,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }

                    if (state.track != null && !state.isParsing) {
                        PlaybackStrip(
                            isPlaying = state.isPlaying,
                            progress = state.progress,
                            positionMs = state.positionMs,
                            durationMs = state.track.durationMs,
                            waveColor = waveColor,
                            contentColor = stageContent,
                            onTogglePlay = onTogglePlay,
                        )
                    }
                }
            }

            // Material 3 Expressive Style Controls
            Surface(
                shape = MaterialTheme.shapes.large,
                color = scheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    SwatchRow(
                        title = "Background",
                        options = backgroundOptions,
                        selectedIndex = state.backgroundIndex,
                        onSelect = onSelectBackground,
                    )

                    SwatchRow(
                        title = "Line color",
                        options = waveColorOptions,
                        selectedIndex = state.waveColorIndex,
                        onSelect = onSelectWaveColor,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Line thickness",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Surface(
                                shape = CircleShape,
                                color = scheme.secondaryContainer,
                                contentColor = scheme.onSecondaryContainer,
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%.1f dp", state.lineThicknessDp),
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Slider(
                            value = state.lineThicknessDp,
                            onValueChange = onChangeLineThickness,
                            valueRange = 2f..12f,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun TrackHeader(
    track: ParsedTrack?,
    contentColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track?.title ?: "No track selected",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = if (track != null) {
                val khz = String.format(Locale.US, "%.1f kHz", track.sampleRate / 1000f)
                "$khz · ${track.channels} ch · ${WaveformEngine.formatDuration(track.durationMs)}"
            } else {
                "MP3, FLAC, WAV, OGG, M4A"
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor.copy(alpha = 0.72f),
            )
        }
        Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = null,
            tint = contentColor.copy(alpha = 0.75f),
            modifier = Modifier
                .padding(start = 12.dp)
                .size(26.dp),
        )
    }
}

@Composable
private fun EmptyWaveformState(
    waveColor: Color,
    contentColor: Color,
    onPickTrack: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Subtle M3 preview bars before a track is loaded.
        Canvas(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .height(64.dp),
        ) {
            val preview = listOf(0.25f, 0.55f, 0.9f, 0.45f, 0.75f, 1f, 0.6f, 0.35f, 0.8f, 0.5f, 0.3f)
            val step = size.width / preview.size
            val stroke = 6.dp.toPx()
            val centerY = size.height / 2f
            preview.forEachIndexed { idx, amp ->
                val x = step * (idx + 0.5f)
                val halfH = (size.height * 0.42f) * amp
                drawLine(
                    color = waveColor.copy(alpha = 0.42f),
                    start = Offset(x, centerY - halfH),
                    end = Offset(x, centerY + halfH),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
        FilledTonalButton(
            onClick = onPickTrack,
            shape = CircleShape,
        ) {
            Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Choose audio file")
        }
    }
}

@Composable
private fun MaterialEqualizerCanvas(
    bars: List<Float>,
    progress: Float,
    isPlaying: Boolean,
    waveColor: Color,
    lineThicknessDp: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val phase = if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "eqPulse")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "eqPhase",
        )
        value
    } else {
        0f
    }

    BoxWithConstraints(modifier = modifier) {
        val widthPx = with(density) { maxWidth.toPx() }
        val strokePx = with(density) { lineThicknessDp.dp.toPx() }
        val minSlotPx = strokePx * 1.75f
        val targetCount = (widthPx / minSlotPx).toInt().coerceIn(16, bars.size.coerceAtLeast(16))
        val visibleBars = remember(bars, targetCount) {
            WaveformEngine.resampleBars(bars, targetCount)
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = "Audio waveform equalizer" }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        onSeek((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        onSeek((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                    }
                },
        ) {
            val count = visibleBars.size
            if (count == 0) return@Canvas

            val slot = size.width / count
            val centerY = size.height / 2f
            val maxHalfH = (size.height - strokePx) * 0.48f
            val minHalfH = (strokePx * 0.15f).coerceAtLeast(3f)
            val activeCutoff = progress * count

            for (i in 0 until count) {
                val baseAmp = visibleBars[i]
                val distFromHead = abs(i - activeCutoff)
                val eqBoost = if (isPlaying && distFromHead < 6f) {
                    val wave = 0.5f + 0.5f * sin(phase + i * 0.85f)
                    1f + (1f - distFromHead / 6f) * 0.16f * wave
                } else {
                    1f
                }

                val halfH = (maxHalfH * baseAmp * eqBoost).coerceIn(minHalfH, maxHalfH)
                val x = slot * (i + 0.5f)
                val isActive = i <= activeCutoff

                drawLine(
                    color = if (isActive) waveColor else waveColor.copy(alpha = 0.28f),
                    start = Offset(x, centerY - halfH),
                    end = Offset(x, centerY + halfH),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlaybackStrip(
    isPlaying: Boolean,
    progress: Float,
    positionMs: Long,
    durationMs: Long,
    waveColor: Color,
    contentColor: Color,
    onTogglePlay: () -> Unit,
) {
    // M3 Expressive shape morph: pill when paused, rounded squircle when playing.
    val buttonRadius by animateDpAsState(
        targetValue = if (isPlaying) 14.dp else 28.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "playMorph",
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        FilledIconButton(
            onClick = onTogglePlay,
            shape = RoundedCornerShape(buttonRadius),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = waveColor,
                contentColor = contentColorForSwatch(waveColor),
            ),
            modifier = Modifier.size(52.dp),
        ) {
            AnimatedContent(targetState = isPlaying, label = "playPauseIcon") { playing ->
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) "Pause" else "Play",
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LinearWavyProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                color = waveColor,
                trackColor = waveColor.copy(alpha = 0.24f),
                amplitude = { if (isPlaying) 1.0f else 0.0f },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = WaveformEngine.formatDuration(positionMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor.copy(alpha = 0.78f),
                )
                Text(
                    text = WaveformEngine.formatDuration(durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor.copy(alpha = 0.78f),
                )
            }
        }
    }
}

@Composable
private fun SwatchRow(
    title: String,
    options: List<SwatchOption>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            options.forEachIndexed { index, option ->
                val selected = index == selectedIndex
                val scale by animateFloatAsState(
                    targetValue = if (selected) 1.08f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium,
                    ),
                    label = "swatchScale",
                )
                val borderColor = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .scale(scale)
                        .clip(CircleShape)
                        .background(option.container)
                        .border(width = if (selected) 2.5.dp else 1.dp, color = borderColor, shape = CircleShape)
                        .clickable { onSelect(index) }
                        .semantics { contentDescription = "$title: ${option.label}" },
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = option.content,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun contentColorForSwatch(bg: Color): Color {
    val luminance = 0.2126f * bg.red + 0.7152f * bg.green + 0.0722f * bg.blue
    return if (luminance > 0.52f) Color(0xFF141218) else Color(0xFFFDFBFF)
}
