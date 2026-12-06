package dev.opencode.mobile.notify

import dev.opencode.mobile.data.model.PermissionRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationActionsTest {
    private val pending = listOf(
        PermissionRequest(id = "r1", sessionID = "s1", permission = "bash", title = "Run"),
        PermissionRequest(id = "r2", sessionID = "s2", permission = "edit"),
    )

    @Test
    fun matchesOnlyTheSameSession() {
        assertEquals("r1", NotificationActions.findRequest(pending, "r1", "s1")?.id)
        assertNull(NotificationActions.findRequest(pending, "r1", "s2"))
        assertNull(NotificationActions.findRequest(pending, "missing", "s1"))
        assertNull(NotificationActions.findRequest(pending, "", "s1"))
    }

    @Test
    fun onlyKnownDecisions() {
        assertTrue(NotificationActions.isValidDecision("once"))
        assertTrue(NotificationActions.isValidDecision("always"))
        assertTrue(NotificationActions.isValidDecision("reject"))
        assertFalse(NotificationActions.isValidDecision("allow"))
        assertFalse(NotificationActions.isValidDecision(null))
    }
}
