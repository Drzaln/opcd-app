package dev.opencode.mobile.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.data.model.PtyInfo
import dev.opencode.mobile.data.model.PtyShell
import dev.opencode.mobile.data.model.TerminalProfile
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.MutedLabel
import dev.opencode.mobile.ui.common.OcCard
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.SectionHeader
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.common.shortenPath
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import dev.opencode.mobile.ui.theme.minTouchTarget

/** Display name for a PTY tab/card: explicit title, then the binary, then a stable fallback. */
internal fun ptyLabel(pty: PtyInfo): String =
    pty.title.ifBlank { pty.command.substringAfterLast('/') }.ifBlank { "shell" }

/**
 * The window's terminal controls: a status line and always-visible Copy / Paste / Ask / More
 * actions. Long-press on the canvas keeps the same copy menu, but nothing important is hidden
 * behind it. Rows are ≥48 dp and the bar follows the app theme (the pane itself stays dark).
 */
@Composable
internal fun TerminalActionBar(
    connected: Boolean,
    status: String,
    onCopyVisible: () -> Unit,
    onCopyAll: () -> Unit,
    onAskVisible: (() -> Unit)?,
    onAskAll: (() -> Unit)?,
    onPaste: () -> Unit,
    onKeyboard: () -> Unit,
    keysVisible: Boolean,
    onToggleKeys: () -> Unit,
    renderer: String,
    xtermSupported: Boolean,
    webViewLabel: String,
    onRenderer: (String) -> Unit,
    onClear: () -> Unit,
    onDetach: (() -> Unit)?,
) {
    val c = OcTheme.colors
    var copyMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    val connecting = status.contains("connect", ignoreCase = true) || status.contains("creat", ignoreCase = true)
    val dot = when {
        connected -> TerminalPalette.green
        connecting -> TerminalPalette.orange
        else -> TerminalPalette.red
    }
    Column(Modifier.fillMaxWidth().background(c.surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Row(
            Modifier.fillMaxWidth().heightIn(min = OcSize.touch).padding(start = OcSpace.md, end = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(OcSpace.sm))
            Text(
                status,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = when {
                    connected -> c.textSecondary
                    connecting -> c.orange
                    else -> c.red
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box {
                TerminalBarAction(Icons.Outlined.ContentCopy, "Copy") { copyMenu = true }
                DropdownMenu(expanded = copyMenu, onDismissRequest = { copyMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Copy visible screen") },
                        onClick = { copyMenu = false; onCopyVisible() },
                    )
                    DropdownMenuItem(
                        text = { Text("Copy whole scrollback") },
                        onClick = { copyMenu = false; onCopyAll() },
                    )
                    if (onAskVisible != null || onAskAll != null) {
                        MenuDivider()
                        Text(
                            "Ask agent",
                            style = OcType.section(),
                            color = c.faint,
                            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
                        )
                        if (onAskVisible != null) {
                            DropdownMenuItem(
                                text = { Text("About visible screen") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, modifier = Modifier.size(OcSize.iconSmall)) },
                                onClick = { copyMenu = false; onAskVisible() },
                            )
                        }
                        if (onAskAll != null) {
                            DropdownMenuItem(
                                text = { Text("About whole scrollback") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, modifier = Modifier.size(OcSize.iconSmall)) },
                                onClick = { copyMenu = false; onAskAll() },
                            )
                        }
                    }
                }
            }
            TerminalBarAction(Icons.Outlined.ContentPaste, "Paste", onClick = onPaste)
            if (onAskVisible != null) {
                TerminalBarAction(Icons.AutoMirrored.Outlined.Chat, "Ask", onClick = onAskVisible)
            }
            Box {
                TerminalBarAction(Icons.Filled.MoreVert, "More") { moreMenu = true }
                TerminalMoreMenu(
                    expanded = moreMenu,
                    onDismiss = { moreMenu = false },
                    keysVisible = keysVisible,
                    onToggleKeys = onToggleKeys,
                    onKeyboard = onKeyboard,
                    renderer = renderer,
                    xtermSupported = xtermSupported,
                    webViewLabel = webViewLabel,
                    onRenderer = onRenderer,
                    onClear = onClear,
                    onDetach = onDetach,
                )
            }
        }
    }
}

/** Renderer / keyboard / scrollback / detach menu. One implementation for both renderers. */
@Composable
internal fun TerminalMoreMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    keysVisible: Boolean,
    onToggleKeys: () -> Unit,
    onKeyboard: () -> Unit,
    renderer: String,
    xtermSupported: Boolean,
    webViewLabel: String,
    onRenderer: (String) -> Unit,
    onClear: () -> Unit,
    onDetach: (() -> Unit)?,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Show keyboard") },
            leadingIcon = { Icon(Icons.Outlined.Keyboard, contentDescription = null, modifier = Modifier.size(OcSize.iconSmall)) },
            onClick = { onDismiss(); onKeyboard() },
        )
        DropdownMenuItem(
            text = { Text(if (keysVisible) "Hide key row" else "Show key row") },
            onClick = { onDismiss(); onToggleKeys() },
        )
        DropdownMenuItem(
            text = { Text("Clear scrollback") },
            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(OcSize.iconSmall)) },
            onClick = { onDismiss(); onClear() },
        )
        MenuDivider()
        RendererMenuItems(
            renderer = renderer,
            xtermSupported = xtermSupported,
            webViewLabel = webViewLabel,
            onRenderer = onRenderer,
            onDismiss = onDismiss,
        )
        if (onDetach != null) {
            MenuDivider()
            DropdownMenuItem(
                text = { Text("Detach") },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(OcSize.iconSmall)) },
                onClick = { onDismiss(); onDetach() },
            )
        }
    }
}

