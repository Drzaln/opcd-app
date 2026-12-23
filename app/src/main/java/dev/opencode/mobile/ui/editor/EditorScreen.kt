package dev.opencode.mobile.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.activity.ComponentActivity
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.net.GitChange
import dev.opencode.mobile.data.net.GitResult
import dev.opencode.mobile.data.net.HelperState
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.ConnectionIndicator
import dev.opencode.mobile.ui.common.DiffLine
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.HorizontalSplit
import dev.opencode.mobile.ui.common.MarkdownPreview
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.SearchField
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.common.pinchToZoom
import dev.opencode.mobile.ui.common.rememberPaneState
import dev.opencode.mobile.ui.common.FontScale
import dev.opencode.mobile.ui.file.FileViewerScreen
import dev.opencode.mobile.ui.file.ImagePreview
import dev.opencode.mobile.ui.terminal.MIN_WEBVIEW_CHROME
import dev.opencode.mobile.ui.terminal.webViewChromeMajor
import dev.opencode.mobile.ui.terminal.webViewVersionLabel
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * One [EditorViewModel] per server + project folder, scoped to the Activity so the Code tab, the
 * phone editor route and the tablet layout all see the same open tabs.
 */
@Composable
fun rememberEditorViewModel(appVm: AppViewModel, server: ServerConfig): EditorViewModel {
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    val dir by appVm.currentDirectory.collectAsState()
    val activity = context as ComponentActivity
    return viewModel(
        viewModelStoreOwner = activity,
        key = "editor_${server.id}_${dir.orEmpty()}",
        factory = viewModelFactory { initializer { EditorViewModel(app, server, projectDir = { dir }) } },
    )
}

/** Whether the system WebView can run the CodeMirror bundle (built for Chromium 80, like xterm). */
@Composable
fun editorSupported(): Boolean {
    val context = LocalContext.current
    return remember(context) { webViewChromeMajor(context)?.let { it >= MIN_WEBVIEW_CHROME } ?: true }
}

/**
 * Phone editor route: a compact top bar (project · server · save · menu), the tab/status strip, the
 * CodeMirror surface, and the key row — four rows around the document, no duplicated path line.
 */
