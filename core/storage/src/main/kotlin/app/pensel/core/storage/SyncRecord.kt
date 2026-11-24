package app.pensel.core.storage

import app.pensel.core.model.ProjectId

/**
 * Sync state of one drawing on this device (decision 0010 D5).
 *
 * - [changed]: local time of the last change that syncs (strokes, layers, name, paper).
 * - [syncedChange]: what [changed] was when this device last uploaded or merged; different means "upload".
 * - [remoteId] / [remoteVersion]: the Drive file and the version this device last saw.
 * - [deletedAt]: the drawing was deleted here; the delete still has to reach (or has reached) the remote copy.
 */
data class SyncRecord(
    val id: ProjectId,
    val changed: Long,
    val syncedChange: Long = -1,
    val remoteId: String? = null,
    val remoteVersion: Long = -1,
    val deletedAt: Long? = null,
) {
    /** Has changes (or a delete) this device has not uploaded yet. */
    val pending: Boolean get() = changed != syncedChange
}
