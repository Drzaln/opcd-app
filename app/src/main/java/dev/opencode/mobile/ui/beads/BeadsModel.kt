package dev.opencode.mobile.ui.beads

import dev.opencode.mobile.data.model.BeadIssue
import dev.opencode.mobile.data.model.BeadsBoard

/** The kanban columns, in left-to-right order. */
enum class BeadsColumn(val label: String) {
    OPEN("Open"),
    IN_PROGRESS("In progress"),
    BLOCKED("Blocked"),
    DEFERRED("Deferred"),
    CLOSED("Closed"),
}

/** Statuses a ticket can be moved to from the detail sheet (wire names match `bd`). */
data class BeadsStatus(val wire: String, val label: String)

val BeadsStatuses: List<BeadsStatus> = listOf(
    BeadsStatus("open", "Open"),
    BeadsStatus("in_progress", "In progress"),
    BeadsStatus("blocked", "Blocked"),
    BeadsStatus("deferred", "Deferred"),
    BeadsStatus("closed", "Closed"),
)

fun beadsStatusLabel(status: String): String =
    BeadsStatuses.firstOrNull { it.wire == status }?.label
        ?: status.replace('_', ' ').replaceFirstChar { it.uppercase() }

fun beadsPriorityLabel(priority: Int?): String = when (priority) {
    null -> "P?"
    0 -> "P0"
    1 -> "P1"
    2 -> "P2"
    3 -> "P3"
    else -> "P4"
}

/** Duration label for `estimated_minutes` (90 → "1h 30m"). */
fun beadsEstimateLabel(minutes: Int?): String? {
    if (minutes == null || minutes <= 0) return null
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> "${rest}m"
        rest == 0 -> "${hours}h"
        else -> "${hours}h ${rest}m"
    }
}

/** Ticket types offered when creating one; existing issues can show any type string. */
val BeadsCreateTypes: List<String> = listOf("task", "bug", "feature", "chore")

data class BeadsColumnItems(val column: BeadsColumn, val issues: List<BeadIssue>)

/**
 * Board shaping: filter, sort and place each issue in one column. Dependency-blocked issues stay
 * `open` in beads (`bd blocked`), so they land in Blocked unless another stored status wins.
 */
object BeadsModel {
    fun columnOf(issue: BeadIssue, board: BeadsBoard): BeadsColumn = when (issue.status) {
        "closed" -> BeadsColumn.CLOSED
        "deferred" -> BeadsColumn.DEFERRED
        "in_progress" -> BeadsColumn.IN_PROGRESS
        "blocked" -> BeadsColumn.BLOCKED
        "open" -> if (!board.blockedBy[issue.id].isNullOrEmpty()) BeadsColumn.BLOCKED else BeadsColumn.OPEN
        else -> BeadsColumn.OPEN
    }

    fun matches(issue: BeadIssue, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return issue.id.contains(q, true) ||
            issue.title.contains(q, true) ||
            issue.description.contains(q, true) ||
            issue.type.contains(q, true) ||
            issue.assignee.contains(q, true) ||
            issue.status.contains(q, true) ||
            issue.labels.any { it.contains(q, true) }
    }

    /** Priority first (P0 highest, missing last), then most recently updated, then id. */
    fun sort(issues: List<BeadIssue>): List<BeadIssue> = issues.sortedWith(
        compareBy<BeadIssue> { it.priority ?: 5 }
            .thenByDescending { it.updatedAt.orEmpty() }
            .thenBy { it.id },
    )

    fun columns(board: BeadsBoard, query: String): List<BeadsColumnItems> {
        val visible = board.issues.filter { matches(it, query) }
        val grouped = visible.groupBy { columnOf(it, board) }
        return BeadsColumn.entries.map { column ->
            BeadsColumnItems(column, sort(grouped[column].orEmpty()))
        }
    }

    /** Total visible tickets across columns, for the top-bar count. */
    fun visibleCount(board: BeadsBoard, query: String): Int =
        board.issues.count { matches(it, query) }

    /** Tickets in the board that depend on [issueId] (children and other dependents). */
    fun dependentsOf(issueId: String, board: BeadsBoard): List<BeadIssue> =
        board.issues.filter { issue ->
            issue.id != issueId && (issue.parent == issueId || issue.dependencies.any { it.dependsOnId == issueId })
        }

    fun timestampMillis(iso: String?): Long? {
        val text = iso?.trim().orEmpty()
        if (text.isEmpty()) return null
        return runCatching { java.time.Instant.parse(text).toEpochMilli() }.getOrNull()
    }

    /** Past due while still open work (closed tickets are never overdue). */
    fun isOverdue(issue: BeadIssue, nowMillis: Long): Boolean {
        if (issue.status == "closed") return false
        val due = timestampMillis(issue.dueAt) ?: return false
        return due < nowMillis
    }

    /** An in-progress claim whose heartbeat/lease has expired (the worker likely died). */
    fun isLeaseExpired(issue: BeadIssue, nowMillis: Long): Boolean {
        if (issue.status != "in_progress") return false
        val lease = timestampMillis(issue.leaseExpiresAt) ?: return false
        return lease < nowMillis
    }
}
