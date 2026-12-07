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
import app.pensel.core.model.PaperColors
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
 * - Since version 2 (sync preparation): `modified` on objects and layers, and `tombstones` for deleted objects
 *   (`o:<id>`) and layers (`l:<id>`), so two copies of a drawing can be merged object by object.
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
            if (version < 2) {
                // Sync preparation: when each object and layer last changed, and what was deleted, so two copies of
                // a drawing can be merged object by object instead of one overwriting the other.
                db.execSQL("ALTER TABLE objects ADD COLUMN modified INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE layers ADD COLUMN modified INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE tombstones (key TEXT PRIMARY KEY NOT NULL, deleted_at INTEGER NOT NULL)")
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
            paper = map[KeyPaper]?.toLongOrNull(16)?.toInt() ?: PaperColors.Default,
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

    /** Writes [changes] in one transaction; [now] stamps what changed (and what was deleted) for sync. */
    fun write(changes: DocumentChanges, now: Long) = use { db -> write(db, changes, now) }

    fun write(db: SQLiteDatabase, changes: DocumentChanges, now: Long) {
        syncedMetaChanged = false
        db.beginTransaction()
        try {
            val deleted = LinkedHashSet<Long>(changes.deletedIds)
            if (changes.fullRewrite) {
                // Everything stored that is not in the rewrite was deleted.
                val keep = changes.upserts.mapTo(HashSet()) { it.id }
                db.rawQuery("SELECT id FROM objects", null).use { c -> while (c.moveToNext()) c.getLong(0).let { if (it !in keep) deleted += it } }
            }
            if (deleted.isNotEmpty()) {
                db.compileStatement("DELETE FROM objects WHERE id = ?").use { del ->
                    db.compileStatement("INSERT OR REPLACE INTO tombstones (key, deleted_at) VALUES (?, ?)").use { tomb ->
                        for (id in deleted) {
                            del.bindLong(1, id); del.executeUpdateDelete()
                            tomb.bindString(1, objectKey(id)); tomb.bindLong(2, now); tomb.executeInsert()
                        }
                    }
                }
            }
            if (changes.upserts.isNotEmpty()) {
                db.compileStatement(
                    "INSERT OR REPLACE INTO objects (id, layer_id, kind, origin_x, origin_y, t_a, t_b, t_c, t_d, t_x, t_y, brush, epsilon, inputs, modified) " +
                        "VALUES (?, ?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                ).use { st ->
                    // An object brought back (undo of a delete) is no longer deleted.
                    db.compileStatement("DELETE FROM tombstones WHERE key = ?").use { untomb ->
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
                            st.bindLong(14, now)
                            st.executeInsert()
                            untomb.bindString(1, objectKey(s.id)); untomb.executeUpdateDelete()
                        }
                    }
                }
            }
            changes.layers?.let { writeLayers(db, it, now) }
            changes.meta?.let { writeMeta(db, it, now) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Replaces the layer list. Only layers that actually changed (or moved) get a new modification time; removed
     * layers leave a tombstone.
     */
    private fun writeLayers(db: SQLiteDatabase, layers: List<LayerRecord>, now: Long) {
        class Row(val record: LayerRecord, val position: Int, val modified: Long)
        val before = HashMap<String, Row>()
        db.rawQuery("SELECT id, number, name, visible, opacity, position, modified FROM layers", null).use { c ->
            while (c.moveToNext()) {
                val r = LayerRecord(LayerId(c.getString(0)), c.getInt(1), if (c.isNull(2)) null else c.getString(2), c.getInt(3) != 0, c.getFloat(4))
                before[r.id.value] = Row(r, c.getInt(5), c.getLong(6))
            }
        }
        db.execSQL("DELETE FROM layers")
        db.compileStatement("INSERT INTO layers (id, position, number, name, visible, opacity, modified) VALUES (?, ?, ?, ?, ?, ?, ?)").use { st ->
            db.compileStatement("DELETE FROM tombstones WHERE key = ?").use { untomb ->
                layers.forEachIndexed { i, l ->
                    val old = before.remove(l.id.value)
                    val unchanged = old != null && old.record == l && old.position == i
                    st.clearBindings()
                    st.bindString(1, l.id.value); st.bindLong(2, i.toLong()); st.bindLong(3, l.number.toLong())
                    if (l.name == null) st.bindNull(4) else st.bindString(4, l.name)
                    st.bindLong(5, if (l.visible) 1 else 0); st.bindDouble(6, l.opacity.toDouble())
                    st.bindLong(7, if (unchanged) old!!.modified else now)
                    st.executeInsert()
                    untomb.bindString(1, layerKey(l.id.value)); untomb.executeUpdateDelete()
                }
            }
        }
        if (before.isNotEmpty()) {
            db.compileStatement("INSERT OR REPLACE INTO tombstones (key, deleted_at) VALUES (?, ?)").use { tomb ->
                for (id in before.keys) { tomb.bindString(1, layerKey(id)); tomb.bindLong(2, now); tomb.executeInsert() }
            }
        }
    }

    /** Did a synced setting (name, paper) change in the last [write] or [writeName]? */
    var syncedMetaChanged = false
        private set

    fun writeName(name: String, now: Long) = use { db ->
        syncedMetaChanged = false
        putSynced(db, KeyName, name, now)
    }

    private fun writeMeta(db: SQLiteDatabase, meta: DocumentMeta, now: Long) {
        meta.name?.let { putSynced(db, KeyName, it, now) }
        putMeta(db, KeyCamera, "${meta.centerX};${meta.centerY};${meta.zoom};${meta.rotation}")
        putMeta(db, KeyBackground, meta.background.name)
        putSynced(db, KeyPaper, "%08X".format(meta.paper), now)
        meta.activeLayer?.let { putMeta(db, KeyActiveLayer, it.value) }
    }

    /** A setting that syncs between devices: stamped with [now] when its value actually changes (decision 0010). */
    private fun putSynced(db: SQLiteDatabase, key: String, value: String, now: Long) {
        val old = db.rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(key)).use { if (it.moveToFirst()) it.getString(0) else null }
        if (old == value) return
        putMeta(db, key, value)
        putMeta(db, modifiedKey(key), now.toString())
        syncedMetaChanged = true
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
        const val Version = 2
        private const val Tag = "PenselStorage"
        private val SqliteHeader = "SQLite format 3\u0000".encodeToByteArray()
        const val KeyName = "name"
        private const val KeyCamera = "camera"
        private const val KeyBackground = "background"
        private const val KeyActiveLayer = "active_layer"
        const val KeyPaper = "paper"

        /** Settings that sync between devices; the rest of meta (camera, background, active layer) is per device. */
        val SyncedMeta = listOf(KeyName, KeyPaper)
        fun modifiedKey(key: String) = "modified:$key"

        fun objectKey(id: Long) = "o:$id"
        fun layerKey(id: String) = "l:$id"

        /**
         * Verifies that [file] is a valid Pensel SQLite file (header, schema version and required tables) without
         * modifying or creating it. Throws [IOException] if it cannot be imported safely.
         */
        fun validateFile(file: File) {
            if (!file.isFile || file.length() < SqliteHeader.size) throw IOException("Not a Pensel file")
            val header = ByteArray(SqliteHeader.size)
            file.inputStream().use { input ->
                if (input.read(header) != SqliteHeader.size || !header.contentEquals(SqliteHeader)) {
                    throw IOException("Not a Pensel file")
                }
            }
            val db = try {
                SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
            } catch (e: Exception) {
                throw IOException("Could not open Pensel file", e)
            }
            try {
                val v = db.version
                if (v < 1 || v > Version) throw IOException("Unsupported Pensel format version: $v")
                val tables = HashSet<String>()
                db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                    while (c.moveToNext()) tables += c.getString(0)
                }
                if ("meta" !in tables || "layers" !in tables || "objects" !in tables) {
                    throw IOException("Not a Pensel drawing database")
                }
            } finally {
                db.close()
            }
        }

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
