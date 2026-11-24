@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.pensel.feature.canvas.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Rotate90DegreesCcw
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.LocalAbsoluteTonalElevation
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.pensel.core.designsystem.component.ToolToggle
import app.pensel.core.designsystem.component.SelectionColors
import app.pensel.core.designsystem.component.ChoiceGroup
import app.pensel.core.designsystem.component.ThemeChoiceGroup
import app.pensel.core.designsystem.component.ColorSourceChoiceGroup
import app.pensel.core.designsystem.component.AccentPicker
import app.pensel.core.designsystem.theme.LocalThemeChoice
import app.pensel.core.designsystem.theme.ColorSource
import app.pensel.core.designsystem.theme.systemColorsAvailable
import app.pensel.core.designsystem.theme.Radii
import app.pensel.core.designsystem.theme.Spacing
import app.pensel.core.model.ArtColor
import app.pensel.core.model.BrushKind
import app.pensel.core.model.BrushSettings
import app.pensel.core.model.CanvasBackground
import app.pensel.core.model.Handedness
import app.pensel.core.model.PaperColors
import app.pensel.core.model.LassoMode
import app.pensel.core.model.SelectionShape
import app.pensel.core.model.SideButtonAction
import app.pensel.core.model.ToolSettings
import app.pensel.core.model.supportsPressure
import app.pensel.core.engine.LayerInfo
import app.pensel.core.engine.BrushPreview as InkBrushPreview
import app.pensel.core.model.BrushSpec
import app.pensel.core.engine.LayersState
import app.pensel.core.model.LayerId
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import kotlin.math.roundToInt
import app.pensel.feature.canvas.R
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.sin

private val PanelPadding = Spacing.l
private val SwatchSize = 44.dp
/** Background for previews of very light colours. */
private val PreviewSlate = Color(0xFF3A3836)
private val PreviewSlateLight = Color(0xFFE8E5E0)

@Composable
private fun PanelTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = Spacing.m))
}

@Composable
internal fun SectionLabel(text: String, value: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (value != null) Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------- Brush

/** Size slider is logarithmic: fine control for thin lines, still reaches broad strokes. */
private val logMin = ln(BrushSettings.SizeRange.start)
private val logMax = ln(BrushSettings.SizeRange.endInclusive)
private fun sizeToSlider(size: Float) = (ln(size) - logMin) / (logMax - logMin)
private fun sliderToSize(v: Float) = exp(logMin + v * (logMax - logMin))

@Composable
internal fun BrushPanel(
    kind: BrushKind,
    settings: BrushSettings,
    color: ArtColor,
    showPicker: Boolean,
    onPickBrush: (BrushKind) -> Unit,
    onChange: ((BrushSettings) -> BrushSettings) -> Unit,
    paper: Int = PaperColors.Default,
) {
    Column(Modifier.padding(PanelPadding).verticalScroll(rememberScrollState())) {
        PanelTitle(kind.label())
        if (showPicker) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                BrushKind.entries.forEach { k ->
                    ToolToggle(icon = k.icon, label = k.label(), selected = k == kind, onClick = { onPickBrush(k) })
                }
            }
            Spacer(Modifier.height(Spacing.m))
        }
        BrushPreview(kind, settings, color, paper)
        SectionLabel(stringResource(R.string.brush_size), "%.1f".format(settings.size))
        Slider(value = sizeToSlider(settings.size), onValueChange = { v -> onChange { it.copy(size = sliderToSize(v)) } })
        SectionLabel(stringResource(R.string.brush_opacity), "${(settings.opacity * 100).toInt()} %")
        Slider(value = settings.opacity, valueRange = 0.05f..1f, onValueChange = { v -> onChange { it.copy(opacity = v) } })
        SectionLabel(stringResource(R.string.brush_smoothing), "${(settings.smoothing * 100).toInt()} %")
        Slider(value = settings.smoothing, onValueChange = { v -> onChange { it.copy(smoothing = v) } })
        if (kind.supportsPressure) {
            Row(Modifier.fillMaxWidth().padding(top = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.brush_pressure), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = settings.pressureEnabled, onCheckedChange = { on -> onChange { it.copy(pressureEnabled = on) } })
            }
        }
    }
}

