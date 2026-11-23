package app.pensel.core.engine

import androidx.ink.brush.Brush
import androidx.ink.storage.decode
import androidx.ink.storage.encode
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInputBatch
import app.pensel.core.model.StrokeRecord

/**
 * Converts strokes to and from their stored form. Only the pen input is stored (Ink's compressed encoding); the
 * mesh is regenerated on load from the brush spec, so a reopened drawing is fully editable.
 *
 * Both directions are safe off the main thread: strokes are immutable and the brush family cache is synchronised.
 */
object DocumentCodec {
    fun encode(s: StrokeObject): StrokeRecord = StrokeRecord(
        id = s.id,
        layerId = s.layer,
        originX = s.originX,
        originY = s.originY,
        transform = s.transform,
        spec = s.spec,
        epsilon = s.stroke.brush.epsilon,
        inputs = s.stroke.inputs.encode(),
    )

    /** Throws if the record is damaged (bad input encoding or brush values). */
    fun decode(r: StrokeRecord): StrokeObject {
        val spec = r.spec
        val brush = Brush.createWithColorIntArgb(BrushCatalog.family(spec.kind, spec.pressureEnabled, spec.smoothing), spec.argb, spec.size, r.epsilon)
        val inputs = StrokeInputBatch.decode(r.inputs)
        return StrokeObject(r.id, r.originX, r.originY, Stroke(brush, inputs), spec, r.layerId, r.transform)
    }
}
