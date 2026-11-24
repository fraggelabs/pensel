package app.pensel.core.model

import app.pensel.core.model.SyncMerge.Row
import app.pensel.core.model.SyncMerge.Side
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SyncMergeTest {
    private fun o(id: Int, modified: Long, layer: String = "l:a") = Row("o:$id", modified, layer)
    private fun l(id: String, modified: Long, position: Int) = Row("l:$id", modified, position = position)
    private fun side(vararg rows: Row, tombstones: Map<String, Long> = emptyMap()) = Side(rows.toList(), tombstones)
    private val base = l("a", 1, 0)
    private fun plan(local: Side, remote: Side, tie: (String) -> Int = { 0 }) = SyncMerge.plan(local, remote, tie)

    @Test fun identicalCopiesNeedNothing() {
        val p = plan(side(base, o(1, 10)), side(base, o(1, 10)))
        assertThat(p.localChanged).isFalse()
        assertThat(p.remoteOutdated).isFalse()
    }

    @Test fun newerEditWinsOnEitherSide() {
        val p = plan(side(base, o(1, 10), o(2, 30)), side(base, o(1, 20), o(2, 25)))
        assertThat(p.takeRemote).containsExactly("o:1")
        assertThat(p.remoteOutdated).isTrue() // o:2 is newer locally
    }

    @Test fun newObjectsComeAcrossBothWays() {
        val p = plan(side(base, o(1, 10)), side(base, o(2, 20)))
        assertThat(p.takeRemote).containsExactly("o:2")
        assertThat(p.deleteLocal).isEmpty()
        assertThat(p.remoteOutdated).isTrue()
    }

    @Test fun remoteDeleteRemovesOlderLocalObject() {
        val p = plan(side(base, o(1, 10)), side(base, tombstones = mapOf("o:1" to 15L)))
        assertThat(p.deleteLocal).containsExactly("o:1", 15L)
        assertThat(p.remoteOutdated).isFalse()
    }

    @Test fun editAfterDeleteBringsTheObjectBack() {
        // Changed locally after the other device deleted it: it stays, and the remote copy needs it again.
        val p = plan(side(base, o(1, 20)), side(base, tombstones = mapOf("o:1" to 15L)))
        assertThat(p.deleteLocal).isEmpty()
        assertThat(p.remoteOutdated).isTrue()
        // And the other way round.
        val q = plan(side(base, tombstones = mapOf("o:1" to 15L)), side(base, o(1, 20)))
        assertThat(q.takeRemote).containsExactly("o:1")
    }

    @Test fun localDeleteIsNotUndoneByAnOlderRemoteCopy() {
        val p = plan(side(base, tombstones = mapOf("o:1" to 15L)), side(base, o(1, 10)))
        assertThat(p.takeRemote).isEmpty()
        assertThat(p.remoteOutdated).isTrue()
    }

    @Test fun tombstonesAreShared() {
        val p = plan(side(base), side(base, tombstones = mapOf("o:9" to 5L)))
        assertThat(p.adoptTombstones).containsExactly("o:9", 5L)
        assertThat(plan(side(base, tombstones = mapOf("o:9" to 5L)), side(base)).remoteOutdated).isTrue()
    }

    @Test fun sameMillisecondUsesTheTieBreak() {
        assertThat(plan(side(base, o(1, 10)), side(base, o(1, 10))) { if (it == "o:1") 1 else 0 }.takeRemote).containsExactly("o:1")
        assertThat(plan(side(base, o(1, 10)), side(base, o(1, 10))) { -1 }.remoteOutdated).isTrue()
    }

    @Test fun deletedLayerComesBackWhenTheOtherDeviceDrewOnIt() {
        // Remote deleted layer b (and its old stroke) at 50; locally a new stroke was drawn on b at 60.
        val local = side(base, l("b", 5, 1), o(1, 6, "l:b"), o(2, 60, "l:b"))
        val remote = side(base, tombstones = mapOf("l:b" to 50L, "o:1" to 50L))
        val p = plan(local, remote)
        assertThat(p.deleteLocal.keys).containsExactly("o:1")
        assertThat(p.deleteLocal).doesNotContainKey("l:b")
        assertThat(p.remoteOutdated).isTrue()
        // The device that deleted it takes the layer back with the stroke.
        val q = plan(remote, local)
        assertThat(q.takeRemote).containsExactly("l:b", "o:2")
        assertThat(q.layerOrder).containsExactly("l:a", "l:b").inOrder()
    }

    @Test fun deletedLayerTakesItsOldStrokesAlong() {
        val local = side(base, l("b", 5, 1), o(1, 6, "l:b"))
        val remote = side(base, tombstones = mapOf("l:b" to 50L, "o:1" to 50L))
        val p = plan(local, remote)
        assertThat(p.deleteLocal).containsExactly("l:b", 50L, "o:1", 50L)
        assertThat(p.layerOrder).containsExactly("l:a")
    }

    @Test fun layerOrderFollowsTheLastChangedListAndKeepsNewLayers() {
        // Locally: a, b, c (b and c reordered at 40). Remote: a, c, b (older) plus a new layer d on top, above c.
        val local = side(l("a", 1, 0), l("b", 40, 1), l("c", 40, 2))
        val remote = side(l("a", 1, 0), l("c", 2, 1), l("d", 30, 2), l("b", 2, 3))
        val p = plan(local, remote)
        assertThat(p.layerOrder).containsExactly("l:a", "l:b", "l:c", "l:d").inOrder()
        assertThat(p.takeRemote).containsExactly("l:d")
        assertThat(p.remoteOutdated).isTrue()
    }

    @Test fun mergingBothWaysConverges() {
        val a = side(l("a", 1, 0), l("b", 40, 1), o(1, 10), o(2, 50, "l:b"), tombstones = mapOf("o:3" to 20L))
        val b = side(l("a", 1, 0), o(1, 30), o(3, 10), o(4, 60))
        val ab = plan(a, b)
        val ba = plan(b, a)
        fun result(own: Side, other: Side, p: SyncMerge.Plan): Set<String> =
            (own.rows.keys - p.deleteLocal.keys + p.takeRemote)
        assertThat(result(a, b, ab)).isEqualTo(result(b, a, ba))
        assertThat(result(a, b, ab)).containsExactly("l:a", "l:b", "o:1", "o:2", "o:4")
    }

    @Test fun syncedSettingsMergeLikeRows() {
        val p = plan(side(base, Row("m:name", 10)), side(base, Row("m:name", 20)))
        assertThat(p.takeRemote).containsExactly("m:name")
    }
}
