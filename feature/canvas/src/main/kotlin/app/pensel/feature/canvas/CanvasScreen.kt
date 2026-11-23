package app.pensel.feature.canvas

import androidx.compose.animation.AnimatedVisibility
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.pensel.core.model.ExportArea
import app.pensel.feature.canvas.ui.ExportDialog
import app.pensel.feature.canvas.ui.ColorDot
import app.pensel.feature.canvas.ui.PaperColor
import kotlinx.coroutines.delay
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Colorize
import app.pensel.core.model.ArtColor
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pensel.core.designsystem.component.AdaptiveBox
import app.pensel.core.designsystem.component.ChromeIconButton
import app.pensel.core.designsystem.component.DarkSystemBarIcons
import app.pensel.core.designsystem.component.ExpandingPanelHost
import app.pensel.core.designsystem.component.ExpandingPanelState
import app.pensel.core.designsystem.component.ExpandingToolButton
import app.pensel.core.designsystem.component.FloatingChrome
import app.pensel.core.designsystem.component.LayoutClass
import app.pensel.core.designsystem.component.PanelPlacement
import app.pensel.core.designsystem.component.ToolIndicatorHost
import app.pensel.core.designsystem.component.ToolGroup
import app.pensel.core.designsystem.component.toolIndicatorTarget
import app.pensel.core.designsystem.icon.PenselIcons
import app.pensel.core.designsystem.theme.Spacing
import app.pensel.core.designsystem.theme.Targets
import app.pensel.core.designsystem.theme.Radii
import app.pensel.core.model.BrushKind
import app.pensel.core.model.Handedness
import app.pensel.core.model.PaperColors
import app.pensel.core.model.Tool
import app.pensel.feature.canvas.ui.BrushPanel
import app.pensel.feature.canvas.ui.ColorPanel
import app.pensel.feature.canvas.ui.EraserPanel
import app.pensel.feature.canvas.ui.LassoPanel
import app.pensel.feature.canvas.ui.LayersPanel
import app.pensel.feature.canvas.ui.MorePanel
import app.pensel.feature.canvas.ui.ZoomChip
import app.pensel.feature.canvas.ui.SelectionBar
import app.pensel.feature.canvas.ui.SpikeHud
import app.pensel.feature.canvas.ui.LocalCanvasDevTools
import app.pensel.core.engine.InkConfig
import app.pensel.core.engine.SketchController
import app.pensel.core.engine.SketchSurface
import androidx.compose.ui.platform.LocalInspectionMode
import app.pensel.feature.canvas.ui.icon
import app.pensel.feature.canvas.ui.label
import app.pensel.feature.canvas.ui.toComposeColor

private enum class PanelKey { Brush, Color, Layers, More }

/** Indicator slot for "some brush" in the compact toolbar, where all brushes share one button. */
private data object BrushSlot

@Composable
fun CanvasRoute(viewModel: CanvasViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Leaving the app saves at once: the process may be killed any time after this.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onStop() }
    LaunchedEffect(state.missing) { if (state.missing) onBack() }
    Box(Modifier.fillMaxSize()) {
        if (state.loading) CanvasLoading() else CanvasScreen(state, viewModel, onBack)
        CanvasNoticeChip(state.notice, onDismiss = { viewModel.showNotice(null) }, Modifier.align(Alignment.BottomCenter))
    }
    if (state.exportDialogOpen && !state.loading) {
        val options = state.exportOptions
        val hasSelection = viewModel.sketch.selection != null
        val effective = if (options.area == ExportArea.Selection && !hasSelection) options.copy(area = ExportArea.Everything) else options
        val plan = remember(effective, hasSelection) { viewModel.planExport(effective) }
        ExportDialog(
            options = effective,
            hasSelection = hasSelection,
            plan = plan,
            exporting = state.exporting,
            onOptions = viewModel::setExportOptions,
            onSave = {
                if (effective != options) viewModel.setExportOptions(effective)
                viewModel.closeExport()
                viewModel.export(share = false) { _, _ -> }
            },
            onShare = {
                if (effective != options) viewModel.setExportOptions(effective)
                viewModel.export(share = true) { uri, mime ->
                    viewModel.closeExport()
                    val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, null))
                }
            },
            onDismiss = viewModel::closeExport,
        )
    }
}

