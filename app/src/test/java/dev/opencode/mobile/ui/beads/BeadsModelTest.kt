package dev.opencode.mobile.ui.beads

import dev.opencode.mobile.data.model.BeadIssue
import dev.opencode.mobile.data.model.BeadsBoard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BeadsModelTest {

    private fun issue(
        id: String,
        title: String = id,
        status: String = "open",
        priority: Int? = 2,
        type: String = "task",
        assignee: String = "",
        labels: List<String> = emptyList(),
        updated: String? = null,
    ) = BeadIssue(
        id = id,
        title = title,
        status = status,
        priority = priority,
        type = type,
        assignee = assignee,
        labels = labels,
        updatedAt = updated,
    )

    @Test
    fun dependencyBlockedOpenIssueLandsInBlocked() {
        val board = BeadsBoard(
            issues = listOf(
                issue("bd-1", status = "open"),
                issue("bd-2", status = "open"),
                issue("bd-3", status = "blocked"),
                issue("bd-4", status = "in_progress"),
                issue("bd-5", status = "deferred"),
                issue("bd-6", status = "closed"),
            ),
            blockedBy = mapOf("bd-2" to listOf("bd-1")),
        )
        assertEquals(BeadsColumn.OPEN, BeadsModel.columnOf(board.issues[0], board))
        assertEquals(BeadsColumn.BLOCKED, BeadsModel.columnOf(board.issues[1], board))
        assertEquals(BeadsColumn.BLOCKED, BeadsModel.columnOf(board.issues[2], board))
        assertEquals(BeadsColumn.IN_PROGRESS, BeadsModel.columnOf(board.issues[3], board))
        assertEquals(BeadsColumn.DEFERRED, BeadsModel.columnOf(board.issues[4], board))
        assertEquals(BeadsColumn.CLOSED, BeadsModel.columnOf(board.issues[5], board))

        val columns = BeadsModel.columns(board, "").associate { it.column to it.issues.map { i -> i.id } }
        assertEquals(listOf("bd-1"), columns[BeadsColumn.OPEN])
        assertEquals(listOf("bd-4"), columns[BeadsColumn.IN_PROGRESS])
        assertEquals(listOf("bd-2", "bd-3"), columns[BeadsColumn.BLOCKED])
        assertEquals(listOf("bd-5"), columns[BeadsColumn.DEFERRED])
        assertEquals(listOf("bd-6"), columns[BeadsColumn.CLOSED])
    }

    @Test
    fun sortsByPriorityThenUpdatedThenId() {
        val sorted = BeadsModel.sort(
            listOf(
                issue("bd-c", priority = 2, updated = "2026-01-01T00:00:00Z"),
                issue("bd-b", priority = 2, updated = "2026-01-03T00:00:00Z"),
                issue("bd-a", priority = 0, updated = "2025-01-01T00:00:00Z"),
                issue("bd-d", priority = null, updated = "2026-01-05T00:00:00Z"),
                issue("bd-e", priority = 2, updated = "2026-01-03T00:00:00Z"),
            ),
        )
        assertEquals(listOf("bd-a", "bd-b", "bd-e", "bd-c", "bd-d"), sorted.map { it.id })
    }

    @Test
    fun queryMatchesTicketFieldsAndCountsVisibleTickets() {
        val board = BeadsBoard(
            issues = listOf(
                issue("bd-1", title = "Fix login", priority = 0, labels = listOf("auth"), assignee = "rizal"),
                issue("bd-2", title = "Write docs", status = "closed", labels = listOf("docs")),
            ),
        )
        assertTrue(BeadsModel.matches(board.issues[0], "login"))
        assertTrue(BeadsModel.matches(board.issues[0], "Rizal"))
        assertTrue(BeadsModel.matches(board.issues[0], "auth"))
        assertTrue(BeadsModel.matches(board.issues[0], "bd-1"))
        assertTrue(BeadsModel.matches(board.issues[0], "in progress") == false)
        assertFalse(BeadsModel.matches(board.issues[1], "login"))
        assertEquals(2, BeadsModel.visibleCount(board, ""))
        assertEquals(1, BeadsModel.visibleCount(board, "docs"))
        assertEquals(0, BeadsModel.visibleCount(board, "zzz"))
        val filtered = BeadsModel.columns(board, "docs")
        assertEquals(listOf("bd-2"), filtered.first { it.column == BeadsColumn.CLOSED }.issues.map { it.id })
        assertTrue(filtered.filter { it.column != BeadsColumn.CLOSED }.all { it.issues.isEmpty() })
    }

    @Test
    fun labelsAndPrioritiesAreDisplayedPredictably() {
        assertEquals("Open", beadsStatusLabel("open"))
        assertEquals("In progress", beadsStatusLabel("in_progress"))
        assertEquals("Closed", beadsStatusLabel("closed"))
        assertEquals("Custom", beadsStatusLabel("custom"))
        assertEquals("P0", beadsPriorityLabel(0))
        assertEquals("P4", beadsPriorityLabel(4))
        assertEquals("P?", beadsPriorityLabel(null))
        assertEquals("P4", beadsPriorityLabel(9))
    }
}
