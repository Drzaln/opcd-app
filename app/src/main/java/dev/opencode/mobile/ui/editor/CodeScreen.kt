package dev.opencode.mobile.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.LastPage
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.CallToAction
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.Project
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.AppBottomBar
import dev.opencode.mobile.ui.common.AppNavRail
import dev.opencode.mobile.ui.common.AppTab
import dev.opencode.mobile.ui.common.ConnectionIndicator
import dev.opencode.mobile.ui.common.DragGrip
import dev.opencode.mobile.ui.common.HorizontalSplit
import dev.opencode.mobile.ui.common.LocalNavRail
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.OnAppShortcut
import dev.opencode.mobile.ui.common.Segmented
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.common.rememberPaneState
import dev.opencode.mobile.ui.common.verticalResize
import dev.opencode.mobile.ui.chat.ChatDock
import dev.opencode.mobile.ui.diff.GitPane
import dev.opencode.mobile.ui.files.FilesScreen
import dev.opencode.mobile.ui.shell.LocalShellInfo
import dev.opencode.mobile.ui.terminal.TerminalPanel
import dev.opencode.mobile.ui.theme.OcBreakpoints
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme

/** Width at which the Code tab becomes file tree | editor (phone landscape, tablets). */
const val CODE_WIDE_DP = OcBreakpoints.WIDE
/** Width at which the right-hand side column (agent chat / device screen) appears. */
const val CODE_THREE_PANE_DP = OcBreakpoints.DEVICE_COLUMN

/** Default dock width; the editor keeps at least [CODE_EDITOR_MIN] whenever the dock is open. */
private val CODE_CHAT_DOCK_WIDTH = 380.dp
private val CODE_CHAT_DOCK_MIN = 300.dp
private val CODE_CHAT_DOCK_MAX = 620.dp
private val CODE_EDITOR_MIN = 360.dp
private val CODE_TREE_DEFAULT = 240.dp

/**
 * Whether the Code chat dock opens by default: only when the editor still keeps [editorMinDp]
 * beside the rail, the file tree and the dock itself. Pure so the breakpoints stay unit-tested.
 */
internal fun chatDockFits(
    widthDp: Float,
    railDp: Float,
    treeDp: Float,
    dockDp: Float,
    editorMinDp: Float,
): Boolean = widthDp - railDp - treeDp - dockDp >= editorMinDp

/**
 * The Code tab. Phone: the project's file tree (recent files, upload, project switch). Wide
 * (≥ [CODE_WIDE_DP]): the IDE — project header, tabs/status strip, tree | editor | optional device
 * column, and a bottom panel (terminal/git/metro/android) that starts closed.
 */