/** Paper while the drawing is read; the spinner only appears if that takes a noticeable moment. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CanvasLoading() {
    var showSpinner by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(300); showSpinner = true }
    DarkSystemBarIcons()
    Box(Modifier.fillMaxSize().background(PaperColor), contentAlignment = Alignment.Center) {
        if (showSpinner) LoadingIndicator(Modifier.size(64.dp))
    }
}

/** A short message over the canvas (saved, restored, failed …) that goes away by itself. */
@Composable
private fun CanvasNoticeChip(notice: CanvasNotice?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(notice) {
        if (notice != null) { delay(if (notice.isProblem) 8_000 else 3_500); onDismiss() }
    }
    var last by remember { mutableStateOf(notice) }
    if (notice != null) last = notice
    AnimatedVisibility(
        visible = notice != null,
        enter = fadeIn() + scaleIn(MaterialTheme.motionScheme.fastSpatialSpec()),
        exit = fadeOut() + scaleOut(),
        modifier = modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(Spacing.chromeInset).padding(bottom = 72.dp),
    ) {
        val shown = last ?: return@AnimatedVisibility
        FloatingChrome {
            Row(Modifier.padding(start = Spacing.l, end = Spacing.xs).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                Text(shown.message(), style = MaterialTheme.typography.labelLarge, modifier = Modifier.widthIn(max = 480.dp).padding(vertical = Spacing.s))
                ChromeIconButton(Icons.Rounded.Close, stringResource(R.string.notice_dismiss), onClick = onDismiss)
            }
        }
    }
}

private val CanvasNotice.isProblem: Boolean
    get() = this == CanvasNotice.RestoredFromBackup || this == CanvasNotice.Unreadable || this == CanvasNotice.StrokesSkipped ||
        this == CanvasNotice.SaveFailed || this == CanvasNotice.ExportFailed || this == CanvasNotice.ExportDownscaled

@Composable
private fun CanvasNotice.message(): String = stringResource(
    when (this) {
        CanvasNotice.RestoredFromBackup -> R.string.notice_restored_backup
        CanvasNotice.Unreadable -> R.string.notice_unreadable
        CanvasNotice.StrokesSkipped -> R.string.notice_strokes_skipped
        CanvasNotice.SaveFailed -> R.string.notice_save_failed
        CanvasNotice.Exported -> R.string.notice_exported
        CanvasNotice.ExportDownscaled -> R.string.notice_export_downscaled
        CanvasNotice.ExportFailed -> R.string.notice_export_failed
        CanvasNotice.NothingToExport -> R.string.export_nothing
    },
)

