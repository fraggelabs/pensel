package app.pensel.core.storage

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.pensel.core.model.Affine2D
import app.pensel.core.model.BrushKind
import app.pensel.core.model.BrushSpec
import app.pensel.core.model.CanvasBackground
import app.pensel.core.model.DocumentChanges
import app.pensel.core.model.DocumentMeta
import app.pensel.core.model.LayerId
import app.pensel.core.model.LayerRecord
import app.pensel.core.model.LoadOutcome
import app.pensel.core.model.ProjectId
import app.pensel.core.model.StrokeRecord
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ProjectStorageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var root: File
    private lateinit var scope: CoroutineScope
    private lateinit var storage: ProjectStorage

    private val layerA = LayerRecord(LayerId("a"), 1, null, visible = true, opacity = 1f)
    private val layerB = LayerRecord(LayerId("b"), 2, "Färg", visible = false, opacity = 0.5f)

    @Before fun setUp() {
        root = File(context.cacheDir, "storage-test-${UUID.randomUUID()}")
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        storage = newStorage()
    }

    @After fun tearDown() {
        scope.cancel()
        root.deleteRecursively()
    }

    /** In-memory gallery index (null name), so each test – and each "app start" – starts from the folders. */
    private fun newStorage() = ProjectStorage(context, scope, root, indexName = null)

    private fun stroke(id: Long, layer: LayerId = layerA.id, x: Double = id * 10.0) = StrokeRecord(
        id = id, layerId = layer, originX = x, originY = -x,
        transform = Affine2D(a = 2.0, b = 0.5, c = -0.5, d = 2.0),
        spec = BrushSpec(BrushKind.Pencil, size = 3f, argb = 0xFF102030.toInt(), smoothing = 0.2f, pressureEnabled = true),
        epsilon = 0.1f, inputs = byteArrayOf(id.toByte(), 1, 2, 3),
    )

    private fun changes(
        upserts: List<StrokeRecord> = emptyList(),
        deleted: List<Long> = emptyList(),
        layers: List<LayerRecord>? = null,
        meta: DocumentMeta? = null,
        full: Boolean = false,
    ) = DocumentChanges(upserts, deleted, layers, meta, full, strokeCount = upserts.size, layerCount = layers?.size ?: 1)

    private fun dir(id: ProjectId) = File(root, id.value)

    @Test fun savedDrawingLoadsBack() = runBlocking<Unit> {
        val id = storage.create("Skiss 1")
        val meta = DocumentMeta(centerX = 12.5, centerY = -3.0, zoom = 2.0, rotation = 0.3, background = CanvasBackground.Grid, activeLayer = layerB.id)
        storage.save(id) { changes(listOf(stroke(1), stroke(2, layerB.id)), layers = listOf(layerA, layerB), meta = meta) }.await()

        val doc = storage.load(id)
        assertThat(doc.outcome).isEqualTo(LoadOutcome.Ok)
        assertThat(doc.layers).containsExactly(layerA, layerB).inOrder()
        assertThat(doc.strokes.map { it.id }).containsExactly(1L, 2L).inOrder()
        val s = doc.strokes[1]
        assertThat(s.layerId).isEqualTo(layerB.id)
        assertThat(s.originX).isEqualTo(20.0)
        assertThat(s.transform).isEqualTo(Affine2D(a = 2.0, b = 0.5, c = -0.5, d = 2.0))
        assertThat(s.spec).isEqualTo(stroke(2).spec)
        assertThat(s.epsilon).isEqualTo(0.1f)
        assertThat(s.inputs.toList()).containsExactly(2.toByte(), 1.toByte(), 2.toByte(), 3.toByte()).inOrder()
        // The name written at creation survives; camera and settings come back.
        assertThat(doc.meta).isEqualTo(meta.copy(name = "Skiss 1"))
        val row = storage.projects.first().single()
        assertThat(row.objectCount).isEqualTo(2)
        assertThat(row.layerCount).isEqualTo(2)
    }

    @Test fun savesAreIncremental() = runBlocking<Unit> {
        val id = storage.create("A")
        storage.save(id) { changes(listOf(stroke(1), stroke(2), stroke(3)), layers = listOf(layerA)) }
        storage.save(id) { changes(listOf(stroke(2, x = 99.0)), deleted = listOf(3)) }.await()
        val doc = storage.load(id)
        assertThat(doc.strokes.map { it.id }).containsExactly(1L, 2L).inOrder()
        assertThat(doc.strokes[1].originX).isEqualTo(99.0)
        // Layers were not part of the second save, so they are untouched.
        assertThat(doc.layers).containsExactly(layerA)
    }

    @Test fun fullRewriteReplacesAllStrokes() = runBlocking<Unit> {
        val id = storage.create("A")
        storage.save(id) { changes(listOf(stroke(1), stroke(2)), layers = listOf(layerA)) }
        storage.save(id) { changes(listOf(stroke(5)), layers = listOf(layerA), full = true) }.await()
        assertThat(storage.load(id).strokes.map { it.id }).containsExactly(5L)
    }

    @Test fun cameraOnlySaveDoesNotTouchModifiedTime() = runBlocking<Unit> {
        val id = storage.create("A")
        storage.save(id) { changes(listOf(stroke(1)), layers = listOf(layerA)) }.await()
        val before = storage.projects.first().single().modifiedAtMillis
        Thread.sleep(5)
        storage.save(id) { changes(meta = DocumentMeta(zoom = 3.0)) }.await()
        assertThat(storage.projects.first().single().modifiedAtMillis).isEqualTo(before)
        assertThat(storage.load(id).meta?.zoom).isEqualTo(3.0)
    }

    @Test fun damagedFileFallsBackToBackupAndIsKept() = runBlocking<Unit> {
        val id = storage.create("A")
        storage.save(id) { changes(listOf(stroke(1), stroke(2)), layers = listOf(layerA)) }
        storage.backup(id).await()
        storage.save(id) { changes(listOf(stroke(3))) }.await()
        val main = File(dir(id), ProjectStorage.DocumentName)
        main.writeBytes(ByteArray(8192) { (it * 31).toByte() })
        File(main.path + "-wal").delete()

        val doc = storage.load(id)
        assertThat(doc.outcome).isEqualTo(LoadOutcome.RestoredFromBackup)
        // The backup was taken before stroke 3.
        assertThat(doc.strokes.map { it.id }).containsExactly(1L, 2L).inOrder()
        assertThat(dir(id).list()!!.filter { it.startsWith("document.damaged-") }).isNotEmpty()
        // The restored file works for further saves.
        storage.save(id) { changes(listOf(stroke(4))) }.await()
        assertThat(storage.load(id).strokes.map { it.id }).containsExactly(1L, 2L, 4L).inOrder()
    }

    @Test fun damagedFileWithoutBackupIsUnreadableButKept() = runBlocking<Unit> {
        val id = storage.create("A")
        storage.save(id) { changes(listOf(stroke(1)), layers = listOf(layerA)) }.await()
        val main = File(dir(id), ProjectStorage.DocumentName)
        val garbage = ByteArray(4096) { 7 }
        main.writeBytes(garbage)
        File(main.path + "-wal").delete()

        val doc = storage.load(id)
        assertThat(doc.outcome).isEqualTo(LoadOutcome.Unreadable)
        assertThat(doc.strokes).isEmpty()
        val kept = dir(id).listFiles()!!.single { it.name.startsWith("document.damaged-") && it.name.endsWith(".pensel") }
        assertThat(kept.readBytes()).isEqualTo(garbage)
    }

    @Test fun fileFromNewerVersionIsNeverOverwritten() = runBlocking<Unit> {
        val id = storage.create("A")
        storage.save(id) { changes(listOf(stroke(1)), layers = listOf(layerA)) }.await()
        val main = File(dir(id), ProjectStorage.DocumentName)
        SQLiteDatabase.openDatabase(main.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = 99 }

        assertThat(storage.load(id).outcome).isEqualTo(LoadOutcome.Unreadable)
        val kept = dir(id).listFiles()!!.single { it.name.startsWith("document.damaged-") && it.name.endsWith(".pensel") }
        SQLiteDatabase.openDatabase(kept.path, null, SQLiteDatabase.OPEN_READONLY).use { assertThat(it.version).isEqualTo(99) }
    }

    @Test fun deletedDrawingIsNotRecreatedByALateSave() = runBlocking<Unit> {
        val id = storage.create("A")
        storage.delete(id)
        storage.save(id) { changes(listOf(stroke(1)), layers = listOf(layerA)) }.await()
        storage.saveThumbnail(id, byteArrayOf(1, 2, 3)).await()
        assertThat(dir(id).exists()).isFalse()
        assertThat(storage.projects.first()).isEmpty()
    }

    @Test fun duplicateCopiesTheDrawing() = runBlocking<Unit> {
        val id = storage.create("Original")
        storage.save(id) { changes(listOf(stroke(1), stroke(2)), layers = listOf(layerA)) }
        storage.saveThumbnail(id, byteArrayOf(9, 9)).await()
        val copy = storage.duplicate(id, "Original (kopia)")

        assertThat(storage.load(copy).strokes.map { it.id }).containsExactly(1L, 2L).inOrder()
        assertThat(storage.load(copy).meta?.name).isEqualTo("Original (kopia)")
        val row = storage.get(copy)!!
        assertThat(row.name).isEqualTo("Original (kopia)")
        assertThat(row.objectCount).isEqualTo(2)
        assertThat(File(row.thumbnailPath!!).readBytes()).isEqualTo(byteArrayOf(9, 9))
        // Independent: changing the copy leaves the original alone.
        storage.save(copy) { changes(deleted = listOf(1)) }.await()
        assertThat(storage.load(id).strokes).hasSize(2)
    }

    @Test fun lostIndexIsRebuiltFromFolders() = runBlocking<Unit> {
        val id = storage.create("Hittad")
        storage.save(id) { changes(listOf(stroke(1), stroke(2), stroke(3)), layers = listOf(layerA, layerB)) }.await()
        // A new storage with an empty index over the same folders, like an app start after losing gallery.db.
        val restarted = newStorage()
        val row = restarted.projects.first().single()
        assertThat(row.id).isEqualTo(id)
        assertThat(row.name).isEqualTo("Hittad")
        assertThat(row.objectCount).isEqualTo(3)
        assertThat(row.layerCount).isEqualTo(2)
    }

    @Test fun thumbnailsAreVersioned() = runBlocking<Unit> {
        val id = storage.create("A")
        assertThat(storage.get(id)!!.thumbnailPath).isNull()
        storage.saveThumbnail(id, byteArrayOf(1)).await()
        storage.saveThumbnail(id, byteArrayOf(2)).await()
        val row = storage.get(id)!!
        assertThat(row.thumbnailVersion).isEqualTo(2)
        assertThat(File(row.thumbnailPath!!).readBytes()).isEqualTo(byteArrayOf(2))
        storage.saveThumbnail(id, null).await()
        assertThat(storage.get(id)!!.thumbnailPath).isNull()
    }

    @Test fun renameUpdatesIndexAndFile() = runBlocking<Unit> {
        val id = storage.create("A")
        storage.rename(id, "B")
        assertThat(storage.get(id)!!.name).isEqualTo("B")
        assertThat(storage.load(id).meta?.name).isEqualTo("B")
    }

    @Test fun manyStrokesSaveAndLoad() = runBlocking<Unit> {
        val id = storage.create("Stor")
        val strokes = (1L..5_000L).map { i ->
            val s = stroke(i)
            StrokeRecord(s.id, s.layerId, s.originX, s.originY, s.transform, s.spec, s.epsilon, ByteArray(600) { b -> (b + i).toByte() })
        }
        val t0 = System.nanoTime()
        storage.save(id) { changes(strokes, layers = listOf(layerA)) }.await()
        val t1 = System.nanoTime()
        val doc = storage.load(id)
        val t2 = System.nanoTime()
        assertThat(doc.strokes).hasSize(5_000)
        assertThat(doc.strokes.last().inputs[599]).isEqualTo((599 + 5_000).toByte())
        android.util.Log.i("PenselStorageTest", "5000 strokes: save %.0f ms, load %.0f ms".format((t1 - t0) / 1e6, (t2 - t1) / 1e6))
    }
}
