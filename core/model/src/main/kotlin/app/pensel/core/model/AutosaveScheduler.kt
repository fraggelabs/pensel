package app.pensel.core.model

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Decides when to autosave: [quietMillis] after the last change, but never later than [maxDelayMillis] after the
 * first unsaved change, so a long uninterrupted drawing session still gets saved regularly (plan §2.9).
 *
 * [save] runs in [scope]; a failing save does not stop the scheduler (the caller marks the document for a full
 * rewrite and the next change triggers another attempt).
 */
class AutosaveScheduler(
    scope: CoroutineScope,
    private val quietMillis: Long = 1_500,
    private val maxDelayMillis: Long = 10_000,
    private val clock: () -> Long,
    private val save: suspend () -> Unit,
) {
    private val signal = Channel<Unit>(Channel.CONFLATED)

    private val job: Job = scope.launch {
        while (true) {
            signal.receive()
            val first = clock()
            while (true) {
                val remaining = maxDelayMillis - (clock() - first)
                if (remaining <= 0) break
                withTimeoutOrNull(minOf(quietMillis, remaining)) { signal.receive() } ?: break
            }
            runCatching { save() }
        }
    }

    /** Something changed. Cheap; call it on every change. */
    fun changed() {
        signal.trySend(Unit)
    }

    fun cancel() = job.cancel()
}