@Composable
private fun MenuDivider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(OcTheme.colors.border))
}

/**
 * Renderer choices with an explicit unavailable state. Shared by the terminal action bar and the
 * screen's overflow menu, so the preference stays reachable before a terminal is attached.
 */
@Composable
internal fun RendererMenuItems(
    renderer: String,
    xtermSupported: Boolean,
    webViewLabel: String,
    onRenderer: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = OcTheme.colors
    Text(
        "Renderer",
        style = OcType.section(),
        color = c.faint,
        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
    )
    DropdownMenuItem(
        text = {
            Column {
                Text("xterm.js")
                MutedLabel(
                    if (xtermSupported) "Full xterm fidelity · $webViewLabel"
                    else "Unavailable · needs WebView Chromium $MIN_WEBVIEW_CHROME+ (this device: $webViewLabel)",
                    style = OcType.meta(),
                )
            }
        },
        leadingIcon = {
            if (renderer != "native" && xtermSupported) {
                Icon(Icons.Filled.Check, contentDescription = "Selected", modifier = Modifier.size(OcSize.iconSmall))
            }
        },
        enabled = xtermSupported,
        onClick = { onDismiss(); onRenderer("xterm") },
    )
    DropdownMenuItem(
        text = {
            Column {
                Text("Native canvas")
                MutedLabel("Works on every WebView · compact ANSI subset", style = OcType.meta())
            }
        },
        leadingIcon = {
            if (renderer == "native" || !xtermSupported) {
                Icon(Icons.Filled.Check, contentDescription = "Selected", modifier = Modifier.size(OcSize.iconSmall))
            }
        },
        onClick = { onDismiss(); onRenderer("native") },
    )
}

@Composable
private fun TerminalBarAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val c = OcTheme.colors
    Column(
        Modifier
            .minTouchTarget()
            .clip(RoundedCornerShape(OcRadius.control))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = OcSpace.sm, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
        Text(label, fontSize = 10.sp, lineHeight = 12.sp, color = c.textSecondary, maxLines = 1)
    }
}

/** Shell / profile picker for the "+" action. Starts nothing until the user picks an entry. */
@Composable
internal fun NewTerminalMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    profiles: List<TerminalProfile>,
    defaultProfile: String?,
    shells: List<PtyShell>,
    onDefault: () -> Unit,
    onProfile: (TerminalProfile) -> Unit,
    onShell: (PtyShell) -> Unit,
) {
    val c = OcTheme.colors
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Default shell") },
            leadingIcon = { Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(OcSize.iconSmall)) },
            onClick = { onDismiss(); onDefault() },
        )
        if (profiles.isNotEmpty()) {
            Text(
                "Profiles",
                style = OcType.section(),
                color = c.faint,
                modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
            )
            for (profile in profiles) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(profile.name)
                            MutedLabel(profile.summary, style = OcType.meta())
                        }
                    },
                    leadingIcon = {
                        if (profile.id == defaultProfile) Icon(Icons.Filled.Check, contentDescription = "Default profile", modifier = Modifier.size(OcSize.iconSmall))
                    },
                    onClick = { onDismiss(); onProfile(profile) },
                )
            }
        }
        if (shells.isNotEmpty()) {
            Text(
                "Detected shells",
                style = OcType.section(),
                color = c.faint,
                modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
            )
            for (shell in shells) {
                DropdownMenuItem(
                    text = { Text(shell.name.ifBlank { shell.path }) },
                    onClick = { onDismiss(); onShell(shell) },
                )
            }
        }
    }
}