@Composable
fun EditorScreen(
    appVm: AppViewModel,
    serverId: String,
    path: String?,
    line: Int?,
    onBack: () -> Unit,
    onViewReadOnly: (String) -> Unit,
    onAskAgent: (String) -> Unit = {},
) {
    val servers by appVm.servers.collectAsState()
    val server = remember(servers, serverId) { servers.firstOrNull { it.id == serverId } }
    if (server == null) {
        Box(Modifier.fillMaxSize().padding(24.dp)) { Text("Server not found.", color = OcTheme.colors.textSecondary) }
        return
    }
    val vm = rememberEditorViewModel(appVm, server)
    val ui by vm.ui.collectAsState()
    // Offline: a file with a saved copy opens in the read-only viewer instead of failing.
    LaunchedEffect(ui.offlineCopy) {
        ui.offlineCopy?.let { vm.offlineCopyShown(); onViewReadOnly(it) }
    }
    LaunchedEffect(path, line) { if (!path.isNullOrBlank()) vm.open(path, line) }
    LaunchedEffect(vm) { vm.askAgent.collect { onAskAgent(it) } }

    var leaveGuard by remember { mutableStateOf(false) }
    BackHandler(enabled = ui.dirtyTabs.isNotEmpty()) { leaveGuard = true }
    if (leaveGuard) {
        UnsavedLeaveDialog(
            count = ui.dirtyTabs.size,
            onKeepEditing = { leaveGuard = false },
            onDiscard = { leaveGuard = false; vm.discardDirty(); onBack() },
            onLeave = { leaveGuard = false; onBack() },
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(OcTheme.colors.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .editorShortcuts(vm),
    ) {
        EditorTopBar(
            appVm = appVm,
            server = server,
            ui = ui,
            vm = vm,
            onBack = { if (ui.dirtyTabs.isNotEmpty()) leaveGuard = true else onBack() },
            onViewReadOnly = onViewReadOnly,
        )
        EditorDivider()
        EditorPane(
            vm = vm,
            appVm = appVm,
            serverId = serverId,
            onViewReadOnly = onViewReadOnly,
            modifier = Modifier.weight(1f),
            showGit = true,
            inlineStatus = false,
            alwaysShowKeys = true,
            onAskAgent = onAskAgent,
        )
    }
}

@Composable
private fun EditorTopBar(
    appVm: AppViewModel,
    server: ServerConfig,
    ui: EditorUi,
    vm: EditorViewModel,
    onBack: () -> Unit,
    onViewReadOnly: (String) -> Unit,
) {
    val c = OcTheme.colors
    val dir by appVm.currentDirectory.collectAsState()
    val connection by appVm.connection.collectAsState()
    Row(
        Modifier.fillMaxWidth().heightIn(min = OcSize.appBar).padding(horizontal = OcSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OcIconButton(
            Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = "Back",
            onClick = onBack,
            tint = c.textPrimary,
        )
        Column(Modifier.weight(1f).padding(horizontal = OcSpace.xs)) {
            Text(
                dir?.trimEnd('/')?.substringAfterLast('/') ?: "Project",
                style = OcType.appBarTitle(),
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    server.name.ifBlank { "Mac" },
                    fontSize = 11.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                ConnectionIndicator(state = connection, onRecheck = { appVm.refreshConnection() })
            }
        }
        ui.activeTab?.takeIf { !it.isImage }?.let { SaveStatusButton(vm = vm, tab = it) }
        OcIconButton(
            icon = Icons.Outlined.Search,
            contentDescription = "Go to file",
            onClick = { vm.showPalette(true) },
            modifier = Modifier.testTag(OcTags.CODE_GOTO_FILE),
        )
        PreviewAction(vm = vm)
        EditorOverflowMenu(vm = vm, onViewReadOnly = onViewReadOnly, asSheet = true)
    }
}

private data class EditorMenuEntry(
    val label: String,
    val enabled: Boolean = true,
    val danger: Boolean = false,
    val onClick: () -> Unit,
)

/** Overflow actions: a bottom sheet on phones, a dropdown on the wide header. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun EditorOverflowMenu(vm: EditorViewModel, onViewReadOnly: (String) -> Unit, asSheet: Boolean = false) {
    val ui by vm.ui.collectAsState()
    val preview by vm.preview.collectAsState()
    var open by remember { mutableStateOf(false) }
    val tab = ui.activeTab
    val entries = buildList {
        add(EditorMenuEntry("Go to file") { vm.showPalette(true) })
        if (tab != null && tab.isImage) {
            add(EditorMenuEntry("Open in viewer") { onViewReadOnly(tab.path) })
            add(EditorMenuEntry("Close tab") { vm.requestClose(tab.path) })
        } else {
            add(EditorMenuEntry("Find and replace") { vm.command("find") })
            add(EditorMenuEntry("Go to line") { vm.command("goToLine") })
            val comment = tab?.language?.comment
            add(
                EditorMenuEntry(
                    if (comment?.supported == false) "Comments not supported (${tab.language.label})" else "Toggle comment",
                    enabled = comment?.supported == true,
                ) { vm.toggleComment() },
            )
            add(EditorMenuEntry(if (ui.softWrap) "Soft wrap: on" else "Soft wrap: off") { vm.toggleWrap() })
            if (tab?.language == EditorLanguage.MARKDOWN) {
                add(EditorMenuEntry(if (preview.open) "Hide markdown preview" else "Preview markdown") { vm.togglePreview() })
            }
            if (tab?.language in LSP_LANGUAGES) {
                when (ui.lsp) {
                    LspStatus.READY -> {
                        add(EditorMenuEntry("Go to definition") { vm.command("definition") })
                        add(EditorMenuEntry("Find references") { vm.command("references") })
                        add(EditorMenuEntry("Rename symbol") { vm.command("rename") })
                        add(EditorMenuEntry("Signature help") { vm.command("signature") })
                        add(EditorMenuEntry("Format document") { vm.command("format") })
                        add(EditorMenuEntry("Problems") { vm.command("problems") })
                    }
                    LspStatus.STARTING -> add(EditorMenuEntry("Language server starting…", enabled = false) {})
                    LspStatus.FAILED -> add(EditorMenuEntry("Restart language server") { vm.retryLsp() })
                    LspStatus.OFF -> add(EditorMenuEntry("Language server: pair the Mac helper", enabled = false) {})
                }
            }
            add(EditorMenuEntry("Redo") { vm.command("redo") })
            add(EditorMenuEntry("Undo") { vm.command("undo") })
            if (tab != null) {
                add(EditorMenuEntry("Ask agent about selection") { vm.command("askAgent") })
                add(EditorMenuEntry("View read-only") { onViewReadOnly(tab.path) })
                add(EditorMenuEntry("Close tab") { vm.requestClose(tab.path) })
            }
        }
    }
    if (asSheet) {
        OcIconButton(Icons.Outlined.MoreVert, contentDescription = "Editor actions", onClick = { open = true })
        if (open) {
            OcSheet("Editor actions", onDismissRequest = { open = false }) {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    for (entry in entries) {
                        EditorMenuRow(entry) { open = false; entry.onClick() }
                    }
                }
            }
        }
    } else {
        Box {
            OcIconButton(Icons.Outlined.MoreVert, contentDescription = "Editor actions", onClick = { open = true })
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (entry in entries) {
                    DropdownMenuItem(
                        text = { Text(entry.label) },
                        enabled = entry.enabled,
                        onClick = { open = false; entry.onClick() },
                    )
                }
            }
        }
    }
}

@Composable
private fun EditorMenuRow(entry: EditorMenuEntry, onClick: () -> Unit) {
    val c = OcTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = OcSize.touch)
            .clip(RoundedCornerShape(OcRadius.control))
            .then(if (entry.enabled) Modifier.focusRing(RoundedCornerShape(OcRadius.control)).clickable(onClick = onClick) else Modifier)
            .padding(horizontal = OcSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            entry.label,
            fontSize = 15.sp,
            color = when {
                !entry.enabled -> c.faint
                entry.danger -> c.red
                else -> c.textPrimary
            },
            maxLines = 2,
        )
    }
}

/**
 * Tabs + CodeMirror + key row + every editor dialog. Shared by the phone route and the wide layout.
 * [inlineStatus] puts the language/cursor/saved status on the tab strip (tablet); otherwise it gets
 * its own row under the tabs (phone). [alwaysShowKeys] keeps the key row visible in the phone layout.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorPane(
    vm: EditorViewModel,
    appVm: AppViewModel,
    serverId: String,
    onViewReadOnly: (String) -> Unit,
    modifier: Modifier = Modifier,
    showGit: Boolean = true,
    inlineStatus: Boolean = false,
    alwaysShowKeys: Boolean = false,
    onAskAgent: (String) -> Unit = {},
) {
    val uiState = vm.ui.collectAsState()
    val ui = uiState.value
    val imageActive = ui.activeTab?.isImage == true
    val preview by vm.preview.collectAsState()
    val recentState = vm.recentFiles.collectAsState(initial = emptyList())
    val c = OcTheme.colors
    val supported = editorSupported()
    var changesOpen by remember { mutableStateOf(false) }
    var lspHintDismissed by rememberSaveable { mutableStateOf(false) }
    val app = LocalContext.current.applicationContext as OpenCodeApp
    val helperState by app.helper.state.collectAsState()
    val storedFont by app.serverStore.editorFontSize.collectAsState(initial = FontScale.DEFAULT_EDITOR)
    val fontSp = remember { mutableFloatStateOf(storedFont) }
    LaunchedEffect(storedFont) { if (fontSp.floatValue != storedFont) fontSp.floatValue = storedFont }
    // Persist the last pinch/step value, not every animation frame.
    LaunchedEffect(Unit) {
        snapshotFlow { fontSp.floatValue }.drop(1).collectLatest { value ->
            delay(350)
            app.serverStore.setEditorFontSize(value)
        }
    }
    val viewReadOnly = rememberUpdatedState(onViewReadOnly)
    // The CodeMirror WebView must survive the preview opening in a different layout slot, so the
    // editor surface is movable content: moving it keeps the WebView, undo history and IME state.
    val editorSurface = remember(vm, appVm, serverId, supported) {
        androidx.compose.runtime.movableContentOf {
            EditorSurface(
                vm = vm,
                appVm = appVm,
                serverId = serverId,
                supported = supported,
                ui = uiState.value,
                recent = recentState.value,
                fontSp = fontSp,
                onViewReadOnly = { path -> viewReadOnly.value(path) },
            )
        }
    }

    Column(modifier.background(c.bg).editorShortcuts(vm)) {
        EditorTabStrip(
            vm = vm,
            ui = ui,
            inlineStatus = inlineStatus,
            showBranch = showGit,
            onOpenChanges = { changesOpen = true },
        )
        ui.error?.let { message ->
            Banner(
                text = message,
                error = true,
                onDismiss = { vm.clearError() },
                modifier = Modifier.padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
            )
        }
        ui.notice?.let { message ->
            Banner(
                text = message,
                error = false,
                onDismiss = { vm.clearNotice() },
                modifier = Modifier.padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
            )
        }
        LspNotice(
            vm = vm,
            ui = ui,
            supported = supported,
            helperReady = helperState is HelperState.Ready,
            dismissed = lspHintDismissed,
            onDismiss = { lspHintDismissed = true },
            onRetry = { appVm.refreshHelper(); vm.retryLsp() },
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val showPreview = !imageActive && preview.open && supported && ui.tabs.isNotEmpty()
            if (showPreview && maxWidth >= 720.dp) {
                // Wide: editor | preview, resizable. The editor surface is movable content, so
                // opening/closing the preview never tears down the WebView.
                val previewPane = rememberPaneState("editor.preview", default = 400.dp, min = 260.dp, max = 700.dp)
                HorizontalSplit(
                    state = previewPane,
                    modifier = Modifier.fillMaxSize(),
                    sizedAtEnd = true,
                    restMin = 320.dp,
                    paneLabel = "preview",
                    sized = { EditorPreviewPane(vm = vm, modifier = Modifier.fillMaxSize()) },
                ) { editorSurface() }
            } else {
                editorSurface()
                // Phone: the preview covers the editor; it stays composed underneath.
                if (showPreview) EditorPreviewPane(vm = vm, modifier = Modifier.fillMaxSize())
            }
        }
        if (supported && ui.tabs.isNotEmpty() && !imageActive && !preview.open &&
            (alwaysShowKeys || (ui.editorFocused && WindowInsets.isImeVisible))
        ) {
            EditorKeyRow(vm = vm)
        }
    }

    ui.conflict?.let { ConflictDialog(vm = vm, conflict = it) }
    ui.pendingClose?.let { path ->
        AlertDialog(
            onDismissRequest = { vm.cancelClose() },
            title = { Text("Discard changes?") },
            text = { Text("${path.substringAfterLast('/')} has unsaved changes.") },
            confirmButton = { TextButton(onClick = { vm.close(path) }) { Text("Discard", color = c.red) } },
            dismissButton = { TextButton(onClick = { vm.cancelClose() }) { Text("Cancel") } },
        )
    }
    if (ui.paletteOpen) GoToFileDialog(vm = vm)
    ui.renameWord?.let { word ->
        var name by remember(word) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(word, androidx.compose.ui.text.TextRange(0, word.length))) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(word) { runCatching { focus.requestFocus() } }
        AlertDialog(
            onDismissRequest = { vm.renameTo(null) },
            title = { Text("Rename symbol") },
            text = {
                Column {
                    Text("Renames \"$word\" in every file that uses it. Changed files open as tabs; save them to apply.", fontSize = 13.sp, color = c.textSecondary)
                    Spacer(Modifier.height(OcSpace.sm))
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(focus))
                }
            },
            confirmButton = { TextButton(enabled = name.text.isNotBlank() && name.text != word, onClick = { vm.renameTo(name.text) }) { Text("Rename") } },
            dismissButton = { TextButton(onClick = { vm.renameTo(null) }) { Text("Cancel") } },
        )
    }
    if (changesOpen) ChangesSheet(appVm = appVm, serverId = serverId, vm = vm, onAskAgent = onAskAgent, onDismiss = { changesOpen = false })
}

/**
 * The editing surface (CodeMirror or the read-only fallback). Kept as movable content by [EditorPane]
 * so the WebView survives the Markdown preview changing the layout.
 */
@Composable
private fun EditorSurface(
    vm: EditorViewModel,
    appVm: AppViewModel,
    serverId: String,
    supported: Boolean,
    ui: EditorUi,
    recent: List<String>,
    fontSp: androidx.compose.runtime.MutableFloatState,
    onViewReadOnly: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = OcTheme.colors
    val activeImage = ui.activeTab?.takeIf { it.isImage }
    val servers by appVm.servers.collectAsState()
    val server = remember(servers, serverId) { servers.firstOrNull { it.id == serverId } }
    Box(modifier.fillMaxSize().testTag(OcTags.CODE_EDITOR)) {
        when {
            !supported -> {
                Column(Modifier.fillMaxSize()) {
                    val context = LocalContext.current
                    Text(
                        "Editing needs WebView Chromium $MIN_WEBVIEW_CHROME+ (this device: ${webViewVersionLabel(context)}). Showing the file read-only — update Android System WebView to edit.",
                        color = c.errorText,
                        fontSize = 13.sp,
                        modifier = Modifier.fillMaxWidth().background(c.errorBg).padding(12.dp),
                    )
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        ui.active?.let { FileViewerScreen(appVm = appVm, serverId = serverId, path = it, line = null, onBack = {}) }
                    }
                }
            }
            else -> Box(
                Modifier.fillMaxSize().then(
                    if (activeImage != null) Modifier.clearAndSetSemantics {} else Modifier,
                ),
            ) {
                EditorWebView(
                    vm = vm,
                    fontSizeSp = fontSp.floatValue,
                    interactive = activeImage == null,
                    modifier = Modifier.fillMaxSize().pinchToZoom(
                        value = { fontSp.floatValue },
                        onChange = { fontSp.floatValue = it },
                    ),
                )
            }
        }
        // Image tabs preview over the CodeMirror WebView, which stays composed (undo, state, LSP)
        // underneath and is made non-focusable so hidden keys/touches cannot edit the old document.
        if (supported && activeImage != null && server != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(c.bg)
                    .pointerInput(activeImage.path) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                    }
                    .testTag(OcTags.CODE_IMAGE),
            ) {
                ImagePreview(
                    path = activeImage.path,
                    server = server,
                    projectDir = { appVm.currentDirectory.value },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (ui.tabs.isEmpty()) {
            Column(
                Modifier.fillMaxSize().background(c.bg).verticalScroll(rememberScrollState()).padding(OcSpace.xl),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (ui.loading != null) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(OcSpace.md))
                    Text("Opening ${ui.loading!!.substringAfterLast('/')}…", color = c.textSecondary)
                } else {
                    EmptyState(
                        icon = Icons.Outlined.Code,
                        title = "No file open",
                        body = "Pick a file from the tree, or press Ctrl+P.",
                        action = "Go to file",
                        onAction = { vm.showPalette(true) },
                    )
                    if (recent.isNotEmpty()) {
                        SectionLabel("Recent")
                        for (path in recent.take(4)) {
                            RecentFileRow(path = path) { vm.open(path) }
                        }
                    }
                }
            }
        } else if (ui.loading != null) {
            CircularProgressIndicator(Modifier.align(Alignment.TopEnd).padding(12.dp).size(20.dp), strokeWidth = 2.dp)
        }
    }
}

/** Helper-required / initializing / failed states for the TypeScript language server. */
@Composable
private fun LspNotice(
    vm: EditorViewModel,
    ui: EditorUi,
    supported: Boolean,
    helperReady: Boolean,
    dismissed: Boolean,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
) {
    if (!supported) return
    val tab = ui.activeTab ?: return
    if (tab.language !in LSP_LANGUAGES) return
    val modifier = Modifier.padding(horizontal = OcSpace.md, vertical = OcSpace.xs)
    when {
        ui.lsp == LspStatus.FAILED -> Banner(
            text = "Language server failed${ui.lspMessage?.let { ": $it" }.orEmpty()}",
            error = true,
            onDismiss = onDismiss,
            actionLabel = "Retry",
            onAction = onRetry,
            modifier = modifier,
        )
        ui.lsp == LspStatus.STARTING -> Banner(
            text = "Starting the TypeScript language server…",
            error = false,
            modifier = modifier,
        )
        !helperReady && !dismissed -> Banner(
            text = "Completions, hover and go-to-definition need the Mac helper. Pair it in Settings → Mac helper.",
            error = false,
            onDismiss = onDismiss,
            actionLabel = "Retry",
            onAction = onRetry,
            modifier = modifier,
        )
    }
}

@Composable
private fun RecentFileRow(path: String, onClick: () -> Unit) {
    val c = OcTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = OcSize.touch)
            .clip(RoundedCornerShape(OcRadius.control))
            .focusRing(RoundedCornerShape(OcRadius.control))
            .clickable(onClick = onClick)
            .padding(horizontal = OcSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Description, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(OcSpace.sm))
        Column(Modifier.weight(1f)) {
            Text(path.substringAfterLast('/'), fontSize = 14.sp, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(path, fontSize = 11.sp, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.StartEllipsis)
        }
    }
}

