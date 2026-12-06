package dev.opencode.mobile.notify

import dev.opencode.mobile.data.model.PermissionRequest

/** Pure matching rules for notification replies; keeps the receiver testable. */
object NotificationActions {
    val DECISIONS = setOf("once", "always", "reject")

    /**
     * The request the notification pointed at, but only if it is still pending and belongs to the
     * same session. A server/session lookup already happened in the receiver.
     */
    fun findRequest(pending: List<PermissionRequest>, requestId: String, sessionId: String): PermissionRequest? {
        if (requestId.isBlank() || sessionId.isBlank()) return null
        return pending.firstOrNull { it.id == requestId && it.sessionID == sessionId }
    }

    fun isValidDecision(decision: String?): Boolean = decision in DECISIONS
}