@Composable
fun CodeScreen(
    appVm: AppViewModel,
    serverId: String,
    onOpenFile: (path: String, line: Int?) -> Unit,
    onViewReadOnly: (String) -> Unit,
    onTab: (AppTab) -> Unit,
    /** A selection was sent to the agent: MainActivity opens/prefills the chat. */
    onAskAgent: (String) -> Unit = {},
    /** Opened in the wide layout's editor on entry (file links from chat / diffs on a tablet). */
    openPath: String? = null,
    openLine: Int? = null,
    /**
     * The docked chat's session, owned by MainActivity so Ask agent and the dock agree. Opening
     * Sessions later uses the same activity-scoped chat view model, draft and messages included.
     */
    chatSessionId: String? = null,
    /** Bumped by Ask agent: open the dock on its Chat tab without navigating away from Code. */
    chatRequest: Int = 0,
    onChatSession: (String?) -> Unit = {},
    /** The dock header's expand action: show this chat in the Sessions tab. */
    onOpenChat: (String) -> Unit = {},
    onChatDiff: (sessionId: String, messageId: String?) -> Unit = { _, _ -> },
) {
    val servers by appVm.servers.collectAsState()
    val server = remember(servers, serverId) { servers.firstOrNull { it.id == serverId } }
    if (server == null) {
        Box(Modifier.fillMaxSize().padding(24.dp)) { Text("Server not found.", color = OcTheme.colors.textSecondary) }
        return
    }
    val vm = rememberEditorViewModel(appVm, server)
    val recent by vm.recentFiles.collectAsState(initial = emptyList())
    val dir by appVm.currentDirectory.collectAsState()
    val shell = LocalShellInfo.current
    val projectName = dir?.trimEnd('/')?.substringAfterLast('/') ?: "Project"
    var treeDir by rememberSaveable(dir) { mutableStateOf("") }
    var projectOpen by rememberSaveable { mutableStateOf(false) }
    // Switching folders creates a new editor view model; unsaved tabs in the old one would be lost.
    var pendingProject by remember { mutableStateOf<String?>(null) }
    var pendingProjectSwitch by remember { mutableStateOf(false) }
    fun applyProject(path: String?) {
        projectOpen = false
        pendingProjectSwitch = false
        treeDir = ""
        // A chat belongs to the folder it was started in; the dock re-resolves the new folder's last chat.
        if (path != dir) onChatSession(null)
        if (path != dir) appVm.setDirectory(path)
    }
    LaunchedEffect(openPath, openLine) { if (!openPath.isNullOrBlank()) vm.open(openPath, openLine) }
    LaunchedEffect(vm) { vm.askAgent.collect { onAskAgent(it) } }
    // No session yet: pick up the chat this project last used. Ask agent creates one when there is none.
    LaunchedEffect(chatSessionId, dir, serverId) {
        if (chatSessionId == null) {
            appVm.lastChat.value
                ?.takeIf { it.serverId == serverId && it.directory == dir }
                ?.let { onChatSession(it.sessionId) }
        }
    }

    if (projectOpen) {
        ProjectSheet(
            appVm = appVm,
            server = server,
            current = dir,
            onDismiss = { projectOpen = false },
            onPick = { path ->
                when {
                    path == dir -> projectOpen = false
                    vm.ui.value.dirtyTabs.isNotEmpty() -> {
                        pendingProject = path
                        pendingProjectSwitch = true
                        projectOpen = false
                    }
                    else -> applyProject(path)
                }
            },
        )
    }
    if (pendingProjectSwitch) {
        AlertDialog(
            onDismissRequest = { pendingProjectSwitch = false },
            title = { Text("Unsaved changes") },
            text = {
                Text(
                    "${vm.ui.value.dirtyTabs.size} file${if (vm.ui.value.dirtyTabs.size == 1) " has" else "s have"} unsaved changes in this project. Switching folders discards them.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.discardDirty()
                    applyProject(pendingProject)
                }) { Text("Discard and switch", color = OcTheme.colors.red) }
            },
            dismissButton = { TextButton(onClick = { pendingProjectSwitch = false }) { Text("Keep editing") } },
        )
    }

    Box(Modifier.fillMaxSize().background(OcTheme.colors.bg)) {
        if (!shell.wide) {
            BackHandler(enabled = treeDir.isNotEmpty()) { treeDir = treeDir.substringBeforeLast('/', "") }
            FilesScreen(
                appVm = appVm,
                serverId = serverId,
                dir = treeDir,
                onOpenDir = { treeDir = it },
                onOpenFile = onOpenFile,
                onBack = null,
                recentFiles = recent,
                onViewReadOnly = onViewReadOnly,
                title = projectName,
                compact = true,
                bottomBar = { AppBottomBar(AppTab.CODE, onTab) },
                actions = {
                    OcIconButton(
                        icon = Icons.Outlined.FolderOpen,
                        contentDescription = "Project folder",
                        onClick = { projectOpen = true },
                    )
                    MetroAction(appVm = appVm, vm = vm)
                    AndroidAction(appVm = appVm, vm = vm)
                },
            )
        } else {
            WideCode(
                appVm = appVm,
                vm = vm,
                serverId = serverId,
                serverName = server.name,
                projectName = projectName,
                treeDir = treeDir,
                onTreeDir = { treeDir = it },
                recent = recent,
                onViewReadOnly = onViewReadOnly,
                threePane = shell.showDeviceColumn,
                tall = shell.heightDp >= 600,
                roomy = shell.roomy,
                onOpenProject = { projectOpen = true },
                onTab = onTab,
                onAskAgent = onAskAgent,
                chatSessionId = chatSessionId,
                chatRequest = chatRequest,
                onChatSession = onChatSession,
                onOpenChat = onOpenChat,
                onChatDiff = onChatDiff,
            )
        }
    }
}