@Composable
private fun CanvasScreen(state: CanvasUiState, actions: CanvasViewModel, onBack: () -> Unit) {
    val panels = remember { ExpandingPanelState() }
    val summary = stringResource(R.string.canvas_summary, state.projectName, actions.sketch.layers.layers.size)
    val sketch = actions.sketch
    val inkConfig = InkConfig(
        tool = state.tool,
        brush = state.activeBrush,
        settings = state.activeBrushSettings,
        color = state.color,
        background = state.background,
        tools = state.toolSettings,
        paper = state.paper,
    )

    ExpandingPanelHost(panels, Modifier.fillMaxSize()) {
        // System bar icons follow the paper (dark icons on light paper), not the UI theme.
        DarkSystemBarIcons(darkIcons = !PaperColors.isDark(state.paper))
        // The artwork surface: camera-driven paper, dry ink and front-buffered wet ink (phase 1b spike engine).
        SketchSurface(sketch, inkConfig, Modifier.fillMaxSize().semantics { contentDescription = summary })
        if (LocalInspectionMode.current.not() && LocalCanvasDevTools.current) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(Spacing.chromeInset)) {
                SpikeHud(sketch, Modifier.align(Alignment.TopCenter).padding(top = 80.dp))
            }
        }
        // Eyedropper waiting for a tap: say so, and offer a way out.
        AnimatedVisibility(
            visible = sketch.eyedropperActive,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(Spacing.chromeInset),
        ) {
            Box(Modifier.fillMaxSize()) {
                FloatingChrome(Modifier.align(Alignment.BottomCenter)) {
                    Row(Modifier.padding(start = Spacing.l, end = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Colorize, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.eyedropper_hint), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = Spacing.s))
                        ChromeIconButton(Icons.Rounded.Close, stringResource(R.string.eyedropper_cancel), onClick = { sketch.cancelEyedropper() })
                    }
                }
            }
        }
        // Colours picked with the pen button become the drawing colour.
        SideEffect { sketch.onColorPicked = { actions.selectColor(ArtColor(it)) } }
        SelectionBar(
            selection = sketch.selection,
            panels = panels,
            color = state.color,
            recentColors = state.recentColors,
            onDuplicate = { sketch.duplicateSelection() },
            onDelete = { sketch.deleteSelection() },
            onColor = { actions.selectColor(it); sketch.recolorSelection(it.argb) },
            onWidth = { sketch.setSelectionWidth(it) },
            onWidthDone = { sketch.commitSelectionWidth() },
        )

        AdaptiveBox(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(Spacing.chromeInset)) { layoutClass ->
            AnimatedVisibility(
                visible = !state.chromeHidden,
                enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            ) {
                when (layoutClass) {
                    LayoutClass.Compact -> CompactChrome(state, actions, panels, sketch, onBack)
                    LayoutClass.Medium, LayoutClass.Expanded -> LargeChrome(state, actions, panels, sketch, onBack)
                }
            }
            AnimatedVisibility(
                visible = state.chromeHidden,
                enter = fadeIn() + scaleIn(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut() + scaleOut(),
                modifier = Modifier.align(Alignment.TopEnd),
            ) {
                FloatingChrome(shape = CircleShape) {
                    ChromeIconButton(Icons.Rounded.Fullscreen, stringResource(R.string.canvas_show_ui), onClick = { actions.setChromeHidden(false) })
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ tablet

@Composable
private fun LargeChrome(state: CanvasUiState, actions: CanvasViewModel, panels: ExpandingPanelState, sketch: SketchController, onBack: () -> Unit) {
    val railAlignment = if (state.handedness == Handedness.Right) Alignment.CenterStart else Alignment.CenterEnd
    val panelSide = if (state.handedness == Handedness.Right) PanelPlacement.End else PanelPlacement.Start
    Box(Modifier.fillMaxSize()) {
        TitleIsland(state.projectName, onBack, Modifier.align(Alignment.TopStart))

        // The open panel's button borrows the selection indicator.
        ToolGroup(Modifier.align(Alignment.TopEnd), selectedKey = panels.openKey) {
            UndoRedo(sketch)
            LayersButton(state, actions, panels, PanelPlacement.Below)
            MoreButton(state, actions, panels, PanelPlacement.Below)
        }

        ZoomChip(
            sketch.viewInfo,
            onReset = sketch::resetView,
            onFit = sketch::fitToContent,
            Modifier.align(if (state.handedness == Handedness.Right) Alignment.BottomEnd else Alignment.BottomStart),
        )

        ToolGroup(Modifier.align(railAlignment), selectedKey = panels.openKey, fallbackKey = state.tool, vertical = true) {
            // Tap a tool to pick it; tap the picked tool again (or long-press any tool) for its settings.
            BrushKind.entries.forEach { kind -> BrushToolButton(kind, state, actions, panels, panelSide) }
            EraserToolButton(state, actions, panels, panelSide)
            LassoToolButton(state, actions, panels, panelSide)
            HorizontalDivider(Modifier.padding(vertical = Spacing.xs).size(width = 28.dp, height = 1.dp))
            ColorButton(state, actions, panels, panelSide)
        }
    }
}

@Composable
private fun TitleIsland(name: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    // A tool group like the other bars, so the top row shares one height and the back button's hover is concentric.
    ToolGroup(modifier) {
        ChromeIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.canvas_back), onClick = onBack, size = Targets.tool)
        Text(
            name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 280.dp).padding(end = Spacing.s),
        )
    }
}

@Composable
private fun UndoRedo(sketch: SketchController) {
    val history = sketch.history
    ChromeIconButton(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.canvas_undo), onClick = { sketch.undo() }, enabled = history.canUndo, size = Targets.tool)
    ChromeIconButton(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.canvas_redo), onClick = { sketch.redo() }, enabled = history.canRedo, size = Targets.tool)
}

