package dev.opencode.mobile.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.SharedPayload
import dev.opencode.mobile.data.model.Session
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.SearchField
import dev.opencode.mobile.ui.common.SheetDivider
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.common.shortenPath
import dev.opencode.mobile.ui.sessions.SessionFilters
import dev.opencode.mobile.ui.sessions.relativeTime
import dev.opencode.mobile.ui.sessions.sessionTimestamp
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lets the user pick the destination session for an incoming Android share. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareTargetSheet(
    appVm: AppViewModel,
    server: ServerConfig,
    directory: String?,
    payload: SharedPayload,
    onDismiss: () -> Unit,
    /** [sessionId] is null for "New session". */
    onPick: (String?) -> Unit,
) {
    val c = OcTheme.colors
    val dir = directory?.takeIf { it.isNotBlank() }
    var sessions by remember(server.id, dir) { mutableStateOf<List<Session>?>(null) }
    var error by remember(server.id, dir) { mutableStateOf<String?>(null) }
    var query by remember(server.id, dir) { mutableStateOf("") }

    LaunchedEffect(server.id, dir) {
        sessions = null
        error = null
        runCatching {
            withContext(Dispatchers.IO) { appVm.apiFor(server).sessions(dir) }
        }.onSuccess {
            sessions = it
        }.onFailure {
            error = it.message ?: "Couldn't list sessions"
            sessions = emptyList()
        }
    }

    val visible = remember(sessions, dir, query) {
        SessionFilters.apply(sessions.orEmpty(), dir, query)
    }

    OcSheet(title = "Share to session", onDismissRequest = onDismiss) {
        Text(
            shareSummary(payload),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = c.textSecondary,
            modifier = Modifier.padding(bottom = OcSpace.sm),
        )
        if (dir != null) {
            Text(
                shortenPath(dir),
                fontSize = 11.sp,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis,
                modifier = Modifier.padding(bottom = OcSpace.sm),
            )
        }

        ShareTargetRow(
            icon = Icons.Filled.Add,
            title = "New session",
            subtitle = "Start a chat for this folder",
            accent = true,
        ) { onPick(null) }

        Spacer(Modifier.padding(top = OcSpace.xs))
        SheetDivider()

        if (sessions != null && sessions.orEmpty().size > 4) {
            SearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Filter sessions",
                modifier = Modifier.padding(vertical = OcSpace.sm),
            )
        }

        when {
            sessions == null && error == null -> Row(
                Modifier.fillMaxWidth().padding(OcSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(OcSpace.sm))
                Text("Loading sessions…", fontSize = 13.sp, color = c.textSecondary)
            }
            !error.isNullOrBlank() -> Text(
                "Couldn't list sessions: $error",
                fontSize = 13.sp,
                color = c.errorText,
                modifier = Modifier.padding(OcSpace.md),
            )
            visible.isEmpty() -> Text(
                if (query.isBlank()) "No sessions in this folder yet." else "No matching sessions.",
                fontSize = 13.sp,
                color = c.textSecondary,
                modifier = Modifier.padding(OcSpace.md),
            )
            else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                items(visible, key = { it.id }) { session ->
                    ShareSessionRow(session) { onPick(session.id) }
                }
            }
        }
    }
}

private fun shareSummary(payload: SharedPayload): String {
    val parts = buildList {
        if (payload.text.isNotBlank()) add("chat text")
        val count = payload.attachments.size
        if (count > 0) add("$count image${if (count == 1) "" else "s"}")
    }
    return if (parts.isEmpty()) "Shared content" else "Shared: " + parts.joinToString(" + ")
}

@Composable
private fun ShareSessionRow(session: Session, onClick: () -> Unit) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = OcSize.touch)
            .clip(shape)
            .focusRing(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = OcSpace.sm, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.ChatBubbleOutline,
            contentDescription = null,
            tint = c.textSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(OcSpace.sm))
        Column(Modifier.weight(1f)) {
            Text(
                session.title.ifEmpty { "Untitled session" },
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                relativeTime(sessionTimestamp(session)),
                fontSize = 11.sp,
                color = c.textSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ShareTargetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accent: Boolean = false,
    onClick: () -> Unit,
) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = OcSize.touch)
            .clip(shape)
            .background(if (accent) c.accentSoft else Color.Transparent)
            .focusRing(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = OcSpace.sm, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (accent) c.link else c.textSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(OcSpace.sm))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                fontSize = 11.sp,
                color = c.textSecondary,
                maxLines = 1,
            )
        }
    }
}
