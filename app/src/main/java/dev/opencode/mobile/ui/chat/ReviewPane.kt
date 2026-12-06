package dev.opencode.mobile.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import dev.opencode.mobile.ui.common.Segmented
import dev.opencode.mobile.ui.diff.DiffScreen
import dev.opencode.mobile.ui.file.FileViewerScreen
import dev.opencode.mobile.ui.theme.OcTheme

/**
 * The wide chat's review pane: the session (or one message's) changes beside the conversation, with
 * a read-only file preview for a file tapped in the diff. Sizing, resizing and hiding are the pane
 * state's job (see MainActivity and SplitPane.kt).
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
    Column(Modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).statusBarsPadding().padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Segmented(
                labels = listOf("Changes", "File"),
                selected = segment,
                onSelect = { segment = it },
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (messageId != null) "This message" else "Session",
                fontSize = 11.sp,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (segment == 1 && selectedPath != null) {
                TextButton(onClick = { selectedPath?.let(onEditFile) }) { Text("Edit", fontSize = 12.sp) }
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "Close review pane", tint = c.textSecondary, modifier = Modifier.size(18.dp))
            }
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
                    onOpenFile = { path, _ -> selectedPath = path; segment = 1 },
                    embedded = true,
                    onAskAgent = onAskAgent,
                )
                else -> {
                    val path = selectedPath
                    if (path == null) {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("No file open", color = c.textPrimary, fontSize = 14.sp)
                                Text("Tap a file in Changes to preview it here.", color = c.textSecondary, fontSize = 12.sp)
                            }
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