// ------------------------------------------------------------------------------------------------ phone

@Composable
private fun CompactChrome(state: CanvasUiState, actions: CanvasViewModel, panels: ExpandingPanelState, sketch: SketchController, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.align(Alignment.TopStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            ToolGroup {
                ChromeIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.canvas_back), onClick = onBack, size = Targets.tool)
            }
            ZoomChip(sketch.viewInfo, onReset = sketch::resetView, onFit = sketch::fitToContent)
        }
        ToolGroup(Modifier.align(Alignment.TopEnd), selectedKey = panels.openKey) {
            UndoRedo(sketch)
            MoreButton(state, actions, panels, PanelPlacement.Below)
        }
        // Bottom toolbar sits in the thumb zone.
        ToolGroup(
            Modifier.align(Alignment.BottomCenter),
            selectedKey = panels.openKey,
            fallbackKey = if (state.tool is Tool.Brush) BrushSlot else state.tool,
        ) {
            BrushSettingsButton(state, actions, panels, PanelPlacement.Above, showPicker = true, selected = state.tool is Tool.Brush, indicatorKey = BrushSlot)
            EraserToolButton(state, actions, panels, PanelPlacement.Above)
            LassoToolButton(state, actions, panels, PanelPlacement.Above)
            ColorButton(state, actions, panels, PanelPlacement.Above)
            LayersButton(state, actions, panels, PanelPlacement.Above)
        }
    }
}

// ------------------------------------------------------------------------------------------------ shared buttons

/** A brush in the tool rail. Its panel holds that brush's own settings. */
@Composable
private fun BrushToolButton(kind: BrushKind, state: CanvasUiState, actions: CanvasViewModel, panels: ExpandingPanelState, placement: PanelPlacement) {
    val tool = Tool.Brush(kind)
    ExpandingToolButton(
        key = tool,
        state = panels,
        contentDescription = stringResource(R.string.tool_with_settings, kind.label()),
        placement = placement,
        selected = state.tool == tool,
        onSelect = { actions.selectTool(tool) },
        indicatorKey = tool,
        panelContent = {
            BrushPanel(
                kind = kind,
                settings = state.brushSettings.getValue(kind),
                color = state.color,
                showPicker = false,
                onPickBrush = {},
                onChange = { actions.updateBrush(kind, it) },
                paper = state.paper,
            )
        },
    ) {
        Icon(kind.icon, contentDescription = null, modifier = Modifier.size(Targets.toolIcon))
    }
}

@Composable
private fun EraserToolButton(state: CanvasUiState, actions: CanvasViewModel, panels: ExpandingPanelState, placement: PanelPlacement) {
    ExpandingToolButton(
        key = Tool.Eraser,
        state = panels,
        contentDescription = stringResource(R.string.tool_with_settings, stringResource(R.string.tool_eraser)),
        placement = placement,
        selected = state.tool == Tool.Eraser,
        onSelect = { actions.selectTool(Tool.Eraser) },
        indicatorKey = Tool.Eraser,
        panelContent = { EraserPanel(state.toolSettings, onChange = actions::updateTools) },
    ) {
        Icon(PenselIcons.Eraser, contentDescription = null, modifier = Modifier.size(Targets.toolIcon))
    }
}

@Composable
private fun LassoToolButton(state: CanvasUiState, actions: CanvasViewModel, panels: ExpandingPanelState, placement: PanelPlacement) {
    ExpandingToolButton(
        key = Tool.Lasso,
        state = panels,
        contentDescription = stringResource(R.string.tool_with_settings, stringResource(R.string.tool_lasso)),
        placement = placement,
        selected = state.tool == Tool.Lasso,
        onSelect = { actions.selectTool(Tool.Lasso) },
        indicatorKey = Tool.Lasso,
        panelContent = { LassoPanel(state.toolSettings, onChange = actions::updateTools) },
    ) {
        Icon(PenselIcons.Lasso, contentDescription = null, modifier = Modifier.size(Targets.toolIcon))
    }
}

