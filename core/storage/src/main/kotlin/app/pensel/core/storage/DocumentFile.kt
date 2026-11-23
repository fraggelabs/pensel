package app.pensel.core.storage

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import app.pensel.core.model.Affine2D
import app.pensel.core.model.BrushSpecJson
import app.pensel.core.model.CanvasBackground
import app.pensel.core.model.DocumentChanges
import app.pensel.core.model.DocumentMeta
import app.pensel.core.model.LayerId
import app.pensel.core.model.LayerRecord
import app.pensel.core.model.LoadOutcome
import app.pensel.core.model.StoredDocument
import app.pensel.core.model.StrokeRecord
import java.io.File
import java.io.IOException

/**
 * One drawing's file: a small SQLite database (plan §2.9).
 *
 * - `meta(key, value)`: name, camera, background, active layer – key/value, so new settings need no migration.
 * - `layers`: one row per layer with its position; `blend_mode` and `locked` are reserved for later versions.
 * - `objects`: one row per stroke: placement, brush (JSON), Ink epsilon and the encoded pen input. `kind` and
 *   `group_id` are reserved for other object types and groups.
 *
 * Saves are transactions that touch only the changed rows, so a large drawing is never rewritten as a whole, and a
 * crash mid-save leaves the previous state (SQLite's journal rolls the transaction back).
 *
 * The schema version is SQLite's `user_version`. A file from a newer app version is treated as unreadable and kept
 * as it is – never overwritten.
 */
internal class DocumentFile(val file: File) {

    /** Opens (creating if needed) and upgrades the file. Throws [SQLiteException] if it is damaged. */
    fun open(): SQLiteDatabase {
        file.parentFile?.mkdirs()
        val params = SQLiteDatabase.OpenParams.Builder()
            .addOpenFlags(SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING)
            // The default handler DELETES a corrupt database. Recovery is ours: keep the file, use the backup.
            .setErrorHandler { Log.w(Tag, "corruption reported for $file") }
            .build()
        val db = SQLiteDatabase.openDatabase(file, params)
        try {
            migrate(db)
        } catch (e: Throwable) {
            db.close()
            throw e
        }
        return db
    }

    inline fun <T> use(block: (SQLiteDatabase) -> T): T {
        val db = open()
        try {
            return block(db)
        } finally {
            db.close()
        }
    }

