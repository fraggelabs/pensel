package app.pensel.core.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.pensel.core.model.Affine2D
import app.pensel.core.model.BrushKind
import app.pensel.core.model.BrushSpec
import app.pensel.core.model.DocumentChanges
import app.pensel.core.model.LayerId
import app.pensel.core.model.LayerRecord
import app.pensel.core.model.ProjectId
import app.pensel.core.model.StrokeRecord
import app.pensel.core.storage.ProjectStorage
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Two devices syncing through an in-memory "Drive" folder (decision 0010). */
@RunWith(AndroidJUnit4::class)
class SyncEngineTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var root: File
    private lateinit var scope: CoroutineScope
    private lateinit var one: ProjectStorage
    private lateinit var two: ProjectStorage
    private val drive = FakeRemote()
    private var time = 1_700_000_000_000L

    private val layerA = LayerRecord(LayerId("a"), 1, null, true, 1f)

    @Before fun setUp() {
        root = File(context.cacheDir, "sync-engine-${UUID.randomUUID()}")
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        one = ProjectStorage(context, scope, File(root, "one"), indexName = null, clock = { time++ })
        two = ProjectStorage(context, scope, File(root, "two"), indexName = null, clock = { time++ })
    }

    @After fun tearDown() {
        scope.cancel()
        root.deleteRecursively()
    }

    private fun stroke(id: Long) = StrokeRecord(
        id, layerA.id, 0.0, 0.0, Affine2D.Identity,
        BrushSpec(BrushKind.InkPen, 2f, 0xFF000000.toInt(), 0.3f, true), 0.1f, byteArrayOf(1, 2, 3),
    )

    private suspend fun draw(storage: ProjectStorage, id: ProjectId, vararg ids: Long) =
        storage.save(id) { DocumentChanges(ids.map(::stroke), layers = listOf(layerA), strokeCount = ids.size, layerCount = 1) }.await()

    private suspend fun sync(storage: ProjectStorage) = SyncEngine(storage, drive, File(root, "work-${storage.hashCode()}")).run()

    private suspend fun strokes(storage: ProjectStorage, id: ProjectId) = storage.load(id).strokes.map { it.id }.toSet()

    @Test fun drawingsTravelBetweenDevicesAndMerge() = runBlocking<Unit> {
        val id = one.create("Skiss")
        draw(one, id, 1, 2)
        one.saveThumbnail(id, byteArrayOf(9, 9)).await()
        assertThat(sync(one).uploaded).isEqualTo(1)
        assertThat(drive.names()).containsExactly("${id.value}.pensel", "${id.value}.png")

        assertThat(sync(two).downloaded).isEqualTo(1)
        val onTwo = two.projects.first().single()
        assertThat(onTwo.name).isEqualTo("Skiss")
        assertThat(onTwo.thumbnailPath).isNotNull()
        assertThat(strokes(two, id)).containsExactly(1L, 2L)

        // Both draw offline; then both sync (twice, like two periodic runs).
        draw(one, id, 3)
        draw(two, id, 4)
        sync(one); sync(two); sync(one)
        assertThat(strokes(one, id)).containsExactly(1L, 2L, 3L, 4L)
        assertThat(strokes(two, id)).containsExactly(1L, 2L, 3L, 4L)

        // Nothing left to do on either side.
        assertThat(sync(one)).isEqualTo(SyncReport())
        assertThat(sync(two)).isEqualTo(SyncReport())
    }

    @Test fun renameSyncs() = runBlocking<Unit> {
        val id = one.create("Skiss")
        sync(one); sync(two)
        two.rename(id, "Porträtt")
        sync(two); sync(one)
        assertThat(one.projects.first().single().name).isEqualTo("Porträtt")
    }

    @Test fun deletesReachTheOtherDevice() = runBlocking<Unit> {
        val id = one.create("Skiss")
        sync(one); sync(two)
        one.delete(id)
        assertThat(sync(one).deleted).isEqualTo(1)
        assertThat(one.syncRecords.value).isEmpty()
        assertThat(sync(two).deleted).isEqualTo(1)
        assertThat(two.projects.first()).isEmpty()
        // The emptied marker stays, so a device that comes back later still learns about the delete.
        assertThat(drive.names()).containsExactly("${id.value}.pensel")
    }

    @Test fun openDrawingWaitsUntilClosed() = runBlocking<Unit> {
        val id = one.create("Skiss")
        sync(one); sync(two)
        draw(one, id, 1)
        sync(one)
        two.setOpen(id, true)
        assertThat(sync(two).skippedOpen).isEqualTo(1)
        assertThat(strokes(two, id)).isEmpty()
        two.setOpen(id, false)
        sync(two)
        assertThat(strokes(two, id)).containsExactly(1L)
    }

    /** Drive's app folder in memory: versions grow with every change, like Drive's. */
    private class FakeRemote : RemoteStore {
        private class Entry(var file: RemoteFile, var bytes: ByteArray)
        private val files = LinkedHashMap<String, Entry>()
        private var nextId = 1

        fun names() = files.values.map { it.file.name }

        override suspend fun list() = synchronized(files) { files.values.map { it.file } }

        override suspend fun download(id: String, target: File) {
            target.writeBytes(synchronized(files) { files.getValue(id).bytes })
        }

        override suspend fun create(name: String, properties: Map<String, String>, content: File?, mimeType: String): RemoteFile = synchronized(files) {
            val f = RemoteFile("f${nextId++}", name, 1, properties)
            files[f.id] = Entry(f, content?.readBytes() ?: ByteArray(0))
            f
        }

        override suspend fun update(id: String, properties: Map<String, String?>, content: File?, mimeType: String): RemoteFile = synchronized(files) {
            val e = files.getValue(id)
            val props = e.file.properties.toMutableMap()
            for ((k, v) in properties) if (v == null) props.remove(k) else props[k] = v
            e.file = e.file.copy(version = e.file.version + 1, properties = props)
            if (content != null) e.bytes = content.readBytes()
            e.file
        }

        override suspend fun delete(id: String) {
            synchronized(files) { files.remove(id) }
        }
    }
}
