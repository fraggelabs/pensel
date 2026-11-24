package app.pensel.core.model

import kotlinx.coroutines.Deferred
import kotlinx.serialization.json.Json

/**
 * One stroke as it is stored in a project file: pure data, so the storage layer needs no drawing engine.
 * [inputs] is the encoded pen input (positions, time, pressure, tilt, orientation) – the mesh is always regenerated
 * from it, so brush, colour and width can still be changed after reopening.
 */
class StrokeRecord(
    val id: Long,
    val layerId: LayerId,
    val originX: Double,
    val originY: Double,
    val transform: Affine2D,
    val spec: BrushSpec,
    /** Ink brush epsilon (geometric tolerance) the stroke was generated with; depends on the zoom it was drawn at. */
    val epsilon: Float,
    val inputs: ByteArray,
)

data class LayerRecord(
    val id: LayerId,
    /** Default-name number ("Layer 3"). */
    val number: Int,
    val name: String?,
    val visible: Boolean,
    val opacity: Float,
)

/** Per-document settings and where the user was looking. */
data class DocumentMeta(
    val name: String? = null,
    val centerX: Double = 0.0,
    val centerY: Double = 0.0,
    val zoom: Double = 1.0,
    val rotation: Double = 0.0,
    val background: CanvasBackground = CanvasBackground.Dots,
    /** Paper colour (ARGB), see [PaperColors]. */
    val paper: Int = PaperColors.Default,
    val activeLayer: LayerId? = null,
)

/**
 * What changed since the last save. Saves are incremental: only touched strokes are written.
 * With [fullRewrite] (after a failed save) [upserts] holds every stroke and the stored ones are replaced.
 */
class DocumentChanges(
    val upserts: List<StrokeRecord> = emptyList(),
    val deletedIds: List<Long> = emptyList(),
    /** The complete layer list (bottom to top) when anything about the layers changed, else null. */
    val layers: List<LayerRecord>? = null,
    val meta: DocumentMeta? = null,
    val fullRewrite: Boolean = false,
    /** For the gallery. */
    val strokeCount: Int = 0,
    val layerCount: Int = 0,
) {
    val contentChanged: Boolean get() = upserts.isNotEmpty() || deletedIds.isNotEmpty() || layers != null || fullRewrite
}

enum class LoadOutcome {
    /** Opened normally. */
    Ok,
    /** The file was damaged; the last backup was opened instead (the damaged file is kept aside). */
    RestoredFromBackup,
    /** The file was damaged and there was no usable backup; the drawing starts empty (the damaged file is kept). */
    Unreadable,
}

class StoredDocument(
    val meta: DocumentMeta?,
    val layers: List<LayerRecord>,
    val strokes: List<StrokeRecord>,
    val outcome: LoadOutcome = LoadOutcome.Ok,
)

/**
 * Reads and writes project files. All operations on project files – saves, loads, thumbnails, duplicates and
 * deletes – run one after another in the order they were requested, so a load always sees every save requested
 * before it.
 */
interface DocumentStore {
    suspend fun load(id: ProjectId): StoredDocument

    /**
     * Queues a save. [changes] runs on the storage thread (so encoding pen data stays off the main thread);
     * the queue position is fixed when this is called, not when the result is awaited.
     */
    fun save(id: ProjectId, changes: () -> DocumentChanges): Deferred<Unit>

    /** Queues writing the gallery thumbnail (PNG bytes); null removes it. */
    fun saveThumbnail(id: ProjectId, png: ByteArray?): Deferred<Unit>

    /** Queues a rolling backup of the project file (taken after it was opened successfully). */
    fun backup(id: ProjectId): Deferred<Unit>

    /** The drawing is open on the canvas (true) or was closed: sync leaves open drawings alone. */
    fun setOpen(id: ProjectId, open: Boolean) = Unit
}

/** Brush specs are stored as JSON: readable, and new fields can be added with defaults. */
object BrushSpecJson {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(spec: BrushSpec): String = json.encodeToString(BrushSpec.serializer(), spec)
    fun decode(text: String): BrushSpec = json.decodeFromString(BrushSpec.serializer(), text)
}

/** Small app-wide settings (last open drawing, tool preferences, gallery sort) as strings. */
interface SettingsStore {
    suspend fun get(key: String): String?
    suspend fun put(key: String, value: String?)
}
