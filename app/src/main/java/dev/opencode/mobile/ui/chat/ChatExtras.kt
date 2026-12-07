package dev.opencode.mobile.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.cache.OutboxItem
import dev.opencode.mobile.data.model.Session
import dev.opencode.mobile.data.model.SessionStatus
import dev.opencode.mobile.data.model.Todo
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.LocalToaster
import dev.opencode.mobile.ui.common.OcCard
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.SheetDivider
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.common.shortenPath
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Collapsible todos with real `/todo` (or SSE `todo.updated`) data: done/total, a progress bar,
 * the next item while collapsed, and distinct icons/colours for pending, in-progress, completed and
 * cancelled. Renders nothing when the session has no todos (including 2.x servers).
 */
@Composable
fun ChatTodos(todos: List<Todo>, modifier: Modifier = Modifier) {
    if (todos.isEmpty()) return
    val progress = remember(todos) { todoProgress(todos) }
    val stateKey = remember(todos) { todos.joinToString("|") { it.id } }
    var expanded by rememberSaveable(stateKey) { mutableStateOf(false) }
    var touched by rememberSaveable(stateKey) { mutableStateOf(false) }
    val active = progress.next?.status == "in_progress"
    LaunchedEffect(active) { if (!touched && active) expanded = true }
    val c = OcTheme.colors
    OcCard(modifier.padding(horizontal = OcSpace.list, vertical = OcSpace.xs)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = OcSize.touch)
                .clickable(role = Role.Button) {
                    touched = true
                    expanded = !expanded
                }
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Checklist, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(OcSize.iconSmall))
            Spacer(Modifier.width(OcSpace.sm))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Todos",
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.width(OcSpace.sm))
                    Text(
                        "${progress.done}/${progress.total}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (progress.done == progress.total) c.green else c.textSecondary,
                    )
                }
                if (!expanded) {
                    val next = progress.next
                    Text(
                        when {
                            next != null -> (if (next.status == "in_progress") "Now: " else "Next: ") + next.content
                            progress.total > 0 -> "All done"
                            else -> ""
                        },
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Hide todos" else "Show todos",
                tint = c.textSecondary,
                modifier = Modifier.size(OcSize.iconSmall),
            )
        }
        LinearProgressIndicator(
            progress = { progress.fraction },
            modifier = Modifier.fillMaxWidth().height(3.dp).padding(horizontal = OcSpace.md),
            color = if (progress.done == progress.total) c.green else c.link,
            trackColor = c.surfaceVariant,
        )
        AnimatedVisibility(visible = expanded, enter = expandVertically(), exit = shrinkVertically()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(start = OcSpace.md, end = OcSpace.md, top = OcSpace.xs, bottom = OcSpace.sm),
            ) {
                todos.forEach { todo -> TodoRow(todo) }
            }
        }
    }
}

@Composable
private fun TodoRow(todo: Todo) {
    val c = OcTheme.colors
    val color = when (todo.status) {
        "completed" -> c.green
        "in_progress" -> c.link
        "cancelled" -> c.textSecondary
        else -> c.textSecondary
    }
    val icon: ImageVector = when (todo.status) {
        "completed" -> Icons.Filled.CheckCircle
        "in_progress" -> Icons.Filled.PlayCircle
        "cancelled" -> Icons.Filled.Cancel
        else -> Icons.Filled.RadioButtonUnchecked
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = OcSpace.xs)
            .semantics(mergeDescendants = true) { stateDescription = todoStatusLabel(todo.status) },
        verticalAlignment = Alignment.Top,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(OcSize.iconSmall).padding(top = 1.dp))
        Spacer(Modifier.width(OcSpace.sm))
        Text(
            todo.content,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = if (todo.status == "cancelled") c.textSecondary else c.textBody,
            textDecoration = if (todo.status == "completed" || todo.status == "cancelled") TextDecoration.LineThrough else null,
            modifier = Modifier.weight(1f),
        )
        if (todo.priority == "high" || todo.priority == "urgent") {
            Spacer(Modifier.width(OcSpace.xs))
            StatusPill("High", c.orange, dot = false)
        }
    }
}

/**
 * Prompts queued while the server was unreachable (the on-disk outbox): waiting items send
 * themselves when the connection returns; failed ones keep the server's answer and offer Retry.
 */
