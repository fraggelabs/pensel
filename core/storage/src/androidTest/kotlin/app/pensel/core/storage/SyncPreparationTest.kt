package app.pensel.core.storage

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.pensel.core.model.Affine2D
import app.pensel.core.model.BrushKind
import app.pensel.core.model.BrushSpec
import app.pensel.core.model.DocumentChanges
import app.pensel.core.model.LayerId
import app.pensel.core.model.LayerRecord
import app.pensel.core.model.LoadOutcome
import app.pensel.core.model.StrokeRecord
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** File format version 2: modification times and tombstones (sync preparation), and upgrading version 1 files. */
@RunWith(AndroidJUnit4::class)
class SyncPreparationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dir: File
    private lateinit var file: File

    private val layerA = LayerRecord(LayerId("a"), 1, null, true, 1f)
    private val layerB = LayerRecord(LayerId("b"), 2, "B", true, 1f)

    @Before fun setUp() {
        dir = File(context.cacheDir, "sync-test-${UUID.randomUUID()}").apply { mkdirs() }
        file = File(dir, "document.pensel")
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    private fun stroke(id: Long) = StrokeRecord(
        id, layerA.id, 0.0, 0.0, Affine2D.Identity,
        BrushSpec(BrushKind.InkPen, 2f, 0xFF000000.toInt(), 0.3f, true), 0.1f, byteArrayOf(1, 2, 3),
    )

    private fun changes(upserts: List<StrokeRecord> = emptyList(), deleted: List<Long> = emptyList(), layers: List<LayerRecord>? = null, full: Boolean = false) =
        DocumentChanges(upserts, deleted, layers, null, full)

    private fun <T> query(sql: String, read: (android.database.Cursor) -> T): List<T> =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(read(c)) } }
        }

    private fun modified() = query("SELECT id, modified FROM objects ORDER BY id") { it.getLong(0) to it.getLong(1) }.toMap()
    private fun layerModified() = query("SELECT id, modified FROM layers") { it.getString(0) to it.getLong(1) }.toMap()
    private fun tombstones() = query("SELECT key, deleted_at FROM tombstones") { it.getString(0) to it.getLong(1) }.toMap()

    @Test fun objectsCarryTheirModificationTime() {
        val doc = DocumentFile(file)
        doc.write(changes(listOf(stroke(1), stroke(2)), layers = listOf(layerA)), now = 100)
        doc.write(changes(listOf(stroke(2))), now = 200)
        assertThat(modified()).containsExactly(1L, 100L, 2L, 200L)
    }

    @Test fun deletesLeaveTombstonesAndUndoRemovesThem() {
        val doc = DocumentFile(file)
        doc.write(changes(listOf(stroke(1), stroke(2)), layers = listOf(layerA)), now = 100)
        doc.write(changes(deleted = listOf(2)), now = 300)
        assertThat(tombstones()).containsExactly("o:2", 300L)
        // Undo brings the stroke back: it exists again and is no longer marked deleted.
        doc.write(changes(listOf(stroke(2))), now = 400)
        assertThat(tombstones()).isEmpty()
        assertThat(modified()[2L]).isEqualTo(400L)
    }

    @Test fun fullRewriteTombstonesWhatIsGone() {
        val doc = DocumentFile(file)
        doc.write(changes(listOf(stroke(1), stroke(2), stroke(3)), layers = listOf(layerA)), now = 100)
        doc.write(changes(listOf(stroke(1)), layers = listOf(layerA), full = true), now = 500)
        assertThat(tombstones()).containsExactly("o:2", 500L, "o:3", 500L)
    }

    @Test fun onlyChangedLayersGetANewTime() {
        val doc = DocumentFile(file)
        doc.write(changes(layers = listOf(layerA, layerB)), now = 100)
        doc.write(changes(layers = listOf(layerA, layerB.copy(visible = false))), now = 200)
        assertThat(layerModified()).containsExactly("a", 100L, "b", 200L)
        // Removing a layer leaves a tombstone; bringing it back (undo) removes it.
        doc.write(changes(layers = listOf(layerA)), now = 300)
        assertThat(tombstones()).containsExactly("l:b", 300L)
        doc.write(changes(layers = listOf(layerA, layerB)), now = 400)
        assertThat(tombstones()).isEmpty()
    }

    @Test fun reorderingLayersCountsAsAChange() {
        val doc = DocumentFile(file)
        doc.write(changes(layers = listOf(layerA, layerB)), now = 100)
        doc.write(changes(layers = listOf(layerB, layerA)), now = 200)
        assertThat(layerModified()).containsExactly("a", 200L, "b", 200L)
    }

    @Test fun version1FilesAreUpgradedAndKeepTheirContent() {
        // A file exactly as phase 6 wrote it (format version 1).
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
            db.execSQL(
                "CREATE TABLE layers (id TEXT PRIMARY KEY NOT NULL, position INTEGER NOT NULL, number INTEGER NOT NULL, name TEXT, " +
                    "visible INTEGER NOT NULL, opacity REAL NOT NULL, blend_mode INTEGER NOT NULL DEFAULT 0, locked INTEGER NOT NULL DEFAULT 0)",
            )
            db.execSQL(
                "CREATE TABLE objects (id INTEGER PRIMARY KEY NOT NULL, layer_id TEXT NOT NULL, kind INTEGER NOT NULL DEFAULT 0, group_id INTEGER, " +
                    "origin_x REAL NOT NULL, origin_y REAL NOT NULL, t_a REAL NOT NULL, t_b REAL NOT NULL, t_c REAL NOT NULL, t_d REAL NOT NULL, " +
                    "t_x REAL NOT NULL, t_y REAL NOT NULL, brush TEXT NOT NULL, epsilon REAL NOT NULL, inputs BLOB NOT NULL)",
            )
            db.execSQL("INSERT INTO meta VALUES ('name', 'Gammal')")
            db.execSQL("INSERT INTO layers (id, position, number, name, visible, opacity) VALUES ('a', 0, 1, NULL, 1, 1.0)")
            db.execSQL(
                "INSERT INTO objects (id, layer_id, origin_x, origin_y, t_a, t_b, t_c, t_d, t_x, t_y, brush, epsilon, inputs) " +
                    "VALUES (7, 'a', 1.5, 2.5, 1, 0, 0, 1, 0, 0, '{\"kind\":\"InkPen\",\"size\":2.0,\"argb\":-16777216,\"smoothing\":0.3,\"pressureEnabled\":true}', 0.1, X'010203')",
            )
            db.version = 1
        }

        val doc = DocumentFile.load(file, File(dir, "document.backup"), now = 1)
        assertThat(doc.outcome).isEqualTo(LoadOutcome.Ok)
        assertThat(doc.meta?.name).isEqualTo("Gammal")
        assertThat(doc.strokes.single().id).isEqualTo(7L)
        assertThat(doc.strokes.single().originX).isEqualTo(1.5)
        assertThat(doc.layers.single().id).isEqualTo(layerA.id)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { assertThat(it.version).isEqualTo(DocumentFile.Version) }
        // Old rows have no known modification time yet (0); new writes stamp theirs.
        assertThat(modified()).containsExactly(7L, 0L)
        DocumentFile(file).write(changes(deleted = listOf(7)), now = 900)
        assertThat(tombstones()).containsExactly("o:7", 900L)
    }
}