/** The brush as the canvas will draw it: a real Ink stroke on a piece of paper. */
@Composable
private fun BrushPreview(kind: BrushKind, settings: BrushSettings, color: ArtColor, paper: Int) {
    // Drawn on the drawing's own paper. Ink that would vanish on it (white on light paper, black on dark) is shown on a
    // contrasting slate instead.
    val tooClose = kotlin.math.abs(PaperColors.luminance(color.argb or 0xFF000000.toInt()) - PaperColors.luminance(paper)) < 0.2
    val background = when {
        !tooClose -> Color(paper)
        PaperColors.isDark(paper) -> PreviewSlateLight
        else -> PreviewSlate
    }
    Surface(shape = RoundedCornerShape(Radii.m), color = background, modifier = Modifier.fillMaxWidth().height(72.dp)) {
        InkBrushPreview(BrushSpec.of(kind, settings, color, zoom = 1f), Modifier.fillMaxWidth().height(72.dp))
    }
}

// ---------------------------------------------------------------- Eraser and lasso

@Composable
internal fun EraserPanel(settings: ToolSettings, onChange: ((ToolSettings) -> ToolSettings) -> Unit) {
    Column(Modifier.padding(PanelPadding)) {
        PanelTitle(stringResource(R.string.tool_eraser))
        // Preview: the eraser's footprint at its real on-screen size.
        Box(Modifier.fillMaxWidth().height(72.dp), contentAlignment = Alignment.Center) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.size(settings.eraserSize.coerceAtMost(68f).dp),
            ) {}
        }
        val range = ToolSettings.EraserSizeRange
        SectionLabel(stringResource(R.string.brush_size), "%.0f".format(settings.eraserSize))
        Slider(
            value = settings.eraserSize,
            valueRange = range,
            onValueChange = { v -> onChange { it.copy(eraserSize = v) } },
        )
        Text(
            stringResource(R.string.eraser_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.s),
        )
    }
}

@Composable
internal fun LassoPanel(settings: ToolSettings, onChange: ((ToolSettings) -> ToolSettings) -> Unit) {
    Column(Modifier.padding(PanelPadding)) {
        PanelTitle(stringResource(R.string.tool_lasso))
        SectionLabel(stringResource(R.string.lasso_mode))
        Spacer(Modifier.height(Spacing.s))
        ChoiceGroup(
            options = LassoMode.entries,
            selected = settings.lassoMode,
            onSelect = { option -> onChange { it.copy(lassoMode = option) } },
            label = { option -> stringResource(if (option == LassoMode.Partly) R.string.lasso_partly else R.string.lasso_fully) },
        )
        SectionLabel(stringResource(R.string.selection_shape))
        Spacer(Modifier.height(Spacing.s))
        ChoiceGroup(
            options = SelectionShape.entries,
            selected = settings.selectionShape,
            onSelect = { option -> onChange { it.copy(selectionShape = option) } },
            label = { option -> stringResource(if (option == SelectionShape.Freehand) R.string.selection_freehand else R.string.selection_rectangle) },
        )
        Text(
            stringResource(R.string.selection_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.m),
        )
    }
}

