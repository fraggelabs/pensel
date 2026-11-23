package app.pensel.core.engine

import androidx.ink.brush.InputToolType
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import app.pensel.core.model.ArtColor
import app.pensel.core.model.BrushKind
import app.pensel.core.model.BrushSettings
import app.pensel.core.model.BrushSpec
import app.pensel.core.model.LayerId
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Deterministic benchmark content: hand-like squiggles spread over a square. Safe to call off the main thread. */
object SyntheticStrokes {
    private val palette = listOf(0xFF1F1B16, 0xFF2F5DA8, 0xFFC2412D, 0xFF2E7D4F, 0xFF6B4FA3).map { ArtColor(it.toInt()) }

    /** @return the strokes and the side length (world units) of the square they cover. */
    fun generate(count: Int, layer: LayerId, seed: Int = 42, idSource: () -> Long): Pair<List<StrokeObject>, Double> {
        val rnd = Random(seed)
        // ~1 stroke per 120×120 world units → a dense but readable sketch.
        val extent = sqrt(count.toDouble()) * 120.0
        val kinds = listOf(BrushKind.InkPen, BrushKind.InkPen, BrushKind.Pencil, BrushKind.Fineliner, BrushKind.Sketch)
        val batch = MutableStrokeInputBatch()
        class Raw(val x: Double, val y: Double, val stroke: Stroke, val spec: BrushSpec)
        val raw = ArrayList<Raw>(count)
        repeat(count) {
            val kind = kinds[rnd.nextInt(kinds.size)]
            val settings = BrushSettings.defaultFor(kind).let { s -> s.copy(size = s.size * (0.6f + rnd.nextFloat())) }
            val spec = BrushSpec.of(kind, settings, palette[rnd.nextInt(palette.size)], zoom = 1f)
            val brush = BrushCatalog.brush(spec, zoom = 1f, density = 2.5f)
            batch.clear()
            var x = 0f; var y = 0f
            var heading = rnd.nextFloat() * 6.283f
            val points = 30 + rnd.nextInt(40)
            for (i in 0 until points) {
                heading += (rnd.nextFloat() - 0.5f) * 0.6f
                x += cos(heading) * 3f; y += sin(heading) * 3f
                val pressure = (0.35f + 0.6f * sin(i.toFloat() / points * 3.1416f)).coerceIn(0f, 1f)
                batch.add(InputToolType.STYLUS, x, y, i * 8L, 0.1f, pressure, 0.4f, 0f)
            }
            val ox = (rnd.nextDouble() - 0.5) * extent
            val oy = (rnd.nextDouble() - 0.5) * extent
            raw += Raw(ox, oy, Stroke(brush, batch.toImmutable()), spec)
        }
        // Hand out ids (= stacking order) cell by cell, as a person drawing one area at a time would, so the strokes
        // fall into compact batches. Random order would put almost every stroke in a batch of its own.
        raw.sortWith(compareBy({ floor(it.y / Cell) }, { floor(it.x / Cell) }))
        val result = raw.map { r -> StrokeObject(idSource(), r.x, r.y, r.stroke, r.spec, layer).also { it.points } } // warm the lasso cache off the main thread
        return result to extent
    }
    private const val Cell = 700.0
}
