package app.pensel

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import app.pensel.core.designsystem.theme.PenselTheme
import app.pensel.feature.canvas.ui.LocalCanvasDevTools
import app.pensel.core.model.ProjectId
import kotlinx.coroutines.runBlocking
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.pensel.core.designsystem.theme.LocalThemeChoice
import app.pensel.core.designsystem.theme.ThemeChoice
import app.pensel.core.designsystem.theme.Accent
import app.pensel.core.designsystem.theme.LocalPro
import app.pensel.core.designsystem.theme.ProChoice
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The canvas is full-bleed: no system scrim behind the gesture/3-button navigation bar.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        preferHighestRefreshRate()
        val container = (application as PenselApplication).container
        // Before the first frame (a few ms): the chosen theme, so the app never flashes in the wrong one, and on a
        // cold start the drawing that was open when the app last stopped (crash, or killed in the background).
        // A restored activity already has its back stack.
        val reopen = runBlocking {
            container.loadTheme()
            if (savedInstanceState != null) null
            else container.settings.get(AppContainer.KeyOpenProject)?.takeIf { container.storage.get(ProjectId(it)) != null }
        }
        setContent {
            val theme by container.theme.collectAsState()
            val colors by container.colors.collectAsState()
            val chosenAccent by container.accent.collectAsState()
            val proUnlocked by container.pro.unlocked.collectAsState()
            val accent = if (chosenAccent.pro && !proUnlocked) Accent.Turquoise else chosenAccent
            var proSheet by rememberSaveable { mutableStateOf(false) }
            PenselTheme(mode = theme, colorSource = colors, accent = accent) {
                CompositionLocalProvider(
                    LocalCanvasDevTools provides (BuildConfig.BUILD_TYPE != "release"),
                    LocalThemeChoice provides ThemeChoice(theme, container::setTheme, colors, container::setColors, accent, container::setAccent),
                    LocalPro provides ProChoice(proUnlocked, onUnlock = { proSheet = true }),
                ) {
                    PenselNavigation(container, reopen)
                    if (proSheet) ProSheet(container.pro, developerBuild = BuildConfig.DEBUG, onDismiss = { proSheet = false })
                }
            }
        }
    }
}

/**
 * Asks for the display's fastest mode (120 Hz on Tab S9+) while Pensel is in front.
 *
 * Since Android 15 the system picks the refresh rate per frame from what is animating, and ordinary Compose
 * animation counts as "normal" – 60 Hz on this panel. Panels, the tool indicator and camera animations then run
 * at half the screen's rate, while only the canvas (which votes 120 Hz itself) was smooth. A drawing app is
 * looked at and moved constantly, so it asks for the fast mode for the whole window.
 */
private fun ComponentActivity.preferHighestRefreshRate() {
    val display = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) display else null
    val current = display?.mode ?: return
    val fastest = display.supportedModes
        .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
        .maxByOrNull { it.refreshRate } ?: return
    window.attributes = window.attributes.also { it.preferredDisplayModeId = fastest.modeId }
}