// ---------------------------------------------------------------- Colour

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorPanel(
    current: ArtColor,
    recent: List<ArtColor>,
    onSelect: (ArtColor) -> Unit,
    /** Live preview while dragging in the picker; null hides the picker (e.g. when recolouring a selection). */
    onPreview: ((ArtColor) -> Unit)? = null,
    /** Starts the eyedropper; null hides the button. */
    onEyedropper: (() -> Unit)? = null,
) {
    Column(Modifier.padding(PanelPadding).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ColorDot(current, 40.dp)
            Spacer(Modifier.width(Spacing.m))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.color_title), style = MaterialTheme.typography.titleMedium)
                if (onPreview == null) Text(current.toHex(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onEyedropper != null) {
                IconButton(onClick = onEyedropper) { Icon(Icons.Rounded.Colorize, contentDescription = stringResource(R.string.color_eyedropper)) }
            }
        }
        if (onPreview != null) {
            Spacer(Modifier.height(Spacing.m))
            HsvPicker(current, onChange = onPreview, onDone = onSelect)
            Spacer(Modifier.height(Spacing.s))
            HexField(current, onSelect)
        }
        SectionLabel(stringResource(R.string.color_palette))
        Spacer(Modifier.height(Spacing.s))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s), maxItemsInEachRow = 6) {
            ArtColor.DefaultPalette.forEach { Swatch(it, selected = it == current, onClick = { onSelect(it) }) }
        }
        if (recent.isNotEmpty()) {
            SectionLabel(stringResource(R.string.color_recent))
            Spacer(Modifier.height(Spacing.s))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s), maxItemsInEachRow = 6) {
                recent.forEach { Swatch(it, selected = it == current, onClick = { onSelect(it) }) }
            }
        }
    }
}

/** Hex input: applies as soon as the text is a valid colour, and follows colour changes made elsewhere. */
@Composable
private fun HexField(current: ArtColor, onSelect: (ArtColor) -> Unit) {
    var text by remember { mutableStateOf(current.toHex()) }
    LaunchedEffect(current) { if (ArtColor.parseHex(text)?.argb?.and(0xFFFFFF) != current.argb and 0xFFFFFF) text = current.toHex() }
    OutlinedTextField(
        value = text,
        onValueChange = { value ->
            text = value.take(7)
            ArtColor.parseHex(text)?.takeIf { text.trim().removePrefix("#").length == 6 }?.let(onSelect)
        },
        singleLine = true,
        label = { Text(stringResource(R.string.color_hex)) },
        isError = ArtColor.parseHex(text) == null,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Swatch(color: ArtColor, selected: Boolean, onClick: () -> Unit, description: String? = null) {
    val c = color.toComposeColor()
    // Selected swatch morphs circle → soft square. The Surface(selected, onClick) overload clips the
    // ripple/hover/focus indication to that shape.
    val corner by animateDpAsState(
        targetValue = if (selected) Radii.s else SwatchSize / 2,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "swatchCorner",
    )
    // A swatch shows its exact colour: no tonal-elevation tint (M3 tints a surface that matches the theme surface,
    // which turned the white swatch mint or pink inside the elevated panel).
    CompositionLocalProvider(LocalAbsoluteTonalElevation provides 0.dp) { Surface(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(corner),
        color = c,
        border = swatchBorder(c),
        modifier = Modifier
            .size(SwatchSize)
            .semantics {
                contentDescription = description ?: color.toHex()
                role = Role.RadioButton
            },
    ) {
        if (selected) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = if (c.luminance() > 0.5f) Color.Black else Color.White)
            }
        }
    }
    }
}

// ---------------------------------------------------------------- Layers

