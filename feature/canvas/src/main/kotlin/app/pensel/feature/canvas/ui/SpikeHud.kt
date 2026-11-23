package app.pensel.feature.canvas.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.pensel.core.designsystem.component.FloatingChrome
import app.pensel.core.designsystem.theme.Spacing
import app.pensel.core.engine.SketchController
import kotlinx.coroutines.launch

/**
 * True in builds that show developer tools on the canvas (the measurement HUD): debug and the non-debuggable
 * "benchmark" build. Provided by the app module, which knows its build type.
 */
val LocalCanvasDevTools = staticCompositionLocalOf { false }

/**
 * Phase 1b measurement panel (developer builds only, deliberately not localised): synthetic content, the scripted
 * benchmark and live frame-time percentiles. Removed when the spike engine graduates in phase 2/3.
 */
@Composable
internal fun SpikeHud(sketch: SketchController, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val s = sketch.stats
    FloatingChrome(modifier.widthIn(max = 560.dp)) {
        Column(
            Modifier.animateContentSize().clickable { expanded = !expanded }.padding(horizontal = Spacing.l, vertical = Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(
                "Spike · ${s.strokes} streck · ${s.zoomPercent} %% · p95 %.1f ms · ${if (s.fingerDraws) "finger ritar" else "finger navigerar"}".format(s.frameP95Ms),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
            )
            if (expanded) {
                Text(
                    "chunkar ${s.visibleChunks}/${s.chunks} · bilder ${s.frames} · p50 %.1f p99 %.1f · >8,3 ms %.1f %%\n".format(s.frameP50Ms, s.frameP99Ms, s.jankPercent) +
                        "commit %.2f ms · sudd %.2f ms · lasso %.2f ms (${s.selected} valda)".format(s.lastCommitMs, s.lastHitTestMs, s.lastLassoMs) +
                        if (s.message.isNotEmpty()) "\n${s.message}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    for (n in listOf(1_000, 5_000, 10_000)) {
                        FilledTonalButton(enabled = !sketch.busy, onClick = { scope.launch { sketch.generate(n) } }) { Text("+${n / 1000}k") }
                    }
                    FilledTonalButton(onClick = sketch::runBenchmark) { Text("Mät 8 s") }
                    FilledTonalButton(onClick = sketch::resetFrameStats) { Text("Nollställ mätning") }
                    FilledTonalButton(onClick = sketch::resetView) { Text("100 %") }
                    FilledTonalButton(onClick = { sketch.setFingerDraws(!s.fingerDraws) }) { Text(if (s.fingerDraws) "Fingrar navigerar" else "Fingrar ritar") }
                    if (s.selected > 0) FilledTonalButton(onClick = sketch::deleteSelection) { Text("Radera markering") }
                    FilledTonalButton(onClick = sketch::clear) { Text("Rensa") }
                }
            }
        }
    }
}
