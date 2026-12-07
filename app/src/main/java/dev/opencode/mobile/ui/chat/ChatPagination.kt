package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.MessageData

/**
 * Paging rules for the chat list, kept pure so they can be tested without a server.
 *
 * The server returns newest-first pages; the compat layer reverses each page to ascending. These
 * helpers merge a page without reordering what is already on screen and keep the "load older"
 * trigger conservative: a reader parked above the fold must not be yanked by a prepend.
 */

/** Prepends an older page, dropping duplicates, and leaves the existing order untouched. */
fun mergeOlderMessages(existing: List<MessageData>, older: List<MessageData>): List<MessageData> {
    if (older.isEmpty()) return existing
    val existingIds = existing.mapTo(HashSet(existing.size)) { it.info.id }
    return older.filterNot { it.info.id in existingIds } + existing
}

/**
 * Merges a newest page into the loaded history. Keeps anything above the page that the page does
 * not contain (older pages the user loaded), then sorts by creation time.
 */
fun mergeNewestMessages(existing: List<MessageData>, page: List<MessageData>): List<MessageData> {
    if (existing.isEmpty() || page.isEmpty()) {
        return (page.ifEmpty { existing }).sortedBy { it.info.time?.created ?: 0L }
    }
    val pageIds = page.mapTo(HashSet(page.size)) { it.info.id }
    val pageFirstTime = page.first().info.time?.created ?: Long.MIN_VALUE
    val older = existing.filter { it.info.id !in pageIds && (it.info.time?.created ?: Long.MIN_VALUE) < pageFirstTime }
    return (older + page).sortedBy { it.info.time?.created ?: 0L }
}

/**
 * Auto-load older only after the user has scrolled the list themselves, and never while a page is
 * already in flight. The explicit "Load older messages" button bypasses this.
 */
fun shouldAutoLoadOlder(
    firstVisibleIndex: Int,
    hasMore: Boolean,
    loadingOlder: Boolean,
    userHasScrolled: Boolean,
): Boolean = hasMore && !loadingOlder && userHasScrolled && firstVisibleIndex <= 1

/** Index of the item with [key] in a freshly built entry list; -1 when the page was replaced. */
fun indexOfEntry(entries: List<ChatEntry>, key: Any?): Int {
    if (key == null) return -1
    return entries.indexOfFirst { it.key == key }
}

/** Converts an entry index to the LazyColumn item index (the "load older" row is item 0). */
fun lazyItemIndex(entryIndex: Int, hasLoadOlderHeader: Boolean): Int =
    if (entryIndex < 0) -1 else entryIndex + if (hasLoadOlderHeader) 1 else 0

/**
 * How many messages a refresh should ask for. After the first full page only the tail is fetched,
 * enough to cover every live part plus a few messages, so a normal turn costs one small page.
 */
fun refreshLimit(tail: Boolean, liveParts: Int, pageSize: Int, tailSize: Int): Int =
    if (tail) (liveParts + 4).coerceIn(tailSize, pageSize) else pageSize

/**
 * A tail page that is completely new means the live stream was down for a while; fall back to a
 * full page instead of leaving a hole in the history.
 */
fun tailHasGap(tail: Boolean, pageCount: Int, limit: Int, pageFirstId: String?, existingIds: Set<String>): Boolean =
    tail && pageCount >= limit && pageFirstId != null && pageFirstId !in existingIds