@Composable
internal fun LayersPanel(
    state: LayersState,
    onSelect: (LayerId) -> Unit,
    onVisible: (LayerId, Boolean) -> Unit,
    onAdd: () -> Unit,
    onMove: (LayerId, Int) -> Unit,
    onRename: (LayerId, String?) -> Unit,
    onDelete: (LayerId) -> Unit,
    onOpacity: (LayerId, Float) -> Unit,
    onOpacityDone: () -> Unit,
) {
    var renaming by remember { mutableStateOf<LayerInfo?>(null) }
    // One opacity drag is one undo step; it also ends when the panel closes mid-drag.
    DisposableEffect(Unit) { onDispose(onOpacityDone) }
    Column(Modifier.padding(vertical = PanelPadding).verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(horizontal = PanelPadding), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.layers_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onAdd) { Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.layers_add)) }
        }
        val layers = state.layers
        // Top layer first, like a stack of paper.
        layers.asReversed().forEach { layer ->
            val isActive = layer.id == state.active
            val index = layers.indexOf(layer)
            // Only the name row carries the selection colour; the controls below stay on the panel's own surface,
            // so the slider and buttons keep their normal contrast.
            Surface(
                selected = isActive,
                onClick = { onSelect(layer.id) },
                color = if (isActive) SelectionColors.container else Color.Transparent,
                contentColor = if (isActive) SelectionColors.content else MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(Radii.m),
                modifier = Modifier
                    .padding(horizontal = Spacing.s)
                    .fillMaxWidth()
                    .semantics { role = Role.RadioButton },
            ) {
                Row(Modifier.padding(start = Spacing.m), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = Spacing.s)) {
                        Text(layer.displayName(), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                        Text(
                            pluralStringResource(R.plurals.layers_strokes, layer.strokes, layer.strokes) +
                                if (layer.opacity < 1f) " · ${(layer.opacity * 100).roundToInt()} %" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalContentColor.current.copy(alpha = 0.75f),
                        )
                    }
                    val visibilityLabel = stringResource(if (layer.visible) R.string.layers_hide else R.string.layers_show)
                    IconButton(
                        onClick = { onVisible(layer.id, !layer.visible) },
                        modifier = Modifier.semantics { stateDescription = visibilityLabel },
                    ) {
                        Icon(if (layer.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, contentDescription = visibilityLabel)
                    }
                }
            }
            // The active layer opens up with its own controls.
            AnimatedVisibility(visible = isActive) {
                Column(Modifier.padding(horizontal = Spacing.l)) {
                    SectionLabel(stringResource(R.string.layers_opacity), "${(layer.opacity * 100).roundToInt()} %")
                    Slider(
                        value = layer.opacity,
                        onValueChange = { onOpacity(layer.id, it) },
                        onValueChangeFinished = onOpacityDone,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onMove(layer.id, 1) }, enabled = index < layers.lastIndex) {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = stringResource(R.string.layers_move_up))
                        }
                        IconButton(onClick = { onMove(layer.id, -1) }, enabled = index > 0) {
                            Icon(Icons.Rounded.ArrowDownward, contentDescription = stringResource(R.string.layers_move_down))
                        }
                        IconButton(onClick = { renaming = layer }) {
                            Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.layers_rename))
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { onDelete(layer.id) }, enabled = layers.size > 1) {
                            Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.layers_delete))
                        }
                    }
                }
            }
        }
    }
    renaming?.let { layer ->
        RenameLayerDialog(
            current = layer.name ?: "",
            placeholder = layer.displayName(),
            onDismiss = { renaming = null },
            onConfirm = { onRename(layer.id, it); renaming = null },
        )
    }
}

@Composable
private fun LayerInfo.displayName(): String = name ?: stringResource(R.string.layers_default_name, number)

@Composable
private fun RenameLayerDialog(current: String, placeholder: String, onDismiss: () -> Unit, onConfirm: (String?) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.layers_rename)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(40) },
                singleLine = true,
                placeholder = { Text(placeholder) },
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

// ---------------------------------------------------------------- More

