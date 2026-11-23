package app.pensel.core.engine

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/** Handle the UI uses to talk to the drawing surface (undo, debug actions) and to observe its stats. */
@Stable
class SketchController {
    internal var view: SketchView? = null
    var stats by mutableStateOf(SketchStats())
        internal set
    var busy by mutableStateOf(false)
        private set

    fun undo() = view?.undo()
    fun clear() = view?.clear()
    fun deleteSelection() = view?.deleteSelection()
    fun resetView() = view?.resetView()
    fun runBenchmark() = view?.runBenchmark()
    fun resetFrameStats() = view?.resetFrameStats()
    fun setFingerDraws(enabled: Boolean) = view?.setFingerDraws(enabled)

    suspend fun generate(count: Int) {
        val v = view ?: return
        busy = true
        try {
            val ids = AtomicLong(1_000_000_000L + v.document.strokeCount)
            val t0 = SystemClock.elapsedRealtimeNanos()
            val (objs, extent) = withContext(Dispatchers.Default) {
                SyntheticStrokes.generate(count, seed = v.document.strokeCount + 1) { ids.incrementAndGet() }
            }
            v.addSynthetic(objs, extent, (SystemClock.elapsedRealtimeNanos() - t0) / 1e6)
        } finally {
            busy = false
        }
    }
}

@Composable
fun SketchSurface(controller: SketchController, config: InkConfig, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { context ->
            SketchView(context).also { view ->
                view.onStats = { controller.stats = it }
                controller.view = view
            }
        },
        update = { it.config = config },
        onRelease = { if (controller.view === it) controller.view = null },
        modifier = modifier,
    )
}
