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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID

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
    private val rows = LinkedHashMap<ProjectId, ProjectSummary>()
    private val state = MutableStateFlow<List<ProjectSummary>?>(null)
    private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    /** Most recently modified first; emits once the index has been read. */
    override val projects: Flow<List<ProjectSummary>> = state.filterNotNull()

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
        publish()
    }

    // ------------------------------------------------------------------------------------- ProjectRepository

    override suspend fun create(name: String): ProjectId = enqueue {
        val id = ProjectId(UUID.randomUUID().toString())
        documentFile(id).writeName(name)
        val now = clock()
        put(ProjectSummary(id, name, now, now, objectCount = 0, layerCount = 1))
        publish()
        id
    }.await()

    override suspend fun rename(id: ProjectId, name: String) = enqueue {
        val row = rows[id] ?: return@enqueue
        documentFile(id).writeName(name)
        put(row.copy(name = name, modifiedAtMillis = clock()))
        publish()
    }.await()

    override suspend fun duplicate(id: ProjectId, copyName: String): ProjectId = enqueue {
        val source = rows[id] ?: throw IOException("unknown drawing $id")
        val copy = ProjectId(UUID.randomUUID().toString())
        dir(copy).mkdirs()
        try {
            val src = documentFile(id)
            if (src.file.exists()) src.copyTo(documentFile(copy).file)
            documentFile(copy).writeName(copyName)
            if (thumbnailFile(id).exists()) thumbnailFile(id).copyTo(thumbnailFile(copy), overwrite = true)
        } catch (e: Exception) {
            dir(copy).deleteRecursively()
            throw e
        }
        val now = clock()
        put(source.copy(id = copy, name = copyName, createdAtMillis = now, modifiedAtMillis = now, thumbnailVersion = if (thumbnailFile(copy).exists()) 1 else 0))
        publish()
        copy
    }.await()

    override suspend fun delete(id: ProjectId) = enqueue {
        index.delete(id)
        rows.remove(id)
        dir(id).deleteRecursively()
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
        documentFile(id).write(c, clock())
        if (c.contentChanged) {
            put(row.copy(modifiedAtMillis = clock(), objectCount = c.strokeCount, layerCount = c.layerCount))
            publish()
        }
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

    /** Resolves once everything requested so far has been written (tests, and before the process may be killed). */
    fun idle(): Deferred<Unit> = enqueue { }

    companion object {
        private const val Tag = "PenselStorage"
        const val DocumentName = "document.pensel"
        const val BackupName = "document.backup"
        const val ThumbnailName = "thumbnail.png"
        private const val RecoveredName = "Pensel"
    }
}
