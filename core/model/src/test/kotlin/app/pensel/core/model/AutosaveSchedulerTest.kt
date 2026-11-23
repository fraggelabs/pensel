package app.pensel.core.model

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutosaveSchedulerTest {
    private fun TestScope.scheduler(saves: MutableList<Long>) = AutosaveScheduler(
        scope = backgroundScope,
        quietMillis = 1_500,
        maxDelayMillis = 10_000,
        clock = { testScheduler.currentTime },
        save = { saves += testScheduler.currentTime },
    )

    @Test fun savesOnceAfterQuietPeriod() = runTest {
        val saves = mutableListOf<Long>()
        val s = scheduler(saves)
        runCurrent()
        s.changed(); runCurrent()
        advanceTimeBy(500); s.changed(); runCurrent()
        advanceTimeBy(1_499); runCurrent()
        assertThat(saves).isEmpty()
        advanceTimeBy(2); runCurrent()
        assertThat(saves).containsExactly(2_000L)
    }

    @Test fun continuousChangesStillSaveWithinMaxDelay() = runTest {
        val saves = mutableListOf<Long>()
        val s = scheduler(saves)
        runCurrent()
        repeat(30) { s.changed(); runCurrent(); advanceTimeBy(1_000) }
        // Changes every second never leave a quiet gap, so only the 10 s cap triggers saves.
        assertThat(saves).hasSize(2)
        assertThat(saves[0]).isEqualTo(10_000L)
        // The next unsaved change came at 10 or 11 s (depending on ordering within the same tick); 10 s later at most.
        assertThat(saves[1]).isAtMost(21_000L)
    }

    @Test fun noChangeNoSave() = runTest {
        val saves = mutableListOf<Long>()
        scheduler(saves)
        advanceTimeBy(60_000); runCurrent()
        assertThat(saves).isEmpty()
    }

    @Test fun failingSaveDoesNotStopScheduler() = runTest {
        var calls = 0
        val s = AutosaveScheduler(backgroundScope, 100, 1_000, { testScheduler.currentTime }) {
            calls++
            if (calls == 1) error("disk full")
        }
        runCurrent()
        s.changed(); runCurrent(); advanceTimeBy(200); runCurrent()
        s.changed(); runCurrent(); advanceTimeBy(200); runCurrent()
        assertThat(calls).isEqualTo(2)
    }
}