/**
 * PTY tabs for the Code bottom panel: switch without leaving the editor, kill from the tab, and
 * "+" starts another shell/profile. Every tab and its close action is a 48 dp target.
 */
@Composable
internal fun EmbeddedTabs(
    sessions: List<PtyInfo>,
    active: PtyInfo?,
    loading: Boolean,
    shells: List<PtyShell>,
    profiles: List<TerminalProfile>,
    defaultProfile: String?,
    onAttach: (PtyInfo) -> Unit,
    onKill: (PtyInfo) -> Unit,
    onCreateDefault: () -> Unit,
    onCreateProfile: (TerminalProfile) -> Unit,
    onCreateShell: (PtyShell) -> Unit,
) {
    val c = OcTheme.colors
    var newMenu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = OcSize.touch).background(c.surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = OcSpace.xs),
            horizontalArrangement = Arrangement.spacedBy(OcSpace.xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (pty in sessions) {
                val selected = active?.id == pty.id
                val running = pty.status.equals("running", ignoreCase = true)
                Row(
                    Modifier
                        .heightIn(min = OcSize.touch)
                        .clip(RoundedCornerShape(OcRadius.control))
                        .background(if (selected) c.bg else Color.Transparent)
                        .clickable(role = Role.Tab) { if (!selected) onAttach(pty) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.padding(start = 10.dp).size(6.dp).clip(CircleShape)
                            .background(if (running) c.green else c.faint),
                    )
                    Text(
                        ptyLabel(pty),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) c.textPrimary else c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 140.dp).padding(horizontal = OcSpace.sm),
                    )
                    Box(
                        Modifier
                            .size(OcSize.touch)
                            .clip(RoundedCornerShape(OcRadius.control))
                            .clickable(role = Role.Button) { onKill(pty) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Kill ${ptyLabel(pty)}",
                            tint = c.textSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
            if (sessions.isEmpty()) {
                Text(
                    if (loading) "Loading terminals…" else "No terminals",
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    modifier = Modifier.padding(horizontal = OcSpace.md),
                )
            }
        }
        Box {
            Box(
                Modifier
                    .size(OcSize.touch)
                    .clip(RoundedCornerShape(OcRadius.control))
                    .clickable(role = Role.Button) { newMenu = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Add, contentDescription = "New terminal", tint = c.textSecondary, modifier = Modifier.size(OcSize.icon))
            }
            NewTerminalMenu(
                expanded = newMenu,
                onDismiss = { newMenu = false },
                profiles = profiles,
                defaultProfile = defaultProfile,
                shells = shells,
                onDefault = onCreateDefault,
                onProfile = onCreateProfile,
                onShell = onCreateShell,
            )
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
}

/** Compact empty state for the short Code panel (a full [EmptyState] would not fit). */
@Composable
internal fun TerminalPanelEmpty(loading: Boolean, hasSessions: Boolean, onCreate: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(OcSpace.md),
        ) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(22.dp), color = TerminalPalette.cursor, strokeWidth = 1.5.dp)
                Spacer(Modifier.height(OcSpace.sm))
                Text("Loading terminals…", fontSize = 12.sp, color = TerminalPalette.muted)
            } else {
                Icon(Icons.Filled.Terminal, contentDescription = null, tint = TerminalPalette.muted, modifier = Modifier.size(OcSize.icon))
                Spacer(Modifier.height(OcSpace.xs))
                Text(
                    if (hasSessions) "Pick a terminal tab above" else "No terminal in this panel",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TerminalPalette.foreground,
                )
                Text("The shell keeps running on the Mac.", fontSize = 11.sp, color = TerminalPalette.muted)
                TextButton(
                    onClick = onCreate,
                    modifier = Modifier.heightIn(min = OcSize.touch),
                    colors = ButtonDefaults.textButtonColors(contentColor = TerminalPalette.cursor),
                ) { Text("New terminal") }
            }
        }
    }
}

