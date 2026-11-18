package app.pensel.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/*
 * Fallback scheme (used when Dynamic Color is unavailable or disabled).
 * Seed: warm graphite neutrals with a coral accent – calm enough to sit next to artwork for hours,
 * with one clear accent for the active tool. Tones follow the M3 tonal-palette roles.
 */
private object Tones {
    val coral10 = Color(0xFF3A0B04)
    val coral20 = Color(0xFF5C1A0E)
    val coral30 = Color(0xFF7E2B1B)
    val coral40 = Color(0xFFA23E2A)
    val coral80 = Color(0xFFFFB4A2)
    val coral90 = Color(0xFFFFDAD1)

    val slate10 = Color(0xFF15202B)
    val slate20 = Color(0xFF2A3541)
    val slate30 = Color(0xFF404B58)
    val slate40 = Color(0xFF586371)
    val slate80 = Color(0xFFBEC8D7)
    val slate90 = Color(0xFFDAE4F3)

    val sage10 = Color(0xFF0F1F12)
    val sage20 = Color(0xFF233426)
    val sage30 = Color(0xFF394B3C)
    val sage40 = Color(0xFF506353)
    val sage80 = Color(0xFFB6CCB8)
    val sage90 = Color(0xFFD2E8D3)

    val neutral4 = Color(0xFF0F0E0D)
    val neutral6 = Color(0xFF151312)
    val neutral10 = Color(0xFF1E1B19)
    val neutral12 = Color(0xFF221F1D)
    val neutral17 = Color(0xFF2D2927)
    val neutral20 = Color(0xFF33302D)
    val neutral22 = Color(0xFF383431)
    val neutral24 = Color(0xFF3D3936)
    val neutral87 = Color(0xFFE2DAD5)
    val neutral90 = Color(0xFFEDE5E0)
    val neutral92 = Color(0xFFF2EAE5)
    val neutral94 = Color(0xFFF7F0EB)
    val neutral96 = Color(0xFFFCF5F0)
    val neutral98 = Color(0xFFFFF8F5)
    val neutral100 = Color(0xFFFFFFFF)

    val nv30 = Color(0xFF4D4541)
    val nv50 = Color(0xFF7F7570)
    val nv60 = Color(0xFF998F89)
    val nv80 = Color(0xFFD2C4BD)
    val nv90 = Color(0xFFEFE0D9)
}

internal val PenselLightColors: ColorScheme = with(Tones) {
    lightColorScheme(
        primary = coral40, onPrimary = neutral100, primaryContainer = coral90, onPrimaryContainer = coral30,
        secondary = slate40, onSecondary = neutral100, secondaryContainer = slate90, onSecondaryContainer = slate30,
        tertiary = sage40, onTertiary = neutral100, tertiaryContainer = sage90, onTertiaryContainer = sage30,
        background = neutral98, onBackground = neutral10,
        surface = neutral98, onSurface = neutral10,
        surfaceVariant = nv90, onSurfaceVariant = nv30,
        surfaceDim = neutral87, surfaceBright = neutral98,
        surfaceContainerLowest = neutral100, surfaceContainerLow = neutral96, surfaceContainer = neutral94,
        surfaceContainerHigh = neutral92, surfaceContainerHighest = neutral90,
        outline = nv50, outlineVariant = nv80,
        inverseSurface = neutral20, inverseOnSurface = neutral94, inversePrimary = coral80,
    )
}

internal val PenselDarkColors: ColorScheme = with(Tones) {
    darkColorScheme(
        primary = coral80, onPrimary = coral20, primaryContainer = coral30, onPrimaryContainer = coral90,
        secondary = slate80, onSecondary = slate20, secondaryContainer = slate30, onSecondaryContainer = slate90,
        tertiary = sage80, onTertiary = sage20, tertiaryContainer = sage30, onTertiaryContainer = sage90,
        background = neutral6, onBackground = neutral90,
        surface = neutral6, onSurface = neutral90,
        surfaceVariant = nv30, onSurfaceVariant = nv80,
        surfaceDim = neutral6, surfaceBright = neutral24,
        surfaceContainerLowest = neutral4, surfaceContainerLow = neutral10, surfaceContainer = neutral12,
        surfaceContainerHigh = neutral17, surfaceContainerHighest = neutral22,
        outline = nv60, outlineVariant = nv30,
        inverseSurface = neutral90, inverseOnSurface = neutral20, inversePrimary = coral40,
    )
}
