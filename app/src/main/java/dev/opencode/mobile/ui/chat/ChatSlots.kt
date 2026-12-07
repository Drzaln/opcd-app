package dev.opencode.mobile.ui.chat

import androidx.compose.runtime.Composable
import dev.opencode.mobile.data.cache.OutboxItem
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Todo

/**
 * Extension points for chat extras (attachments row, todos, outbox banner, variants/statuses).
 * Chat core renders a sensible default when a slot is null, so the extras workstream can replace
 * one piece without rewriting the list, rows or composer. Prompts (permissions/questions) are
 * already app-level in `AppOverlays`, so there is no prompt slot here.
 */
class ChatSlots(
    /** Above the message list, under the session status strip (e.g. an attachment tray). */
    val aboveList: (@Composable () -> Unit)? = null,
    /** Replace the built-in collapsible todos panel; the slot decides when to render. */
    val todos: (@Composable (List<Todo>) -> Unit)? = null,
    /** Replace the outbox banner under the list: items, retry(id), remove(id). */
    val outbox: (@Composable (List<OutboxItem>, (String) -> Unit, (String) -> Unit) -> Unit)? = null,
    /** Replace the composer's attachment chips row: attachments, remove(uri). */
    val composerAttachments: (@Composable (List<Attachment>, (String) -> Unit) -> Unit)? = null,
    /** Extra row at the bottom of the composer card (e.g. variants or a status line). */
    val composerFooter: (@Composable () -> Unit)? = null,
    /** Extra content under a turn's usage line (variants, retry status, agent badges). */
    val turnFooter: (@Composable (ChatEntry.Turn) -> Unit)? = null,
    /** Extra actions appended to a message's overflow menu. */
    val messageActions: (@Composable (MessageData) -> Unit)? = null,
)

/** Immutable default so the parameter doesn't force recomposition at every call site. */
val DefaultChatSlots = ChatSlots()
