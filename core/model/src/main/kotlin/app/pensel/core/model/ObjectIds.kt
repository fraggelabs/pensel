package app.pensel.core.model

import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * Hands out object ids that are unique across devices – so a drawing edited on two devices can be merged object by
 * object (sync, plan phase 8) – and that still sort in creation order, which is the stacking order.
 *
 * An id is the wall-clock time in milliseconds shifted left by 16 bits, with 16 random bits below. Two devices
 * collide only if they create an object in the same millisecond *and* draw the same 16 random bits.
 *
 * Ids never go backwards on one device: if the clock is behind the newest id seen (a clock change, or objects synced
 * from a device whose clock runs ahead), the next id steps a small random amount past it instead.
 *
 * Ids of drawings made before this scheme (1, 2, 3 …) stay valid; new objects simply sort above them. Thread-safe.
 */
class ObjectIdGenerator(
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
) {
    private val last = AtomicLong(0)

    fun next(): Long {
        while (true) {
            val prev = last.get()
            val fresh = (clock() shl RandomBits) or random.nextLong(1L shl RandomBits)
            val candidate = if (fresh > prev) fresh else prev + 1 + random.nextLong(1L shl StepBits)
            if (last.compareAndSet(prev, candidate)) return candidate
        }
    }

    /** An id that exists in the drawing (loaded, restored by undo, synced): later ids sort above it. */
    fun observe(id: Long) {
        last.accumulateAndGet(id) { a, b -> maxOf(a, b) }
    }

    /** Forgets everything observed (the drawing was replaced). */
    fun reset() = last.set(0)

    companion object {
        const val RandomBits = 16
        /** Random spread when stepping past an id from the "future", so two devices doing it rarely pick the same. */
        private const val StepBits = 12

        /** Creation time of an id made by this scheme (milliseconds), or null for an old sequential id. */
        fun timeOf(id: Long): Long? = (id ushr RandomBits).takeIf { it > 1_000_000_000_000L }
    }
}