@Composable
fun ChatOutbox(
    items: List<OutboxItem>,
    onRetry: (String) -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val ordered = remember(items) { orderedOutbox(items) }
    val summary = remember(ordered) { outboxSummary(ordered) }
    val c = OcTheme.colors
    Column(
        modifier.fillMaxWidth().padding(horizontal = OcSpace.list, vertical = OcSpace.xs),
        verticalArrangement = Arrangement.spacedBy(OcSpace.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Schedule, contentDescription = null, tint = c.orange, modifier = Modifier.size(OcSize.iconSmall))
            Spacer(Modifier.width(OcSpace.sm))
            Text(
                "Queued prompts",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Spacer(Modifier.width(OcSpace.sm))
            StatusPill("${summary.total} queued", if (summary.failed > 0) c.red else c.orange, dot = false)
        }
        Text(
            when {
                summary.failed > 0 && summary.waiting > 0 ->
                    "${summary.failed} failed · ${summary.waiting} still go out when the server answers."
                summary.failed > 0 -> "Failed prompts stay here until you retry or delete them."
                else -> "They send by themselves when the server answers."
            },
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = c.textSecondary,
        )
        ordered.forEach { item -> OutboxCard(item, onRetry, onRemove) }
    }
}

@Composable
private fun OutboxCard(item: OutboxItem, onRetry: (String) -> Unit, onRemove: (String) -> Unit) {
    val c = OcTheme.colors
    val failed = item.error != null
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(OcRadius.card))
            .background(if (failed) c.errorBg else c.surface)
            .border(1.dp, if (failed) c.red.copy(alpha = 0.35f) else c.border, RoundedCornerShape(OcRadius.card)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = OcSpace.md, end = OcSpace.md, top = OcSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (failed) Icons.Outlined.ErrorOutline else Icons.Filled.Schedule,
                contentDescription = null,
                tint = if (failed) c.errorText else c.orange,
                modifier = Modifier.size(OcSize.iconSmall),
            )
            Spacer(Modifier.width(OcSpace.xs))
            Text(
                if (failed) "Couldn't send" else "Waiting to send",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (failed) c.errorText else c.textSecondary,
            )
            Spacer(Modifier.weight(1f))
            Text(relativeQueuedTime(item.createdAt), fontSize = 10.sp, color = c.faint)
        }
        Text(
            item.text,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = c.textPrimary,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
        )
        item.error?.let { error ->
            Text(
                error,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = c.errorText,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = OcSpace.md)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = OcSpace.md, end = OcSpace.xs, bottom = OcSpace.xxs),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (failed) {
                TextButton(
                    onClick = { onRetry(item.id) },
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Retry") }
            }
            TextButton(
                onClick = { onRemove(item.id) },
                modifier = Modifier.heightIn(min = OcSize.touch),
            ) { Text(if (failed) "Delete" else "Cancel", color = c.textSecondary) }
        }
    }
}

/** Working / Retrying / Shared / Reverted chips for the status strip; no-op when the session is idle. */
@Composable
fun ChatSessionStatus(session: Session?, status: SessionStatus?, modifier: Modifier = Modifier) {
    val sharedMasked = UnsharedSessions.isMasked(session?.id)
    val badges = remember(
        session?.share?.url,
        session?.revert?.messageID,
        status?.type,
        status?.attempt,
        sharedMasked,
    ) { sessionBadges(session, status, sharedMasked) }
    if (badges.isEmpty()) return
    val c = OcTheme.colors
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(OcSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (badge in badges) {
            StatusPill(badge.label, badgeColor(badge.tone))
        }
    }
}

@Composable
private fun badgeColor(tone: BadgeTone): Color {
    val c = OcTheme.colors
    return when (tone) {
        BadgeTone.LINK -> c.link
        BadgeTone.ORANGE -> c.orange
        BadgeTone.GREEN -> c.green
        BadgeTone.PURPLE -> c.purple
        BadgeTone.RED -> c.red
        BadgeTone.MUTED -> c.textSecondary
    }
}

/**
 * Reasoning-level chip ordered minimal→max, with the model's supported levels and the effective
 * per-session pick. Kept separate from the composer's inline chip so the chat core can swap to it
 * without duplicating the control.
 */
