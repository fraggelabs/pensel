package app.pensel.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * Records the code a typical session runs – start, gallery, a new drawing, drawing strokes, opening every panel,
 * back to the gallery – so it is compiled ahead of time on install (first panel frame, first stroke, cold start).
 *
 * Runs against the "profiling" build (app.pensel.profiling): release-like, not minified, and separate from the
 * user's drawings. Works in English and Swedish.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = "app.pensel.profiling", includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        val d = device

        // Gallery → a new drawing (the empty-state button or the FAB).
        d.clickWait(By.text(Pattern.compile("Börja rita|Start drawing|Ny ritning|New drawing")))
        d.wait(Until.hasObject(By.desc(Pattern.compile("Alternativ för arbetsytan|Canvas options"))), 5_000)
        d.waitForIdle()

        // Draw a few strokes with a finger (fingers draw until a stylus is seen).
        val w = d.displayWidth
        val h = d.displayHeight
        repeat(4) { i ->
            d.swipe(w / 3, h / 3 + i * h / 12, w * 2 / 3, h / 2 + i * h / 12, 30)
        }
        d.waitForIdle()

        // Every panel once: brush settings, colour, layers, ⋯ (tapping a selected tool opens its settings).
        val panels = listOf(
            "(Bläckpenna|Ink pen)\\..*",
            "(Färg|Colour) .*",
            "Lager|Layers",
            "Alternativ för arbetsytan|Canvas options",
        )
        for (desc in panels) {
            val button = d.findObject(By.desc(Pattern.compile(desc))) ?: continue
            button.click()
            d.waitForIdle()
            Thread.sleep(600)
            d.pressBack()
            d.waitForIdle()
        }

        // Undo, then back to the gallery (saves and renders the thumbnail).
        d.findObject(By.desc(Pattern.compile("Ångra|Undo")))?.click()
        d.waitForIdle()
        d.pressBack()
        d.wait(Until.hasObject(By.text(Pattern.compile("Skissbok|Sketchbook"))), 5_000)
        d.waitForIdle()
    }

    private fun UiDevice.clickWait(selector: androidx.test.uiautomator.BySelector) {
        wait(Until.hasObject(selector), 5_000)
        findObject(selector)?.click()
        waitForIdle()
    }
}
