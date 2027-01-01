package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.cache.OutboxItem
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Session
import dev.opencode.mobile.data.model.SessionStatus
import dev.opencode.mobile.data.model.Todo
import dev.opencode.mobile.data.net.Protocol

/** Colour role for a status chip; the UI maps it through `OcTheme.colors`. */
enum class BadgeTone { LINK, ORANGE, GREEN, PURPLE, RED, MUTED }

/**
 * A session-level chip (Working, Retrying, Shared, Reverted). Pure so the mapping from API state
 * to what the chat says is unit-tested without a server.
 */
data class SessionBadge(val label: String, val tone: BadgeTone)

fun sessionBadges(session: Session?, status: SessionStatus?, sharedMasked: Boolean = false): List<SessionBadge> = buildList {
    when (status?.type) {
        "busy" -> add(SessionBadge("Working", BadgeTone.LINK))
        // 1.x reports the retry delay in `next`; 2.x maps execution retries to the same type.
        "retry" -> add(SessionBadge("Retrying", BadgeTone.ORANGE))
        else -> Unit
    }
    if (!sharedMasked && !session?.share?.url.isNullOrBlank()) add(SessionBadge("Shared", BadgeTone.GREEN))
    if (session?.revert != null) add(SessionBadge("Reverted", BadgeTone.PURPLE))
}

/** Share links were removed in opencode 2.0; the sheet shows a helper state instead of a dead action. */
fun sharingSupported(protocol: Protocol): Boolean = protocol != Protocol.V2

/**
 * 1.18.31 keeps `session.share` populated after unshare. Screens mask it locally; the chat status
 * chip reads the same process-wide mask so it doesn't keep saying "Shared" after the user stops.
 */
object UnsharedSessions {
    private val masked: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())

    fun mask(sessionId: String?) {
        if (!sessionId.isNullOrBlank()) masked.add(sessionId)
    }

    fun unmask(sessionId: String?) {
        if (!sessionId.isNullOrBlank()) masked.remove(sessionId)
    }

    fun isMasked(sessionId: String?): Boolean = !sessionId.isNullOrBlank() && sessionId in masked
}

/** The compact todo summary shown in the collapsed panel. */
data class TodoProgress(val done: Int, val total: Int, val next: Todo?) {
    val fraction: Float get() = if (total > 0) done.toFloat() / total else 0f
}

fun todoProgress(todos: List<Todo>): TodoProgress = TodoProgress(
    done = todos.count { it.status == "completed" },
    total = todos.size,
    next = todos.firstOrNull { it.status == "in_progress" } ?: todos.firstOrNull { it.status == "pending" },
)

fun todoStatusLabel(status: String): String = when (status) {
    "completed" -> "Completed"
    "in_progress" -> "In progress"
    "cancelled" -> "Cancelled"
    else -> "Pending"
}

/**
 * Reasoning levels are ordered by strength rather than by whatever order `/api/model` returns.
 * Unknown ids follow the known ones so a server can add a level without breaking the menu.
 */
object ReasoningVariants {
    private val rank = listOf("minimal", "low", "medium", "high", "xhigh", "max")

    fun ordered(variants: List<String>): List<String> = variants
        .filter { it.isNotBlank() }
        .distinct()
        .sortedWith(compareBy({ rank.indexOf(it.lowercase()).let { index -> if (index < 0) rank.size else index } }, { it.lowercase() }))

    fun label(id: String): String = when (id.lowercase()) {
        "minimal" -> "Minimal"
        "low" -> "Low"
        "medium" -> "Medium"
        "high" -> "High"
        "xhigh" -> "Extra high"
        "max" -> "Max"
        else -> id.replaceFirstChar { it.uppercase() }
    }

    /** A selected variant only applies when the model still offers it. */
    fun effective(selected: String?, available: List<String>): String? =
        selected?.takeIf { it.isNotBlank() && it in available }
}

/** The model the session last answered with, used when the user hasn't picked one explicitly. */
fun effectiveModelOption(messages: List<MessageData>, models: List<ModelOption>): ModelOption? {
    val info = messages.lastOrNull { it.info.role == "assistant" }?.info ?: return null
    return models.firstOrNull { it.providerId == info.providerID && it.modelId == info.modelID }
}

/** The reasoning level that model was last used with, when it still offers that level. */
fun effectiveReasoningVariant(messages: List<MessageData>, model: ModelOption?): String? {
    if (model == null) return null
    val variant = messages.lastOrNull { it.info.role == "assistant" }?.info?.variant
    return ReasoningVariants.effective(variant, model.variants)
}

/** Queued prompts for one session, oldest first; failed items stay in place for retry/delete. */
fun orderedOutbox(items: List<OutboxItem>): List<OutboxItem> = items.sortedBy { it.createdAt }

data class OutboxSummary(val waiting: Int = 0, val failed: Int = 0) {
    val total: Int get() = waiting + failed
}

fun outboxSummary(items: List<OutboxItem>): OutboxSummary =
    OutboxSummary(waiting = items.count { it.error == null }, failed = items.count { it.error != null })
