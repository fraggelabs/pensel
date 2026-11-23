package app.pensel.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.random.Random

class ObjectIdGeneratorTest {
    private var now = 1_763_900_000_000L // November 2025, in ms

    @Test fun idsIncreaseEvenWithinOneMillisecond() {
        val gen = ObjectIdGenerator({ now }, Random(1))
        val ids = List(10_000) { gen.next() }
        assertThat(ids).isInStrictOrder()
        assertThat(ids.toSet()).hasSize(10_000)
    }

    @Test fun idsCarryTheirCreationTime() {
        val gen = ObjectIdGenerator({ now }, Random(2))
        assertThat(ObjectIdGenerator.timeOf(gen.next())).isEqualTo(now)
        assertThat(ObjectIdGenerator.timeOf(42L)).isNull()
    }

    @Test fun laterTimeSortsAbove() {
        val gen = ObjectIdGenerator({ now }, Random(3))
        val a = gen.next()
        now += 1
        assertThat(gen.next()).isGreaterThan(a)
    }

    @Test fun clockGoingBackwardsNeverReusesOrReorders() {
        val gen = ObjectIdGenerator({ now }, Random(4))
        val a = gen.next()
        now -= 60_000
        val b = gen.next()
        assertThat(b).isGreaterThan(a)
    }

    @Test fun observedIdsFromTheFutureAreStepped() {
        val gen = ObjectIdGenerator({ now }, Random(5))
        val synced = (now + 3_600_000) shl ObjectIdGenerator.RandomBits
        gen.observe(synced)
        assertThat(gen.next()).isGreaterThan(synced)
    }

    @Test fun oldSequentialIdsStayBelowNewOnes() {
        val gen = ObjectIdGenerator({ now }, Random(6))
        gen.observe(5_000)
        assertThat(gen.next()).isGreaterThan(5_000L)
    }

    @Test fun twoDevicesInTheSameMillisecondRarelyCollide() {
        // 1 000 rounds of two devices creating one object in the same millisecond.
        var collisions = 0
        val r = Random(7)
        repeat(1_000) {
            val a = ObjectIdGenerator({ now }, Random(r.nextInt())).next()
            val b = ObjectIdGenerator({ now }, Random(r.nextInt())).next()
            if (a == b) collisions++
        }
        // Expected about 1 000 / 65 536 ≈ 0.015.
        assertThat(collisions).isAtMost(1)
    }

    @Test fun threadSafe() {
        val gen = ObjectIdGenerator({ now }, Random(8))
        val ids = java.util.concurrent.ConcurrentLinkedQueue<Long>()
        val threads = List(4) { Thread { repeat(5_000) { ids += gen.next() } } }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertThat(ids.toSet()).hasSize(20_000)
    }
}
