package dev.opencode.mobile.ui.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.opencode.mobile.data.model.PermissionRequest
import dev.opencode.mobile.data.model.QuestionRequest
import dev.opencode.mobile.ui.common.PermissionSheet
import dev.opencode.mobile.ui.common.QuestionSheet
import dev.opencode.mobile.update.UpdateState

/**
 * App-level blocking prompts (permission + question sheets) so they are never missed, no matter
 * which screen is open. One pending request at a time; the badge shows how many are queued.
 */
@Composable
fun PromptsHost(
    permissions: List<PermissionRequest>,
    questions: List<QuestionRequest>,
    onRespondPermission: (PermissionRequest, String) -> Unit,
    onAnswerQuestion: (QuestionRequest, List<List<String>>) -> Unit,
    onRejectQuestion: (QuestionRequest) -> Unit,
) {
    permissions.firstOrNull()?.let { permission ->
        PermissionSheet(
            request = permission,
            pending = permissions.size,
            onRespond = { response -> onRespondPermission(permission, response) },
        )
    }
    questions.firstOrNull()?.let { question ->
        QuestionSheet(
            request = question,
            pending = questions.size,
            onSubmit = { answers -> onAnswerQuestion(question, answers) },
            onDismiss = { onRejectQuestion(question) },
        )
    }
}

/** The update prompt slot: available → download, downloading → progress, ready → install. */
@Composable
fun UpdateHost(
    state: UpdateState,
    onDownload: (String) -> Unit,
    onInstall: (java.io.File) -> Unit,
    onDismiss: () -> Unit,
) {
    when (state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Update available") },
            text = { Text("opencode mobile v${state.version} is available. Download and install it now?") },
            confirmButton = { TextButton(onClick = { onDownload(state.version) }) { Text("Download & install") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Later") } },
        )

        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Downloading update") },
            text = {
                Column {
                    Text("v${state.version} — ${state.progress}%")
                    LinearProgressIndicator(
                        progress = { state.progress / 100f },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {},
        )

        is UpdateState.Ready -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Ready to install") },
            text = { Text("Android will ask you to confirm installing v${state.version}. If installs are blocked, allow them for this app and tap Install again.") },
            confirmButton = { TextButton(onClick = { onInstall(state.file) }) { Text("Install") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Later") } },
        )

        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Update failed") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        )

        UpdateState.Idle -> Unit
    }
}
