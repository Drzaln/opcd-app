package dev.opencode.mobile.ui.terminal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.ConnectionState
import dev.opencode.mobile.ConnectionStatus
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.ui.common.AppBottomBar
import dev.opencode.mobile.ui.common.AppTab
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.FontScale
import dev.opencode.mobile.ui.common.MutedLabel
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.common.pinchToZoom
import dev.opencode.mobile.ui.common.shortenPath
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * The top-level Terminal tab: session list → attached terminal, with the app bar, live status and
 * renderer/profile menus. The Code bottom panel uses [TerminalPanel] instead.
 */
@Composable
fun TerminalScreen(
    appVm: AppViewModel,
    serverId: String,
    onBack: () -> Unit,
    /** Inside another screen (the Code tab's bottom panel): no app bar, no IME padding of its own. */
    embedded: Boolean = false,
    /** As a top-level tab: the bottom bar shows on the session list; the back arrow detaches. */
    onTab: ((AppTab) -> Unit)? = null,
    /** "Ask agent" from the terminal: the text becomes a prefilled chat prompt. */
    onAskAgent: ((String) -> Unit)? = null,
    /** Ctrl+` pressed inside the xterm WebView: toggle the Code bottom panel. */
    onToggleTerminal: (() -> Unit)? = null,
) {
    if (embedded) {
        TerminalPanel(
            appVm = appVm,
            serverId = serverId,
            onAskAgent = onAskAgent,
            onToggleTerminal = onToggleTerminal,
        )
        return
    }
    TerminalHost(
        appVm = appVm,
        serverId = serverId,
        embedded = false,
        onBack = onBack,
        onTab = onTab,
        onAskAgent = onAskAgent,
        onToggleTerminal = onToggleTerminal,
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * Stable API for the Code bottom panel (`.3.1` composes this — it is already what
 * `TerminalScreen(embedded = true)` delegates to). Renders the PTY tab strip plus the active
 * terminal, owns no app bar, and leaves keyboard insets to the parent screen.
 *
 * Lifecycle: while composed it resumes a parked PTY (full scrollback replay); when it leaves
 * composition it parks the socket so a hidden panel does no radio work. The shell itself keeps
 * running on the Mac either way.
 */
@Composable
fun TerminalPanel(
    appVm: AppViewModel,
    serverId: String,
    modifier: Modifier = Modifier,
    onAskAgent: ((String) -> Unit)? = null,
    onToggleTerminal: (() -> Unit)? = null,
) {
    TerminalHost(
        appVm = appVm,
        serverId = serverId,
        embedded = true,
        onBack = null,
        onTab = null,
        onAskAgent = onAskAgent,
        onToggleTerminal = onToggleTerminal,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TerminalHost(
    appVm: AppViewModel,
    serverId: String,
    embedded: Boolean,
    onBack: (() -> Unit)?,
    onTab: ((AppTab) -> Unit)?,
    onAskAgent: ((String) -> Unit)?,
    onToggleTerminal: (() -> Unit)?,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    val servers by appVm.servers.collectAsState()
    val server = remember(servers, serverId) { servers.firstOrNull { it.id == serverId } }
    if (server == null) {
        if (embedded) {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { MutedLabel("Server not found") }
        } else {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = Icons.Filled.Terminal,
                    title = "Server not found",
                    body = "Pick a server on the Servers screen, then come back.",
                    action = "Back",
                    onAction = { onBack?.invoke() },
                )
            }
        }
        return
    }

    val vm: TerminalViewModel = viewModel(
        key = "terminal_${serverId}",
        factory = viewModelFactory {
            initializer { TerminalViewModel(app, server, projectDir = { appVm.currentDirectory.value }) }
        },
    )
    val ui by vm.ui.collectAsState()
    val connection by appVm.connection.collectAsState()
    val foreground by appVm.foreground.collectAsState()
    val dir by appVm.currentDirectory.collectAsState()
    val scope = rememberCoroutineScope()

    // No live socket while backgrounded or while this panel/screen is not composed: the PTY keeps
    // running on the Mac and resume() replays the scrollback (same contract as the other screens).
    LaunchedEffect(vm, foreground) {
        if (foreground) vm.resume() else vm.pause()
    }
    androidx.compose.runtime.DisposableEffect(vm) {
        onDispose { vm.pause() }
    }
    // The list is the landing page: refresh it whenever it becomes visible in the foreground.
    LaunchedEffect(ui.active, foreground) {
        if (ui.active == null && foreground) vm.refresh()
    }

    val storedTerminalFont by app.serverStore.terminalFontSize.collectAsState(initial = FontScale.DEFAULT_TERMINAL)
    var terminalFont by remember { mutableFloatStateOf(storedTerminalFont) }
    LaunchedEffect(storedTerminalFont) { if (terminalFont != storedTerminalFont) terminalFont = storedTerminalFont }
    LaunchedEffect(Unit) {
        snapshotFlow { terminalFont }.drop(1).collectLatest { value ->
            delay(350)
            app.serverStore.setTerminalFontSize(value)
        }
    }

    val renderer by app.serverStore.terminalRenderer.collectAsState(initial = "xterm")
    // xterm.js 5.5 is ES2020 — an older system WebView fails to parse it and the page dies silently,
    // so gate on the version and fall back to the native canvas instead of showing a blank terminal.
    val webViewMajor = remember(app) { webViewChromeMajor(app) }
    val webViewLabel = remember(app) { webViewVersionLabel(app) }
    val xtermSupported = webViewMajor == null || webViewMajor >= MIN_WEBVIEW_CHROME
    val useXterm = renderer != "native" && xtermSupported
    LaunchedEffect(useXterm) { vm.setRawMode(useXterm) }

    val profiles by app.serverStore.terminalProfiles.collectAsState(initial = emptyList())
    val defaultProfile by app.serverStore.defaultTerminalProfile.collectAsState(initial = null)
    var newMenu by remember { mutableStateOf(false) }
    var headerMenu by remember { mutableStateOf(false) }

    val setRenderer: (String) -> Unit = { scope.launch { app.serverStore.setTerminalRenderer(it) } }

    val pillLabel = when {
        ui.active != null && ui.connected -> "Live"
        connection.status == ConnectionStatus.OFFLINE -> "Offline"
        ui.active != null && ui.error != null -> "Error"
        ui.active != null -> "Connecting"
        connection.status == ConnectionStatus.CONNECTED -> "Live"
        else -> "Checking"
    }
    val pillColor = when (pillLabel) {
        "Live" -> OcTheme.colors.green
        "Connecting", "Checking" -> OcTheme.colors.orange
        else -> OcTheme.colors.red
    }

    val workspace: @Composable (Modifier) -> Unit = { m ->
        TerminalWorkspace(
            vm = vm,
            ui = ui,
            embedded = embedded,
            fontSizeSp = terminalFont,
            onFontSize = { terminalFont = it },
            renderer = renderer,
            xtermSupported = xtermSupported,
            webViewLabel = webViewLabel,
            onRenderer = setRenderer,
            onAskAgent = onAskAgent,
            onToggleTerminal = onToggleTerminal,
            connection = connection,
            onRefreshConnection = { appVm.refreshConnection(server) },
            modifier = m,
        )
    }

    if (embedded) {
        Column(modifier.fillMaxSize()) {
            EmbeddedTabs(
                sessions = ui.sessions,
                active = ui.active,
                loading = ui.loading,
                shells = ui.shells,
                profiles = profiles,
                defaultProfile = defaultProfile,
                onAttach = { vm.attach(it) },
                onKill = { vm.kill(it) },
                onCreateDefault = { vm.create() },
                onCreateProfile = { vm.create(it) },
                onCreateShell = { vm.create(it.path) },
            )
            workspace(Modifier.weight(1f))
        }
        return
    }

    Scaffold(
        modifier = modifier.imePadding(),
        containerColor = OcTheme.colors.bg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                ui.active?.let { ptyLabel(it) } ?: "Terminal",
                                style = OcType.appBarTitle(),
                                color = OcTheme.colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(OcSpace.sm))
                            StatusPill(pillLabel, pillColor)
                        }
                        Text(
                            if (ui.active == null) {
                                "Shells run on the Mac"
                            } else {
                                shortenPath(ui.active?.cwd?.ifBlank { dir }, keep = 3) + " · " + if (useXterm) "xterm.js" else "native"
                            },
                            style = OcType.meta(),
                            color = OcTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    when {
                        onTab != null && ui.active != null ->
                            IconButton(onClick = { vm.detach() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "All terminals")
                            }
                        onTab == null && onBack != null ->
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { newMenu = true }) {
                            Icon(Icons.Filled.Add, contentDescription = "New terminal")
                        }
                        NewTerminalMenu(
                            expanded = newMenu,
                            onDismiss = { newMenu = false },
                            profiles = profiles,
                            defaultProfile = defaultProfile,
                            shells = ui.shells,
                            onDefault = { vm.create() },
                            onProfile = { vm.create(it) },
                            onShell = { vm.create(it.path) },
                        )
                    }
                    Box {
                        IconButton(onClick = { headerMenu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Terminal menu")
                        }
                        DropdownMenu(expanded = headerMenu, onDismissRequest = { headerMenu = false }) {
                            val active = ui.active
                            if (active != null) {
                                DropdownMenuItem(
                                    text = { Text("Kill ${ptyLabel(active)}") },
                                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(OcSize.iconSmall)) },
                                    onClick = { headerMenu = false; vm.kill(active) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Clear scrollback") },
                                    onClick = { headerMenu = false; vm.clearScrollback() },
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text("Refresh") },
                                    leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(OcSize.iconSmall)) },
                                    onClick = { headerMenu = false; vm.refresh() },
                                )
                            }
                            if (active != null) {
                                DropdownMenuItem(
                                    text = { Text("Detach") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(OcSize.iconSmall)) },
                                    onClick = { headerMenu = false; vm.detach() },
                                )
                            }
                            RendererMenuItems(
                                renderer = renderer,
                                xtermSupported = xtermSupported,
                                webViewLabel = webViewLabel,
                                onRenderer = setRenderer,
                                onDismiss = { headerMenu = false },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = OcTheme.colors.bg),
            )
        },
        bottomBar = {
            if (onTab != null && ui.active == null) AppBottomBar(AppTab.TERMINAL, onTab)
        },
    ) { padding ->
        // A live terminal in the tab: the system back gesture returns to the list, like the arrow.
        if (onTab != null && ui.active != null) BackHandler { vm.detach() }
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (ui.active == null) {
                TerminalSessionList(
                    sessions = ui.sessions,
                    loading = ui.loading,
                    error = ui.error,
                    onOpen = { vm.attach(it) },
                    onKill = { vm.kill(it) },
                    onCreate = { vm.create() },
                    onRetry = { vm.refresh() },
                )
            } else {
                workspace(Modifier.fillMaxSize())
            }
        }
    }
}