@Composable
internal fun MorePanel(
    background: CanvasBackground,
    handedness: Handedness,
    paper: Int,
    onPaper: (Int) -> Unit,
    rotated: Boolean,
    onBackground: (CanvasBackground) -> Unit,
    onHandedness: (Handedness) -> Unit,
    onFit: () -> Unit,
    onResetView: () -> Unit,
    onResetRotation: () -> Unit,
    onHideChrome: () -> Unit,
    sideButton: SideButtonAction,
    onSideButton: (SideButtonAction) -> Unit,
    fingerDraws: Boolean,
    onFingerDraws: (Boolean) -> Unit,
    onExport: () -> Unit,
) {
    Column(Modifier.padding(PanelPadding).verticalScroll(rememberScrollState())) {
        MenuRow(Icons.Rounded.IosShare, stringResource(R.string.export_image), onExport)
        HorizontalDivider(Modifier.padding(vertical = Spacing.m))
        SectionLabel(stringResource(R.string.more_view))
        Spacer(Modifier.height(Spacing.xs))
        MenuRow(Icons.Rounded.FitScreen, stringResource(R.string.view_fit), onFit)
        MenuRow(Icons.Rounded.CenterFocusStrong, stringResource(R.string.view_reset), onResetView)
        MenuRow(Icons.Rounded.Rotate90DegreesCcw, stringResource(R.string.view_reset_rotation), onResetRotation, enabled = rotated)
        HorizontalDivider(Modifier.padding(vertical = Spacing.m))
        // Pen and fingers: general input settings live here, tool settings on the tools themselves.
        SectionLabel(stringResource(R.string.more_pen_button))
        Spacer(Modifier.height(Spacing.s))
        ChoiceGroup(
            options = SideButtonAction.entries,
            selected = sideButton,
            onSelect = onSideButton,
            label = { option -> option.label() },
        )
        Row(Modifier.fillMaxWidth().padding(top = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.more_finger_draws), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.more_finger_draws_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = fingerDraws, onCheckedChange = onFingerDraws)
        }
        HorizontalDivider(Modifier.padding(vertical = Spacing.m))
        SectionLabel(stringResource(R.string.more_background))
        Spacer(Modifier.height(Spacing.s))
        ChoiceGroup(
            options = CanvasBackground.entries,
            selected = background,
            onSelect = onBackground,
            label = { option -> option.label() },
        )
        // The name of the chosen paper: Default and White are hard to tell apart by the swatch alone.
        SectionLabel("${stringResource(R.string.more_paper)} · ${paperName(paper)}")
        Spacer(Modifier.height(Spacing.s))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            PaperColors.Presets.forEach { p ->
                Swatch(ArtColor(p), selected = p == paper, onClick = { onPaper(p) }, description = paperName(p))
            }
        }
        Spacer(Modifier.height(Spacing.s))
        SectionLabel(stringResource(R.string.more_handedness))
        Spacer(Modifier.height(Spacing.s))
        ChoiceGroup(
            options = Handedness.entries,
            selected = handedness,
            onSelect = onHandedness,
            label = { option -> stringResource(if (option == Handedness.Right) R.string.more_right_handed else R.string.more_left_handed) },
        )
        // App theme (chrome only; the paper and artwork never change with it).
        SectionLabel(stringResource(app.pensel.core.designsystem.R.string.theme_title))
        Spacer(Modifier.height(Spacing.s))
        ThemeChoiceGroup()
        if (systemColorsAvailable) {
            SectionLabel(stringResource(app.pensel.core.designsystem.R.string.colors_title))
            Spacer(Modifier.height(Spacing.s))
            ColorSourceChoiceGroup()
        }
        if (LocalThemeChoice.current.colors == ColorSource.Pensel || !systemColorsAvailable) {
            SectionLabel(stringResource(app.pensel.core.designsystem.R.string.accent_title))
            Spacer(Modifier.height(Spacing.s))
            AccentPicker()
        }
        HorizontalDivider(Modifier.padding(vertical = Spacing.m))
        MenuRow(Icons.Rounded.VisibilityOff, stringResource(R.string.more_hide_ui), onHideChrome)
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(Radii.m),
        color = Color.Transparent,
        contentColor = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.width(Spacing.m))
            Text(label, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun CanvasBackground.label(): String = stringResource(
    when (this) {
        CanvasBackground.Blank -> R.string.background_blank
        CanvasBackground.Dots -> R.string.background_dots
        CanvasBackground.Grid -> R.string.background_grid
        CanvasBackground.Lined -> R.string.background_lined
    },
)

@Composable
private fun SideButtonAction.label(): String = stringResource(
    when (this) {
        SideButtonAction.Eraser -> R.string.pen_button_eraser
        SideButtonAction.Select -> R.string.pen_button_select
        SideButtonAction.Eyedropper -> R.string.pen_button_eyedropper
        SideButtonAction.Off -> R.string.pen_button_off
    },
)

@Composable
private fun paperName(argb: Int): String = stringResource(
    when (argb) {
        PaperColors.White -> R.string.paper_white
        PaperColors.Toned -> R.string.paper_toned
        PaperColors.Dark -> R.string.paper_dark
        else -> R.string.paper_default
    },
)
