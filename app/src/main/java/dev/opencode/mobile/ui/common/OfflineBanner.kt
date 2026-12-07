package dev.opencode.mobile.ui.common

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.opencode.mobile.ConnectionState
import dev.opencode.mobile.ConnectionStatus
import dev.opencode.mobile.data.net.DiagnosisKind
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import dev.opencode.mobile.ui.theme.minTouchTarget

/**
 * Copy for the offline surfaces, kept pure so the wording and fallbacks are unit-tested:
 * a diagnosis explains *why*, the raw error is only in Details, and the saved-copy note says what
 * is on screen (never implying it is live).
 */
object OfflineCopy {
    const val DEFAULT_SAVED_NOTE = "Showing the copy saved on this phone."

    fun title(state: ConnectionState): String =
        state.diagnosis?.title?.takeIf { it.isNotBlank() } ?: "Can't reach the server"

    fun advice(state: ConnectionState): String =
        state.diagnosis?.advice?.takeIf { it.isNotBlank() }
            ?: state.error?.takeIf { it.isNotBlank() }
            ?: "Check the server address and that opencode is running, then retry."

    /** Transport detail for the expanded view; never a password (Retrofit does not echo it). */
    fun detail(state: ConnectionState): String? {
        val detail = state.diagnosis?.detail ?: state.error
        return detail?.takeIf { it.isNotBlank() }
    }

    fun pendingLine(count: Int): String? = when {
        count <= 0 -> null
        count == 1 -> "1 prompt is queued and sends as soon as the server answers."
        else -> "$count prompts are queued and send in order when the server answers."
    }

    fun savedCopyNote(savedNote: String?, savedAt: Long?, now: Long): String? = when {
        savedNote == null && savedAt == null -> null
        savedAt == null -> savedNote
        savedNote == null || savedNote == DEFAULT_SAVED_NOTE -> "Showing the copy saved ${relative(savedAt, now)}."
        else -> "$savedNote Saved ${relative(savedAt, now)}."
    }

    /** "just now", "4m ago", … The clock can move backwards; never print a negative age. */
    fun relative(at: Long, now: Long = System.currentTimeMillis()): String {
        val seconds = ((now - at) / 1000).coerceAtLeast(0)
        return when {
            seconds < 5 -> "just now"
            seconds < 60 -> "${seconds}s ago"
            seconds < 3600 -> "${seconds / 60}m ago"
            seconds < 24 * 3600 -> "${seconds / 3600}h ago"
            else -> "${seconds / (24 * 3600)}d ago"
        }
    }

    fun icon(kind: DiagnosisKind?): ImageVector = when (kind) {
        DiagnosisKind.PHONE_OFFLINE -> Icons.Outlined.WifiOff
        DiagnosisKind.TAILSCALE_OFF -> Icons.Outlined.VpnKey
        DiagnosisKind.WRONG_PASSWORD -> Icons.Outlined.Lock
        DiagnosisKind.OPENCODE_STOPPED -> Icons.Outlined.Dns
        DiagnosisKind.MAC_UNREACHABLE, DiagnosisKind.NAME_NOT_FOUND -> Icons.Outlined.Router
        DiagnosisKind.NOT_OPENCODE, DiagnosisKind.BAD_ADDRESS -> Icons.Outlined.ErrorOutline
        DiagnosisKind.UNKNOWN, null -> Icons.Outlined.CloudOff
    }
}

/**
 * Shown while the server can't be reached: what's wrong (from the connection check), what to do,
 * what is saved on the phone, and any prompts waiting in the outbox. Renders nothing when connected.
 *
 * Source-compatible for screens: the original `state/onRetry/modifier/savedNote` parameters keep
 * their meaning; `savedAt` and `pendingCount` are optional additions.
 */
