package dev.opencode.mobile.data.model

import kotlinx.serialization.Serializable

/** One Beads issue as the Mac helper returns it (the fields the board and detail sheet use). */
@Serializable
data class BeadIssue(
    val id: String,
    val title: String = "",
    val description: String = "",
    val design: String = "",
    val acceptanceCriteria: String = "",
    val notes: String = "",
    val status: String = "open",
    val priority: Int? = null,
    val type: String = "task",
    val assignee: String = "",
    val owner: String = "",
    val createdBy: String = "",
    val labels: List<String> = emptyList(),
    val estimatedMinutes: Int? = null,
    val dueAt: String? = null,
    val deferUntil: String? = null,
    val externalRef: String = "",
    val metadata: Map<String, String> = emptyMap(),
    val parent: String = "",
    val dependencies: List<BeadDependency> = emptyList(),
    val pinned: Boolean = false,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val startedAt: String? = null,
    val closedAt: String? = null,
    val leaseExpiresAt: String? = null,
    val heartbeatAt: String? = null,
    val revision: String = "",
    val dependencyCount: Int = 0,
    val dependentCount: Int = 0,
    val commentCount: Int = 0,
)

@Serializable
data class BeadDependency(
    val dependsOnId: String = "",
    val type: String = "",
    val title: String = "",
    val status: String = "",
)

@Serializable
data class BeadComment(
    val id: String = "",
    val author: String = "",
    val text: String = "",
    val createdAt: String? = null,
)

/** `bd show` + `bd comments` for one ticket (the lazy full-detail view of the sheet). */
data class BeadDetail(
    val issue: BeadIssue,
    val comments: List<BeadComment> = emptyList(),
    val commentsError: String = "",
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
