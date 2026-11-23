package app.pensel.core.model

import kotlinx.serialization.Serializable

@JvmInline
@Serializable
value class ProjectId(val value: String)

/** Lightweight metadata shown in the gallery. Drawing data lives in the per-project document. */
data class ProjectSummary(
    val id: ProjectId,
    val name: String,
    val createdAtMillis: Long,
    val modifiedAtMillis: Long,
    val objectCount: Int,
    val layerCount: Int,
    /** Absolute path of the thumbnail image, or null when there is none (an empty drawing). */
    val thumbnailPath: String? = null,
    /** Changes whenever the thumbnail is rewritten, so the gallery reloads it. */
    val thumbnailVersion: Long = 0,
)

/** Gallery sort orders. */
@Serializable
enum class ProjectSort {
    Modified, Created, Name;

    fun apply(list: List<ProjectSummary>): List<ProjectSummary> = when (this) {
        Modified -> list.sortedByDescending { it.modifiedAtMillis }
        Created -> list.sortedByDescending { it.createdAtMillis }
        Name -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
}
