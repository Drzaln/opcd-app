package dev.opencode.mobile.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.Segmented
import dev.opencode.mobile.ui.diff.DiffScreen
import dev.opencode.mobile.ui.file.FileViewerScreen
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType

/**
 * The wide chat's review pane: the session (or one message's) changes beside the conversation,
 * with a read-only preview for a file opened from a diff. Sizing, resizing (drag / TalkBack) and
 * hiding are the pane state's job (MainActivity + SplitPane.kt); this composable only fills its
 * slot and offers the close/back affordances.
 */
@Composable
fun ReviewPane(
    appVm: AppViewModel,
    serverId: String,
    sessionId: String,
    messageId: String?,
    onClose: () -> Unit,
    onEditFile: (String) -> Unit,
    onAskAgent: (String) -> Unit,
) {
    val c = OcTheme.colors
    var segment by rememberSaveable(sessionId, messageId) { mutableStateOf(0) }
    var selectedPath by remember(sessionId, messageId) { mutableStateOf<String?>(null) }
    val title = if (segment == 1 && selectedPath != null) selectedPath!!.substringAfterLast('/') else "Review"
    Column(Modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).statusBarsPadding().padding(horizontal = OcSpace.xs, vertical = OcSpace.xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (segment == 1) {
                OcIconButton(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back to changes",
                    onClick = { segment = 0 },
                )
            }
            Column(Modifier.weight(1f).padding(start = if (segment == 1) 0.dp else OcSpace.sm)) {
                Text(
                    title,
                    style = OcType.appBarTitle(),
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (messageId != null) "This message" else "Session changes",
                    style = OcType.meta(),
                    color = c.textSecondary,
                    maxLines = 1,
                )
            }
            if (segment == 0) {
                Segmented(
                    labels = listOf("Changes", "File"),
                    selected = segment,
                    onSelect = { segment = it },
                )
            } else if (selectedPath != null) {
                TextButton(
                    onClick = { selectedPath?.let(onEditFile) },
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Edit", fontSize = 12.sp) }
            }
            OcIconButton(Icons.Filled.Close, contentDescription = "Close review pane", onClick = onClose)
        }
        HorizontalDivider(color = c.border)
        Box(Modifier.fillMaxSize()) {
            when (segment) {
                0 -> DiffScreen(
                    appVm = appVm,
                    serverId = serverId,
                    sessionId = sessionId,
                    messageId = messageId,
                    onBack = onClose,
                    onOpenFile = { path, _ ->
                        selectedPath = path
                        segment = 1
                    },
                    embedded = true,
                    onAskAgent = onAskAgent,
                )
                else -> {
                    val path = selectedPath
                    if (path == null) {
                        Column(
                            Modifier.fillMaxSize().padding(OcSpace.xl),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Spacer(Modifier.weight(1f))
                            EmptyState(
                                icon = Icons.AutoMirrored.Outlined.Article,
                                title = "No file open",
                                body = "Open a file from a change to preview it here.",
                                action = "Back to changes",
                                onAction = { segment = 0 },
                            )
                            Spacer(Modifier.weight(1f))
                        }
                    } else {
                        FileViewerScreen(
                            appVm = appVm,
                            serverId = serverId,
                            path = path,
                            line = null,
                            onBack = { selectedPath = null; segment = 0 },
                            embedded = true,
                        )
                    }
                }
            }
        }
    }
}