@Composable
private fun ConflictDialog(vm: EditorViewModel, conflict: SaveConflict) {
    val c = OcTheme.colors
    AlertDialog(
        onDismissRequest = { vm.conflictDismiss() },
        title = { Text("File changed on the Mac") },
        text = {
            Column {
                Text(
                    if (conflict.remote == null) "${conflict.path} was deleted or can't be read on the Mac since you opened it."
                    else "${conflict.path} was edited on the Mac (by the agent or someone else) since you opened it. Your changes were not saved.",
                    color = c.textBody,
                    fontSize = 14.sp,
                )
                if (conflict.showDiff) {
                    Spacer(Modifier.height(8.dp))
                    Text("Mac version → your version", fontSize = 12.sp, color = c.textSecondary)
                    Spacer(Modifier.height(4.dp))
                    DiffList(conflict.diff, Modifier.heightIn(max = 360.dp))
                }
            }
        },
        confirmButton = {
            Row {
                if (!conflict.showDiff && conflict.remote != null) TextButton(onClick = { vm.conflictShowDiff() }) { Text("Show diff") }
                if (conflict.remote != null) TextButton(onClick = { vm.conflictReload() }) { Text("Reload") }
                TextButton(onClick = { vm.conflictOverwrite() }) { Text("Overwrite", color = c.red) }
            }
        },
        dismissButton = { TextButton(onClick = { vm.conflictDismiss() }) { Text("Cancel") } },
    )
}

