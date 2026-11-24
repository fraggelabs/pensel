package app.pensel.core.sync

import android.util.Log
import app.pensel.core.model.ProjectId
import app.pensel.core.storage.ProjectStorage
import app.pensel.core.storage.SyncRecord
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.IOException

/** What one sync pass did. [failed] drawings are retried on the next pass. */
data class SyncReport(
    val uploaded: Int = 0,
    val downloaded: Int = 0,
    val merged: Int = 0,
    val deleted: Int = 0,
    val skippedOpen: Int = 0,
    val failed: Int = 0,
)

/**
 * One sync pass between the local drawings and the remote folder (decision 0010 D3–D5).
 *
 * Remote layout: `<id>.pensel` (the drawing file) and `<id>.png` (its thumbnail). A drawing deleted on some device
 * keeps its `.pensel` file, emptied, with the `deleted` property set, so the other devices delete theirs.
 *
 * Network and access errors that affect every drawing ([RemoteException.accessDenied], [ConsentRequiredException],
 * no connection) end the pass by throwing; an error with a single drawing is logged, counted and skipped.
 */
class SyncEngine(
    private val storage: ProjectStorage,
    private val remote: RemoteStore,
    private val workDir: File,
) {
    suspend fun run(): SyncReport {
        storage.projects.first() // the index has been read
        workDir.mkdirs()
        val files = remote.list()
        val drawings = HashMap<ProjectId, RemoteFile>()
        val thumbnails = HashMap<ProjectId, RemoteFile>()
        for (f in files) {
            when {
                f.name.endsWith(DrawingSuffix) -> drawings[ProjectId(f.name.removeSuffix(DrawingSuffix))] = f
                f.name.endsWith(ThumbnailSuffix) -> thumbnails[ProjectId(f.name.removeSuffix(ThumbnailSuffix))] = f
            }
        }
        val records = storage.syncRecords.value
        var report = SyncReport()
        for (id in (records.keys + drawings.keys)) {
            try {
                report = syncOne(id, records[id], drawings[id], thumbnails[id], report)
            } catch (e: RemoteException) {
                if (e.accessDenied || e.code == 429 || e.code >= 500) throw e
                Log.w(Tag, "sync of $id failed", e)
                report = report.copy(failed = report.failed + 1)
            } catch (e: ConsentRequiredException) {
                throw e
            } catch (e: IOException) {
                if (e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException) throw e
                Log.w(Tag, "sync of $id failed", e)
                report = report.copy(failed = report.failed + 1)
            } catch (e: Exception) {
                Log.w(Tag, "sync of $id failed", e)
                report = report.copy(failed = report.failed + 1)
            } finally {
                workDir.listFiles()?.forEach { it.delete() }
            }
        }
        return report
    }

    private suspend fun syncOne(id: ProjectId, record: SyncRecord?, file: RemoteFile?, thumb: RemoteFile?, report: SyncReport): SyncReport {
        val remoteDeletedAt = file?.properties?.get(PropDeleted)?.toLongOrNull()

        // Deleted here: tell the other devices (or just forget it if the remote copy is gone or already deleted).
        if (record?.deletedAt != null) {
            if (file == null || remoteDeletedAt != null) {
                storage.forget(id)
                return report
            }
            val marked = remote.update(file.id, mapOf(PropDeleted to record.deletedAt.toString(), PropName to null), Empty.also { it.writeBytes(ByteArray(0)) }, DrawingType)
            thumb?.let { remote.delete(it.id) }
            storage.markSynced(id, record.changed, marked.id, marked.version)
            return report.copy(deleted = report.deleted + 1)
        }

        // Deleted on another device.
        if (file != null && remoteDeletedAt != null) {
            if (record == null) return report
            if (storage.applyRemoteDelete(id, remoteDeletedAt)) return report.copy(deleted = report.deleted + 1)
            if (storage.isOpen(id)) return report.copy(skippedOpen = report.skippedOpen + 1)
            // Changed here after the delete: it stays, and goes up again.
            return upload(id, file, thumb, report)
        }

        // New on another device.
        if (record == null) {
            if (file == null) return report
            val doc = File(workDir, "download$DrawingSuffix")
            remote.download(file.id, doc)
            val png = thumb?.let { t -> File(workDir, "download$ThumbnailSuffix").also { remote.download(t.id, it) } }
            storage.importRemote(id, doc, png, file.id, file.version, modifiedAt = file.properties[PropChanged]?.toLongOrNull() ?: System.currentTimeMillis())
            return report.copy(downloaded = report.downloaded + 1)
        }

        // Only here (new, or the remote copy was removed by hand): upload.
        if (file == null) return upload(id, null, thumb, report)

        if (file.version != record.remoteVersion || record.remoteId != file.id) {
            val doc = File(workDir, "download$DrawingSuffix")
            remote.download(file.id, doc)
            val png = thumb?.let { t -> File(workDir, "download$ThumbnailSuffix").also { remote.download(t.id, it) } }
            val result = storage.mergeRemote(id, doc, png, file.id, file.version)
                ?: return report.copy(skippedOpen = report.skippedOpen + 1)
            val merged = report.copy(merged = report.merged + if (result.localChanged) 1 else 0)
            return if (result.remoteOutdated) upload(id, file, thumb, merged) else merged
        }
        if (record.pending) {
            if (storage.isOpen(id)) return report.copy(skippedOpen = report.skippedOpen + 1)
            return upload(id, file, thumb, report)
        }
        return report
    }

    private suspend fun upload(id: ProjectId, file: RemoteFile?, thumb: RemoteFile?, report: SyncReport): SyncReport {
        val doc = File(workDir, "upload$DrawingSuffix")
        val up = storage.exportForUpload(id, doc) ?: return report
        val props = mapOf(PropName to up.name, PropChanged to up.record.changed.toString())
        val stored = if (file == null) {
            remote.create(id.value + DrawingSuffix, props, doc, DrawingType)
        } else {
            remote.update(file.id, props + (PropDeleted to null), doc, DrawingType)
        }
        up.thumbnail?.let { png ->
            if (thumb == null) remote.create(id.value + ThumbnailSuffix, emptyMap(), png, ThumbnailType)
            else remote.update(thumb.id, emptyMap(), png, ThumbnailType)
        }
        storage.markSynced(id, up.record.changed, stored.id, stored.version)
        return report.copy(uploaded = report.uploaded + 1)
    }

    private val Empty get() = File(workDir, "empty")

    companion object {
        private const val Tag = "PenselSync"
        const val DrawingSuffix = ".pensel"
        const val ThumbnailSuffix = ".png"
        const val DrawingType = "application/x-sqlite3"
        const val ThumbnailType = "image/png"
        const val PropName = "name"
        const val PropChanged = "changed"
        const val PropDeleted = "deleted"
    }
}