// Chat first: 720–999 dp has no side column, so the agent chat lives in the bottom panel and should
// be the obvious tab. At ≥ 1000 dp the side column owns chat and the tab is not offered.
private enum class BottomPanel(val label: String) {
    CHAT("Chat"),
    TERMINAL("Terminal"),
    GIT("Git"),
    METRO("Metro"),
    ANDROID("Android"),
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WideCode(
    appVm: AppViewModel,
    vm: EditorViewModel,
    serverId: String,
    serverName: String,
    projectName: String,
    treeDir: String,
    onTreeDir: (String) -> Unit,
    recent: List<String>,
    onViewReadOnly: (String) -> Unit,
    threePane: Boolean,
    tall: Boolean,
    /** Height to spare (≥ 720 dp, e.g. a 10" tablet in landscape): only the layout's proportions. */
    roomy: Boolean = tall,
    onOpenProject: () -> Unit,
    onTab: (AppTab) -> Unit,
    onAskAgent: (String) -> Unit,
    chatSessionId: String?,
    chatRequest: Int,
    onChatSession: (String?) -> Unit,
    onOpenChat: (String) -> Unit,
    onChatDiff: (String, String?) -> Unit,
) {
    val c = OcTheme.colors
    val ui by vm.ui.collectAsState()
    val shell = LocalShellInfo.current
    val connection by appVm.connection.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val codeChatDock by (context.applicationContext as OpenCodeApp).serverStore.codeChatDock
        .collectAsState(initial = false)
    // Resizable / hideable panes, remembered per orientation (see SplitPane.kt).
    val treePane = rememberPaneState("code.tree", default = CODE_TREE_DEFAULT, min = 180.dp, max = 440.dp)
    // The side column hosts the agent chat at ≥ 1000 dp (and the device screen too when the helper
    // is there). It starts open only when the editor still keeps its 360 dp beside it.
    val ownRail = !tall && !LocalNavRail.current
    val dockDefaultVisible = chatDockFits(
        widthDp = shell.widthDp.toFloat(),
        railDp = if (LocalNavRail.current || ownRail) OcSize.rail.value + 1f else 0f,
        treeDp = CODE_TREE_DEFAULT.value,
        dockDp = CODE_CHAT_DOCK_WIDTH.value,
        editorMinDp = CODE_EDITOR_MIN.value,
    )
    val sidePane = rememberPaneState(
        "code.chat",
        default = CODE_CHAT_DOCK_WIDTH,
        min = CODE_CHAT_DOCK_MIN,
        max = CODE_CHAT_DOCK_MAX,
        defaultVisible = dockDefaultVisible,
    )
    val panelPane = rememberPaneState("code.panel", default = if (roomy) 240.dp else 190.dp, min = 120.dp, max = 900.dp, defaultVisible = false)
    // The prototype's panel starts closed; rememberSaveable keeps a user's choice across rotation.
    var panel by rememberSaveable { mutableStateOf<BottomPanel?>(null) }
    var lastPanel by rememberSaveable { mutableStateOf(BottomPanel.TERMINAL) }
    // The side column's tab: 0 = agent chat, 1 = device screen (only with the helper).
    var sideTab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(panel) { panelPane.show(panel != null) }
    // Short (landscape phone) screens: while typing *in the editor*, give it the whole height. Typing in
    // the terminal or a dialog must keep the panel (and anything open in it) composed. The chat panel is
    // the exception: it is the dock, so it stays while the editor has focus (Ask agent lands there).
    val imeVisible = androidx.compose.foundation.layout.WindowInsets.isImeVisible && ui.editorFocused &&
        !roomy && panel != BottomPanel.CHAT
    fun togglePanel() { panel = if (panel == null) lastPanel else null }
    fun toggleTerminal() {
        if (panel == BottomPanel.TERMINAL) panel = null
        else { panel = BottomPanel.TERMINAL; lastPanel = BottomPanel.TERMINAL }
    }
    fun showChatPanel() {
        if (!codeChatDock) return
        panel = BottomPanel.CHAT
        lastPanel = BottomPanel.CHAT
        val wanted = if (roomy) 320.dp else 240.dp
        if (panelPane.size < wanted) panelPane.nudge(wanted - panelPane.size)
    }
    // Ctrl+Shift+J toggles the dock whatever is focused (the editor/terminal WebView included).
    fun toggleChatDock() {
        if (!codeChatDock) return
        if (threePane) {
            if (sidePane.visible && sideTab == 0) sidePane.show(false)
            else { sideTab = 0; sidePane.show(true) }
        } else if (panel == BottomPanel.CHAT) {
            panel = null
        } else {
            showChatPanel()
        }
    }
    // Ask agent on wide Code: open the dock on the chat tab and prefill — never navigate, never focus.
    // Handled once per request so a tab switch does not replay the last one.
    var handledChatRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(chatRequest, threePane, codeChatDock) {
        if (chatRequest <= handledChatRequest) return@LaunchedEffect
        handledChatRequest = chatRequest
        if (!codeChatDock) return@LaunchedEffect
        if (threePane) {
            sideTab = 0
            sidePane.show(true)
        } else {
            showChatPanel()
        }
    }
    // The Chat bottom tab only exists below 1000 dp; a resize must not leave two chat hosts composed.
    // Turning the dock off also closes whatever host was showing it.
    LaunchedEffect(threePane, codeChatDock) {
        if (threePane || !codeChatDock) {
            if (panel == BottomPanel.CHAT) panel = null
            if (lastPanel == BottomPanel.CHAT) lastPanel = BottomPanel.TERMINAL
        }
    }
    // Ctrl+` is tmux's prefix too, so the pane shortcuts can be turned off in Settings.
    val paneShortcuts by (context.applicationContext as OpenCodeApp).serverStore.paneShortcuts
        .collectAsState(initial = true)
    // Handled at the activity so it also works while the terminal or editor WebView has focus.
    OnAppShortcut(priority = 10) { event ->
        if (!paneShortcuts || event.action != android.view.KeyEvent.ACTION_DOWN || !event.isCtrlPressed) {
            return@OnAppShortcut false
        }
        when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_B -> {
                if (event.isAltPressed) { if (threePane) sidePane.toggle() } else treePane.toggle()
                true
            }
            android.view.KeyEvent.KEYCODE_J -> {
                if (event.isShiftPressed) toggleChatDock() else togglePanel()
                true
            }
            android.view.KeyEvent.KEYCODE_GRAVE -> { toggleTerminal(); true }
            else -> false
        }
    }
    // Ctrl+B / Ctrl+J / Ctrl+`, from the editor's keymap (a no-op now that the activity handles it,
    // kept for the WebView fallback) or anywhere else in the layout.
    LaunchedEffect(vm) {
        vm.layoutCommands.collect { cmd ->
            when (cmd) {
                "toggleTree" -> treePane.toggle()
                "togglePanel" -> togglePanel()
                "toggleTerminal" -> toggleTerminal()
                "toggleSide" -> if (threePane) sidePane.toggle()
            }
        }
    }
    LaunchedEffect(Unit) { vm.refreshGit() }
    // Offline: a file with a saved copy opens in the read-only viewer instead of failing.
    LaunchedEffect(ui.offlineCopy) {
        ui.offlineCopy?.let { vm.offlineCopyShown(); onViewReadOnly(it) }
    }
    val helperState by appVm.helper.collectAsState()
    val metroAvailable = MetroController.available(helperState)
    val metroUi by vm.metro.ui.collectAsState()
    val androidAvailable = AndroidController.available(helperState)
    val androidUi by vm.android.ui.collectAsState()
    val screenAvailable = ScreenController.available(helperState)
    // No helper: the side column is chat only; don't strand it on a device tab that cannot render.
    // With the chat dock off, the column only exists for the device screen.
    LaunchedEffect(screenAvailable, codeChatDock) {
        if (!screenAvailable) sideTab = 0
        else if (!codeChatDock) sideTab = 1
        if (!screenAvailable && !codeChatDock) sidePane.show(false)
    }
    // The helper went away (or never advertised Metro): don't leave an empty Metro panel open.
    LaunchedEffect(metroAvailable) {
        if (!metroAvailable && panel == BottomPanel.METRO) panel = BottomPanel.TERMINAL
        if (!metroAvailable && lastPanel == BottomPanel.METRO) lastPanel = BottomPanel.TERMINAL
    }
    LaunchedEffect(androidAvailable) {
        if (!androidAvailable && panel == BottomPanel.ANDROID) panel = BottomPanel.TERMINAL
        if (!androidAvailable && lastPanel == BottomPanel.ANDROID) lastPanel = BottomPanel.TERMINAL
    }

