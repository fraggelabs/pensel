package app.pensel.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ProjectSortTest {
    private fun p(name: String, created: Long, modified: Long) =
        ProjectSummary(ProjectId(name), name, created, modified, objectCount = 0, layerCount = 1)

    private val list = listOf(p("beta", 1, 30), p("Alfa", 3, 10), p("gamma", 2, 20))

    @Test fun modifiedNewestFirst() {
        assertThat(ProjectSort.Modified.apply(list).map { it.name }).containsExactly("beta", "gamma", "Alfa").inOrder()
    }

    @Test fun createdNewestFirst() {
        assertThat(ProjectSort.Created.apply(list).map { it.name }).containsExactly("Alfa", "gamma", "beta").inOrder()
    }

    @Test fun nameIgnoresCase() {
        assertThat(ProjectSort.Name.apply(list).map { it.name }).containsExactly("Alfa", "beta", "gamma").inOrder()
    }

    @Test fun brushSpecJsonRoundTrip() {
        val spec = BrushSpec(BrushKind.Pencil, size = 3.5f, argb = 0x80123456.toInt(), smoothing = 0.2f, pressureEnabled = true)
        assertThat(BrushSpecJson.decode(BrushSpecJson.encode(spec))).isEqualTo(spec)
        // Stored by name, so reordering the enum can never change old drawings.
        assertThat(BrushSpecJson.encode(spec)).contains("\"Pencil\"")
    }
}
