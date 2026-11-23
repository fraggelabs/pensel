package app.pensel

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import app.pensel.core.designsystem.theme.PenselTheme
import app.pensel.feature.canvas.ui.LocalCanvasDevTools

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The canvas is full-bleed: no system scrim behind the gesture/3-button navigation bar.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        val container = (application as PenselApplication).container
        setContent {
            PenselTheme {
                CompositionLocalProvider(LocalCanvasDevTools provides (BuildConfig.BUILD_TYPE != "release")) {
                    PenselNavigation(container)
                }
            }
        }
    }
}