@Composable
fun DiffList(lines: List<DiffLine>, modifier: Modifier = Modifier) {
    val c = OcTheme.colors
    LazyColumn(modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.bg)) {
        items(lines.size) { index ->
            val line = lines[index]
            val (bg, fg, sign) = when (line.kind) {
                dev.opencode.mobile.ui.common.DiffKind.ADD -> Triple(c.greenBg, c.textPrimary, "+")
                dev.opencode.mobile.ui.common.DiffKind.DEL -> Triple(c.errorBg, c.errorText, "-")
                dev.opencode.mobile.ui.common.DiffKind.CONTEXT -> Triple(androidx.compose.ui.graphics.Color.Transparent, c.textBody, " ")
            }
            Text(
                "$sign ${line.text}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = fg,
                softWrap = false,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (lines.isEmpty()) item { Text("No differences", color = c.textSecondary, modifier = Modifier.padding(8.dp)) }
    }
}

/** Ctrl+P / top-bar "Go to file": open tabs + recent files when empty, fuzzy file find otherwise. */
@Composable
private fun GoToFileDialog(vm: EditorViewModel) {
    val c = OcTheme.colors
    val ui by vm.ui.collectAsState()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<String>>(emptyList()) }
    val recent by vm.recentFiles.collectAsState(initial = emptyList())
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(query) {
        if (query.isBlank()) { results = emptyList(); return@LaunchedEffect }
        delay(200)
        results = vm.findFiles(query.trim())
    }
    val shown = if (query.isBlank()) (ui.tabs.map { it.path } + recent).distinct() else results
    AlertDialog(
        onDismissRequest = { vm.showPalette(false) },
        title = { Text("Go to file") },
        text = {
            Column {
                SearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "File name",
                    focusRequester = focus,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(OcSpace.sm))
                if (query.isBlank() && shown.isNotEmpty()) {
                    SectionLabel(if (ui.tabs.isEmpty()) "Recent" else "Open tabs")
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it }) { path ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(OcRadius.control))
                                .clickable { vm.showPalette(false); vm.open(path) }
                                .heightIn(min = OcSize.touch)
                                .padding(horizontal = OcSpace.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Description, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(path.substringAfterLast('/'), fontSize = 14.sp, color = c.textPrimary, maxLines = 1)
                                Text(path, fontSize = 11.sp, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { vm.showPalette(false) }) { Text("Close") } },
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.96.sp,
        color = OcTheme.colors.textSecondary,
        modifier = modifier.padding(vertical = 6.dp),
    )
}

