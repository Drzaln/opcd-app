package dev.opencode.mobile.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType

/**
 * The update prompt in the redesigned language: a clear primary action, a quiet "Later", progress
 * while downloading, and a retry when a known release failed. The shell's `UpdateHost`
 * (ui/shell/AppOverlays.kt) renders the same [UpdateState] today; integration (.7) can delegate
 * that host to this composable without touching the model.
 *
 * Copy stays honest about the install caveat: Android shows its own confirmation, installs must be
 * allowed for the app, and the APK has to be signed with the key of the installed build.
 */
@Composable
fun UpdateDialog(
    state: UpdateState,
    onDownload: (String) -> Unit,
    onInstall: (java.io.File) -> Unit,
    onDismiss: () -> Unit,
    onRetry: (String) -> Unit = onDownload,
) {
    when (state) {
        UpdateState.Idle -> Unit

        is UpdateState.Available -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Title("Update available", "v${state.version}") },
            text = {
                Column {
                    Text(
                        "opencode mobile v${state.version} is ready to download from GitHub Releases.",
                        style = OcType.body(),
                        color = OcTheme.colors.textBody,
                    )
                    Spacer(Modifier.height(OcSpace.sm))
                    Text(
                        "Android will ask you to confirm the install. If installs are blocked for opencode, allow them and try again.",
                        style = OcType.meta(),
                        color = OcTheme.colors.textSecondary,
                    )
                }
            },
            confirmButton = {
                Button(onClick = { onDownload(state.version) }) { Text("Download & install") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Later") } },
        )

        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Title("Downloading update", "v${state.version}") },
            text = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            "  ${state.progress}%",
                            style = OcType.body(),
                            color = OcTheme.colors.textBody,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { state.progress / 100f },
                        modifier = Modifier.fillMaxWidth().padding(top = OcSpace.sm),
                    )
                    Text(
                        "Keep the app open until the download finishes.",
                        style = OcType.meta(),
                        color = OcTheme.colors.textSecondary,
                        modifier = Modifier.padding(top = OcSpace.sm),
                    )
                }
            },
            confirmButton = {},
        )

        is UpdateState.Ready -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Title("Ready to install", "v${state.version}") },
            text = {
                Column {
                    Text(
                        "Android will ask you to confirm installing v${state.version}. If installs are blocked, allow them for opencode and tap Install again.",
                        style = OcType.body(),
                        color = OcTheme.colors.textBody,
                    )
                    Spacer(Modifier.height(OcSpace.sm))
                    Text(
                        "The update must be signed with the same key as the installed app, or Android will refuse it.",
                        style = OcType.meta(),
                        color = OcTheme.colors.textSecondary,
                    )
                }
            },
            confirmButton = { Button(onClick = { onInstall(state.file) }) { Text("Install") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Later") } },
        )

        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Title("Update failed", null) },
            text = {
                Text(state.message, style = OcType.body(), color = OcTheme.colors.textBody)
            },
            confirmButton = {
                val version = state.version
                if (version != null) {
                    Button(onClick = { onRetry(version) }) { Text("Try again") }
                } else {
                    Button(onClick = onDismiss) { Text("OK") }
                }
            },
            dismissButton = if (state.version != null) {
                { TextButton(onClick = onDismiss) { Text("Close") } }
            } else {
                null
            },
        )
    }
}

@Composable
private fun Title(title: String, version: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = OcType.appBarTitle(), color = OcTheme.colors.textPrimary)
        if (version != null) {
            Spacer(Modifier.size(OcSpace.sm))
            StatusPill(version, OcTheme.colors.link)
        }
    }
}
