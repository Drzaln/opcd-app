package dev.opencode.mobile.notify

import dev.opencode.mobile.data.model.PermissionRequest
import kotlin.math.absoluteValue

/** A permission reply the notification can offer, in display order. */
data class PermissionDecision(val value: String, val label: String)

/** Notification kinds, used for stable per-target notification IDs. */
enum class NotifyKind { TURN, PERMISSION, QUESTION }

/**
 * Pure rules for notification replies and gating; keeps the receiver and the watcher testable.
 * Intents only ever carry IDs and the decision, never a path or a secret.
 */
object NotificationActions {
    val permissionDecisions = listOf(
        PermissionDecision("once", "Allow once"),
        PermissionDecision("always", "Always"),
        PermissionDecision("reject", "Deny"),
    )

    val DECISIONS: Set<String> = permissionDecisions.map { it.value }.toSet()

    /**
     * The request the notification pointed at, but only if it is still pending and belongs to the
     * same session. A server/session lookup already happened in the receiver.
     */
    fun findRequest(pending: List<PermissionRequest>, requestId: String, sessionId: String): PermissionRequest? {
        if (requestId.isBlank() || sessionId.isBlank()) return null
        return pending.firstOrNull { it.id == requestId && it.sessionID == sessionId }
    }

    fun isValidDecision(decision: String?): Boolean = decision in DECISIONS

    /**
     * Stable notification ID per kind and target: a repeated event for the same session/request
     * replaces its notification instead of stacking duplicates, and the receiver can cancel the
     * exact one it answered. 1 is reserved for the ongoing watch notification.
     */
    fun notificationId(kind: NotifyKind, key: String): Int {
        val base = when (kind) {
            NotifyKind.TURN -> 1_000
            NotifyKind.PERMISSION -> 2_000
            NotifyKind.QUESTION -> 3_000
        }
        return base + (key.hashCode().toLong().absoluteValue % 1_000).toInt()
    }

    /**
     * Background gating: notifications exist for when the app is not on screen. In the foreground
     * the permission/question sheet is app-level and the chat shows status, so posting a
     * notification would only buzz over the thing the user is already looking at.
     */
    fun shouldAlert(foreground: Boolean): Boolean = !foreground
}