@Composable
fun OfflineBanner(
    state: ConnectionState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    savedNote: String? = OfflineCopy.DEFAULT_SAVED_NOTE,
    savedAt: Long? = null,
    pendingCount: Int = 0,
) {
    if (state.status != ConnectionStatus.OFFLINE) return
    val c = OcTheme.colors
    val context = LocalContext.current
    val diagnosis = state.diagnosis
    var details by rememberSaveable(state.checkedAt) { mutableStateOf(false) }
    val note = OfflineCopy.savedCopyNote(savedNote, savedAt, System.currentTimeMillis())
    val queued = OfflineCopy.pendingLine(pendingCount)
    val tailscaleIntent = androidx.compose.runtime.remember(context) {
        context.packageManager.getLaunchIntentForPackage("com.tailscale.ipn")
    }

    Column(
        modifier.fillMaxWidth().padding(horizontal = OcSpace.list, vertical = OcSpace.xs)
            .clip(Ui.cardShape)
            .background(c.orange.copy(alpha = 0.10f))
            .border(1.dp, c.orange.copy(alpha = 0.35f), Ui.cardShape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = OcSpace.md, end = OcSpace.xs, top = OcSpace.md, bottom = OcSpace.xs),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(c.orange.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    OfflineCopy.icon(diagnosis?.kind),
                    contentDescription = null,
                    tint = c.orange,
                    modifier = Modifier.size(OcSize.iconSmall),
                )
            }
            Spacer(Modifier.width(OcSpace.sm))
            Column(Modifier.weight(1f).padding(end = OcSpace.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        OfflineCopy.title(state),
                        style = OcType.appBarTitle(),
                        color = c.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(OcSpace.sm))
                    StatusPill("Offline", c.orange)
                }
                Text(
                    OfflineCopy.advice(state),
                    style = OcType.body(),
                    color = c.textBody,
                    modifier = Modifier.padding(top = OcSpace.xxs),
                )
                if (note != null) {
                    Text(
                        note,
                        style = OcType.meta(),
                        color = c.textSecondary,
                        modifier = Modifier.padding(top = OcSpace.xs),
                    )
                }
                if (queued != null) {
                    Text(
                        queued,
                        style = OcType.meta(),
                        color = c.textSecondary,
                        modifier = Modifier.padding(top = OcSpace.xxs),
                    )
                }
                if (details) {
                    Text(
                        "This phone keeps the last copy of sessions, messages, diffs and files. It refreshes when the server is reachable again.",
                        style = OcType.meta(),
                        color = c.textSecondary,
                        modifier = Modifier.padding(top = OcSpace.sm),
                    )
                    OfflineCopy.detail(state)?.let { detail ->
                        Text(
                            detail,
                            style = OcType.mono(),
                            color = c.textSecondary,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = OcSpace.xs),
                        )
                    }
                    if (state.checkedAt > 0) {
                        Text(
                            "Last checked ${OfflineCopy.relative(state.checkedAt)}.",
                            style = OcType.meta(),
                            color = c.faint,
                            modifier = Modifier.padding(top = OcSpace.xs),
                        )
                    }
                }
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(top = OcSpace.xxs),
            horizontalArrangement = Arrangement.End,
            verticalArrangement = Arrangement.Center,
            maxItemsInEachRow = 3,
        ) {
            when (diagnosis?.kind) {
                DiagnosisKind.TAILSCALE_OFF -> if (tailscaleIntent != null) {
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(tailscaleIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        },
                        modifier = Modifier.minTouchTarget(),
                    ) { Text("Open Tailscale") }
                }
                DiagnosisKind.PHONE_OFFLINE -> TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    modifier = Modifier.minTouchTarget(),
                ) { Text("Network settings") }
                else -> Unit
            }
            TextButton(onClick = { details = !details }, modifier = Modifier.minTouchTarget()) {
                Text(if (details) "Hide details" else "Details")
            }
            TextButton(onClick = onRetry, modifier = Modifier.minTouchTarget()) { Text("Retry") }
        }
    }
}

/**
 * "Can't reach the server · showing the copy saved 3 hours ago" — the compact note a screen shows
 * when it fell back to its saved copy but the app-wide offline banner isn't on screen.
 * Kept in this file (not the base primitives) so offline presentation has one owner.
 */
@Composable
fun SavedCopyNote(
    savedAt: Long,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    reason: String? = null,
) {
    val ago = android.text.format.DateUtils.getRelativeTimeSpanString(
        savedAt,
        System.currentTimeMillis(),
        android.text.format.DateUtils.MINUTE_IN_MILLIS,
    )
    val text = buildString {
        append("Can't reach the server · showing the copy saved $ago.")
        if (!reason.isNullOrBlank()) append(' ').append(reason)
    }
    Banner(
        text,
        error = false,
        onAction = onRetry,
        actionLabel = "Retry",
        modifier = modifier,
    )
}

/** "Offline" chip for screen headers that don't show the full banner (sessions, files, diffs). */
@Composable
fun OfflineChip(modifier: Modifier = Modifier) {
    StatusPill("Offline · saved copy", OcTheme.colors.orange, modifier = modifier)
}