/**
 * The renderer area shared by the tab and the Code panel: the pane, connection/error banners, and
 * the renderer (which owns the action bar and accessory keys). Pinch changes the persisted font.
 */
@Composable
private fun TerminalWorkspace(
    vm: TerminalViewModel,
    ui: TerminalViewModel.UiState,
    embedded: Boolean,
    fontSizeSp: Float,
    onFontSize: (Float) -> Unit,
    renderer: String,
    xtermSupported: Boolean,
    webViewLabel: String,
    onRenderer: (String) -> Unit,
    onAskAgent: ((String) -> Unit)?,
    onToggleTerminal: (() -> Unit)?,
    connection: ConnectionState,
    onRefreshConnection: () -> Unit,
    modifier: Modifier,
) {
    // The Code panel is short: start with the accessory row folded away, the tab has room for it.
    var keysVisible by rememberSaveable(embedded) { mutableStateOf(!embedded) }
    val active = ui.active

    Column(
        modifier
            .fillMaxSize()
            .background(TerminalPalette.background)
            .pinchToZoom(value = { fontSizeSp }, onChange = onFontSize),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                active == null -> TerminalPanelEmpty(loading = ui.loading, hasSessions = ui.sessions.isNotEmpty()) { vm.create() }
                renderer != "native" && xtermSupported -> XtermTerminalView(
                    vm = vm,
                    onUseNative = { onRenderer("native") },
                    onAskAgent = onAskAgent,
                    onToggleTerminal = onToggleTerminal,
                    fontSizeSp = fontSizeSp,
                    renderer = renderer,
                    xtermSupported = xtermSupported,
                    webViewLabel = webViewLabel,
                    onRenderer = onRenderer,
                    keysVisible = keysVisible,
                    onToggleKeys = { keysVisible = !keysVisible },
                )
                else -> NativeTerminalView(
                    vm = vm,
                    onAskAgent = onAskAgent,
                    fontSizeSp = fontSizeSp,
                    renderer = renderer,
                    xtermSupported = xtermSupported,
                    webViewLabel = webViewLabel,
                    onRenderer = onRenderer,
                    keysVisible = keysVisible,
                    onToggleKeys = { keysVisible = !keysVisible },
                )
            }

            // Connection / offline / unsupported-renderer notices, stacked so they never overlap.
            val problem = when {
                active == null -> null
                ui.error != null -> Triple(ui.error, true, "Reconnect" to { vm.reconnect() })
                connection.status == ConnectionStatus.OFFLINE && !ui.connected ->
                    Triple(
                        "Offline · " + (connection.diagnosis?.title ?: connection.error ?: "Can't reach the server"),
                        true,
                        "Check" to onRefreshConnection,
                    )
                else -> null
            }
            if ((active == null && ui.error != null) ||
                (active != null && renderer != "native" && !xtermSupported) ||
                problem != null ||
                (active != null && !ui.connected && !ui.paused)
            ) {
                Column(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(OcSpace.sm),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(OcSpace.xs),
                ) {
                    if (active == null && ui.error != null) {
                        Banner(
                            text = ui.error!!,
                            error = true,
                            onDismiss = { vm.clearError() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    // Renderer unavailable (explicit, never a silently blank terminal).
                    if (active != null && renderer != "native" && !xtermSupported) {
                        Banner(
                            text = "xterm.js needs WebView Chromium $MIN_WEBVIEW_CHROME+ (this device: $webViewLabel). Using the native renderer.",
                            error = false,
                            actionLabel = "Always native",
                            onAction = { onRenderer("native") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (problem != null) {
                        Banner(
                            text = problem.first,
                            error = problem.second,
                            actionLabel = problem.third.first,
                            onAction = problem.third.second,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else if (active != null && !ui.connected && !ui.paused) {
                        ConnectingStrip()
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectingStrip(modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(CircleShape)
            .background(Color(0xE6161B22))
            .padding(horizontal = OcSpace.md, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            Modifier.size(12.dp),
            color = TerminalPalette.cursor,
            strokeWidth = 1.5.dp,
        )
        Spacer(Modifier.width(OcSpace.sm))
        Text("Connecting…", fontSize = 11.sp, lineHeight = 15.sp, color = TerminalPalette.foreground)
    }
}
