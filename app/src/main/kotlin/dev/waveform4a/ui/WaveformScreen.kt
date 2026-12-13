package dev.waveform4a.ui

import android.graphics.Color as AndroidColor
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.waveform4a.audio.ParsedTrack
import dev.waveform4a.audio.WaveformEngine
import java.util.Locale
import kotlin.math.roundToInt

data class WaveformUiState(
    val track: ParsedTrack? = null,
    val isParsing: Boolean = false,
    val isPlaying: Boolean = false,
    val isExporting: Boolean = false,
    val exportProgress: Float = 0f,
    val progress: Float = 0f,
    val positionMs: Long = 0L,
    val animationStyle: WaveAnimationStyle = WaveAnimationStyle.Wave,
    val backgroundIndex: Int = 0,
    val waveColorIndex: Int = 0,
    val customBackgroundColor: Color? = null,
    val customWaveColor: Color? = null,
    val lineThicknessDp: Float = 6f,
    val heightDp: Float = 200f,
    val intensity: Float = 1.2f,
    val smoothness: Float = 0.35f,
    val exportWithBackground: Boolean = true,
)

data class ResolvedStageColors(
    val background: Color,
    val content: Color,
    val wave: Color,
)

private data class SwatchOption(
    val label: String,
    val container: Color,
    val content: Color,
)

