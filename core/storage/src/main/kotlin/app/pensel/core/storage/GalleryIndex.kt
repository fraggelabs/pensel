package app.pensel.core.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.pensel.core.model.ProjectId
import app.pensel.core.model.ProjectSummary

/**
 * The gallery's list of drawings (`gallery.db`): names, dates, counts and thumbnail versions, so the gallery can
 * show hundreds of drawings without opening their files. The project folders are the source of truth for which
 * drawings exist; [ProjectStorage] reconciles the two on start.
 */
internal class GalleryIndex(context: Context, name: String?) : SQLiteOpenHelper(context, name, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE projects (
                id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, created INTEGER NOT NULL, modified INTEGER NOT NULL,
                object_count INTEGER NOT NULL, layer_count INTEGER NOT NULL, thumbnail_version INTEGER NOT NULL)""",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Rows without thumbnail paths (the storage fills those in). */
    fun all(): List<ProjectSummary> =
        readableDatabase.rawQuery("SELECT id, name, created, modified, object_count, layer_count, thumbnail_version FROM projects", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(ProjectSummary(ProjectId(c.getString(0)), c.getString(1), c.getLong(2), c.getLong(3), c.getInt(4), c.getInt(5), thumbnailVersion = c.getLong(6)))
                }
            }
        }

    fun upsert(p: ProjectSummary) {
        writableDatabase.insertWithOnConflict("projects", null, ContentValues().apply {
            put("id", p.id.value); put("name", p.name); put("created", p.createdAtMillis); put("modified", p.modifiedAtMillis)
            put("object_count", p.objectCount); put("layer_count", p.layerCount); put("thumbnail_version", p.thumbnailVersion)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun delete(id: ProjectId) {
        writableDatabase.delete("projects", "id = ?", arrayOf(id.value))
    }
}
