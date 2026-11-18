package app.pensel.core.model

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

class InMemoryProjectRepositoryTest {
    private var now = 1_000L
    private val repo = InMemoryProjectRepository(clock = { now++ })

    @Test fun createdProjectsAreSortedNewestFirst() = runTest {
        repo.create("A")
        repo.create("B")
        assertThat(repo.projects.first().map { it.name }).containsExactly("B", "A").inOrder()
    }

    @Test fun renameMovesProjectToTop() = runTest {
        val a = repo.create("A")
        repo.create("B")
        repo.rename(a, "A2")
        assertThat(repo.projects.first().map { it.name }).containsExactly("A2", "B").inOrder()
    }

    @Test fun duplicateCreatesIndependentCopy() = runTest {
        val a = repo.create("A")
        val copy = repo.duplicate(a, "A copy")
        assertThat(copy).isNotEqualTo(a)
        repo.delete(a)
        assertThat(repo.projects.first().map { it.name }).containsExactly("A copy")
    }
}
