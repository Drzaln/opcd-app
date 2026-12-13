package dev.opencode.mobile.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.LocalToaster
import kotlinx.coroutines.launch

/**
 * The agent chat dock, shared by the Code side column (≥ 1000 dp) and the bottom panel's Chat tab
 * (720–999 dp). It renders the same [ChatScreen] as the Sessions tab in embedded mode, with the
 * activity-scoped view model, so the conversation, composer draft and attachments carry over both
 * ways and there is never a second SSE subscriber for one session.
 *
 * Nothing in here requests focus: Ask agent only prefills the composer, and the text field takes the
 * IME on an explicit tap.
 */
@Composable
fun ChatDock(
    appVm: AppViewModel,
    serverId: String,
    sessionId: String?,
    onSession: (String?) -> Unit,
    onExpand: (String) -> Unit,
    onDiff: (String) -> Unit,
    onMessageDiff: (String, String) -> Unit,
    onOpenFile: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** True when the host layout does not pad for the navigation bar (a pushed Code route). */
    navigationBarsInset: Boolean = false,
) {
    if (sessionId == null) {
        ChatDockStart(appVm = appVm, serverId = serverId, onSession = onSession, modifier = modifier)
        return
    }
    Box(modifier.fillMaxSize()) {
        ChatScreen(
            appVm = appVm,
            serverId = serverId,
            sessionId = sessionId,
            onBack = {},
            onDiff = { onDiff(sessionId) },
            onMessageDiff = { messageId -> onMessageDiff(sessionId, messageId) },
            onOpenFile = onOpenFile,
            onOpenSession = { next -> onSession(next) },
            onSessionGone = { onSession(null) },
            embedded = true,
            sharedChatViewModel = true,
            onExpand = { onExpand(sessionId) },
            composerNavigationBars = navigationBarsInset,
        )
    }
}

/** No session yet: start one, or wait for Ask agent to create it with the selection as a draft. */
@Composable
private fun ChatDockStart(
    appVm: AppViewModel,
    serverId: String,
    onSession: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState(
            icon = Icons.AutoMirrored.Outlined.Chat,
            title = "Agent chat",
            body = "Ask about the file you're editing. Selections sent with Ask agent land here as a draft; nothing is sent until you press send.",
            action = if (creating) "Starting…" else "New session",
            onAction = {
                if (creating) return@EmptyState
                creating = true
                scope.launch {
                    val created = appVm.createSession(serverId, appVm.currentDirectory.value)
                    creating = false
                    if (created != null) onSession(created) else toaster.show("Couldn't start a chat")
                }
            },
        )
    }
}
