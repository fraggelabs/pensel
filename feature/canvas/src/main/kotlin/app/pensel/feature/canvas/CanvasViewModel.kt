package app.pensel.feature.canvas

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.pensel.core.engine.SketchController
import app.pensel.core.engine.SketchSessions
import app.pensel.core.model.ArtColor
import app.pensel.core.model.BrushKind
import app.pensel.core.model.BrushSettings
import app.pensel.core.model.CanvasBackground
import app.pensel.core.model.Handedness
import app.pensel.core.model.LayerId
import app.pensel.core.model.ProjectId
import app.pensel.core.model.ProjectRepository
import app.pensel.core.model.Tool
import app.pensel.core.model.ToolSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class LayerUi(val id: LayerId, val name: String, val visible: Boolean)

data class CanvasUiState(
    val projectName: String = "",
    val tool: Tool = Tool.Brush(BrushKind.InkPen),
    /** Last brush used, so eraser/lasso can hand back to it. */
    val lastBrush: BrushKind = BrushKind.InkPen,
    val brushSettings: Map<BrushKind, BrushSettings> = BrushKind.entries.associateWith(BrushSettings::defaultFor),
    val toolSettings: ToolSettings = ToolSettings(),
    val color: ArtColor = ArtColor.DefaultPalette.first(),
    val recentColors: List<ArtColor> = emptyList(),
    val layers: List<LayerUi> = emptyList(),
    val activeLayer: LayerId? = null,
    val background: CanvasBackground = CanvasBackground.Dots,
    val handedness: Handedness = Handedness.Right,
    val chromeHidden: Boolean = false,
) {
    val activeBrush: BrushKind get() = (tool as? Tool.Brush)?.kind ?: lastBrush
    val activeBrushSettings: BrushSettings get() = brushSettings.getValue(activeBrush)
}

/**
 * Canvas screen state: tools and their settings, colours, layer list and chrome. The drawing itself lives in the
 * [sketch] session (document, undo history, camera).
 */
class CanvasViewModel(
    private val projectId: ProjectId,
    private val repository: ProjectRepository,
    defaultLayerName: (Int) -> String,
) : ViewModel() {
    private val nameForLayer = defaultLayerName
    private val state = MutableStateFlow(
        LayerUi(LayerId(UUID.randomUUID().toString()), defaultLayerName(1), visible = true).let { first ->
            CanvasUiState(layers = listOf(first), activeLayer = first.id)
        },
    )
    val uiState: StateFlow<CanvasUiState> = state.asStateFlow()

    /** Drawing surface handle. Lives here (not in composition) so the document and camera survive rotation. */
    val sketch = SketchController(SketchSessions.forProject(projectId.value))

    init {
        viewModelScope.launch {
            repository.get(projectId)?.let { project -> state.update { it.copy(projectName = project.name) } }
        }
    }

    fun selectTool(tool: Tool) = state.update {
        it.copy(tool = tool, lastBrush = (tool as? Tool.Brush)?.kind ?: it.lastBrush)
    }

    fun updateBrush(kind: BrushKind, transform: (BrushSettings) -> BrushSettings) = state.update {
        it.copy(brushSettings = it.brushSettings + (kind to transform(it.brushSettings.getValue(kind))))
    }

    fun updateTools(transform: (ToolSettings) -> ToolSettings) = state.update { it.copy(toolSettings = transform(it.toolSettings)) }

    fun selectColor(color: ArtColor) = state.update {
        it.copy(color = color, recentColors = (listOf(color) + it.recentColors.filterNot { c -> c == color }).take(MaxRecentColors))
    }

    fun setBackground(background: CanvasBackground) = state.update { it.copy(background = background) }

    fun setHandedness(handedness: Handedness) = state.update { it.copy(handedness = handedness) }

    fun setChromeHidden(hidden: Boolean) = state.update { it.copy(chromeHidden = hidden) }

    fun addLayer() = state.update {
        val layer = LayerUi(LayerId(UUID.randomUUID().toString()), nameForLayer(it.layers.size + 1), visible = true)
        // New layers go on top (the list is ordered bottom → top).
        it.copy(layers = it.layers + layer, activeLayer = layer.id)
    }

    fun selectLayer(id: LayerId) = state.update { it.copy(activeLayer = id) }

    fun toggleLayerVisibility(id: LayerId) = state.update {
        it.copy(layers = it.layers.map { layer -> if (layer.id == id) layer.copy(visible = !layer.visible) else layer })
    }

    companion object {
        const val MaxRecentColors = 12
    }
}
