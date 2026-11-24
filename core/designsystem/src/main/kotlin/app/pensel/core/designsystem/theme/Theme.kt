@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.pensel.core.designsystem.theme

import android.app.Activity
import android.os.Build
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight

enum class ThemeMode { System, Light, Dark }

/**
 * Where the UI colours come from. [Pensel] (default) is the app's own palette, checked for contrast in light and dark.
 * [System] uses Android's Material You colours (from the wallpaper or the device's colour palette, Android 12+);
 * they differ per device and their contrast is not checked by Pensel.
 */
enum class ColorSource { Pensel, System }

/** Whether the system offers Material You colours at all. */
val systemColorsAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** The theme the user chose and how to change it, for theme pickers anywhere in the app. */
class ThemeChoice(
    val mode: ThemeMode,
    val onChange: (ThemeMode) -> Unit,
    val colors: ColorSource = ColorSource.Pensel,
    val onColorsChange: (ColorSource) -> Unit = {},
    val accent: Accent = Accent.Turquoise,
    val onAccentChange: (Accent) -> Unit = {},
)

val LocalThemeChoice = compositionLocalOf { ThemeChoice(ThemeMode.System, {}) }

/**
 * Pensel Pro as the UI sees it (decision 0011): whether it is unlocked and how to open the Pro sheet. Anything locked
 * behind Pro shows a lock and calls [onUnlock] instead of acting.
 */
class ProChoice(val unlocked: Boolean, val onUnlock: () -> Unit)

val LocalPro = compositionLocalOf { ProChoice(unlocked = false, onUnlock = {}) }

/**
 * App theme. Only affects UI chrome – artwork colours live in the document model ([app.pensel.core.model.ArtColor])
 * and are never derived from this scheme.
 */
@Composable
fun PenselTheme(
    mode: ThemeMode = ThemeMode.System,
    colorSource: ColorSource = ColorSource.Pensel,
    accent: Accent = Accent.Turquoise,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val context = LocalContext.current
    val colors = when {
        colorSource == ColorSource.System && systemColorsAvailable ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> penselColors(dark, accent)
    }
    // System bar icons follow the app's theme, not the system's (they differ when the user picks one).
    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(view, dark) {
            (view.context as? Activity)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            onDispose {}
        }
    }
    val reducedMotion = remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
        MaterialExpressiveTheme(
            colorScheme = colors,
            motionScheme = if (reducedMotion) MotionScheme.standard() else MotionScheme.expressive(),
            shapes = PenselShapes,
            typography = PenselTypography,
            content = content,
        )
    }
}

private val PenselTypography: Typography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Medium),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Medium),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Medium),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}