    Row(Modifier.fillMaxSize()) {
        if (!tall && !LocalNavRail.current) {
            AppNavRail(AppTab.CODE, onTab)
            VerticalDivider()
        }
        // With the activity's side rail there is no bottom bar to keep the panel off the gesture bar.
        val railed = LocalNavRail.current
        Column(
            Modifier.weight(1f).fillMaxHeight().then(if (railed) Modifier.navigationBarsPadding() else Modifier).imePadding()
                .onPreviewKeyEvent { e ->
                    if (!paneShortcuts) return@onPreviewKeyEvent false
                    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || !e.isCtrlPressed) return@onPreviewKeyEvent false
                    when (e.key) {
                        androidx.compose.ui.input.key.Key.B -> { if (e.isAltPressed) { if (threePane) sidePane.toggle() } else treePane.toggle(); true }
                        androidx.compose.ui.input.key.Key.J -> { if (e.isShiftPressed) toggleChatDock() else togglePanel(); true }
                        androidx.compose.ui.input.key.Key.Grave -> { toggleTerminal(); true }
                        else -> false
                    }
                },
        ) {
            // Header: project · server + live dot · branch · Go to file · Save · preview · pane toggles · menu.
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = OcSize.appBar)
                    .padding(start = OcSpace.md, end = OcSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OcSpace.xs),
            ) {
                ProjectButton(name = projectName, onClick = onOpenProject)
                if (shell.widthDp >= 1000) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(serverName.ifBlank { "Mac" }, fontSize = 12.sp, color = c.textSecondary, maxLines = 1)
                        ConnectionIndicator(state = connection, onRecheck = { appVm.refreshConnection() })
                    }
                }
                if (ui.branch != null) {
                    EditorBranchChip(ui = ui, onClick = { panel = BottomPanel.GIT; lastPanel = BottomPanel.GIT }, modifier = Modifier.widthIn(max = 150.dp))
                }
                Spacer(Modifier.weight(1f))
                if (shell.widthDp >= 1000) {
                    EditorGoToFilePill(vm = vm)
                } else {
                    OcIconButton(
                        icon = Icons.Outlined.Search,
                        contentDescription = "Go to file",
                        onClick = { vm.showPalette(true) },
                        modifier = Modifier.testTag(OcTags.CODE_GOTO_FILE),
                    )
                }
                ui.activeTab?.let { SaveStatusButton(vm = vm, tab = it) }
                PreviewAction(vm = vm)
                LayoutToggles(
                    tree = treePane.visible,
                    panel = panel != null,
                    chat = if (threePane) sidePane.visible && sideTab == 0 else panel == BottomPanel.CHAT,
                    showChat = codeChatDock,
                    onTree = { treePane.toggle() },
                    onPanel = { togglePanel() },
                    onChat = { toggleChatDock() },
                )
                EditorOverflowMenu(vm = vm, onViewReadOnly = onViewReadOnly)
            }
            EditorDivider()

            // tree │ editor (+ bottom panel) │ device column, each divider draggable (SplitPane.kt).
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val bodyHeight = maxHeight
                HorizontalSplit(
                    state = treePane,
                    modifier = Modifier.fillMaxSize(),
                    restMin = if (threePane) 600.dp else 360.dp,
                    paneLabel = "file tree",
                    sized = {
                        FilesScreen(
                            appVm = appVm,
                            serverId = serverId,
                            dir = treeDir,
                            onOpenDir = onTreeDir,
                            onOpenFile = { path, line -> vm.open(path, line) },
                            onBack = null,
                            recentFiles = recent,
                            onViewReadOnly = onViewReadOnly,
                            selectedPath = ui.active,
                            title = "Explorer",
                            compact = true,
                            compactStatusInset = false,
                        )
                    },
                ) {
                    val editorAndPanel: @Composable () -> Unit = {
                        Column(Modifier.fillMaxSize()) {
                            EditorPane(
                                vm = vm,
                                appVm = appVm,
                                serverId = serverId,
                                onViewReadOnly = onViewReadOnly,
                                modifier = Modifier.weight(1f),
                                showGit = false,
                                inlineStatus = true,
                                alwaysShowKeys = false,
                                onAskAgent = onAskAgent,
                            )
                            if (!imeVisible) {
                                EditorDivider()
                                // Bottom panel: tabs Terminal · Git · Metro · Android. Dragging the strip up
                                // or down resizes it; dragging to the bottom hides it, up again shows it.
                                val stripDrag = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                                val stripDragging by stripDrag.collectIsDraggedAsState()
                                val panelLimit = (bodyHeight - 160.dp - 48.dp).coerceAtLeast(panelPane.min)
                                Box(
                                    Modifier.fillMaxWidth().testTag(OcTags.CODE_PANEL).verticalResize(
                                        state = panelPane,
                                        limit = panelLimit,
                                        interaction = stripDrag,
                                        onShow = { panel = lastPanel },
                                        onHide = { panel = null },
                                    ),
                                ) {
                                    DragGrip(Modifier.align(Alignment.TopCenter).padding(top = 4.dp), active = stripDragging)
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = OcSize.touch).padding(horizontal = OcSpace.sm),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(OcSpace.xs),
                                    ) {
                                        for (tab in BottomPanel.values().filter {
                                            (it != BottomPanel.METRO || metroAvailable) &&
                                                (it != BottomPanel.ANDROID || androidAvailable) &&
                                                (it != BottomPanel.CHAT || (!threePane && codeChatDock))
                                        }) {
                                            val selected = panel == tab
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(OcRadius.control))
                                                    .background(if (selected) c.surface else androidx.compose.ui.graphics.Color.Transparent)
                                                    .clickable {
                                                        if (tab == BottomPanel.CHAT) showChatPanel()
                                                        else { panel = tab; lastPanel = tab }
                                                    }
                                                    .heightIn(min = OcSize.touch)
                                                    .padding(horizontal = OcSpace.md),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(
                                                        tab.label,
                                                        fontSize = 12.sp,
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                        color = if (selected) c.textPrimary else c.textSecondary,
                                                    )
                                                    if (tab == BottomPanel.METRO) MetroTabBadge(metroUi)
                                                    if (tab == BottomPanel.ANDROID) AndroidTabBadge(androidUi)
                                                }
                                            }
                                        }
                                        Spacer(Modifier.weight(1f))
                                        if (shell.widthDp >= 900) {
                                            Text("Ctrl `", fontSize = 10.sp, color = c.faint, modifier = Modifier.padding(end = OcSpace.xs))
                                        }
                                        OcIconButton(
                                            icon = if (panel == null) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                                            contentDescription = if (panel == null) "Show panel" else "Hide panel",
                                            onClick = { togglePanel() },
                                        )
                                    }
                                }
                                val panelHeight = panelPane.size.coerceAtMost(panelLimit)
                                when (panel) {
                                    BottomPanel.CHAT -> Box(
                                        Modifier.fillMaxWidth().height(panelHeight).testTag(OcTags.CODE_CHAT),
                                    ) {
                                        ChatDock(
                                            appVm = appVm,
                                            serverId = serverId,
                                            sessionId = chatSessionId,
                                            onSession = onChatSession,
                                            onExpand = onOpenChat,
                                            onDiff = { sessionId -> onChatDiff(sessionId, null) },
                                            onMessageDiff = { sessionId, messageId -> onChatDiff(sessionId, messageId) },
                                            onOpenFile = { path -> vm.open(path, null) },
                                            modifier = Modifier.fillMaxSize(),
                                            navigationBarsInset = !railed,
                                        )
                                    }
                                    BottomPanel.TERMINAL -> TerminalPanel(
                                        appVm = appVm,
                                        serverId = serverId,
                                        modifier = Modifier.fillMaxWidth().height(panelHeight),
                                        onAskAgent = onAskAgent,
                                        onToggleTerminal = if (paneShortcuts) ({ toggleTerminal() }) else null,
                                    )
                                    BottomPanel.GIT -> GitPane(
                                        appVm = appVm,
                                        serverId = serverId,
                                        modifier = Modifier.fillMaxWidth().height(panelHeight),
                                        onOpenFile = { path, line -> vm.open(path, line) },
                                        onAskAgent = onAskAgent,
                                    )
                                    BottomPanel.METRO -> MetroPanel(metro = vm.metro, modifier = Modifier.fillMaxWidth().height(panelHeight))
                                    BottomPanel.ANDROID -> AndroidPanel(android = vm.android, screen = vm.screen.takeIf { screenAvailable && !threePane }, modifier = Modifier.fillMaxWidth().height(panelHeight), onAskAgent = onAskAgent)
                                    null -> Unit
                                }
                            }
                        }
                    }
                    if (threePane && (codeChatDock || screenAvailable)) {
                        // Side column ≥ 1000 dp: agent chat by default, with the device screen as a
                        // second tab when the helper advertises it. With the dock off, the column is
                        // only there for the device screen. The divider resizes it, dragging it
                        // closed leaves the edge chevron, and the header toggle hides it.
                        HorizontalSplit(
                            state = sidePane,
                            modifier = Modifier.fillMaxSize(),
                            sizedAtEnd = true,
                            restMin = CODE_EDITOR_MIN,
                            paneLabel = if (codeChatDock) "chat dock" else "device screen",
                            sized = {
                                Column(Modifier.fillMaxSize().background(c.bg)) {
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = OcSize.touch).padding(horizontal = OcSpace.sm),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(OcSpace.xs),
                                    ) {
                                        if (screenAvailable && codeChatDock) {
                                            Segmented(
                                                labels = listOf("Chat", "Device"),
                                                selected = sideTab,
                                                onSelect = { sideTab = it },
                                                modifier = Modifier.testTag(OcTags.CODE_CHAT_TAB),
                                            )
                                        } else {
                                            Text(
                                                if (screenAvailable) "Device" else "Agent chat",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = c.textSecondary,
                                            )
                                        }
                                        Spacer(Modifier.weight(1f))
                                        OcIconButton(
                                            icon = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                            contentDescription = "Hide chat dock",
                                            onClick = { sidePane.show(false) },
                                        )
                                    }
                                    EditorDivider()
                                    Box(Modifier.weight(1f).fillMaxWidth()) {
                                        if (codeChatDock && (sideTab == 0 || !screenAvailable)) {
                                            ChatDock(
                                                appVm = appVm,
                                                serverId = serverId,
                                                sessionId = chatSessionId,
                                                onSession = onChatSession,
                                                onExpand = onOpenChat,
                                                onDiff = { sessionId -> onChatDiff(sessionId, null) },
                                                onMessageDiff = { sessionId, messageId -> onChatDiff(sessionId, messageId) },
                                                onOpenFile = { path -> vm.open(path, null) },
                                                modifier = Modifier.fillMaxSize().testTag(OcTags.CODE_CHAT),
                                                navigationBarsInset = !railed,
                                            )
                                        } else if (screenAvailable) {
                                            // The live device screen (scrcpy through the Mac helper) for
                                            // the device picked in the Android panel.
                                            val device = androidUi.device?.takeIf { it.ready }
                                            DeviceScreen(
                                                screen = vm.screen,
                                                serial = device?.serial,
                                                deviceLabel = device?.label,
                                                isThisPhone = device?.let { isThisPhone(it) } == true,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                }
                            },
                        ) { editorAndPanel() }
                    } else {
                        editorAndPanel()
                    }
                }
            }
            if (!imeVisible && tall && !LocalNavRail.current) {
                EditorDivider()
                AppBottomBar(AppTab.CODE, onTab)
            }
        }
    }
}

