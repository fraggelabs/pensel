package app.pensel.core.designsystem.component

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * Forces system-bar icons to suit the canvas while shown: dark icons on light paper, light ones on dark paper ([darkIcons]). Used over the canvas, whose paper colour is a
 * document setting (light by default) and therefore independent of the UI theme. Restores the previous
 * appearance when it leaves composition.
 */
@Composable
fun DarkSystemBarIcons(enabled: Boolean = true, darkIcons: Boolean = true) {
    val view = LocalView.current
    if (view.isInEditMode) return
    // Keyed on the theme too: when it changes, the theme sets the icons first and this effect wins again after.
    val scheme = MaterialTheme.colorScheme.surface
    DisposableEffect(view, enabled, darkIcons, scheme) {
        val window = view.context.findActivity()?.window ?: return@DisposableEffect onDispose {}
        val controller = WindowCompat.getInsetsController(window, view)
        val previousStatus = controller.isAppearanceLightStatusBars
        val previousNav = controller.isAppearanceLightNavigationBars
        if (enabled) {
            controller.isAppearanceLightStatusBars = darkIcons
            controller.isAppearanceLightNavigationBars = darkIcons
        }
        onDispose {
            controller.isAppearanceLightStatusBars = previousStatus
            controller.isAppearanceLightNavigationBars = previousNav
        }
    }
}

private tailrec fun android.content.Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