    private fun migrate(db: SQLiteDatabase) {
        val version = db.version
        if (version > Version) throw SQLiteException("$file has format $version, newer than this app's $Version")
        if (version == Version) return
        db.beginTransaction()
        try {
            if (version < 1) {
                db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
                db.execSQL(
                    """CREATE TABLE layers (
                        id TEXT PRIMARY KEY NOT NULL, position INTEGER NOT NULL, number INTEGER NOT NULL, name TEXT,
                        visible INTEGER NOT NULL, opacity REAL NOT NULL,
                        blend_mode INTEGER NOT NULL DEFAULT 0, locked INTEGER NOT NULL DEFAULT 0)""",
                )
                db.execSQL(
                    """CREATE TABLE objects (
                        id INTEGER PRIMARY KEY NOT NULL, layer_id TEXT NOT NULL,
                        kind INTEGER NOT NULL DEFAULT 0, group_id INTEGER,
                        origin_x REAL NOT NULL, origin_y REAL NOT NULL,
                        t_a REAL NOT NULL, t_b REAL NOT NULL, t_c REAL NOT NULL, t_d REAL NOT NULL,
                        t_x REAL NOT NULL, t_y REAL NOT NULL,
                        brush TEXT NOT NULL, epsilon REAL NOT NULL, inputs BLOB NOT NULL)""",
                )
            }
            db.version = Version
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ------------------------------------------------------------------------------------------------ read

    /** Reads the whole drawing. Throws if the file fails SQLite's integrity check or cannot be parsed. */
    fun read(): StoredDocument = use { db ->
        db.rawQuery("PRAGMA quick_check", null).use { c ->
            val result = if (c.moveToFirst()) c.getString(0) else null
            if (result != "ok") throw SQLiteException("integrity check failed for $file: $result")
        }
        StoredDocument(readMeta(db), readLayers(db), readStrokes(db))
    }

    private fun readMeta(db: SQLiteDatabase): DocumentMeta? {
        val map = HashMap<String, String>()
        db.rawQuery("SELECT key, value FROM meta", null).use { c -> while (c.moveToNext()) map[c.getString(0)] = c.getString(1) }
        if (map.isEmpty()) return null
        val camera = map[KeyCamera]?.split(';')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 4 }
        return DocumentMeta(
            name = map[KeyName],
            centerX = camera?.get(0) ?: 0.0,
            centerY = camera?.get(1) ?: 0.0,
            zoom = camera?.get(2) ?: 1.0,
            rotation = camera?.get(3) ?: 0.0,
            background = map[KeyBackground]?.let { name -> CanvasBackground.entries.firstOrNull { it.name == name } } ?: CanvasBackground.Dots,
            activeLayer = map[KeyActiveLayer]?.let(::LayerId),
        )
    }

    private fun readLayers(db: SQLiteDatabase): List<LayerRecord> =
        db.rawQuery("SELECT id, number, name, visible, opacity FROM layers ORDER BY position", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(LayerRecord(LayerId(c.getString(0)), c.getInt(1), if (c.isNull(2)) null else c.getString(2), c.getInt(3) != 0, c.getFloat(4)))
                }
            }
        }

    private fun readStrokes(db: SQLiteDatabase): List<StrokeRecord> =
        db.rawQuery(
            "SELECT id, layer_id, origin_x, origin_y, t_a, t_b, t_c, t_d, t_x, t_y, brush, epsilon, inputs FROM objects WHERE kind = 0 ORDER BY id",
            null,
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        StrokeRecord(
                            id = c.getLong(0),
                            layerId = LayerId(c.getString(1)),
                            originX = c.getDouble(2),
                            originY = c.getDouble(3),
                            transform = Affine2D(c.getDouble(4), c.getDouble(5), c.getDouble(6), c.getDouble(7), c.getDouble(8), c.getDouble(9)),
                            spec = BrushSpecJson.decode(c.getString(10)),
                            epsilon = c.getFloat(11),
                            inputs = c.getBlob(12),
                        ),
                    )
                }
            }
        }

    // ----------------------------------------------------------------------------------------------- write

    fun write(changes: DocumentChanges) = use { db -> write(db, changes) }

    fun write(db: SQLiteDatabase, changes: DocumentChanges) {
        db.beginTransaction()
        try {
            if (changes.fullRewrite) db.execSQL("DELETE FROM objects")
            if (changes.deletedIds.isNotEmpty()) {
                db.compileStatement("DELETE FROM objects WHERE id = ?").use { st ->
                    for (id in changes.deletedIds) { st.bindLong(1, id); st.executeUpdateDelete() }
                }
            }
            if (changes.upserts.isNotEmpty()) {
                db.compileStatement(
                    "INSERT OR REPLACE INTO objects (id, layer_id, kind, origin_x, origin_y, t_a, t_b, t_c, t_d, t_x, t_y, brush, epsilon, inputs) " +
                        "VALUES (?, ?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                ).use { st ->
                    for (s in changes.upserts) {
                        st.clearBindings()
                        st.bindLong(1, s.id)
                        st.bindString(2, s.layerId.value)
                        st.bindDouble(3, s.originX); st.bindDouble(4, s.originY)
                        val t = s.transform
                        st.bindDouble(5, t.a); st.bindDouble(6, t.b); st.bindDouble(7, t.c); st.bindDouble(8, t.d)
                        st.bindDouble(9, t.tx); st.bindDouble(10, t.ty)
                        st.bindString(11, BrushSpecJson.encode(s.spec))
                        st.bindDouble(12, s.epsilon.toDouble())
                        st.bindBlob(13, s.inputs)
                        st.executeInsert()
                    }
                }
            }
            changes.layers?.let { layers ->
                db.execSQL("DELETE FROM layers")
                db.compileStatement("INSERT INTO layers (id, position, number, name, visible, opacity) VALUES (?, ?, ?, ?, ?, ?)").use { st ->
                    layers.forEachIndexed { i, l ->
                        st.clearBindings()
                        st.bindString(1, l.id.value); st.bindLong(2, i.toLong()); st.bindLong(3, l.number.toLong())
                        if (l.name == null) st.bindNull(4) else st.bindString(4, l.name)
                        st.bindLong(5, if (l.visible) 1 else 0); st.bindDouble(6, l.opacity.toDouble())
                        st.executeInsert()
                    }
                }
            }
            changes.meta?.let { writeMeta(db, it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun writeName(name: String) = use { db -> putMeta(db, KeyName, name) }

    private fun writeMeta(db: SQLiteDatabase, meta: DocumentMeta) {
        meta.name?.let { putMeta(db, KeyName, it) }
        putMeta(db, KeyCamera, "${meta.centerX};${meta.centerY};${meta.zoom};${meta.rotation}")
        putMeta(db, KeyBackground, meta.background.name)
        meta.activeLayer?.let { putMeta(db, KeyActiveLayer, it.value) }
    }

    private fun putMeta(db: SQLiteDatabase, key: String, value: String) {
        db.execSQL("INSERT OR REPLACE INTO meta (key, value) VALUES (?, ?)", arrayOf(key, value))
    }

    /** Folds the write-ahead log into the main file, so the main file alone is a complete copy. */
    fun checkpoint() {
        if (!file.exists()) return
        use { db -> db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() } }
    }

    /** Copies the file (after a checkpoint) to [target], atomically: a half-written copy never replaces a good one. */
    fun copyTo(target: File) {
        checkpoint()
        val tmp = File(target.parentFile, target.name + ".tmp")
        file.copyTo(tmp, overwrite = true)
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IOException("could not move $tmp to $target")
        }
    }

    /** Moves the file and its journal aside (e.g. `document.damaged-1700000000000.pensel`) so nothing overwrites it. */
    fun quarantine(stamp: Long) {
        for (suffix in listOf("", "-wal", "-shm", "-journal")) {
            val f = File(file.path + suffix)
            if (f.exists()) f.renameTo(File(file.parentFile, "document.damaged-$stamp.pensel$suffix"))
        }
    }

    companion object {
        const val Version = 1
        private const val Tag = "PenselStorage"
        private const val KeyName = "name"
        private const val KeyCamera = "camera"
        private const val KeyBackground = "background"
        private const val KeyActiveLayer = "active_layer"

        /** Reads [main], falling back to [backup] if it is damaged (see [LoadOutcome]). */
        fun load(main: File, backup: File, now: Long): StoredDocument {
            if (!main.exists()) return StoredDocument(null, emptyList(), emptyList())
            val doc = DocumentFile(main)
            try {
                return doc.read()
            } catch (e: Exception) {
                Log.e(Tag, "$main is damaged", e)
            }
            doc.quarantine(now)
            if (backup.exists()) {
                try {
                    backup.copyTo(main, overwrite = true)
                    val restored = doc.read()
                    return StoredDocument(restored.meta, restored.layers, restored.strokes, LoadOutcome.RestoredFromBackup)
                } catch (e: Exception) {
                    Log.e(Tag, "backup $backup is damaged too", e)
                    doc.quarantine(now + 1)
                }
            }
            return StoredDocument(null, emptyList(), emptyList(), LoadOutcome.Unreadable)
        }
    }
}
