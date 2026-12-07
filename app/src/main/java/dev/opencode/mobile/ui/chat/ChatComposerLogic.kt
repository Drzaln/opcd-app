package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.Command

/**
 * Composer rules, kept pure: what a send does (slash command vs prompt), whether it can wait in
 * the outbox, how the busy-session queue counter moves, and which commands the inline slash menu
 * should offer.
 */

sealed interface ComposerSend {
    data object Empty : ComposerSend

    data class Command(val name: String, val arguments: String) : ComposerSend

    /** A plain prompt. [canQueueOffline] is false when it carries attachments (those need the server). */
    data class Prompt(val text: String, val canQueueOffline: Boolean) : ComposerSend
}

private val SLASH_COMMAND = Regex("^/([A-Za-z0-9_-]+)\\s*(.*)$", RegexOption.DOT_MATCHES_ALL)

fun planSend(text: String, attachmentCount: Int, commands: List<Command>): ComposerSend {
    val trimmed = text.trim()
    if (trimmed.isEmpty() && attachmentCount == 0) return ComposerSend.Empty
    val match = SLASH_COMMAND.find(trimmed)
    val name = match?.groupValues?.get(1)
    val known = attachmentCount == 0 && name != null && commands.any { it.name == name }
    if (known && name != null) {
        return ComposerSend.Command(name, match.groupValues.get(2).trim())
    }
    return ComposerSend.Prompt(trimmed, canQueueOffline = attachmentCount == 0 && trimmed.isNotEmpty())
}

/** A prompt sent while a turn is running is queued by the server; the chip counts it immediately. */
fun queuedAfterSend(busy: Boolean, queued: Int): Int = if (busy) queued + 1 else queued

/** Undo that optimistic count when the request never reached the server. */
fun queuedAfterFailedSend(busy: Boolean, queued: Int): Int = if (busy) (queued - 1).coerceAtLeast(0) else queued

/**
 * A status refresh/poll is authoritative: once the session is idle the server has drained its
 * queue, so a stale optimistic count (and its "Cancel queued") must disappear even if the
 * `session.idle` event was missed.
 */
fun queuedAfterStatus(statusType: String?, queued: Int): Int = if (statusType == "idle") 0 else queued

/**
 * The partial command name while the composer holds `/name` (no space yet), else null. Drives the
 * inline suggestions above the composer; once arguments start, suggestions get out of the way.
 */
fun commandQuery(input: String): String? {
    if (!input.startsWith("/")) return null
    val rest = input.substring(1)
    if (rest.any { it == ' ' || it == '\t' || it == '\n' }) return null
    return rest
}

fun matchingCommands(commands: List<Command>, query: String): List<Command> =
    commands.asSequence()
        .filter { it.name.startsWith(query, ignoreCase = true) }
        .take(6)
        .toList()
