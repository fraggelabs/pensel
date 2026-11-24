package app.pensel.core.storage

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import app.pensel.core.model.SyncMerge
import app.pensel.core.model.SyncMerge.LayerPrefix
import app.pensel.core.model.SyncMerge.MetaPrefix
import app.pensel.core.model.SyncMerge.ObjectPrefix
import java.io.File

/** What a merge did: [localChanged] – the local file took something from the remote one; [remoteOutdated] – upload. */
class MergeResult(val localChanged: Boolean, val remoteOutdated: Boolean)

private const val ObjectColumns =
    "id, layer_id, kind, group_id, origin_x, origin_y, t_a, t_b, t_c, t_d, t_x, t_y, brush, epsilon, inputs, modified"
private const val LayerColumns = "id, position, number, name, visible, opacity, blend_mode, locked, modified"

/**
 * Merges [remote] (another device's copy of this drawing, e.g. downloaded from Drive) into this file, object by
 * object (decision 0010 D4). The rows are copied inside SQLite, in one transaction, so nothing is decoded and a
 * failure leaves the local file as it was. [remote] is checked and upgraded to this app's format first.
 */
internal fun DocumentFile.mergeFrom(remote: File): MergeResult {
    DocumentFile(remote).use { db ->
        db.rawQuery("PRAGMA quick_check", null).use { c ->
            if (!c.moveToFirst() || c.getString(0) != "ok") throw SQLiteException("remote copy $remote is damaged")
        }
    }
    return use { db ->
        db.execSQL("ATTACH DATABASE ? AS r", arrayOf(remote.path))
        try {
            merge(db)
        } finally {
            db.execSQL("DETACH DATABASE r")
        }
    }
}

private fun merge(db: SQLiteDatabase): MergeResult {
    db.beginTransaction()
    try {
        val local = readSide(db, "main")
        val remote = readSide(db, "r")
        val plan = SyncMerge.plan(local, remote) { key -> compareContent(db, key) }

        db.compileStatement("DELETE FROM main.tombstones WHERE key = ?").use { untomb ->
            for (k in plan.takeRemote) {
                when {
                    k.startsWith(ObjectPrefix) -> db.execSQL(
                        "INSERT OR REPLACE INTO main.objects ($ObjectColumns) SELECT $ObjectColumns FROM r.objects WHERE id = ?",
                        arrayOf(k.removePrefix(ObjectPrefix).toLong()),
                    )
                    k.startsWith(LayerPrefix) -> db.execSQL(
                        "INSERT OR REPLACE INTO main.layers ($LayerColumns) SELECT $LayerColumns FROM r.layers WHERE id = ?",
                        arrayOf(k.removePrefix(LayerPrefix)),
                    )
                    k.startsWith(MetaPrefix) -> {
                        val key = k.removePrefix(MetaPrefix)
                        for (m in listOf(key, DocumentFile.modifiedKey(key))) {
                            db.execSQL("INSERT OR REPLACE INTO main.meta (key, value) SELECT key, value FROM r.meta WHERE key = ?", arrayOf(m))
                        }
                    }
                }
                untomb.bindString(1, k); untomb.executeUpdateDelete()
            }
        }
        db.compileStatement("INSERT OR REPLACE INTO main.tombstones (key, deleted_at) VALUES (?, ?)").use { tomb ->
            for ((k, time) in plan.deleteLocal) {
                when {
                    k.startsWith(ObjectPrefix) -> db.execSQL("DELETE FROM main.objects WHERE id = ?", arrayOf(k.removePrefix(ObjectPrefix).toLong()))
                    k.startsWith(LayerPrefix) -> db.execSQL("DELETE FROM main.layers WHERE id = ?", arrayOf(k.removePrefix(LayerPrefix)))
                }
                tomb.bindString(1, k); tomb.bindLong(2, time); tomb.executeInsert()
            }
            for ((k, time) in plan.adoptTombstones) {
                tomb.bindString(1, k); tomb.bindLong(2, time); tomb.executeInsert()
            }
        }
        // Positions follow the merged order (layers copied from the other file brought their own positions).
        val order = plan.layerOrder ?: local.layerOrder
        db.compileStatement("UPDATE main.layers SET position = ? WHERE id = ?").use { st ->
            order.forEachIndexed { i, k -> st.bindLong(1, i.toLong()); st.bindString(2, k.removePrefix(LayerPrefix)); st.executeUpdateDelete() }
        }
        // The active layer is per device; if it is gone, the drawing opens on its top layer.
        db.execSQL("DELETE FROM main.meta WHERE key = 'active_layer' AND value NOT IN (SELECT id FROM main.layers)")

        db.setTransactionSuccessful()
        return MergeResult(plan.localChanged, plan.remoteOutdated)
    } finally {
        db.endTransaction()
    }
}

private fun readSide(db: SQLiteDatabase, schema: String): SyncMerge.Side {
    val rows = ArrayList<SyncMerge.Row>()
    db.rawQuery("SELECT id, modified, layer_id FROM $schema.objects", null).use { c ->
        while (c.moveToNext()) rows += SyncMerge.Row(ObjectPrefix + c.getLong(0), c.getLong(1), LayerPrefix + c.getString(2))
    }
    db.rawQuery("SELECT id, modified, position FROM $schema.layers", null).use { c ->
        while (c.moveToNext()) rows += SyncMerge.Row(LayerPrefix + c.getString(0), c.getLong(1), position = c.getInt(2))
    }
    val meta = HashMap<String, String>()
    db.rawQuery("SELECT key, value FROM $schema.meta", null).use { c -> while (c.moveToNext()) meta[c.getString(0)] = c.getString(1) }
    for (key in DocumentFile.SyncedMeta) {
        if (key !in meta) continue
        rows += SyncMerge.Row(MetaPrefix + key, meta[DocumentFile.modifiedKey(key)]?.toLongOrNull() ?: 0L)
    }
    val tombstones = HashMap<String, Long>()
    db.rawQuery("SELECT key, deleted_at FROM $schema.tombstones", null).use { c -> while (c.moveToNext()) tombstones[c.getString(0)] = c.getLong(1) }
    return SyncMerge.Side(rows, tombstones)
}

/** Same modification time on both sides: compare the stored content, so both devices keep the same row. */
private fun compareContent(db: SQLiteDatabase, key: String): Int {
    fun content(schema: String): ByteArray? = when {
        key.startsWith(ObjectPrefix) -> row(db, "SELECT $ObjectColumns FROM $schema.objects WHERE id = ?", key.removePrefix(ObjectPrefix))
        key.startsWith(LayerPrefix) -> row(db, "SELECT number, name, visible, opacity FROM $schema.layers WHERE id = ?", key.removePrefix(LayerPrefix))
        else -> row(db, "SELECT value FROM $schema.meta WHERE key = ?", key.removePrefix(MetaPrefix))
    }
    val l = content("main") ?: return 1
    val r = content("r") ?: return -1
    return java.util.Arrays.compareUnsigned(r, l)
}

private fun row(db: SQLiteDatabase, sql: String, arg: String): ByteArray? = db.rawQuery(sql, arrayOf(arg)).use { c ->
    if (!c.moveToFirst()) return null
    val out = java.io.ByteArrayOutputStream()
    for (i in 0 until c.columnCount) {
        when (c.getType(i)) {
            android.database.Cursor.FIELD_TYPE_BLOB -> out.write(c.getBlob(i))
            android.database.Cursor.FIELD_TYPE_NULL -> out.write(0)
            else -> out.write(c.getString(i).toByteArray())
        }
        out.write(0x1F)
    }
    out.toByteArray()
}
