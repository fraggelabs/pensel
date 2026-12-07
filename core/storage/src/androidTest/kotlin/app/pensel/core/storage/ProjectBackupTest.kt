package app.pensel.core.storage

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
import app.pensel.core.model.PaperColors
import app.pensel.core.model.StrokeRecord
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ProjectBackupTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var root: File
    private lateinit var tempDir: File
    private lateinit var scope: CoroutineScope
    private lateinit var storage: ProjectStorage

    private val layerA = LayerRecord(LayerId("a"), 1, "Skiss", visible = true, opacity = 1f)

    @Before fun setUp() {
        val suffix = UUID.randomUUID().toString()
        root = File(context.cacheDir, "backup-test-root-$suffix")
        tempDir = File(context.cacheDir, "backup-test-out-$suffix").apply { mkdirs() }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        storage = ProjectStorage(context, scope, root, indexName = null)
    }

    @After fun tearDown() {
        scope.cancel()
        root.deleteRecursively()
        tempDir.deleteRecursively()
    }

    private fun stroke(id: Long) = StrokeRecord(
        id = id, layerId = layerA.id, originX = id * 5.0, originY = id * -3.0,
        transform = Affine2D.Identity,
        spec = BrushSpec(BrushKind.InkPen, size = 4f, argb = 0xFF112233.toInt(), smoothing = 0.25f, pressureEnabled = true),
        epsilon = 0.1f, inputs = byteArrayOf(id.toByte(), 7, 8, 9),
    )

    @Test fun exportAndImportSingleDocumentPreservesContent() = runBlocking<Unit> {
        val id = storage.create("Landskap")
        val customPaper = 0xFFF0EDE5.toInt()
        storage.save(id) {
            DocumentChanges(
                upserts = listOf(stroke(1), stroke(2)),
                layers = listOf(layerA),
                meta = DocumentMeta(
                    name = "Landskap",
                    centerX = 10.0,
                    centerY = 20.0,
                    zoom = 1.5,
                    rotation = 0.0,
                    background = CanvasBackground.Grid,
                    paper = customPaper,
                    activeLayer = layerA.id,
                ),
                strokeCount = 2,
                layerCount = 1,
            )
        }.await()

        val exported = File(tempDir, "landskap.pensel")
        assertThat(storage.exportDocument(id, exported)).isTrue()
        assertThat(exported.exists()).isTrue()

        val imported = storage.importDocument(exported, fallbackName = "Fallback")
        assertThat(imported.id).isNotEqualTo(id)
        assertThat(imported.name).isEqualTo("Landskap")
        assertThat(imported.objectCount).isEqualTo(2)
        assertThat(imported.layerCount).isEqualTo(1)

        val loaded = storage.load(imported.id)
        assertThat(loaded.meta?.paper).isEqualTo(customPaper)
        assertThat(loaded.layers).containsExactly(layerA)
        assertThat(loaded.strokes.map { it.id }).containsExactly(1L, 2L)
    }

    @Test fun importRejectsNonPenselFileWithoutAffectingGallery() = runBlocking<Unit> {
        storage.create("Befintlig")
        val bogus = File(tempDir, "not-a-drawing.pensel").apply { writeText("hello world") }

        assertThrows(IOException::class.java) {
            runBlocking { storage.importDocument(bogus, fallbackName = "Bogus") }
        }
        assertThat(storage.projects.first()).hasSize(1)
    }

    @Test fun exportAndImportBackupZipRestoresAllDrawingsAndThumbnails() = runBlocking<Unit> {
        val first = storage.create("Ett")
        val second = storage.create("Två")
        storage.save(first) {
            DocumentChanges(upserts = listOf(stroke(1)), layers = listOf(layerA), strokeCount = 1, layerCount = 1)
        }.await()
        storage.saveThumbnail(first, byteArrayOf(1, 2, 3, 4)).await()

        val zip = File(tempDir, "pensel-backup.zip")
        assertThat(storage.exportBackupZip(zip)).isEqualTo(2)
        assertThat(zip.exists()).isTrue()

        val importedCount = storage.importBackupZip(zip)
        assertThat(importedCount).isEqualTo(2)

        val all = storage.projects.first()
        // Existing two drawings stay intact alongside the two imported copies.
        assertThat(all).hasSize(4)
        assertThat(all.map { it.name }).containsAtLeast("Ett", "Två")
        assertThat(all.count { it.thumbnailPath != null }).isEqualTo(2)
    }
}