/** Git "Changes": changed files → diff, plus Commit… (`git add -A && git commit -m`). No push yet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangesSheet(
    appVm: AppViewModel,
    serverId: String,
    vm: EditorViewModel,
    onAskAgent: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = OcTheme.colors.popup) {
        dev.opencode.mobile.ui.diff.GitPane(
            appVm = appVm,
            serverId = serverId,
            modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp, max = 640.dp),
            onOpenFile = { path, line -> vm.open(path, line) },
            onAskAgent = onAskAgent,
        )
    }
}

@Composable
fun ChangesPanel(vm: EditorViewModel, modifier: Modifier = Modifier) {
    val ui by vm.ui.collectAsState()
    val c = OcTheme.colors
    val scope = rememberCoroutineScope()
    var diffFor by remember { mutableStateOf<GitChange?>(null) }
    var diff by remember { mutableStateOf<List<DiffLine>?>(null) }
    var committing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var commitResult by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var selectedUnstaged by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedStaged by remember { mutableStateOf<Set<String>>(emptySet()) }
    var discardFor by remember { mutableStateOf<GitChange?>(null) }
    var discardDiff by remember { mutableStateOf<List<DiffLine>?>(null) }
    var stageAllOnCommit by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.refreshGit() }
    LaunchedEffect(diffFor) {
        diff = null
        diffFor?.let { diff = vm.diff(it) }
    }
    LaunchedEffect(discardFor) {
        discardDiff = null
        discardFor?.let { discardDiff = vm.diff(it) }
    }

    val changes = ui.changes.orEmpty()
    val staged = changes.filter { it.staged }
    val unstaged = changes.filter { it.unstaged }
    fun report(result: GitResult, success: String) {
        commitResult = if (result.ok) success
        else "$success failed: ${result.output.lines().lastOrNull { it.isNotBlank() } ?: "exit ${result.exitCode}"}"
    }
    fun runAction(success: String, block: suspend () -> GitResult) {
        if (busy) return
        busy = true
        scope.launch {
            report(block(), success)
            busy = false
        }
    }

    Column(modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (diffFor != null) {
                IconButton(onClick = { diffFor = null }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to changes") }
            }
            Text(
                diffFor?.path ?: gitLabel(ui).ifBlank { "Changes" },
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            if (diffFor == null) {
                Button(
                    onClick = { committing = true; commitResult = null },
                    enabled = !busy && (staged.isNotEmpty() || stageAllOnCommit),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = androidx.compose.ui.graphics.Color.White),
                ) { Text(if (staged.isEmpty()) "Commit all…" else "Commit ${staged.size}…") }
            }
        }
        commitResult?.let { Text(it, fontSize = 12.sp, color = c.textSecondary, modifier = Modifier.padding(bottom = 6.dp)) }
        when {
            diffFor != null -> {
                val lines = diff
                if (lines == null) CircularProgressIndicator(Modifier.padding(16.dp))
                else DiffList(lines, Modifier.weight(1f, fill = false).padding(bottom = 16.dp))
            }
            ui.changes == null -> Text(
                if (ui.branch == null) "This folder isn't a git repository." else "Couldn't run git status.",
                color = c.textSecondary,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            changes.isEmpty() -> Text("Working tree clean.", color = c.textSecondary, modifier = Modifier.padding(vertical = 12.dp))
            else -> {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = {
                        selectedUnstaged = unstaged.map { it.path }.toSet()
                        selectedStaged = staged.map { it.path }.toSet()
                    }) { Text("All") }
                    TextButton(onClick = { selectedUnstaged = emptySet(); selectedStaged = emptySet() }) { Text("None") }
                    TextButton(
                        enabled = !busy && selectedUnstaged.isNotEmpty(),
                        onClick = {
                            val paths = unstaged.filter { it.path in selectedUnstaged }.flatMap { it.paths }
                            selectedUnstaged = emptySet()
                            runAction("Staged") { vm.stage(paths) }
                        },
                    ) { Text(if (selectedUnstaged.isEmpty()) "Stage" else "Stage ${selectedUnstaged.size}") }
                    TextButton(
                        enabled = !busy && selectedStaged.isNotEmpty(),
                        onClick = {
                            val paths = staged.filter { it.path in selectedStaged }.flatMap { it.paths }
                            selectedStaged = emptySet()
                            runAction("Unstaged") { vm.unstage(paths) }
                        },
                    ) { Text(if (selectedStaged.isEmpty()) "Unstage" else "Unstage ${selectedStaged.size}") }
                    if (busy) CircularProgressIndicator(Modifier.padding(start = 8.dp).size(16.dp), strokeWidth = 2.dp)
                }
                LazyColumn(Modifier.weight(1f, fill = false).padding(bottom = 16.dp)) {
                    if (staged.isNotEmpty()) {
                        item(key = "staged-header") {
                            dev.opencode.mobile.ui.common.SectionHeader("Staged · ${staged.size}", Modifier.padding(vertical = 4.dp))
                        }
                        items(staged, key = { "s:${it.path}" }) { change ->
                            ChangeRow(
                                change = change,
                                checked = change.path in selectedStaged,
                                onCheck = { on ->
                                    selectedStaged = if (on) selectedStaged + change.path else selectedStaged - change.path
                                },
                                onOpen = { diffFor = change },
                                onDiscard = null,
                            )
                        }
                    }
                    if (unstaged.isNotEmpty()) {
                        item(key = "unstaged-header") {
                            dev.opencode.mobile.ui.common.SectionHeader("Changes · ${unstaged.size}", Modifier.padding(vertical = 4.dp))
                        }
                        items(unstaged, key = { "u:${it.path}" }) { change ->
                            ChangeRow(
                                change = change,
                                checked = change.path in selectedUnstaged,
                                onCheck = { on ->
                                    selectedUnstaged = if (on) selectedUnstaged + change.path else selectedUnstaged - change.path
                                },
                                onOpen = { diffFor = change },
                                onDiscard = { discardFor = change },
                            )
                        }
                    }
                }
            }
        }
    }

    discardFor?.let { change ->
        AlertDialog(
            onDismissRequest = { if (!busy) discardFor = null },
            title = { Text(if (change.untracked) "Delete untracked file?" else "Discard changes?") },
            text = {
                Column {
                    Text(change.path, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (change.untracked) "The file is deleted from the Mac. This cannot be undone."
                        else "The working-tree changes are thrown away. This cannot be undone.",
                        fontSize = 12.sp,
                        color = c.textSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    val lines = discardDiff
                    Box(Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                        if (lines == null) CircularProgressIndicator(Modifier.align(Alignment.Center).size(20.dp), strokeWidth = 2.dp)
                        else DiffList(lines, Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        val target = change
                        discardFor = null
                        runAction("Discarded") { vm.discard(target) }
                    },
                ) { Text("Discard", color = c.red) }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { discardFor = null }) { Text("Cancel") } },
        )
    }

    if (committing) {
        AlertDialog(
            onDismissRequest = { if (!busy) committing = false },
            title = { Text(if (stageAllOnCommit) "Commit all changes" else "Commit staged changes") },
            text = {
                Column {
                    Text(
                        if (stageAllOnCommit) "Runs git add -A and git commit on the Mac. Nothing is pushed."
                        else "Commits the ${staged.size} staged file(s) on the Mac. Nothing is pushed.",
                        fontSize = 13.sp, color = c.textSecondary,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                        Checkbox(checked = stageAllOnCommit, onCheckedChange = { stageAllOnCommit = it }, enabled = !busy)
                        Text("Stage all changes first", fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = message, onValueChange = { message = it }, label = { Text("Message") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && message.isNotBlank() && (stageAllOnCommit || staged.isNotEmpty()),
                    onClick = {
                        busy = true
                        scope.launch {
                            val result = if (stageAllOnCommit) vm.commit(message) else vm.commitStaged(message)
                            busy = false
                            committing = false
                            report(result, "Committed")
                            if (result.ok) {
                                message = ""
                                selectedStaged = emptySet()
                                selectedUnstaged = emptySet()
                            }
                        }
                    },
                ) { Text(if (busy) "Committing…" else "Commit") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { committing = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ChangeRow(
    change: GitChange,
    checked: Boolean,
    onCheck: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onDiscard: (() -> Unit)?,
) {
    val c = OcTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .focusRing(RoundedCornerShape(8.dp))
            .clickable(onClick = onOpen)
            .heightIn(min = 48.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheck)
        Text(change.path, fontSize = 14.sp, color = c.textBody, maxLines = 1, overflow = TextOverflow.StartEllipsis, modifier = Modifier.weight(1f))
        Text(
            change.label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = when (change.label) { "A", "U" -> c.green; "D" -> c.red; else -> c.warning },
        )
        if (onDiscard != null) {
            IconButton(onClick = onDiscard) {
                Icon(Icons.Outlined.Delete, contentDescription = "Discard ${change.path}", tint = c.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun UnsavedLeaveDialog(count: Int, onKeepEditing: () -> Unit, onDiscard: () -> Unit, onLeave: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text("Unsaved changes") },
        text = { Text("$count file${if (count == 1) " has" else "s have"} unsaved changes. Leaving keeps them open in the editor until you save or discard them.") },
        confirmButton = { TextButton(onClick = onLeave) { Text("Leave") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDiscard) { Text("Discard", color = OcTheme.colors.red) }
                TextButton(onClick = onKeepEditing) { Text("Keep editing") }
            }
        },
    )
}

/** App-bar toggle for the Markdown preview; only shown while a Markdown tab is active. */
@Composable
fun PreviewAction(vm: EditorViewModel) {
    val ui by vm.ui.collectAsState()
    val preview by vm.preview.collectAsState()
    if (ui.activeTab?.language != EditorLanguage.MARKDOWN) return
    val c = OcTheme.colors
    OcIconButton(
        icon = if (preview.open) Icons.Outlined.Code else Icons.Outlined.Visibility,
        contentDescription = if (preview.open) "Hide preview" else "Show preview",
        onClick = vm::togglePreview,
        tint = if (preview.open) c.accent else c.textSecondary,
    )
}

/** Live preview pane: the editor's current buffer rendered as Markdown (updates while typing). */
@Composable
fun EditorPreviewPane(vm: EditorViewModel, modifier: Modifier = Modifier) {
    val preview by vm.preview.collectAsState()
    val c = OcTheme.colors
    Column(modifier.background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().background(c.surface).padding(start = 16.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Visibility, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                preview.path?.substringAfterLast('/') ?: "Preview",
                fontSize = 12.sp,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text("Live", fontSize = 11.sp, color = c.accent, modifier = Modifier.padding(horizontal = 6.dp))
            OcIconButton(
                icon = Icons.Outlined.Close,
                contentDescription = "Close preview",
                onClick = vm::togglePreview,
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        when {
            preview.tooLarge -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("This file is too large to preview.", color = c.textSecondary, fontSize = 13.sp)
            }
            preview.text == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = c.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            }
            else -> MarkdownPreview(
                markdown = preview.text!!,
                modifier = Modifier.fillMaxSize(),
                imageBasePath = preview.path,
                loadProjectImage = vm::loadPreviewImage,
            )
        }
    }
}
