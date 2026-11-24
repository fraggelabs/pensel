package app.pensel.core.storage

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.pensel.core.model.Affine2D
import app.pensel.core.model.BrushKind
import app.pensel.core.model.BrushSpec
import app.pensel.core.model.DocumentChanges
import app.pensel.core.model.DocumentMeta
import app.pensel.core.model.LayerId
import app.pensel.core.model.LayerRecord
import app.pensel.core.model.PaperColors
import app.pensel.core.model.StrokeRecord
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Merging two real copies of a drawing (decision 0010 D4). */
@RunWith(AndroidJUnit4::class)
class DocumentMergeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File
    private lateinit var a: DocumentFile
    private lateinit var b: DocumentFile

    private val layerA = LayerRecord(LayerId("a"), 1, null, true, 1f)
    private val layerB = LayerRecord(LayerId("b"), 2, "B", true, 1f)

    @Before fun setUp() {
        dir = File(context.cacheDir, "merge-test-${UUID.randomUUID()}").apply { mkdirs() }
        a = DocumentFile(File(dir, "a.pensel"))
        b = DocumentFile(File(dir, "b.pensel"))
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    private fun stroke(id: Long, layer: LayerRecord = layerA, x: Double = 0.0) = StrokeRecord(
        id, layer.id, x, 0.0, Affine2D.Identity,
        BrushSpec(BrushKind.InkPen, 2f, 0xFF000000.toInt(), 0.3f, true), 0.1f, byteArrayOf(1, 2, 3),
    )

    private fun DocumentFile.put(vararg strokes: StrokeRecord, deleted: List<Long> = emptyList(), layers: List<LayerRecord>? = null, meta: DocumentMeta? = null, now: Long) =
        write(DocumentChanges(strokes.toList(), deleted, layers, meta), now)

    /** b starts as a copy of a, like a second device after its first download. */
    private fun fork() = a.copyTo(b.file)

    @Test fun editsOnBothDevicesAreKept() {
        a.put(stroke(1), stroke(2), layers = listOf(layerA), now = 100)
        fork()
        a.put(stroke(3), now = 200)               // new on a
        b.put(stroke(4), now = 210)               // new on b
        b.put(stroke(1, x = 9.0), now = 220)      // moved on b
        a.put(deleted = listOf(2), now = 230)     // deleted on a

        val result = a.mergeFrom(b.file)
        assertThat(result.localChanged).isTrue()
        assertThat(result.remoteOutdated).isTrue()
        val merged = a.read()
        assertThat(merged.strokes.map { it.id }).containsExactly(1L, 3L, 4L).inOrder()
        assertThat(merged.strokes.first { it.id == 1L }.originX).isEqualTo(9.0)

        // The other way round gives the same drawing.
        b.mergeFrom(a.file)
        assertThat(b.read().strokes.map { it.id to it.originX }).isEqualTo(merged.strokes.map { it.id to it.originX })
        assertThat(a.mergeFrom(b.file).remoteOutdated).isFalse()
    }

    @Test fun nameAndPaperSyncButCameraStaysOnTheDevice() {
        a.put(layers = listOf(layerA), meta = DocumentMeta(name = "Skiss", centerX = 1.0), now = 100)
        fork()
        b.put(meta = DocumentMeta(name = "Porträtt", centerX = 50.0, paper = PaperColors.Dark), now = 200)
        a.mergeFrom(b.file)
        val meta = a.read().meta!!
        assertThat(meta.name).isEqualTo("Porträtt")
        assertThat(meta.paper).isEqualTo(PaperColors.Dark)
        assertThat(meta.centerX).isEqualTo(1.0)
    }

    @Test fun layerDeletedOnOneDeviceComesBackWithNewStrokes() {
        a.put(stroke(1), stroke(2, layerB), layers = listOf(layerA, layerB), now = 100)
        fork()
        a.put(deleted = listOf(2), layers = listOf(layerA), now = 200)   // a deletes layer B and its stroke
        b.put(stroke(5, layerB), now = 300)                               // b draws on B after that
        a.mergeFrom(b.file)
        val merged = a.read()
        assertThat(merged.layers.map { it.id }).containsExactly(layerA.id, layerB.id).inOrder()
        assertThat(merged.strokes.map { it.id }).containsExactly(1L, 5L)
    }

    @Test fun damagedRemoteCopyLeavesTheLocalFileAlone() {
        a.put(stroke(1), layers = listOf(layerA), now = 100)
        b.file.writeBytes(ByteArray(4096) { 7 })
        assertThrows(Exception::class.java) { a.mergeFrom(b.file) }
        assertThat(a.read().strokes.map { it.id }).containsExactly(1L)
    }
}
