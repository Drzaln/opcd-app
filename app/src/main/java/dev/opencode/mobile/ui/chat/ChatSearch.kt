package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Part

/**
 * "Find in conversation": a matcher over the messages that are already loaded. Pure so the
 * snippet/ordering rules are unit-tested without Android or a server; the panel in ChatScreen
 * only renders the hits and asks the list to reveal one.
 *
 * Covered: message text, assistant reasoning, tool titles, tool output/errors and attachment file
 * names. Matching is case-insensitive substring; every hit carries a one-line snippet and the
 * match offsets inside it, ready for an [androidx.compose.ui.text.AnnotatedString] highlight.
 */

enum class ChatSearchKind { TEXT, REASONING, TOOL_TITLE, TOOL_OUTPUT, FILE }

data class ChatSearchHit(
    /** The message whose entry should be revealed; blank ids are never indexed. */
    val messageId: String,
    val role: String,
    val kind: ChatSearchKind,
    val tool: String? = null,
    val createdAt: Long? = null,
    val snippet: String,
    val matchStart: Int,
    val matchEnd: Int,
)

/** Hard caps that keep a broad query over a tool-heavy session cheap and readable. */
const val CHAT_SEARCH_MAX_HITS = 200
const val CHAT_SEARCH_MAX_HITS_PER_MESSAGE = 8
const val CHAT_SEARCH_MAX_SOURCE_CHARS = 200_000

/** Context kept around the match in a one-line snippet. */
const val CHAT_SEARCH_SNIPPET_BEFORE = 40
const val CHAT_SEARCH_SNIPPET_AFTER = 80

fun searchChat(
    messages: List<MessageData>,
    query: String,
    maxHits: Int = CHAT_SEARCH_MAX_HITS,
): List<ChatSearchHit> {
    val needle = query.trim()
    if (needle.isEmpty() || maxHits <= 0) return emptyList()
    val hits = ArrayList<ChatSearchHit>()
    for (message in messages) {
        if (hits.size >= maxHits) break
        val messageId = message.info.id
        // Without an id the result cannot be mapped back to a turn, so it is not jumpable.
        if (messageId.isBlank()) continue
        val role = message.info.role
        val createdAt = message.info.time?.created
        var messageHits = 0
        for (part in message.parts) {
            if (messageHits >= CHAT_SEARCH_MAX_HITS_PER_MESSAGE || hits.size >= maxHits) break
            for (source in sourcesOf(part)) {
                val text = source.text.take(CHAT_SEARCH_MAX_SOURCE_CHARS)
                var from = 0
                while (messageHits < CHAT_SEARCH_MAX_HITS_PER_MESSAGE && hits.size < maxHits) {
                    val index = text.indexOf(needle, from, ignoreCase = true)
                    if (index < 0) break
                    val snippet = matchSnippet(text, index, needle.length)
                    hits += ChatSearchHit(
                        messageId = messageId,
                        role = role,
                        kind = source.kind,
                        tool = source.tool,
                        createdAt = createdAt,
                        snippet = snippet.text,
                        matchStart = snippet.start,
                        matchEnd = snippet.end,
                    )
                    messageHits++
                    from = index + needle.length.coerceAtLeast(1)
                }
            }
        }
    }
    return hits
}

/** Lazy-list turn index for a hit, resolved against the current grouping (null when it vanished). */
fun chatEntryIndexOfHit(entries: List<ChatEntry>, hit: ChatSearchHit): Int? =
    chatEntryIndexOfMessage(entries, hit.messageId)

/** The role/kind label a result row shows before its snippet. */
fun chatSearchLabel(hit: ChatSearchHit): String = when (hit.kind) {
    ChatSearchKind.TEXT -> if (hit.role == "user") "You" else "Reply"
    ChatSearchKind.REASONING -> "Thinking"
    ChatSearchKind.TOOL_TITLE -> hit.tool?.takeIf { it.isNotBlank() } ?: "Tool"
    ChatSearchKind.TOOL_OUTPUT -> hit.tool?.takeIf { it.isNotBlank() }?.let { "$it output" } ?: "Tool output"
    ChatSearchKind.FILE -> "File"
}

/** Where a match landed in a collapsed snippet; offsets index the returned one-line text. */
data class ChatSnippet(val text: String, val start: Int, val end: Int)

/**
 * Cuts a window around [matchIndex], folds every whitespace run (newlines, tabs) into one space
 * and keeps the match offsets pointing into the folded text. Ellipses mark a cut window edge.
 */
internal fun matchSnippet(text: String, matchIndex: Int, matchLength: Int): ChatSnippet {
    val start = (matchIndex - CHAT_SEARCH_SNIPPET_BEFORE).coerceAtLeast(0)
    val end = (matchIndex + matchLength + CHAT_SEARCH_SNIPPET_AFTER).coerceAtMost(text.length)
    val window = text.substring(start, end)
    val matchStartRaw = matchIndex - start
    val matchEndRaw = matchStartRaw + matchLength
    val out = StringBuilder(window.length)
    var pendingSpace = false
    var startOut = 0
    var endOut = window.length
    for (i in 0..window.length) {
        if (i == matchStartRaw) startOut = if (pendingSpace) out.length + 1 else out.length
        if (i == matchEndRaw) endOut = out.length
        if (i == window.length) break
        val ch = window[i]
        if (ch.isWhitespace()) {
            pendingSpace = out.isNotEmpty()
        } else {
            if (pendingSpace) {
                out.append(' ')
                pendingSpace = false
            }
            out.append(ch)
        }
    }
    val prefix = if (start > 0) "…" else ""
    val suffix = if (end < text.length) "…" else ""
    val snippet = prefix + out + suffix
    val matchStart = prefix.length + startOut
    return ChatSnippet(snippet, matchStart, prefix.length + endOut)
}

private data class Source(val kind: ChatSearchKind, val tool: String?, val text: String)

private fun sourcesOf(part: Part): List<Source> = when (part.type) {
    "text" -> listOf(Source(ChatSearchKind.TEXT, null, part.text))
    "reasoning" -> listOf(Source(ChatSearchKind.REASONING, null, part.text))
    "tool" -> buildList {
        val state = part.state ?: return@buildList
        state.title.takeIf { it.isNotBlank() }?.let { add(Source(ChatSearchKind.TOOL_TITLE, part.tool, it)) }
        state.output.takeIf { it.isNotBlank() }?.let { add(Source(ChatSearchKind.TOOL_OUTPUT, part.tool, it)) }
        state.error.takeIf { it.isNotBlank() }?.let { add(Source(ChatSearchKind.TOOL_OUTPUT, part.tool, it)) }
    }
    "file" -> part.filename.orEmpty().takeIf { it.isNotBlank() }
        ?.let { listOf(Source(ChatSearchKind.FILE, null, it)) }
        .orEmpty()
    else -> emptyList()
}
