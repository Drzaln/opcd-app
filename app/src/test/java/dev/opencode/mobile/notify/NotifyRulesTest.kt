package dev.opencode.mobile.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifyRulesTest {

    @Test
    fun permissionActionsAreOrderedAndNamed() {
        assertEquals(listOf("once", "always", "reject"), NotificationActions.permissionDecisions.map { it.value })
        assertEquals(listOf("Allow once", "Always", "Deny"), NotificationActions.permissionDecisions.map { it.label })
    }

    @Test
    fun notificationIdsAreStableAndSeparatedByKind() {
        val turn = NotificationActions.notificationId(NotifyKind.TURN, "session-1")
        assertEquals(turn, NotificationActions.notificationId(NotifyKind.TURN, "session-1"))
        assertNotEquals(turn, NotificationActions.notificationId(NotifyKind.TURN, "session-2"))
        assertNotEquals(turn, NotificationActions.notificationId(NotifyKind.PERMISSION, "session-1"))
        assertNotEquals(
            NotificationActions.notificationId(NotifyKind.PERMISSION, "r1"),
            NotificationActions.notificationId(NotifyKind.QUESTION, "r1"),
        )
        listOf("", "a", "r1", "x".repeat(500), "\uD83D\uDE00").forEach { key ->
            assertTrue(NotificationActions.notificationId(NotifyKind.PERMISSION, key) > Notifications.WATCH_ID)
        }
    }

    @Test
    fun alertsOnlyInTheBackground() {
        assertTrue(NotificationActions.shouldAlert(foreground = false))
        assertFalse(NotificationActions.shouldAlert(foreground = true))
    }

    @Test
    fun permissionReadinessNeedsTheRuntimePermissionFirst() {
        assertEquals(
            NotificationReadiness.PERMISSION_MISSING,
            NotificationPermission.readiness(sdk = 33, granted = false, notificationsEnabled = true),
        )
        assertEquals(
            NotificationReadiness.PERMISSION_MISSING,
            NotificationPermission.readiness(sdk = 33, granted = false, notificationsEnabled = false),
        )
        assertEquals(
            NotificationReadiness.BLOCKED,
            NotificationPermission.readiness(sdk = 33, granted = true, notificationsEnabled = false),
        )
        assertEquals(
            NotificationReadiness.READY,
            NotificationPermission.readiness(sdk = 33, granted = true, notificationsEnabled = true),
        )
        // Android 12 and older grant notifications without a runtime permission.
        assertEquals(
            NotificationReadiness.READY,
            NotificationPermission.readiness(sdk = 32, granted = false, notificationsEnabled = true),
        )
        assertFalse(NotificationPermission.requiresRuntimePermission(32))
        assertTrue(NotificationPermission.requiresRuntimePermission(33))
    }

    @Test
    fun settingsStatusCombinesTheToggleAndSystemState() {
        assertEquals(NotificationStatus.OFF, NotificationPermission.status(false, NotificationReadiness.READY))
        assertEquals(NotificationStatus.OFF, NotificationPermission.status(false, NotificationReadiness.BLOCKED))
        assertEquals(NotificationStatus.ON, NotificationPermission.status(true, NotificationReadiness.READY))
        assertEquals(
            NotificationStatus.PERMISSION_MISSING,
            NotificationPermission.status(true, NotificationReadiness.PERMISSION_MISSING),
        )
        assertEquals(NotificationStatus.BLOCKED, NotificationPermission.status(true, NotificationReadiness.BLOCKED))
        assertNull(NotificationPermission.message(NotificationStatus.ON))
        assertNull(NotificationPermission.message(NotificationStatus.OFF))
        assertEquals(
            "Allow notifications so opencode can tell you when a turn finishes or needs an answer.",
            NotificationPermission.message(NotificationStatus.PERMISSION_MISSING),
        )
        assertEquals(
            "Notifications are turned off for opencode in Android settings.",
            NotificationPermission.message(NotificationStatus.BLOCKED),
        )
    }
}
