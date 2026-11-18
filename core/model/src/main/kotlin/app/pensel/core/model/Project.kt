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
)
