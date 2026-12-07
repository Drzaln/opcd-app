package dev.opencode.mobile.data.cache

/** What the outbox banner shows for one queued prompt. */
enum class OutboxRowStatus { WAITING, FAILED }

data class OutboxRow(
    val id: String,
    val text: String,
    val status: OutboxRowStatus,
    val error: String?,
    /** "just now", "4m ago", … for the queued prompt's timestamp. */
    val age: String,
)

/**
 * Read-only view of the outbox for the chat extras workstream (.2.2): one model for the banner and
 * its rows, including the empty state. Pure, so the copy/ordering is unit-tested.
 */
data class OutboxSummary(
    val rows: List<OutboxRow> = emptyList(),
    val waiting: Int = 0,
    val failed: Int = 0,
) {
    val isEmpty: Boolean get() = rows.isEmpty()

    /** One-line banner title; null when there is nothing queued. */
    val title: String?
        get() = when {
            rows.isEmpty() -> null
            failed == 0 && waiting == 1 -> "1 prompt waiting to send"
            failed == 0 -> "$waiting prompts waiting to send"
            waiting == 0 && failed == 1 -> "1 prompt couldn't send"
            waiting == 0 -> "$failed prompts couldn't send"
            else -> "$waiting waiting · $failed couldn't send"
        }

    /** Supporting line; explains the automatic retry without promising it for refused prompts. */
    val body: String?
        get() = when {
            rows.isEmpty() -> null
            failed > 0 -> "Retry after fixing it, or delete it. Nothing is sent twice."
            else -> "They go out in order as soon as the server is back."
        }
}

object OutboxView {

    fun summarize(items: List<OutboxItem>, now: Long = System.currentTimeMillis(), maxText: Int = 140): OutboxSummary {
        if (items.isEmpty()) return OutboxSummary()
        val rows = items.sortedWith(compareBy({ it.createdAt }, { it.id })).map { item ->
            OutboxRow(
                id = item.id,
                text = item.text.trim().let { if (it.length > maxText) it.take(maxText).trimEnd() + "…" else it },
                status = if (item.error != null) OutboxRowStatus.FAILED else OutboxRowStatus.WAITING,
                error = item.error,
                age = relative(item.createdAt, now),
            )
        }
        return OutboxSummary(
            rows = rows,
            waiting = rows.count { it.status == OutboxRowStatus.WAITING },
            failed = rows.count { it.status == OutboxRowStatus.FAILED },
        )
    }

    /** Compact age for queued prompts; never negative if the clock moved backwards. */
    fun relative(createdAt: Long, now: Long = System.currentTimeMillis()): String {
        val seconds = ((now - createdAt) / 1000).coerceAtLeast(0)
        return when {
            seconds < 45 -> "just now"
            seconds < 3600 -> "${seconds / 60}m ago"
            seconds < 24 * 3600 -> "${seconds / 3600}h ago"
            else -> "${seconds / (24 * 3600)}d ago"
        }
    }
}