@Composable
fun ReasoningVariantChip(
    variants: List<String>,
    selected: String?,
    effective: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (variants.isEmpty()) return
    val ordered = remember(variants) { ReasoningVariants.ordered(variants) }
    val checked = ReasoningVariants.effective(selected ?: effective, ordered)
    var expanded by remember { mutableStateOf(false) }
    val c = OcTheme.colors
    Box(modifier) {
        Row(
            Modifier
                .heightIn(min = OcSize.touch)
                .clip(RoundedCornerShape(OcRadius.control))
                .background(c.surfaceVariant)
                .focusRing()
                .clickable(role = Role.Button) { expanded = true }
                .padding(start = OcSpace.md, end = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Reasoning", fontSize = 11.sp, color = c.textSecondary)
            Spacer(Modifier.width(OcSpace.xs + 2.dp))
            Text(
                checked?.let(ReasoningVariants::label) ?: "Default",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (checked != null) c.textPrimary else c.textBody,
                maxLines = 1,
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Default reasoning") },
                onClick = { onSelect(null); expanded = false },
                leadingIcon = { if (checked == null) Icon(Icons.Filled.Check, contentDescription = "selected") },
            )
            for (variant in ordered) {
                DropdownMenuItem(
                    text = { Text(ReasoningVariants.label(variant)) },
                    onClick = { onSelect(variant); expanded = false },
                    leadingIcon = { if (variant == checked) Icon(Icons.Filled.Check, contentDescription = "selected") },
                )
            }
        }
    }
}

/**
 * Session actions sheet: summarize, diff, share/unshare/copy link (with an explicit "not available
 * on opencode 2.x" helper state), copy id, undo a staged revert and stop the current turn.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatSessionSheet(
    serverId: String,
    session: Session?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSummarize: () -> Unit,
    onViewDiff: () -> Unit,
    onUndoRevert: () -> Unit,
    onStop: () -> Unit,
    onRefresh: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as? OpenCodeApp
    val clipboard = LocalClipboardManager.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    var server by remember(serverId) { mutableStateOf<ServerConfig?>(null) }
    var shareSupported by remember(session?.id) { mutableStateOf<Boolean?>(null) }
    var checkFailed by remember(session?.id) { mutableStateOf(false) }
    var maskedUnshare by remember(session?.id) { mutableStateOf(false) }
    var shareUrl by remember(session?.id) { mutableStateOf(session?.share?.url?.takeIf { it.isNotBlank() }) }
    var sharing by remember(session?.id) { mutableStateOf(false) }
    var error by remember(session?.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(serverId, session?.id, app) {
        if (app == null) {
            checkFailed = true
            return@LaunchedEffect
        }
        val config = runCatching { app.serverStore.servers.first().firstOrNull { it.id == serverId } }.getOrNull()
        server = config
        if (config == null) {
            checkFailed = true
            return@LaunchedEffect
        }
        val protocol = runCatching { app.repository.apiFor(config).protocol() }.getOrNull()
        shareSupported = protocol?.let(::sharingSupported)
        checkFailed = protocol == null
    }
    LaunchedEffect(session?.share?.url) {
        val url = session?.share?.url?.takeIf { it.isNotBlank() }
        if (!maskedUnshare && url != null) shareUrl = url
    }

    fun createShare() {
        val current = session ?: return
        val config = server
        if (config == null || app == null) {
            error = "Still loading this session's server."
            return
        }
        sharing = true
        error = null
        scope.launch {
            val shared = runCatching {
                app.repository.apiFor(config).shareSession(current.id, current.directory.takeIf { it.isNotBlank() })
            }.getOrNull()
            val url = shared?.share?.url
            if (url.isNullOrBlank()) {
                error = "Could not create a share link."
            } else {
                maskedUnshare = false
                shareUrl = url
                UnsharedSessions.unmask(current.id)
                onRefresh()
            }
            sharing = false
        }
    }

    fun unshare() {
        val current = session ?: return
        val config = server
        if (config == null || app == null) return
        sharing = true
        error = null
        scope.launch {
            runCatching {
                app.repository.apiFor(config).unshareSession(current.id, current.directory.takeIf { it.isNotBlank() })
            }
            // 1.18.31 returns 200 but keeps `session.share` populated; mask it locally until refresh.
            maskedUnshare = true
            shareUrl = null
            UnsharedSessions.mask(current.id)
            sharing = false
            onRefresh()
        }
    }

    val c = OcTheme.colors
    OcSheet(title = "Session", onDismissRequest = onDismiss) {
        Text(
            session?.title?.ifBlank { "Untitled session" } ?: "Session",
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        session?.directory?.takeIf { it.isNotBlank() }?.let { directory ->
            Text(
                shortenPath(directory, keep = 3),
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(OcSpace.sm))
        SessionSheetAction(Icons.Filled.Compress, "Summarize session", onSummarize, enabled = session != null)
        SessionSheetAction(Icons.AutoMirrored.Outlined.ViewSidebar, "View session diff", onViewDiff)
        when {
            session == null -> SessionSheetAction(
                Icons.Filled.Share,
                "Share link",
                {},
                enabled = false,
                supporting = "Session still loading",
            )
            shareSupported == false -> SessionSheetAction(
                Icons.Filled.LinkOff,
                "Share link",
                {},
                enabled = false,
                supporting = "Not available on opencode 2.x",
            )
            shareSupported == null -> SessionSheetAction(
                Icons.Filled.Share,
                "Share link",
                {},
                enabled = false,
                supporting = if (checkFailed) "Can't check share support right now" else "Checking opencode version…",
            )
            shareUrl != null -> {
                SessionSheetAction(
                    Icons.Filled.Link,
                    "Copy share link",
                    {
                        clipboard.setText(AnnotatedString(shareUrl.orEmpty()))
                        toaster.show("Share link copied")
                    },
                )
                SessionSheetAction(
                    Icons.Filled.LinkOff,
                    if (sharing) "Removing share link…" else "Stop sharing",
                    { if (!sharing) unshare() },
                    enabled = !sharing,
                    supporting = "Anyone with the link can view this session",
                )
            }
            else -> SessionSheetAction(
                Icons.Filled.Share,
                if (sharing) "Creating share link…" else "Create share link",
                { if (!sharing) createShare() },
                enabled = !sharing,
            )
        }
        error?.let { message ->
            Text(
                message,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = c.errorText,
                modifier = Modifier
                    .padding(vertical = OcSpace.xs)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        SessionSheetAction(
            Icons.Filled.ContentCopy,
            "Copy session ID",
            {
                clipboard.setText(AnnotatedString(session?.id.orEmpty()))
                toaster.show("Session ID copied")
            },
            enabled = session != null,
        )
        if (session?.revert != null) {
            SheetDivider(Modifier.padding(vertical = OcSpace.xs))
            SessionSheetAction(Icons.AutoMirrored.Filled.Undo, "Undo revert", onUndoRevert)
        }
        if (busy) {
            SheetDivider(Modifier.padding(vertical = OcSpace.xs))
            SessionSheetAction(Icons.Filled.Stop, "Stop the current turn", onStop, danger = true)
        }
        Spacer(Modifier.height(OcSpace.sm))
    }
}

@Composable
private fun SessionSheetAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    danger: Boolean = false,
    supporting: String? = null,
) {
    val c = OcTheme.colors
    val color = when {
        !enabled -> c.faint
        danger -> c.red
        else -> c.textPrimary
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = OcSize.touch)
            .clip(RoundedCornerShape(OcRadius.control))
            .focusRing(enabled = enabled)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = OcSpace.sm, vertical = OcSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) (if (danger) c.red else c.textSecondary) else c.faint, modifier = Modifier.size(OcSize.icon))
        Spacer(Modifier.width(OcSpace.md))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 14.sp, lineHeight = 19.sp, color = color)
            if (supporting != null) {
                Text(supporting, fontSize = 11.sp, lineHeight = 15.sp, color = if (enabled) c.textSecondary else c.faint)
            }
        }
    }
}

/** One-shot cache housekeeping when a chat opens; renders nothing. */
@Composable
internal fun ChatExtrasBootstrap() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        if (now - lastChatCacheSweep > CACHE_SWEEP_INTERVAL_MS) {
            lastChatCacheSweep = now
            withContext(Dispatchers.IO) { AttachmentCache.sweep(context, now) }
        }
    }
}

@Volatile private var lastChatCacheSweep = 0L
private const val CACHE_SWEEP_INTERVAL_MS = 6L * 3600 * 1000

private fun relativeQueuedTime(createdAt: Long): String {
    val now = System.currentTimeMillis()
    if (now - createdAt < 60_000L) return "just now"
    return android.text.format.DateUtils.getRelativeTimeSpanString(
        createdAt,
        now,
        android.text.format.DateUtils.MINUTE_IN_MILLIS,
    ).toString()
}