@Composable
private fun BrushSettingsButton(
    state: CanvasUiState,
    actions: CanvasViewModel,
    panels: ExpandingPanelState,
    placement: PanelPlacement,
    showPicker: Boolean,
    selected: Boolean = false,
    indicatorKey: Any? = null,
    modifier: Modifier = Modifier,
) {
    val kind = state.activeBrush
    val settings = state.activeBrushSettings
    ExpandingToolButton(
        key = PanelKey.Brush,
        state = panels,
        contentDescription = stringResource(R.string.brush_settings, kind.label()),
        placement = placement,
        selected = selected,
        indicatorKey = indicatorKey,
        modifier = modifier,
        panelContent = {
            BrushPanel(
                kind = kind,
                settings = settings,
                color = state.color,
                showPicker = showPicker,
                onPickBrush = { actions.selectTool(Tool.Brush(it)) },
                onChange = { actions.updateBrush(kind, it) },
                paper = state.paper,
            )
        },
    ) {
        if (showPicker) {
            Icon(kind.icon, contentDescription = null, modifier = Modifier.size(Targets.toolIcon))
        } else {
            // Size + opacity preview dot.
            val dot = (6f + 20f * (settings.size / 120f).coerceIn(0f, 1f)).dp
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = settings.opacity), modifier = Modifier.size(dot)) {}
        }
    }
}

@Composable
private fun ColorButton(state: CanvasUiState, actions: CanvasViewModel, panels: ExpandingPanelState, placement: PanelPlacement) {
    ExpandingToolButton(
        key = PanelKey.Color,
        state = panels,
        contentDescription = stringResource(R.string.color_button, state.color.toHex()),
        placement = placement,
        panelContent = {
            ColorPanel(
                state.color,
                state.recentColors,
                onSelect = actions::selectColor,
                onPreview = actions::previewColor,
                onEyedropper = {
                    panels.close()
                    actions.sketch.startEyedropper { actions.selectColor(ArtColor(it)) }
                },
            )
        },
    ) {
        ColorDot(state.color, 32.dp)
    }
}

@Composable
private fun LayersButton(state: CanvasUiState, actions: CanvasViewModel, panels: ExpandingPanelState, placement: PanelPlacement) {
    ExpandingToolButton(
        key = PanelKey.Layers,
        state = panels,
        contentDescription = stringResource(R.string.layers_title),
        placement = placement,
        panelMaxWidth = 320.dp,
        panelContent = {
            val sketch = actions.sketch
            LayersPanel(
                state = sketch.layers,
                onSelect = { sketch.selectLayer(it) },
                onVisible = { id, visible -> sketch.setLayerVisible(id, visible) },
                onAdd = { sketch.addLayer() },
                onMove = { id, delta -> sketch.moveLayer(id, delta) },
                onRename = { id, name -> sketch.renameLayer(id, name) },
                onDelete = { sketch.deleteLayer(id = it) },
                onOpacity = { id, value -> sketch.setLayerOpacity(id, value) },
                onOpacityDone = { sketch.commitLayerOpacity() },
            )
        },
    ) {
        Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun MoreButton(state: CanvasUiState, actions: CanvasViewModel, panels: ExpandingPanelState, placement: PanelPlacement) {
    ExpandingToolButton(
        key = PanelKey.More,
        state = panels,
        contentDescription = stringResource(R.string.canvas_more),
        placement = placement,
        panelContent = {
            val sketch = actions.sketch
            MorePanel(
                background = state.background,
                handedness = state.handedness,
                paper = state.paper,
                onPaper = actions::setPaper,
                rotated = sketch.viewInfo.rotationDegrees != 0,
                onBackground = actions::setBackground,
                onHandedness = actions::setHandedness,
                onFit = { panels.close(); sketch.fitToContent() },
                onResetView = { panels.close(); sketch.resetView() },
                onResetRotation = { panels.close(); sketch.resetRotation() },
                sideButton = state.toolSettings.sideButton,
                onSideButton = { action -> actions.updateTools { it.copy(sideButton = action) } },
                fingerDraws = sketch.stats.fingerDraws,
                onFingerDraws = { sketch.setFingerDraws(it) },
                onExport = { panels.close(); actions.openExport() },
                onHideChrome = {
                    panels.close()
                    actions.setChromeHidden(true)
                },
            )
        },
    ) {
        Icon(Icons.Rounded.MoreHoriz, contentDescription = null, modifier = Modifier.size(22.dp))
    }
}

