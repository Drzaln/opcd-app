package dev.opencode.mobile.ui.common

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.opencode.mobile.ConnectionState
import dev.opencode.mobile.ConnectionStatus
import dev.opencode.mobile.data.net.DiagnosisKind
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import dev.opencode.mobile.ui.theme.minTouchTarget

/**
 * The app-bar connection chip (Live / Checking / Offline) and its details dialog: version, latency,
 * when it was last checked, why it's offline and what to do, plus a Recheck action and the
 * ConnectionDoctor shortcuts that make sense (Open Tailscale, network settings).
 *
 * Callers wire it through the shell's connection slot; keep this signature source-compatible.
 */
@Composable
fun ConnectionIndicator(
    state: ConnectionState,
    onRecheck: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showDialog by remember { mutableStateOf(false) }
    val c = OcTheme.colors
    val color = when (state.status) {
        ConnectionStatus.CONNECTED -> c.green
        ConnectionStatus.CHECKING -> c.orange
        ConnectionStatus.OFFLINE -> c.red
    }
    val label = when (state.status) {
        ConnectionStatus.CONNECTED -> "Live"
        ConnectionStatus.CHECKING -> "Checking"
        ConnectionStatus.OFFLINE -> "Offline"
    }

    Row(
        modifier
            .minTouchTarget()
            .clip(CircleShape)
            .focusRing(CircleShape)
            .clickable(role = Role.Button) { showDialog = true }
            .padding(horizontal = OcSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(label, style = OcType.meta(), color = color)
    }

    if (showDialog) {
        val context = LocalContext.current
        val tailscaleIntent = remember(context) {
            context.packageManager.getLaunchIntentForPackage("com.tailscale.ipn")
        }
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("Connection") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(label, color)
                        state.version?.takeIf { it.isNotBlank() }?.let {
                            Spacer(Modifier.width(OcSpace.sm))
                            Text("opencode $it", style = OcType.body(), color = c.textBody, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    state.latencyMs?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (state.status == ConnectionStatus.CONNECTED) "$it ms round-trip" else "Gave up after $it ms",
                            style = OcType.body(),
                            color = c.textSecondary,
                        )
                    }
                    if (state.checkedAt > 0) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Last checked ${relativeChecked(state.checkedAt)}.",
                            style = OcType.meta(),
                            color = c.textSecondary,
                        )
                    } else if (state.status == ConnectionStatus.CHECKING) {
                        Spacer(Modifier.height(6.dp))
                        Text("First check in progress…", style = OcType.meta(), color = c.textSecondary)
                    }

                    val diagnosis = state.diagnosis
                    if (diagnosis != null) {
                        Spacer(Modifier.height(OcSpace.md))
                        Text(diagnosis.title, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                        Spacer(Modifier.height(OcSpace.xs))
                        Text(diagnosis.advice, style = OcType.body(), color = c.textBody)
                    }
                    val rawError = state.error
                    if (!rawError.isNullOrBlank() && (diagnosis == null || rawError != diagnosis.detail)) {
                        Spacer(Modifier.height(OcSpace.sm))
                        Text(
                            rawError,
                            style = OcType.mono(),
                            color = if (diagnosis == null) c.errorText else c.textSecondary,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    when (diagnosis?.kind) {
                        DiagnosisKind.TAILSCALE_OFF -> if (tailscaleIntent != null) {
                            Spacer(Modifier.height(OcSpace.xs))
                            TextButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(tailscaleIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                },
                                modifier = Modifier.minTouchTarget(),
                            ) { Text("Open Tailscale") }
                        }
                        DiagnosisKind.PHONE_OFFLINE -> {
                            Spacer(Modifier.height(OcSpace.xs))
                            TextButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                },
                                modifier = Modifier.minTouchTarget(),
                            ) { Text("Open network settings") }
                        }
                        else -> Unit
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(OcSpace.xs)) {
                    TextButton(
                        onClick = onRecheck,
                        modifier = Modifier.minTouchTarget(),
                    ) { Text("Recheck") }
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }, modifier = Modifier.minTouchTarget()) { Text("Close") }
            },
        )
    }
}

private fun relativeChecked(at: Long): String {
    val seconds = ((System.currentTimeMillis() - at) / 1000).coerceAtLeast(0)
    return when {
        seconds < 5 -> "just now"
        seconds < 60 -> "${seconds}s ago"
        seconds < 3600 -> "${seconds / 60}m ago"
        else -> "${seconds / 3600}h ago"
    }
}
