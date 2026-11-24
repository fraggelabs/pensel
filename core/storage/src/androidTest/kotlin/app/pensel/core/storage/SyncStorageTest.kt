package app.pensel.core.storage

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

/** The storage side of sync: records, upload copies, merge, import and remote deletes (decision 0010). */
@RunWith(AndroidJUnit4::class)
class SyncStorageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var root: File
    private lateinit var scope: CoroutineScope
    private lateinit var device1: ProjectStorage
    private lateinit var device2: ProjectStorage
    private var time = 1_000L

    private val layerA = LayerRecord(LayerId("a"), 1, null, true, 1f)

    @Before fun setUp() {
        root = File(context.cacheDir, "sync-storage-${UUID.randomUUID()}")
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        device1 = ProjectStorage(context, scope, File(root, "one"), indexName = null, clock = { time++ })
        device2 = ProjectStorage(context, scope, File(root, "two"), indexName = null, clock = { time++ })
    }

    @After fun tearDown() {
        scope.cancel()
        root.deleteRecursively()
    }

    private fun stroke(id: Long) = StrokeRecord(
        id, layerA.id, 0.0, 0.0, Affine2D.Identity,
        BrushSpec(BrushKind.InkPen, 2f, 0xFF000000.toInt(), 0.3f, true), 0.1f, byteArrayOf(1, 2, 3),
    )

    private fun draw(storage: ProjectStorage, id: ProjectId, vararg ids: Long) = runBlocking<Unit> {
        storage.save(id) { DocumentChanges(ids.map(::stroke), layers = listOf(layerA), strokeCount = ids.size, layerCount = 1) }.await()
    }

    private fun file(name: String) = File(root, name).apply { parentFile?.mkdirs() }

    /** Device 1 → "Drive" → device 2, as the sync engine does it. */
    private fun upload(from: ProjectStorage, id: ProjectId, name: String, version: Long): File = runBlocking<Unit> {
        val copy = file(name)
        val up = from.exportForUpload(id, copy)!!
        from.markSynced(id, up.record.changed, "remote-$id", version)
        copy
    }

    @Test fun newAndChangedDrawingsArePendingUntilUploaded() = runBlocking<Unit> {
        val id = device1.create("Skiss")
        assertThat(device1.syncRecords.value.getValue(id).pending).isTrue()
        upload(device1, id, "up1", 1)
        assertThat(device1.syncRecords.value.getValue(id).pending).isFalse()
        draw(device1, id, 1)
        assertThat(device1.syncRecords.value.getValue(id).pending).isTrue()
        device1.rename(id, "Nytt namn")
        assertThat(device1.syncRecords.value.getValue(id).pending).isTrue()
    }

    @Test fun importedDrawingAppearsInTheGalleryAndMergesBack() = runBlocking<Unit> {
        val id = device1.create("Skiss")
        draw(device1, id, 1, 2)
        val remote = upload(device1, id, "up1", 1)

        device2.importRemote(id, remote, null, "remote-$id", 1, modifiedAt = 5)
        val listed = device2.projects.first().single()
        assertThat(listed.name).isEqualTo("Skiss")
        assertThat(listed.objectCount).isEqualTo(2)
        assertThat(device2.syncRecords.value.getValue(id).pending).isFalse()

        // Both devices draw, device 2 uploads, device 1 merges.
        draw(device2, id, 3)
        draw(device1, id, 4)
        val fromTwo = upload(device2, id, "up2", 2)
        val result = device1.mergeRemote(id, fromTwo, null, "remote-$id", 2)!!
        assertThat(result.localChanged).isTrue()
        assertThat(result.remoteOutdated).isTrue()
        assertThat(device1.load(id).strokes.map { it.id }).containsExactly(1L, 2L, 3L, 4L)
        assertThat(device1.syncRecords.value.getValue(id).pending).isTrue()
        assertThat(device1.projects.first().single().objectCount).isEqualTo(4)
    }

    @Test fun openDrawingsAreLeftAlone() = runBlocking<Unit> {
        val id = device1.create("Skiss")
        val remote = upload(device1, id, "up1", 1)
        device1.setOpen(id, true)
        assertThat(device1.mergeRemote(id, remote, null, "remote-$id", 1)).isNull()
        assertThat(device1.applyRemoteDelete(id, deletedAt = Long.MAX_VALUE)).isFalse()
        device1.setOpen(id, false)
        assertThat(device1.applyRemoteDelete(id, deletedAt = Long.MAX_VALUE)).isTrue()
        assertThat(device1.projects.first()).isEmpty()
    }

    @Test fun deletesWaitForUploadButNeverUploadedDrawingsJustGo() = runBlocking<Unit> {
        val local = device1.create("Bara här")
        device1.delete(local)
        assertThat(device1.syncRecords.value).doesNotContainKey(local)

        val synced = device1.create("Synkad")
        upload(device1, synced, "up1", 1)
        device1.delete(synced)
        val r = device1.syncRecords.value.getValue(synced)
        assertThat(r.deletedAt).isNotNull()
        assertThat(r.pending).isTrue()
        device1.markSynced(synced, r.changed, "remote-$synced", 2)
        assertThat(device1.syncRecords.value).doesNotContainKey(synced)
    }

    @Test fun remoteDeleteKeepsADrawingChangedAfterwards() = runBlocking<Unit> {
        val id = device1.create("Skiss")
        upload(device1, id, "up1", 1)
        val deletedAt = time++
        draw(device1, id, 1)
        assertThat(device1.applyRemoteDelete(id, deletedAt)).isFalse()
        assertThat(device1.projects.first()).hasSize(1)
    }
}
