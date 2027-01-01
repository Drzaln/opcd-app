package dev.opencode.mobile.data.model

import kotlinx.serialization.Serializable

/** One Beads issue as the Mac helper returns it (the fields the board and detail sheet use). */
@Serializable
data class BeadIssue(
    val id: String,
    val title: String = "",
    val description: String = "",
    val status: String = "open",
    val priority: Int? = null,
    val type: String = "task",
    val assignee: String = "",
    val owner: String = "",
    val labels: List<String> = emptyList(),
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val closedAt: String? = null,
    val dependencyCount: Int = 0,
    val dependentCount: Int = 0,
    val commentCount: Int = 0,
)

/** A project's board snapshot: issues plus dependency blockers (`bd blocked`) keyed by issue id. */
@Serializable
data class BeadsBoard(
    val issues: List<BeadIssue> = emptyList(),
    val blockedBy: Map<String, List<String>> = emptyMap(),
    val fetchedAt: Long = 0,
) {
    val isEmpty: Boolean get() = issues.isEmpty()
}
