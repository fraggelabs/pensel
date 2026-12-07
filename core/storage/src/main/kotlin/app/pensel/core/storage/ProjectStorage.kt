package app.pensel.core.storage

import android.content.Context
import android.util.Log
import app.pensel.core.model.DocumentChanges
import app.pensel.core.model.DocumentStore
import app.pensel.core.model.ProjectId
import app.pensel.core.model.ProjectRepository
import app.pensel.core.model.ProjectSummary
import app.pensel.core.model.StoredDocument
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Drawings on disk: one folder per drawing under [root] (`document.pensel`, `document.backup`, `thumbnail.png`)
 * plus the gallery index.
 *
 * Every operation runs on one storage thread, strictly in the order it was requested ([enqueue]). That makes the
 * ordering rules simple: a load sees every save requested before it, a delete can never be followed by a save that
 * recreates the folder, and a duplicate copies a file no one is writing. The main thread never touches the disk.
 */
class ProjectStorage(
    context: Context,
    scope: CoroutineScope,
    private val root: File = File(context.filesDir, "projects"),
    indexName: String? = "gallery.db",
    private val clock: () -> Long = System::currentTimeMillis,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ProjectRepository, DocumentStore {
    private val index = GalleryIndex(context.applicationContext, indexName)
    private val cacheRoot = File(context.applicationContext.cacheDir, "storage-tmp")
    private val rows = LinkedHashMap<ProjectId, ProjectSummary>()
    private val state = MutableStateFlow<List<ProjectSummary>?>(null)
    private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val sync = HashMap<ProjectId, SyncRecord>()
    private val syncState = MutableStateFlow<Map<ProjectId, SyncRecord>>(emptyMap())
    private val changes = MutableSharedFlow<ProjectId>(extraBufferCapacity = 64)
    private val openDrawings: MutableSet<ProjectId> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Most recently modified first; emits once the index has been read. */
    override val projects: Flow<List<ProjectSummary>> = state.filterNotNull()

    /** Sync state of every drawing, including deleted ones whose delete has not been uploaded (decision 0010). */
    val syncRecords: StateFlow<Map<ProjectId, SyncRecord>> = syncState

    /** Emits a drawing's id whenever something that syncs changed locally (to schedule a sync). */
    val localChanges: SharedFlow<ProjectId> = changes

    /**
     * Called on the storage thread after a drawing's file was changed by sync, so cached in-memory copies of it
     * can be dropped before it is opened again.
     */
    @Volatile var onExternalChange: ((ProjectId) -> Unit)? = null

    init {
        scope.launch(dispatcher) { for (job in queue) job() }
        enqueue { reconcile() }
    }

    private fun <T> enqueue(block: suspend () -> T): Deferred<T> {
        val result = CompletableDeferred<T>()
        queue.trySend {
            try {
                result.complete(block())
            } catch (e: Throwable) {
                Log.e(Tag, "storage operation failed", e)
                result.completeExceptionally(e)
            }
        }
        return result
    }

    private fun dir(id: ProjectId) = File(root, id.value)
    private fun documentFile(id: ProjectId) = DocumentFile(File(dir(id), DocumentName))
    private fun backupFile(id: ProjectId) = File(dir(id), BackupName)
    private fun thumbnailFile(id: ProjectId) = File(dir(id), ThumbnailName)

    private fun withThumbnail(p: ProjectSummary) = p.copy(thumbnailPath = if (p.thumbnailVersion > 0) thumbnailFile(p.id).path else null)

    private fun publish() {
        state.value = rows.values.map(::withThumbnail).sortedByDescending { it.modifiedAtMillis }
    }

    private fun put(p: ProjectSummary) {
        index.upsert(p)
        rows[p.id] = p
    }

    private fun putSync(r: SyncRecord) {
        index.putSync(r)
        sync[r.id] = r
        syncState.value = HashMap(sync)
    }

    private fun dropSync(id: ProjectId) {
        index.deleteSync(id)
        sync.remove(id)
        syncState.value = HashMap(sync)
    }

    /** Something that syncs changed: stamp it (strictly later than before) and announce it. */
    private fun touch(id: ProjectId) {
        val old = sync[id]
        val now = maxOf(clock(), (old?.changed ?: 0) + 1)
        putSync(old?.copy(changed = now, deletedAt = null) ?: SyncRecord(id, now))
        changes.tryEmit(id)
    }

    /**
     * Makes the index match the folders: a folder without an entry (the index was lost) is listed again, with the
     * name stored in its file; an entry without a folder is dropped. Leftover temporary files are removed.
     */
    private fun reconcile() {
        rows.clear()
        index.all().forEach { rows[it.id] = it }
        val dirs = root.listFiles { f -> f.isDirectory }.orEmpty()
        val onDisk = dirs.map { ProjectId(it.name) }.toSet()
        for (id in rows.keys.toList()) if (id !in onDisk) { index.delete(id); rows.remove(id) }
        for (d in dirs) {
            d.listFiles { f -> f.name.endsWith(".tmp") }?.forEach { it.delete() }
            val id = ProjectId(d.name)
            if (id in rows) continue
            val main = File(d, DocumentName)
            val doc = runCatching { DocumentFile(main).read() }.getOrNull()
            val time = main.lastModified().takeIf { it > 0 } ?: clock()
            put(
                ProjectSummary(
                    id, doc?.meta?.name ?: RecoveredName, time, time,
                    objectCount = doc?.strokes?.size ?: 0, layerCount = doc?.layers?.size?.coerceAtLeast(1) ?: 1,
                    thumbnailVersion = if (File(d, ThumbnailName).exists()) 1 else 0,
                ),
            )
            Log.w(Tag, "re-indexed drawing $id")
        }
        // Sync records: drawings from before sync (or re-indexed) get one, so the first sync uploads them; a
        // drawing whose folder is gone counts as deleted.
        sync.clear()
        sync.putAll(index.syncRecords())
        for ((id, row) in rows) if (id !in sync) putSync(SyncRecord(id, row.modifiedAtMillis))
        for ((id, r) in sync.toMap()) {
            if (id in rows || r.deletedAt != null) continue
            if (r.remoteId == null) dropSync(id) else putSync(r.copy(deletedAt = clock(), changed = r.changed + 1))
        }
        syncState.value = HashMap(sync)
        publish()
    }

    // ------------------------------------------------------------------------------------- ProjectRepository

    override suspend fun create(name: String): ProjectId = enqueue {
        val id = ProjectId(UUID.randomUUID().toString())
        documentFile(id).writeName(name, clock())
        val now = clock()
        put(ProjectSummary(id, name, now, now, objectCount = 0, layerCount = 1))
        touch(id)
        publish()
        id
    }.await()

    override suspend fun rename(id: ProjectId, name: String) = enqueue {
        val row = rows[id] ?: return@enqueue
        documentFile(id).writeName(name, clock())
        put(row.copy(name = name, modifiedAtMillis = clock()))
        touch(id)
        publish()
    }.await()

    override suspend fun duplicate(id: ProjectId, copyName: String): ProjectId = enqueue {
        val source = rows[id] ?: throw IOException("unknown drawing $id")
        val copy = ProjectId(UUID.randomUUID().toString())
        dir(copy).mkdirs()
        try {
            val src = documentFile(id)
            if (src.file.exists()) src.copyTo(documentFile(copy).file)
            documentFile(copy).writeName(copyName, clock())
            if (thumbnailFile(id).exists()) thumbnailFile(id).copyTo(thumbnailFile(copy), overwrite = true)
        } catch (e: Exception) {
            dir(copy).deleteRecursively()
            throw e
        }
        val now = clock()
        put(source.copy(id = copy, name = copyName, createdAtMillis = now, modifiedAtMillis = now, thumbnailVersion = if (thumbnailFile(copy).exists()) 1 else 0))
        touch(copy)
        publish()
        copy
    }.await()

    override suspend fun delete(id: ProjectId) = enqueue {
        index.delete(id)
        rows.remove(id)
        dir(id).deleteRecursively()
        // A drawing that was never uploaded is simply gone; otherwise the delete has to reach the remote copy.
        val r = sync[id]
        if (r?.remoteId == null) dropSync(id) else {
            putSync(r.copy(deletedAt = clock(), changed = maxOf(clock(), r.changed + 1)))
            changes.tryEmit(id)
        }
        publish()
    }.await()

    override suspend fun get(id: ProjectId): ProjectSummary? = enqueue { rows[id]?.let(::withThumbnail) }.await()

    // ----------------------------------------------------------------------------------------- DocumentStore

    override suspend fun load(id: ProjectId): StoredDocument = enqueue {
        DocumentFile.load(documentFile(id).file, backupFile(id), clock())
    }.await()

    override fun save(id: ProjectId, changes: () -> DocumentChanges): Deferred<Unit> = enqueue {
        // A drawing deleted meanwhile stays deleted: never recreate its folder.
        val row = rows[id] ?: return@enqueue
        val c = changes()
        val doc = documentFile(id)
        doc.write(c, clock())
        if (c.contentChanged) {
            put(row.copy(modifiedAtMillis = clock(), objectCount = c.strokeCount, layerCount = c.layerCount))
            publish()
        }
        if (c.contentChanged || doc.syncedMetaChanged) touch(id)
    }

    override fun saveThumbnail(id: ProjectId, png: ByteArray?): Deferred<Unit> = enqueue {
        val row = rows[id] ?: return@enqueue
        val target = thumbnailFile(id)
        if (png == null) {
            target.delete()
            put(row.copy(thumbnailVersion = 0))
        } else {
            val tmp = File(target.parentFile, "$ThumbnailName.tmp")
            tmp.writeBytes(png)
            if (!tmp.renameTo(target)) { tmp.delete(); throw IOException("could not write $target") }
            put(row.copy(thumbnailVersion = row.thumbnailVersion + 1))
        }
        publish()
    }

    override fun backup(id: ProjectId): Deferred<Unit> = enqueue {
        if (rows[id] == null) return@enqueue
        val doc = documentFile(id)
        if (doc.file.exists()) doc.copyTo(backupFile(id))
    }

    // ------------------------------------------------------------------------------------------------- Sync

    /** The canvas has this drawing open (or closed it): sync leaves open drawings alone (decision 0010 D5). */
    override fun setOpen(id: ProjectId, open: Boolean) {
        if (open) { openDrawings += id; return }
        openDrawings -= id
        // Changes made while it was open were held back: sync them now.
        if (syncState.value[id]?.pending == true) changes.tryEmit(id)
    }

    fun isOpen(id: ProjectId): Boolean = id in openDrawings

    /** A drawing to upload: its file (a consistent copy at [target]), thumbnail and the change it contains. */
    class Upload(val record: SyncRecord, val name: String, val thumbnail: File?)

    /** Copies the drawing's file to [target] for upload, or null if it no longer exists. */
    suspend fun exportForUpload(id: ProjectId, target: File): Upload? = enqueue {
        val row = rows[id] ?: return@enqueue null
        val record = sync[id] ?: return@enqueue null
        val doc = documentFile(id)
        if (!doc.file.exists()) doc.writeName(row.name, clock())
        doc.copyTo(target)
        Upload(record, row.name, thumbnailFile(id).takeIf { it.exists() })
    }.await()

    /**
     * The remote copy now holds change [change] (an upload, or a merge that left nothing to upload) in remote
     * version [remoteVersion]. Later local changes stay pending.
     */
    suspend fun markSynced(id: ProjectId, change: Long, remoteId: String, remoteVersion: Long) = enqueue {
        val r = sync[id] ?: return@enqueue
        if (r.deletedAt != null && change == r.changed) { dropSync(id); return@enqueue }
        putSync(r.copy(syncedChange = change, remoteId = remoteId, remoteVersion = remoteVersion))
    }.await()

    /** The deleted drawing's remote copy is gone (or marked deleted): forget it. */
    suspend fun forget(id: ProjectId) = enqueue { if (id !in rows) dropSync(id) }.await()

    /**
     * Merges another device's copy ([remote]) into the local drawing. Returns null (and changes nothing) if the
     * drawing is open on the canvas or no longer exists here.
     */
    suspend fun mergeRemote(id: ProjectId, remote: File, thumbnail: File?, remoteId: String, remoteVersion: Long): MergeResult? = enqueue {
        val row = rows[id] ?: return@enqueue null
        if (id in openDrawings) return@enqueue null
        val doc = documentFile(id)
        val result = doc.mergeFrom(remote)
        val r = sync[id] ?: SyncRecord(id, clock())
        if (result.localChanged) {
            onExternalChange?.invoke(id)
            if (thumbnail != null) installThumbnail(id, thumbnail)
            put(readSummary(id, row).copy(modifiedAtMillis = clock()))
            publish()
        }
        // Nothing to upload: the remote copy is this device's state. Otherwise the change stays pending.
        if (!result.remoteOutdated) putSync(r.copy(syncedChange = r.changed, remoteId = remoteId, remoteVersion = remoteVersion))
        else putSync(r.copy(changed = maxOf(clock(), r.changed + 1), remoteId = remoteId, remoteVersion = remoteVersion))
        result
    }.await()

    /** A drawing made on another device: adds it here, as downloaded. */
    suspend fun importRemote(id: ProjectId, remote: File, thumbnail: File?, remoteId: String, remoteVersion: Long, modifiedAt: Long) = enqueue {
        if (id in rows) return@enqueue
        val target = documentFile(id).file
        target.parentFile?.mkdirs()
        remote.copyTo(File(target.parentFile, "$DocumentName.tmp"), overwrite = true).let { tmp ->
            if (!tmp.renameTo(target)) { tmp.delete(); throw IOException("could not move $tmp to $target") }
        }
        // Checks and upgrades the file; a broken download is not added.
        try {
            documentFile(id).read()
        } catch (e: Exception) {
            dir(id).deleteRecursively()
            throw e
        }
        if (thumbnail != null) installThumbnail(id, thumbnail)
        val base = ProjectSummary(id, RecoveredName, modifiedAt, modifiedAt, 0, 1, thumbnailVersion = if (thumbnailFile(id).exists()) 1 else 0)
        put(readSummary(id, base))
        val change = clock()
        putSync(SyncRecord(id, change, change, remoteId, remoteVersion))
        publish()
    }.await()

    /**
     * Another device deleted this drawing at [deletedAt]. It is deleted here too, unless it changed here after
     * that (then it stays and is uploaded again) or is open. Returns whether it was deleted.
     */
    suspend fun applyRemoteDelete(id: ProjectId, deletedAt: Long): Boolean = enqueue {
        val r = sync[id]
        if (id in openDrawings) return@enqueue false
        if (r != null && r.pending && r.changed > deletedAt) return@enqueue false
        onExternalChange?.invoke(id)
        index.delete(id)
        rows.remove(id)
        dir(id).deleteRecursively()
        dropSync(id)
        publish()
        true
    }.await()

    private fun installThumbnail(id: ProjectId, png: File) {
        val target = thumbnailFile(id)
        val tmp = File(target.parentFile, "$ThumbnailName.tmp")
        png.copyTo(tmp, overwrite = true)
        if (!tmp.renameTo(target)) tmp.delete()
    }

    /** Name and counts read back from the file (after sync changed it). */
    private fun readSummary(id: ProjectId, row: ProjectSummary): ProjectSummary {
        val (name, objects, layers) = documentFile(id).use { db ->
            val name = db.rawQuery("SELECT value FROM meta WHERE key = 'name'", null).use { if (it.moveToFirst()) it.getString(0) else null }
            val objects = db.rawQuery("SELECT COUNT(*) FROM objects", null).use { it.moveToFirst(); it.getInt(0) }
            val layers = db.rawQuery("SELECT COUNT(*) FROM layers", null).use { it.moveToFirst(); it.getInt(0) }
            Triple(name, objects, layers)
        }
        return row.copy(
            name = name ?: row.name, objectCount = objects, layerCount = layers.coerceAtLeast(1),
            thumbnailVersion = if (thumbnailFile(id).exists()) row.thumbnailVersion + 1 else 0,
        )
    }

    /** Resolves once everything requested so far has been written (tests, and before the process may be killed). */
    fun idle(): Deferred<Unit> = enqueue { }

    // -------------------------------------------------------------------------------------- Export & Backup

    /**
     * Writes a self-contained copy of [id]'s `.pensel` file (after a WAL checkpoint) to [target].
     * Returns false if the drawing no longer exists.
     */
    suspend fun exportDocument(id: ProjectId, target: File): Boolean = enqueue {
        val row = rows[id] ?: return@enqueue false
        target.parentFile?.mkdirs()
        val doc = documentFile(id)
        if (!doc.file.exists()) doc.writeName(row.name, clock())
        doc.copyTo(target)
        true
    }.await()

    /**
     * Imports a standalone `.pensel` file as a new drawing without touching existing ones.
     * Validates SQLite integrity and Pensel schema before adding to the gallery; throws [IOException] if invalid.
     */
    suspend fun importDocument(source: File, fallbackName: String = RecoveredName): ProjectSummary = enqueue {
        val imported = installImportedDrawing(source, thumbnail = null, fallbackName = fallbackName)
        publish()
        withThumbnail(imported)
    }.await()

    /**
     * Packs every drawing in the sketchbook (`<id>/document.pensel` + optional `<id>/thumbnail.png`) into a ZIP
     * archive at [target]. Returns the number of exported drawings.
     */
    suspend fun exportBackupZip(target: File): Int = enqueue {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        val scratchDir = File(cacheRoot, "export-${UUID.randomUUID()}").apply { mkdirs() }
        var count = 0
        try {
            ZipOutputStream(BufferedOutputStream(tmp.outputStream())).use { zip ->
                for ((id, row) in rows) {
                    val doc = documentFile(id)
                    if (!doc.file.exists()) doc.writeName(row.name, clock())
                    val copy = File(scratchDir, "${id.value}.pensel")
                    doc.copyTo(copy)
                    try {
                        zip.putNextEntry(ZipEntry("${id.value}/$DocumentName"))
                        copy.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    } finally {
                        copy.delete()
                    }
                    val thumb = thumbnailFile(id)
                    if (thumb.exists()) {
                        zip.putNextEntry(ZipEntry("${id.value}/$ThumbnailName"))
                        thumb.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                    count++
                }
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw IOException("could not move $tmp to $target")
            }
            count
        } catch (e: Exception) {
            tmp.delete()
            throw e
        } finally {
            scratchDir.deleteRecursively()
        }
    }.await()

    /**
     * Imports all valid `.pensel` drawings from a backup ZIP archive into new project folders without overwriting
     * existing drawings. Returns the number of imported drawings; throws [IOException] if none could be imported.
     */
    suspend fun importBackupZip(source: File): Int = enqueue {
        val staging = File(cacheRoot, "import-${UUID.randomUUID()}").apply { mkdirs() }
        val stagingCanonical = staging.canonicalPath + File.separator
        val extractedDocs = LinkedHashMap<String, File>()
        val extractedThumbs = HashMap<String, File>()
        var totalBytes = 0L
        try {
            ZipInputStream(BufferedInputStream(source.inputStream())).use { zip ->
                val buffer = ByteArray(8192)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) { zip.closeEntry(); continue }
                    val clean = entry.name.replace('\\', '/').trimStart('/')
                    val parts = clean.split('/')
                    val (bucket, destName) = when {
                        parts.size == 2 && parts[0].isNotBlank() && parts[1] == DocumentName -> parts[0] to DocumentName
                        parts.size == 2 && parts[0].isNotBlank() && parts[1] == ThumbnailName -> parts[0] to ThumbnailName
                        parts.size == 1 && parts[0].endsWith(".pensel", ignoreCase = true) -> parts[0].removeSuffix(".pensel") to DocumentName
                        else -> { zip.closeEntry(); continue }
                    }
                    val safeBucket = bucket.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val destDir = File(staging, safeBucket)
                    val dest = File(destDir, destName)
                    if (!dest.canonicalPath.startsWith(stagingCanonical)) {
                        throw IOException("Unsafe archive path: ${entry.name}")
                    }
                    destDir.mkdirs()
                    dest.outputStream().use { out ->
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            totalBytes += n
                            if (totalBytes > MaxBackupBytes) throw IOException("Backup archive exceeds size limit")
                            out.write(buffer, 0, n)
                        }
                    }
                    if (destName == DocumentName) extractedDocs[safeBucket] = dest else extractedThumbs[safeBucket] = dest
                    zip.closeEntry()
                }
            }
            var imported = 0
            for ((bucket, docFile) in extractedDocs) {
                try {
                    installImportedDrawing(docFile, thumbnail = extractedThumbs[bucket], fallbackName = bucket.ifBlank { RecoveredName })
                    imported++
                } catch (e: Exception) {
                    Log.w(Tag, "skipped invalid drawing $bucket in backup", e)
                }
            }
            if (imported == 0) throw IOException("No valid Pensel drawings found in backup")
            publish()
            imported
        } finally {
            staging.deleteRecursively()
        }
    }.await()

    private fun installImportedDrawing(source: File, thumbnail: File?, fallbackName: String): ProjectSummary {
        DocumentFile.validateFile(source)
        val id = ProjectId(UUID.randomUUID().toString())
        val target = documentFile(id).file
        target.parentFile?.mkdirs()
        try {
            val tmp = File(target.parentFile, "$DocumentName.tmp")
            source.copyTo(tmp, overwrite = true)
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw IOException("could not move $tmp to $target")
            }
            val doc = documentFile(id).read()
            val now = clock()
            val chosenName = doc.meta?.name?.takeIf { it.isNotBlank() } ?: fallbackName.ifBlank { RecoveredName }
            if (doc.meta?.name.isNullOrBlank()) documentFile(id).writeName(chosenName, now)
            if (thumbnail != null && thumbnail.isFile) installThumbnail(id, thumbnail)
            val summary = ProjectSummary(
                id = id,
                name = chosenName,
                createdAtMillis = now,
                modifiedAtMillis = now,
                objectCount = doc.strokes.size,
                layerCount = doc.layers.size.coerceAtLeast(1),
                thumbnailVersion = if (thumbnailFile(id).exists()) 1 else 0,
            )
            put(summary)
            touch(id)
            return summary
        } catch (e: Exception) {
            dir(id).deleteRecursively()
            throw e
        }
    }

    companion object {
        private const val Tag = "PenselStorage"
        private const val MaxBackupBytes = 512L * 1024L * 1024L
        const val DocumentName = "document.pensel"
        const val BackupName = "document.backup"
        const val ThumbnailName = "thumbnail.png"
        private const val RecoveredName = "Pensel"
    }
}