/** Full-screen list of PTYs running on the Mac (the Terminal tab's landing page). */
@Composable
internal fun TerminalSessionList(
    sessions: List<PtyInfo>,
    loading: Boolean,
    error: String?,
    onOpen: (PtyInfo) -> Unit,
    onKill: (PtyInfo) -> Unit,
    onCreate: () -> Unit,
    onRetry: () -> Unit,
) {
    val c = OcTheme.colors
    Column(Modifier.fillMaxSize()) {
        if (error != null) {
            Banner(
                text = error,
                error = true,
                modifier = Modifier.padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
                actionLabel = "Retry",
                onAction = onRetry,
            )
        }
        if (sessions.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when {
                    loading -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Spacer(Modifier.height(OcSpace.sm))
                        Text("Loading terminals…", fontSize = 12.sp, color = c.textSecondary)
                    }
                    error != null -> EmptyState(
                        icon = Icons.Filled.Refresh,
                        title = "Couldn't load terminals",
                        body = "The shells live on the Mac. Check the connection and try again.",
                        action = "Retry",
                        onAction = onRetry,
                    )
                    else -> EmptyState(
                        icon = Icons.Filled.Terminal,
                        title = "No terminals running",
                        body = "Start a shell on the Mac. It keeps running when you leave, so you can come back to it.",
                        action = "New terminal",
                        onAction = onCreate,
                    )
                }
            }
            return@Column
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = OcSpace.md, vertical = OcSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OcSpace.sm),
        ) {
            item {
                SectionHeader("Running on the Mac · ${sessions.size}") {
                    TextButton(onClick = onCreate, modifier = Modifier.heightIn(min = OcSize.touch)) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New")
                    }
                }
            }
            items(sessions.size, key = { sessions[it].id }) { index ->
                val pty = sessions[index]
                val running = pty.status.equals("running", ignoreCase = true)
                OcCard {
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(pty) }
                            .padding(start = OcSpace.lg, top = OcSpace.md, bottom = OcSpace.md, end = OcSpace.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(36.dp).clip(RoundedCornerShape(OcRadius.control)).background(c.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.Terminal, contentDescription = null, tint = c.link, modifier = Modifier.size(OcSize.icon))
                        }
                        Spacer(Modifier.width(OcSpace.md))
                        Column(Modifier.weight(1f)) {
                            Text(
                                ptyLabel(pty),
                                style = MaterialTheme.typography.titleSmall,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(OcSpace.xs))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusPill(
                                    pty.status.ifBlank { if (running) "running" else "idle" }.replaceFirstChar { it.uppercase() },
                                    if (running) c.green else c.textSecondary,
                                )
                                Spacer(Modifier.width(OcSpace.sm))
                                Text(
                                    shortenPath(pty.cwd, keep = 3),
                                    fontSize = 12.sp,
                                    color = c.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        OcIconButton(
                            Icons.Filled.Delete,
                            contentDescription = "Kill ${ptyLabel(pty)}",
                            onClick = { onKill(pty) },
                            tint = c.textSecondary,
                        )
                    }
                }
            }
        }
    }
}

/** Accessory keys for the native renderer and xterm: every key is a 48 dp target. */
@Composable
internal fun KeyRow(ctrl: Boolean, onCtrlToggle: () -> Unit, onKey: (String) -> Unit, showCtrl: Boolean = true) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = OcSpace.xs, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(OcSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showCtrl) {
            TerminalKey(if (ctrl) "CTRL" else "ctrl", active = ctrl, onClick = onCtrlToggle)
        }
        TerminalKey("esc") { onKey("\u001b") }
        TerminalKey("tab") { onKey("\t") }
        TerminalKey("⌫") { onKey("\u007f") }
        TerminalKey("␣") { onKey(" ") }
        TerminalKey("↑") { onKey("\u001b[A") }
        TerminalKey("↓") { onKey("\u001b[B") }
        TerminalKey("←") { onKey("\u001b[D") }
        TerminalKey("→") { onKey("\u001b[C") }
        TerminalKey("^C") { onKey("\u0003") }
        TerminalKey("^D") { onKey("\u0004") }
        TerminalKey("^Z") { onKey("\u001a") }
        TerminalKey("|") { onKey("|") }
        TerminalKey("-") { onKey("-") }
        TerminalKey("/") { onKey("/") }
        TerminalKey("↵") { onKey("\r") }
    }
}

@Composable
private fun TerminalKey(label: String, active: Boolean = false, onClick: () -> Unit) {
    val c = OcTheme.colors
    Surface(
        shape = RoundedCornerShape(OcRadius.control),
        color = if (active) c.accentSoft else c.surfaceVariant,
        modifier = Modifier.minTouchTarget().clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(Modifier.padding(horizontal = OcSpace.md), contentAlignment = Alignment.Center) {
            Text(
                label,
                style = OcType.meta(),
                color = if (active) c.link else c.textSecondary,
                maxLines = 1,
            )
        }
    }
}