@Composable
private fun ProjectButton(name: String, onClick: () -> Unit) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control)
    Row(
        Modifier
            .heightIn(min = OcSize.touch)
            .clip(shape)
            .focusRing(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = OcSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            name,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 200.dp),
        )
        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
    }
}

/** Project switch: server default or any folder the server knows, plus the current folder. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ProjectSheet(
    appVm: AppViewModel,
    server: ServerConfig,
    current: String?,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
) {
    val c = OcTheme.colors
    var projects by remember(server.id) { mutableStateOf<List<Project>?>(null) }
    var error by remember(server.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(server.id) {
        projects = runCatching { appVm.apiFor(server).projects() }
            .getOrElse { error = it.message ?: "Couldn't list projects"; emptyList() }
    }
    OcSheet("Project folder", onDismissRequest = onDismiss) {
        Text(
            "The Code tab, editor tabs and git commands use this folder.",
            fontSize = 12.sp,
            color = c.textSecondary,
            modifier = Modifier.padding(bottom = OcSpace.sm),
        )
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            ProjectRow(
                title = "Server default",
                subtitle = "The folder this server starts in",
                selected = current.isNullOrBlank(),
            ) { onPick(null) }
            val paths = projects.orEmpty().map { it.worktree }.filter { it.isNotBlank() }.distinct().sorted()
            if (current != null && current !in paths) {
                ProjectRow(title = current.substringAfterLast('/'), subtitle = current, selected = true) { onPick(current) }
            }
            for (path in paths) {
                ProjectRow(
                    title = path.trimEnd('/').substringAfterLast('/'),
                    subtitle = path,
                    selected = path == current,
                ) { onPick(path) }
            }
            when {
                projects == null && error == null -> Row(Modifier.padding(OcSpace.md), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(OcSpace.sm))
                    Text("Loading projects…", fontSize = 13.sp, color = c.textSecondary)
                }
                error != null -> Text(error!!, fontSize = 13.sp, color = c.errorText, modifier = Modifier.padding(OcSpace.md))
                paths.isEmpty() -> Text("No other projects on this server.", fontSize = 13.sp, color = c.textSecondary, modifier = Modifier.padding(OcSpace.md))
            }
        }
    }
}

@Composable
private fun ProjectRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    val c = OcTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = OcSize.touch)
            .clip(RoundedCornerShape(OcRadius.control))
            .background(if (selected) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
            .focusRing(RoundedCornerShape(OcRadius.control))
            .clickable(onClick = onClick)
            .padding(horizontal = OcSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = if (selected) c.link else c.textSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(OcSpace.sm))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 11.sp, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.StartEllipsis)
        }
        if (selected) {
            Icon(Icons.Outlined.Check, contentDescription = "Current folder", tint = c.link, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun VerticalDivider() = Box(Modifier.width(1.dp).fillMaxHeight().background(OcTheme.colors.border))

/** Header buttons that show/hide the file tree, bottom panel and agent chat dock. */
@Composable
private fun LayoutToggles(
    tree: Boolean,
    panel: Boolean,
    chat: Boolean,
    showChat: Boolean,
    onTree: () -> Unit,
    onPanel: () -> Unit,
    onChat: () -> Unit,
) {
    val c = OcTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        OcIconButton(
            icon = Icons.AutoMirrored.Outlined.ViewSidebar,
            contentDescription = if (tree) "Hide file tree" else "Show file tree",
            onClick = onTree,
            tint = if (tree) c.link else c.textSecondary,
        )
        OcIconButton(
            icon = Icons.Outlined.CallToAction,
            contentDescription = if (panel) "Hide bottom panel" else "Show bottom panel",
            onClick = onPanel,
            tint = if (panel) c.link else c.textSecondary,
        )
        if (showChat) {
            OcIconButton(
                icon = Icons.AutoMirrored.Outlined.LastPage,
                contentDescription = if (chat) "Hide agent chat" else "Show agent chat",
                onClick = onChat,
                tint = if (chat) c.link else c.textSecondary,
                modifier = Modifier.testTag(OcTags.CODE_CHAT_TOGGLE),
            )
        }
    }
}
