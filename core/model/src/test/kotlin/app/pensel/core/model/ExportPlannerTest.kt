package app.pensel.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ExportPlannerTest {
    private val bounds = doubleArrayOf(-100.0, 0.0, 300.0, 200.0) // 400 × 200 world units
    private val density = 2.5

    @Test fun everythingAddsMarginAndScales() {
        val plan = ExportPlanner.plan(ExportOptions(scale = 2), null, bounds, density, Long.MAX_VALUE)!!
        // (400 + 32) × 2.5 × 2 = 2160, (200 + 32) × 2.5 × 2 = 1160
        assertThat(plan.width).isEqualTo(2160)
        assertThat(plan.height).isEqualTo(1160)
        assertThat(plan.downscaled).isFalse()
        assertThat(plan.camera.centerX).isEqualTo(100.0)
        assertThat(plan.camera.centerY).isEqualTo(100.0)
        assertThat(plan.camera.scale).isEqualTo(5.0)
    }

    @Test fun contentStaysInsideTheImage() {
        val plan = ExportPlanner.plan(ExportOptions(scale = 1), null, bounds, density, Long.MAX_VALUE)!!
        val m = plan.camera.screenFromLocal()
        assertThat(m.mapX(-100.0, 0.0)).isWithin(1e-6).of(ExportPlanner.ContentMargin * density)
        assertThat(m.mapX(300.0, 200.0)).isWithin(1e-6).of(plan.width - ExportPlanner.ContentMargin * density)
    }

    @Test fun visibleUsesTheViewAndKeepsRotation() {
        val view = Camera(centerX = 5.0, centerY = 6.0, zoom = 3.0, rotation = 0.4, viewportWidth = 1752.0, viewportHeight = 2800.0, density = density)
        val plan = ExportPlanner.plan(ExportOptions(area = ExportArea.Visible, scale = 2), view, null, density, Long.MAX_VALUE)!!
        assertThat(plan.width).isEqualTo(3504)
        assertThat(plan.height).isEqualTo(5600)
        assertThat(plan.camera.rotation).isEqualTo(0.4)
        // The same world point lands on the same (doubled) pixel.
        val a = view.screenFromLocal(); val b = plan.camera.screenFromLocal()
        assertThat(b.mapX(10.0, 20.0)).isWithin(1e-6).of(2 * a.mapX(10.0, 20.0))
        assertThat(b.mapY(10.0, 20.0)).isWithin(1e-6).of(2 * a.mapY(10.0, 20.0))
    }

    @Test fun tooLargeIsScaledDownToFit() {
        val max = 1_000_000L
        val plan = ExportPlanner.plan(ExportOptions(scale = 4), null, bounds, density, max)!!
        assertThat(plan.downscaled).isTrue()
        assertThat(plan.width.toLong() * plan.height).isAtMost(max)
        assertThat(plan.width.toLong() * plan.height).isGreaterThan(max * 9 / 10)
        // Aspect ratio kept.
        assertThat(plan.width.toDouble() / plan.height).isWithin(0.01).of(432.0 / 232.0)
    }

    @Test fun nothingToExport() {
        assertThat(ExportPlanner.plan(ExportOptions(), null, null, density, Long.MAX_VALUE)).isNull()
        assertThat(ExportPlanner.plan(ExportOptions(area = ExportArea.Visible), null, null, density, Long.MAX_VALUE)).isNull()
    }

    @Test fun transparencyOnlyForPng() {
        assertThat(ExportOptions(format = ExportFormat.Png, transparent = true).usesTransparency).isTrue()
        assertThat(ExportOptions(format = ExportFormat.Jpeg, transparent = true).usesTransparency).isFalse()
    }

    @Test fun fileNamesAreSafe() {
        assertThat(ExportPlanner.fileName("Skiss 12", ExportFormat.Png)).isEqualTo("Skiss 12.png")
        assertThat(ExportPlanner.fileName("a/b:c*?", ExportFormat.Jpeg)).isEqualTo("a_b_c__.jpg")
        assertThat(ExportPlanner.fileName("  ..  ", ExportFormat.Png)).isEqualTo("Pensel.png")
    }
}