private enum class PickerTarget { Background, Line }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WaveformScreen(
    state: WaveformUiState,
    snackbarHostState: SnackbarHostState,
    onPickTrack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Float) -> Unit,
    onSelectStyle: (WaveAnimationStyle) -> Unit,
    onSelectBackground: (Int) -> Unit,
    onSelectWaveColor: (Int) -> Unit,
    onSetCustomBackground: (Color) -> Unit,
    onSetCustomWaveColor: (Color) -> Unit,
    onChangeLineThickness: (Float) -> Unit,
    onChangeHeight: (Float) -> Unit,
    onChangeIntensity: (Float) -> Unit,
    onChangeSmoothness: (Float) -> Unit,
    onToggleExportBackground: (Boolean) -> Unit,
    onExportVideo: (ResolvedStageColors) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var pickerTarget by remember { mutableStateOf<PickerTarget?>(null) }

    val backgroundOptions = listOf(
        SwatchOption("Surface", scheme.surfaceContainerHigh, scheme.onSurface),
        SwatchOption("Primary", scheme.primaryContainer, scheme.onPrimaryContainer),
        SwatchOption("Secondary", scheme.secondaryContainer, scheme.onSecondaryContainer),
        SwatchOption("Tertiary", scheme.tertiaryContainer, scheme.onTertiaryContainer),
        SwatchOption("Contrast", scheme.inverseSurface, scheme.inverseOnSurface),
    )
    val activeBg = if (state.backgroundIndex == backgroundOptions.size && state.customBackgroundColor != null) {
        SwatchOption("Custom", state.customBackgroundColor, contentColorForSwatch(state.customBackgroundColor))
    } else {
        backgroundOptions[state.backgroundIndex.coerceIn(backgroundOptions.indices)]
    }

    val waveColorOptions = listOf(
        SwatchOption("Primary", scheme.primary, scheme.onPrimary),
        SwatchOption("Secondary", scheme.secondary, scheme.onSecondary),
        SwatchOption("Tertiary", scheme.tertiary, scheme.onTertiary),
        SwatchOption("Accent", scheme.error, scheme.onError),
        SwatchOption("Ink", activeBg.content, activeBg.container),
    )
    val activeWave = if (state.waveColorIndex == waveColorOptions.size && state.customWaveColor != null) {
        SwatchOption("Custom", state.customWaveColor, contentColorForSwatch(state.customWaveColor))
    } else {
        waveColorOptions[state.waveColorIndex.coerceIn(waveColorOptions.indices)]
    }

    val stageBg by animateColorAsState(
        targetValue = activeBg.container,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "stageBackground",
    )
    val stageContent by animateColorAsState(
        targetValue = activeBg.content,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "stageContent",
    )
    val waveColor by animateColorAsState(
        targetValue = activeWave.container,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "waveColor",
    )
    val stageHeight by animateDpAsState(
        targetValue = state.heightDp.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "stageHeight",
    )

    pickerTarget?.let { target ->
        val initial = when (target) {
            PickerTarget.Background -> state.customBackgroundColor ?: activeBg.container
            PickerTarget.Line -> state.customWaveColor ?: activeWave.container
        }
        ColorPickerDialog(
            title = if (target == PickerTarget.Background) "Background color" else "Line color",
            initialColor = initial,
            onDismiss = { pickerTarget = null },
            onConfirm = { picked ->
                when (target) {
                    PickerTarget.Background -> onSetCustomBackground(picked)
                    PickerTarget.Line -> onSetCustomWaveColor(picked)
                }
                pickerTarget = null
            },
        )
    }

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
                            .height(stageHeight),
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
                                    onPickTrack = onPickTrack,
                                )
                            }

                            else -> {
                                LiveWaveformCanvas(
                                    bars = state.track.bars,
                                    durationMs = state.track.durationMs,
                                    progress = state.progress,
                                    isPlaying = state.isPlaying,
                                    intensity = state.intensity,
                                    smoothness = state.smoothness,
                                    style = state.animationStyle,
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

            // Material 3 Expressive Style & Physics Controls
            Surface(
                shape = MaterialTheme.shapes.large,
                color = scheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Style",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            WaveAnimationStyle.entries.forEach { styleOption ->
                                val selected = state.animationStyle == styleOption
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectStyle(styleOption) },
                                    shape = CircleShape,
                                    label = { Text(styleOption.label) },
                                    leadingIcon = if (selected) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }

                    SwatchRow(
                        title = "Background",
                        options = backgroundOptions,
                        selectedIndex = state.backgroundIndex,
                        customColor = state.customBackgroundColor,
                        onSelect = onSelectBackground,
                        onOpenCustomPicker = { pickerTarget = PickerTarget.Background },
                    )

                    SwatchRow(
                        title = "Line color",
                        options = waveColorOptions,
                        selectedIndex = state.waveColorIndex,
                        customColor = state.customWaveColor,
                        onSelect = onSelectWaveColor,
                        onOpenCustomPicker = { pickerTarget = PickerTarget.Line },
                    )

                    SliderControl(
                        title = "Line thickness",
                        badgeText = String.format(Locale.US, "%.1f dp", state.lineThicknessDp),
                        value = state.lineThicknessDp,
                        valueRange = 2f..12f,
                        onValueChange = onChangeLineThickness,
                    )

                    SliderControl(
                        title = "Height",
                        badgeText = "${state.heightDp.roundToInt()} dp",
                        value = state.heightDp,
                        valueRange = 120f..280f,
                        onValueChange = onChangeHeight,
                    )

                    SliderControl(
                        title = "Intensity",
                        badgeText = String.format(Locale.US, "%.1fx", state.intensity),
                        value = state.intensity,
                        valueRange = 0.3f..2.5f,
                        onValueChange = onChangeIntensity,
                    )

                    SliderControl(
                        title = "Smoothness",
                        badgeText = "${(state.smoothness * 100f).roundToInt()}%",
                        value = state.smoothness,
                        valueRange = 0f..1f,
                        onValueChange = onChangeSmoothness,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Export Video (MP4)",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = state.exportWithBackground,
                                onClick = { onToggleExportBackground(!state.exportWithBackground) },
                                enabled = !state.isExporting,
                                shape = CircleShape,
                                label = {
                                    Text(if (state.exportWithBackground) "M3 background" else "Black background")
                                },
                                leadingIcon = if (state.exportWithBackground) {
                                    {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                            )
                            Spacer(Modifier.weight(1f))
                            FilledTonalButton(
                                onClick = {
                                    onExportVideo(
                                        ResolvedStageColors(
                                            background = activeBg.container,
                                            content = activeBg.content,
                                            wave = activeWave.container,
                                        ),
                                    )
                                },
                                enabled = state.track != null && !state.isParsing && !state.isExporting,
                                shape = CircleShape,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Movie,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (state.isExporting) {
                                        "${(state.exportProgress * 100f).roundToInt()}%"
                                    } else {
                                        "Export MP4"
                                    },
                                )
                            }
                        }

                        if (state.isExporting) {
                            LinearWavyProgressIndicator(
                                progress = { state.exportProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ColorPickerDialog(
    title: String,
    initialColor: Color,
    onDismiss: () -> Unit,
    onConfirm: (Color) -> Unit,
) {
    val initialHsv = remember(initialColor) {
        FloatArray(3).also { AndroidColor.colorToHSV(initialColor.toArgb(), it) }
    }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var sat by remember { mutableFloatStateOf(initialHsv[1]) }
    var value by remember { mutableFloatStateOf(initialHsv[2]) }
    val previewColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, sat, value)))
    var hexText by remember(previewColor) {
        mutableStateOf(String.format(Locale.US, "#%06X", previewColor.toArgb() and 0xFFFFFF))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(previewColor)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                ) {
                    Text(
                        text = hexText,
                        style = MaterialTheme.typography.titleMedium,
                        color = contentColorForSwatch(previewColor),
                    )
                }

                OutlinedTextField(
                    value = hexText,
                    onValueChange = { raw ->
                        hexText = raw.uppercase(Locale.ROOT)
                        val clean = raw.trim().removePrefix("#")
                        if (clean.length == 6) {
                            runCatching { clean.toInt(16) or 0xFF000000.toInt() }.onSuccess { argb ->
                                val hsv = FloatArray(3)
                                AndroidColor.colorToHSV(argb, hsv)
                                hue = hsv[0]
                                sat = hsv[1]
                                value = hsv[2]
                            }
                        }
                    },
                    singleLine = true,
                    label = { Text("HEX (#RRGGBB)") },
                    modifier = Modifier.fillMaxWidth(),
                )

                // Hue strip + slider
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color.Red,
                                    Color.Yellow,
                                    Color.Green,
                                    Color.Cyan,
                                    Color.Blue,
                                    Color.Magenta,
                                    Color.Red,
                                ),
                            ),
                        ),
                )
                Slider(
                    value = hue,
                    onValueChange = { hue = it },
                    valueRange = 0f..360f,
                )

                Text("Saturation (${(sat * 100).roundToInt()}%)", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = sat,
                    onValueChange = { sat = it },
                    valueRange = 0f..1f,
                )

                Text("Brightness (${(value * 100).roundToInt()}%)", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = value,
                    onValueChange = { value = it },
                    valueRange = 0f..1f,
                )
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = { onConfirm(previewColor) }, shape = CircleShape) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun SliderControl(
    title: String,
    badgeText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
            )
            Surface(
                shape = CircleShape,
                color = scheme.secondaryContainer,
                contentColor = scheme.onSecondaryContainer,
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
        )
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
    onPickTrack: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .height(64.dp),
        ) {
            val centerY = size.height / 2f
            drawLine(
                color = waveColor.copy(alpha = 0.42f),
                start = Offset(0f, centerY),
                end = Offset(size.width, centerY),
                strokeWidth = 6.dp.toPx(),
                cap = StrokeCap.Round,
            )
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
private fun LiveWaveformCanvas(
    bars: List<Float>,
    durationMs: Long,
    progress: Float,
    isPlaying: Boolean,
    intensity: Float,
    smoothness: Float,
    style: WaveAnimationStyle,
    waveColor: Color,
    lineThicknessDp: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val localSound = if (isPlaying) sampleInterpolated(bars, progress, smoothRadius = 1) else 0f
    val targetEnvelope = if (isPlaying && localSound > 0.008f) 1f else 0f
    val activeEnvelope by animateFloatAsState(
        targetValue = targetEnvelope,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "activeEnvelope",
    )

    Canvas(
        modifier = modifier
            .semantics { contentDescription = "Audio waveform" }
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
        val strokePx = with(density) { lineThicknessDp.dp.toPx() }
        drawWaveform(
            bars = bars,
            progress = progress,
            durationMs = durationMs,
            activeEnvelope = activeEnvelope,
            intensity = intensity,
            smoothness = smoothness,
            style = style,
            waveColor = waveColor,
            strokePx = strokePx,
        )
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
    customColor: Color?,
    onSelect: (Int) -> Unit,
    onOpenCustomPicker: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                        .size(40.dp)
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
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Custom HSV/Hex picker swatch
            val customSelected = selectedIndex == options.size && customColor != null
            val customBg = customColor ?: MaterialTheme.colorScheme.surfaceContainerHighest
            val customTint = if (customColor != null) contentColorForSwatch(customColor) else MaterialTheme.colorScheme.onSurface
            val customScale by animateFloatAsState(
                targetValue = if (customSelected) 1.08f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                label = "customSwatchScale",
            )
            val customBorder = if (customSelected) {
                Brush.linearGradient(listOf(MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.onSurface))
            } else {
                Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red))
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .scale(customScale)
                    .clip(CircleShape)
                    .background(customBg)
                    .border(width = 2.5.dp, brush = customBorder, shape = CircleShape)
                    .clickable { onOpenCustomPicker() }
                    .semantics { contentDescription = "$title: Custom color" },
            ) {
                Icon(
                    imageVector = if (customSelected) Icons.Rounded.Check else Icons.Rounded.Palette,
                    contentDescription = null,
                    tint = customTint,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun contentColorForSwatch(bg: Color): Color {
    val luminance = 0.2126f * bg.red + 0.7152f * bg.green + 0.0722f * bg.blue
    return if (luminance > 0.52f) Color(0xFF141218) else Color(0xFFFDFBFF)
}
