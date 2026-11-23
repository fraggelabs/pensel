package app.pensel.core.engine

import androidx.ink.brush.InputToolType
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.pensel.core.model.Affine2D
import app.pensel.core.model.BrushKind
import app.pensel.core.model.BrushSpec
import app.pensel.core.model.LayerId
import app.pensel.core.model.LayerRecord
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DocumentPersistenceTest {
    private fun stroke(
        document: SketchDocument,
        x: Double = 0.0,
        layer: LayerId = document.layers.last().id,
        kind: BrushKind = BrushKind.Pencil,
    ): StrokeObject {
        val spec = BrushSpec(kind, size = 4f, argb = 0xCC336699.toInt(), smoothing = 0.3f, pressureEnabled = true)
        val batch = MutableStrokeInputBatch()
        for (i in 0..20) batch.add(InputToolType.STYLUS, i * 3f, (i % 5) * 2f, i * 8L, 0.1f, 0.2f + i * 0.03f, 0.3f, 0.1f)
        val brush = BrushCatalog.brush(spec, zoom = 2f, density = 2.5f)
        return StrokeObject(document.newId(), x, -x, Stroke(brush, batch.toImmutable()), spec, layer, Affine2D.rotation(0.3))
    }

    @Test fun codecKeepsPenInputBrushAndPlacement() {
        val doc = SketchDocument()
        for (kind in BrushKind.entries) {
            val original = stroke(doc, 1e6, kind = kind)
            val back = DocumentCodec.decode(DocumentCodec.encode(original))
            assertThat(back.id).isEqualTo(original.id)
            assertThat(back.originX).isEqualTo(1e6)
            assertThat(back.transform).isEqualTo(original.transform)
            assertThat(back.spec).isEqualTo(original.spec)
            assertThat(back.stroke.brush.epsilon).isEqualTo(original.stroke.brush.epsilon)
            assertThat(back.stroke.brush.size).isEqualTo(original.stroke.brush.size)
            assertThat(back.stroke.brush.colorIntArgb).isEqualTo(original.stroke.brush.colorIntArgb)
            val a = original.stroke.inputs
            val b = back.stroke.inputs
            assertThat(b.size).isEqualTo(a.size)
            val ia = StrokeInput()
            val ib = StrokeInput()
            for (i in 0 until a.size) {
                a.populate(i, ia); b.populate(i, ib)
                assertThat(ib.x).isWithin(0.01f).of(ia.x)
                assertThat(ib.y).isWithin(0.01f).of(ia.y)
                assertThat(ib.pressure).isWithin(1e-2f).of(ia.pressure)
                // Ink stores input compactly: positions within ~0.003 units, times within a millisecond.
                assertThat(kotlin.math.abs(ib.elapsedTimeMillis - ia.elapsedTimeMillis)).isAtMost(1L)
            }
            // Same pen data and brush → the same shape.
            val boxA = original.stroke.shape.computeBoundingBox()!!
            val boxB = back.stroke.shape.computeBoundingBox()!!
            assertThat(boxB.xMin).isWithin(0.05f).of(boxA.xMin)
            assertThat(boxB.yMax).isWithin(0.05f).of(boxA.yMax)
        }
    }

    @Test fun changesTrackAddsRemovesAndEdits() {
        val doc = SketchDocument()
        doc.takeChanges() // the initial layer
        val a = stroke(doc)
        val b = stroke(doc)
        val c = stroke(doc)
        doc.addAll(listOf(a, b, c))
        doc.takeChanges().let {
            assertThat(it.upserts.map { s -> s.id }).containsExactly(a.id, b.id, c.id)
            assertThat(it.deletedIds).isEmpty()
            assertThat(it.layers).isNull()
            assertThat(it.strokeCount).isEqualTo(3)
        }
        // An edit (remove + add with the same id), a delete, and add-then-remove (never saved, still a delete).
        val moved = b.transformedBy(Affine2D.translation(5.0, 5.0))
        doc.remove(b); doc.add(moved)
        doc.remove(c)
        val d = stroke(doc)
        doc.add(d); doc.remove(d)
        doc.takeChanges().let {
            assertThat(it.upserts).containsExactly(moved)
            assertThat(it.deletedIds).containsExactly(c.id, d.id)
        }
        assertThat(doc.takeChanges().upserts).isEmpty()
    }

    @Test fun layerChangesIncludeAllLayers() {
        val doc = SketchDocument()
        doc.takeChanges()
        val second = doc.newLayer()
        doc.addLayer(second, 1)
        doc.setLayerProps(second, "Färg", visible = false, opacity = 0.4f)
        val changes = doc.takeChanges()
        assertThat(changes.layers!!.map { it.id }).containsExactly(doc.layers[0].id, second.id).inOrder()
        assertThat(changes.layers!![1]).isEqualTo(LayerRecord(second.id, second.number, "Färg", false, 0.4f))
    }

    @Test fun removingALayerDeletesItsStrokes() {
        val doc = SketchDocument()
        val layer = doc.newLayer()
        doc.addLayer(layer, 1)
        val s = stroke(doc, layer = layer.id)
        doc.add(s)
        doc.takeChanges()
        doc.removeLayer(layer)
        val changes = doc.takeChanges()
        assertThat(changes.deletedIds).containsExactly(s.id)
        assertThat(changes.layers).hasSize(1)
    }

    @Test fun restoreIsNotAChangeAndRehomesOrphans() {
        val source = SketchDocument()
        val strokes = listOf(stroke(source), stroke(source))
        val layers = listOf(LayerRecord(LayerId("l1"), 1, null, true, 1f), LayerRecord(LayerId("l2"), 4, "Top", true, 1f))
        val doc = SketchDocument()
        var changed = 0
        doc.onChange = { changed++ }
        doc.restore(layers, strokes.map { it.movedTo(LayerId("l1")) })
        val clean = doc.takeChanges()
        assertThat(clean.upserts).isEmpty()
        assertThat(clean.layers).isNull()
        assertThat(doc.layers.map { it.id.value }).containsExactly("l1", "l2").inOrder()
        assertThat(doc.newLayer().number).isEqualTo(5)
        // New ids continue after the loaded ones.
        assertThat(doc.newId()).isGreaterThan(strokes.maxOf { it.id })

        // A stroke whose layer is missing goes to the top layer, and the repair is saved in full.
        val repaired = SketchDocument()
        repaired.restore(layers, listOf(strokes[0].movedTo(LayerId("gone"))))
        assertThat(repaired.strokes.single().layer).isEqualTo(LayerId("l2"))
        val full = repaired.takeChanges()
        assertThat(full.fullRewrite).isTrue()
        assertThat(full.upserts).hasSize(1)
    }

    @Test fun movingAStrokeFarAwaySplitsItsBatchAndKeepsTheOrder() {
        val doc = SketchDocument()
        val strokes = List(10) { stroke(doc, x = it * 10.0) }
        doc.addAll(strokes)
        val layer = doc.layers.single()
        assertThat(layer.batches).hasSize(1)

        // Move the 5th stroke 100 000 units away, as a transform does (remove, then add the edited object).
        val moved = strokes[4].transformedBy(Affine2D.translation(100_000.0, 0.0))
        doc.remove(strokes[4]); doc.add(moved)

        assertThat(layer.batches).hasSize(3)
        for (b in layer.batches) assertThat(b.maxX - b.minX).isAtMost(SketchDocument.BatchMaxExtent)
        // Drawing order is unchanged: batches in order, ids ascending across them.
        val flat = layer.batches.flatMap { it.strokes }.map { it.id }
        assertThat(flat).isInStrictOrder()
        assertThat(flat).containsExactlyElementsIn(strokes.map { it.id })

        // Moving it back and undoing still finds every stroke.
        doc.remove(moved); doc.add(strokes[4])
        assertThat(layer.batches.sumOf { it.strokes.size }).isEqualTo(10)
        assertThat(layer.batches.flatMap { it.strokes }.map { it.id }).isInStrictOrder()
    }

    @Test fun thumbnailFramesContent() {
        val doc = SketchDocument()
        doc.add(stroke(doc, x = 500.0))
        val bitmap = SketchRasterizer.thumbnail(SketchRasterizer.snapshot(doc), 480, 360, SketchRasterizer.PaperColor)!!
        assertThat(bitmap.width).isEqualTo(480)
        assertThat(bitmap.height).isEqualTo(360)
        // Paper at the corner, ink somewhere.
        assertThat(bitmap.getPixel(0, 0)).isEqualTo(SketchRasterizer.PaperColor)
        var ink = 0
        for (y in 0 until 360 step 2) for (x in 0 until 480 step 2) if (bitmap.getPixel(x, y) != SketchRasterizer.PaperColor) ink++
        assertThat(ink).isGreaterThan(20)
        assertThat(SketchRasterizer.thumbnail(SketchRasterizer.snapshot(SketchDocument()), 480, 360, 0)).isNull()
    }
}
