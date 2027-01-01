package dev.opencode.mobile.ui.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.FileNode
import dev.opencode.mobile.data.net.FileOps
import dev.opencode.mobile.data.net.FileOpsScripts
import dev.opencode.mobile.data.net.HelperState
import dev.opencode.mobile.data.net.HelperSearch
import dev.opencode.mobile.data.net.Protocol
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.LocalToaster
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.OnAppShortcut
import dev.opencode.mobile.ui.common.SavedCopyNote
import dev.opencode.mobile.ui.common.SearchField
import dev.opencode.mobile.ui.common.SectionHeader
import dev.opencode.mobile.ui.common.Segmented
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.put
import java.util.UUID

enum class SearchMode { FILES, CONTENT }

class FilesViewModel(
    private val app: OpenCodeApp,
    private val server: ServerConfig,
    private val dir: String,
    private val projectDir: () -> String?,
) : ViewModel() {

    data class UiState(
        val files: List<FileNode> = emptyList(),
        val loading: Boolean = true,
        val error: String? = null,
        val query: String = "",
        val mode: SearchMode = SearchMode.FILES,
        val fileResults: List<String> = emptyList(),
        val contentResults: List<dev.opencode.mobile.data.model.FindMatch> = emptyList(),
        val searching: Boolean = false,
        val caseSensitive: Boolean = false,
        val glob: String = "",
        /** Content search needs the Mac helper (opencode 2.x has no server grep route). */
        val helperRequired: Boolean = false,
        val searchTruncated: Boolean = false,
        val fileTruncated: Boolean = false,
        val searchError: String? = null,
        val searchEngine: String? = null,
        /** Set when showing the listing saved on the phone (the server didn't answer). */
        val savedAt: Long? = null,
    ) {
        val searchingActive: Boolean get() = query.isNotBlank()
    }

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private val api = app.repository.apiFor(server)
    private val helper = app.helper
    private var searchJob: Job? = null
    private var searchToken: String? = null
    private val cache = app.cacheStore
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private fun cacheKey() = "ls:${server.id}:${projectDir().orEmpty()}:$dir"
    private val listSerializer = ListSerializer(FileNode.serializer())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(loading = true, error = null)
            try {
                val files = api.listFiles(dir, projectDir())
                    .sortedWith(compareBy({ it.type != "directory" }, { it.name.lowercase() }))
                _ui.value = _ui.value.copy(files = files, loading = false, savedAt = null)
                cache.put(cacheKey(), json.encodeToString(listSerializer, files))
            } catch (e: Exception) {
                val saved = cache.getEntry(cacheKey())?.let { entry ->
                    runCatching { json.decodeFromString(listSerializer, entry.json) }.getOrNull()?.let { it to entry.updatedAt }
                }
                _ui.value = if (saved != null) {
                    _ui.value.copy(files = saved.first, loading = false, savedAt = saved.second, error = null)
                } else {
                    _ui.value.copy(loading = false, error = e.message ?: "Failed to list files")
                }
            }
        }
    }

    fun setMode(mode: SearchMode) {
        _ui.value = _ui.value.copy(mode = mode)
        runSearch(_ui.value.query)
    }

    fun onQueryChange(query: String) {
        _ui.value = _ui.value.copy(query = query)
        runSearch(query)
    }

    fun clearSearch() {
        _ui.value = _ui.value.copy(query = "")
        runSearch("")
    }

    fun setCaseSensitive(value: Boolean) {
        _ui.value = _ui.value.copy(caseSensitive = value)
        runSearch(_ui.value.query)
    }

    fun setGlob(value: String) {
        _ui.value = _ui.value.copy(glob = value)
        runSearch(_ui.value.query)
    }

    private fun cancelSearch() {
        searchJob?.cancel()
        searchJob = null
        searchToken?.let { token ->
            runCatching { helper.send("search.cancel", kotlinx.serialization.json.buildJsonObject { put("token", token) }) }
        }
        searchToken = null
    }

    private fun runSearch(query: String) {
        cancelSearch()
        val q = query.trim()
        if (q.isEmpty()) {
            _ui.value = _ui.value.copy(
                fileResults = emptyList(),
                contentResults = emptyList(),
                searching = false,
                helperRequired = false,
                searchTruncated = false,
                fileTruncated = false,
                searchError = null,
                searchEngine = null,
            )
            return
        }
        searchJob = viewModelScope.launch {
            delay(300)
            _ui.value = _ui.value.copy(
                searching = true,
                helperRequired = false,
                searchError = null,
                searchTruncated = false,
                fileTruncated = false,
                searchEngine = null,
                fileResults = emptyList(),
                contentResults = emptyList(),
            )
            try {
                if (_ui.value.mode == SearchMode.FILES) {
                    val raw = api.findFiles(q, FileSearchModel.MAX_FILE_RESULTS, projectDir())
                    val results = FileSearchModel.normalizeFiles(raw)
                    _ui.value = _ui.value.copy(
                        fileResults = results,
                        contentResults = emptyList(),
                        searching = false,
                        fileTruncated = raw.size >= FileSearchModel.MAX_FILE_RESULTS || results.size >= FileSearchModel.MAX_FILE_RESULTS,
                    )
                } else {
                    val root = projectDir()
                    if (root.isNullOrBlank()) {
                        _ui.value = _ui.value.copy(searching = false, searchError = "Pick a project folder first")
                        return@launch
                    }
                    if (helper.state.value is HelperState.Ready) {
                        val token = UUID.randomUUID().toString()
                        searchToken = token
                        val result = helper.request(
                            "search.content",
                            HelperSearch.params(
                                root = root,
                                query = q,
                                glob = _ui.value.glob,
                                caseSensitive = _ui.value.caseSensitive,
                                maxResults = FileSearchModel.MAX_CONTENT_MATCHES,
                                token = token,
                            ),
                            timeoutMs = 15_000,
                        )
                        if (searchToken != token) return@launch
                        searchToken = null
                        val page = HelperSearch.parse(result)
                        val matches = FileSearchModel.normalizeMatches(page.matches)
                        _ui.value = _ui.value.copy(
                            contentResults = matches,
                            fileResults = emptyList(),
                            searching = false,
                            searchTruncated = page.truncated || matches.size >= FileSearchModel.MAX_CONTENT_MATCHES,
                            searchEngine = page.engine,
                            helperRequired = false,
                        )
                    } else if (api.protocol() == Protocol.V1) {
                        val matches = FileSearchModel.normalizeMatches(api.findText(q, root))
                        _ui.value = _ui.value.copy(
                            contentResults = matches,
                            fileResults = emptyList(),
                            searching = false,
                            searchTruncated = matches.size >= FileSearchModel.MAX_CONTENT_MATCHES,
                            helperRequired = false,
                        )
                    } else {
                        _ui.value = _ui.value.copy(
                            contentResults = emptyList(),
                            fileResults = emptyList(),
                            searching = false,
                            helperRequired = true,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(searching = false, searchError = e.message ?: "Search failed")
            }
        }
    }

    override fun onCleared() {
        cancelSearch()
        super.onCleared()
    }
}

/**
 * Folder browser: breadcrumb, files/folders/recent, upload, per-entry actions, hidden-files toggle
 * and grouped fuzzy/content search. The compact form publishes [ProjectFileTree] for the Code tab.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FilesScreen(
    appVm: AppViewModel,
    serverId: String,
    dir: String,
    onOpenDir: (String) -> Unit,
    onOpenFile: (String, Int?) -> Unit,
    onBack: (() -> Unit)?,
    recentFiles: List<String> = emptyList(),
    onViewReadOnly: ((String) -> Unit)? = null,
    onEditFile: ((String) -> Unit)? = null,
    selectedPath: String? = null,
    title: String? = null,
    bottomBar: @Composable () -> Unit = {},
    /** Side-pane tree (tablet / landscape): the reusable, expand-in-place [ProjectFileTree]. */
    compact: Boolean = false,
    /** False when the parent already draws under the status bar (the tablet Code header). */
    compactStatusInset: Boolean = true,
    /** Extra app-bar actions before Upload (the Code tab's Metro/Android buttons). */
    actions: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    val servers by appVm.servers.collectAsState()
    val server = remember(servers, serverId) { servers.firstOrNull { it.id == serverId } }

    if (server == null) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Text("Server not found.", color = OcTheme.colors.textSecondary)
        }
        return
    }

    if (compact) {
        // The compact tree is the phone Code tab: keep its bottom navigation (the early return used
        // to skip the Scaffold below, leaving the Code tab without any way to switch tabs).
        Column(Modifier.fillMaxSize()) {
            ProjectFileTree(
                appVm = appVm,
                serverId = serverId,
                dir = dir,
                onOpenDir = onOpenDir,
                onOpenFile = onOpenFile,
                onViewReadOnly = onViewReadOnly,
                onEditFile = onEditFile,
                selectedPath = selectedPath,
                recentFiles = recentFiles,
                title = title,
                actions = actions,
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .then(if (compactStatusInset) Modifier.statusBarsPadding() else Modifier),
            )
            bottomBar()
        }
        return
    }

    val vm: FilesViewModel = viewModel(
        key = "files_${serverId}_$dir",
        factory = viewModelFactory {
            initializer { FilesViewModel(app, server, dir, projectDir = { appVm.currentDirectory.value }) }
        },
    )
    val downloadFile = rememberFileDownload(app, server) { appVm.currentDirectory.value }
    val ui by vm.ui.collectAsState()
    val scope = rememberCoroutineScope()
    val ops = remember(server) { FileOps(server, app.repository.apiFor(server)) }
    var showHidden by rememberSaveable(serverId, dir) { mutableStateOf(false) }
    var showHeaderMenu by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var nameTarget by remember { mutableStateOf<NameTarget?>(null) }
    var deleteTarget by remember { mutableStateOf<FileNode?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var actionBusy by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    val searchFocus = remember { FocusRequester() }

    OnAppShortcut(priority = 20) { event ->
        if (event.action == android.view.KeyEvent.ACTION_DOWN &&
            event.keyCode == android.view.KeyEvent.KEYCODE_F &&
            event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed
        ) {
            searchFocus.requestFocus()
            true
        } else {
            false
        }
    }

    val visibleFiles = remember(ui.files, showHidden) { FileSearchModel.visibleNodes(ui.files, showHidden) }
    val existingNames = remember(ui.files) { ui.files.map { it.name }.toSet() }

    fun runAction(success: (() -> Unit)? = null, block: suspend () -> FileOps.Result) {
        actionBusy = true
        actionError = null
        scope.launch {
            when (val result = block()) {
                is FileOps.Result.Ok -> {
                    success?.invoke()
                    vm.refresh()
                }
                is FileOps.Result.Failed -> actionError = result.reason
            }
            actionBusy = false
        }
    }

    fun openNameDialog(kind: NameKind, parent: String = dir, node: FileNode? = null) {
        nameTarget = NameTarget(kind, parent, node)
    }

    Scaffold(
        bottomBar = bottomBar,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                if (dir.isEmpty()) (title ?: "Files") else dir.substringAfterLast('/'),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (dir.isEmpty()) "Project root" else "/$dir",
                                fontSize = 11.sp,
                                color = OcTheme.colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.StartEllipsis,
                            )
                        }
                    },
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                        containerColor = OcTheme.colors.surface,
                    ),
                    navigationIcon = {
                        if (dir.isNotEmpty() || onBack != null) {
                            OcIconButton(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                onClick = {
                                    if (dir.isNotEmpty()) onOpenDir(dir.substringBeforeLast('/', ""))
                                    else onBack?.invoke()
                                },
                            )
                        }
                    },
                    actions = {
                        actions()
                        FileUploadAction(
                            server = server,
                            dir = dir,
                            projectDir = { appVm.currentDirectory.value },
                            existingNames = { existingNames },
                            onUploaded = { uploadError = null; vm.refresh() },
                            onError = { uploadError = it },
                        )
                        OcIconButton(Icons.Filled.Refresh, contentDescription = "Refresh", onClick = { vm.refresh() })
                        Box {
                            OcIconButton(Icons.Filled.MoreVert, contentDescription = "File actions", onClick = { showHeaderMenu = true })
                            DropdownMenu(expanded = showHeaderMenu, onDismissRequest = { showHeaderMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("New file…") },
                                    onClick = { showHeaderMenu = false; openNameDialog(NameKind.NEW_FILE) },
                                )
                                DropdownMenuItem(
                                    text = { Text("New folder…") },
                                    onClick = { showHeaderMenu = false; openNameDialog(NameKind.NEW_FOLDER) },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (showHidden) "Hide hidden files" else "Show hidden files") },
                                    onClick = { showHeaderMenu = false; showHidden = !showHidden },
                                )
                                DropdownMenuItem(
                                    text = { Text("Refresh") },
                                    onClick = { showHeaderMenu = false; vm.refresh() },
                                )
                            }
                        }
                    },
                )
                FileBreadcrumb(
                    path = dir,
                    rootLabel = title ?: "Project",
                    onOpenDir = onOpenDir,
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            FileSearchBar(
                ui = ui,
                onQueryChange = vm::onQueryChange,
                onModeChange = vm::setMode,
                onCaseSensitiveChange = vm::setCaseSensitive,
                onGlobChange = vm::setGlob,
                onCancel = vm::clearSearch,
                focusRequester = searchFocus,
            )
            ui.savedAt?.let { SavedCopyNote(it, onRetry = vm::refresh) }
            uploadError?.let { Banner(it, error = true, onDismiss = { uploadError = null }) }
            actionError?.let { Banner(it, error = true, onDismiss = { actionError = null }) }
            if (ui.error != null && ui.files.isNotEmpty()) {
                Banner(ui.error!!, error = true, onDismiss = vm::refresh)
            }
            if (ui.searchingActive) {
                FileSearchResults(
                    ui = ui,
                    onOpenFile = onOpenFile,
                    onViewReadOnly = onViewReadOnly,
                    onEditFile = onEditFile,
                    onRetry = { vm.onQueryChange(ui.query) },
                    onMenu = { menuFor = it },
                    onRename = { openNameDialog(NameKind.RENAME, it.path.substringBeforeLast('/', ""), it) },
                    onDelete = { deleteTarget = it },
                    onDownload = { downloadFile(it) },
                    menuFor = menuFor,
                    onDismissMenu = { menuFor = null },
                )
            } else {
                FileBrowserList(
                    ui = ui,
                    dir = dir,
                    files = visibleFiles,
                    showHidden = showHidden,
                    selectedPath = selectedPath,
                    recentFiles = recentFiles,
                    menuFor = menuFor,
                    onOpenDir = onOpenDir,
                    onOpenFile = onOpenFile,
                    onViewReadOnly = onViewReadOnly,
                    onEditFile = onEditFile,
                    onMenu = { menuFor = it },
                    onDismissMenu = { menuFor = null },
                    onRename = { openNameDialog(NameKind.RENAME, it.path.substringBeforeLast('/', ""), it) },
                    onDelete = { deleteTarget = it },
                    onCreateFile = { openNameDialog(NameKind.NEW_FILE) },
                    onNewFileIn = { openNameDialog(NameKind.NEW_FILE, it.path) },
                    onNewFolderIn = { openNameDialog(NameKind.NEW_FOLDER, it.path) },
                    onShowHidden = { showHidden = true },
                    onRetry = vm::refresh,
                    onDownload = { downloadFile(it) },
                )
            }
        }
    }

    nameTarget?.let { target ->
        val initial = target.node?.name.orEmpty()
        FileNameDialog(
            title = when (target.kind) {
                NameKind.NEW_FILE -> "New file"
                NameKind.NEW_FOLDER -> "New folder"
                NameKind.RENAME -> "Rename ${if (target.node?.type == "directory") "folder" else "file"}"
            },
            initial = initial,
            confirmLabel = if (target.kind == NameKind.RENAME) "Rename" else "Create",
            existingNames = existingNames - initial,
            onDismiss = { nameTarget = null },
            onConfirm = { name ->
                nameTarget = null
                when (target.kind) {
                    NameKind.NEW_FILE -> {
                        val path = FileOpsScripts.childPath(target.parentDir, name)
                        if (path == null) actionError = "That name isn't allowed"
                        else runAction { ops.createFile(path, appVm.currentDirectory.value) }
                    }
                    NameKind.NEW_FOLDER -> {
                        val path = FileOpsScripts.childPath(target.parentDir, name)
                        if (path == null) actionError = "That name isn't allowed"
                        else runAction { ops.createDirectory(path, appVm.currentDirectory.value) }
                    }
                    NameKind.RENAME -> target.node?.let { node ->
                        val path = FileOpsScripts.renamePath(node.path, name)
                        if (path == null) actionError = "That name isn't allowed"
                        else runAction { ops.rename(node.path, path, appVm.currentDirectory.value) }
                    }
                }
            },
        )
    }
    deleteTarget?.let { node ->
        DeleteEntryDialog(
            path = node.path,
            isDirectory = node.type == "directory",
            onDismiss = { deleteTarget = null },
            onConfirm = {
                deleteTarget = null
                runAction { ops.delete(node.path, appVm.currentDirectory.value) }
            },
        )
    }
    if (actionBusy) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun FileSearchBar(
    ui: FilesViewModel.UiState,
    onQueryChange: (String) -> Unit,
    onModeChange: (SearchMode) -> Unit,
    onCaseSensitiveChange: (Boolean) -> Unit,
    onGlobChange: (String) -> Unit,
    onCancel: () -> Unit,
    focusRequester: FocusRequester,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = OcSpace.md, vertical = OcSpace.xs)) {
        SearchField(
            value = ui.query,
            onValueChange = onQueryChange,
            placeholder = if (ui.mode == SearchMode.FILES) "Search files (fuzzy)" else "Search in files",
            trailingHint = "Ctrl F",
            focusRequester = focusRequester,
            testTag = OcTags.FILES_SEARCH,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OcSpace.sm),
        ) {
            Segmented(
                labels = listOf("Files", "Content"),
                selected = if (ui.mode == SearchMode.FILES) 0 else 1,
                onSelect = { onModeChange(if (it == 0) SearchMode.FILES else SearchMode.CONTENT) },
            )
            if (ui.mode == SearchMode.CONTENT) {
                FilterChip(
                    selected = ui.caseSensitive,
                    onClick = { onCaseSensitiveChange(!ui.caseSensitive) },
                    label = { Text("Aa") },
                )
            }
            if (ui.searching) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        }
        if (ui.mode == SearchMode.CONTENT) {
            SearchField(
                value = ui.glob,
                onValueChange = onGlobChange,
                placeholder = "glob filter (optional, e.g. src/**/*.ts)",
                leadingIcon = false,
                modifier = Modifier.fillMaxWidth().padding(top = OcSpace.xs),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileBrowserList(
    ui: FilesViewModel.UiState,
    dir: String,
    files: List<FileNode>,
    showHidden: Boolean,
    selectedPath: String?,
    recentFiles: List<String>,
    menuFor: String?,
    onOpenDir: (String) -> Unit,
    onOpenFile: (String, Int?) -> Unit,
    onViewReadOnly: ((String) -> Unit)?,
    onEditFile: ((String) -> Unit)?,
    onMenu: (String) -> Unit,
    onDismissMenu: () -> Unit,
    onRename: (FileNode) -> Unit,
    onDelete: (FileNode) -> Unit,
    onCreateFile: () -> Unit,
    onNewFileIn: (FileNode) -> Unit,
    onNewFolderIn: (FileNode) -> Unit,
    onShowHidden: () -> Unit,
    onRetry: () -> Unit,
    onDownload: (String) -> Unit,
) {
    if (ui.loading && ui.files.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = OcTheme.colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
        }
        return
    }
    if (ui.error != null && ui.files.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                Icons.Outlined.ErrorOutline,
                "Couldn't list this folder",
                body = ui.error,
                action = "Try again",
                onAction = onRetry,
                tint = OcTheme.colors.red,
            )
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize().testTag(OcTags.FILES_LIST), contentPadding = PaddingValues(bottom = OcSpace.lg)) {
        if (dir.isEmpty() && recentFiles.isNotEmpty()) {
            item(key = "recent_header") { SectionHeader("Recent", Modifier.padding(horizontal = OcSpace.md)) }
            items(recentFiles.take(5), key = { "recent:$it" }) { path ->
                val node = FileNode(name = path.substringAfterLast('/'), path = path, type = "file")
                FileRow(
                    node = node,
                    subtitle = path,
                    selected = false,
                    leadingHistory = true,
                    menuExpanded = menuFor == path,
                    onClick = { onOpenFile(path, null) },
                    onLongClick = { onMenu(path) },
                    onDismissMenu = onDismissMenu,
                    onEdit = onEditFile?.let { edit -> { edit(path) } },
                    onViewReadOnly = onViewReadOnly?.let { view -> { view(path) } },
                    onDownload = { onDownload(path) },
                    onRename = { onRename(node) },
                    onDelete = { onDelete(node) },
                )
            }
        }
        item(key = "files_header") {
            SectionHeader(
                if (dir.isEmpty()) "Files" else dir.substringAfterLast('/'),
                Modifier.padding(horizontal = OcSpace.md),
                trailing = { Text("${files.size}", color = OcTheme.colors.faint, fontSize = 11.sp) },
            )
        }
        if (files.isEmpty()) {
            item(key = "empty") {
                Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                    if (!showHidden && ui.files.isNotEmpty()) {
                        EmptyState(
                            Icons.Outlined.FolderOpen,
                            "No visible files",
                            body = "Hidden files are filtered out.",
                            action = "Show hidden files",
                            onAction = onShowHidden,
                            tint = OcTheme.colors.textSecondary,
                        )
                    } else {
                        EmptyState(
                            Icons.Outlined.FolderOpen,
                            "This folder is empty",
                            body = "Upload files or create one here.",
                            action = "New file",
                            onAction = onCreateFile,
                            tint = OcTheme.colors.textSecondary,
                        )
                    }
                }
            }
        } else {
            items(files, key = { "file:${it.path}" }) { node ->
                val isDir = node.type == "directory"
                FileRow(
                    node = node,
                    subtitle = null,
                    selected = node.path == selectedPath,
                    leadingHistory = false,
                    menuExpanded = menuFor == node.path,
                    onClick = { if (isDir) onOpenDir(node.path) else onOpenFile(node.path, null) },
                    onLongClick = { onMenu(node.path) },
                    onDismissMenu = onDismissMenu,
                    onEdit = if (isDir) null else onEditFile?.let { edit -> { edit(node.path) } },
                    onViewReadOnly = if (isDir) null else onViewReadOnly?.let { view -> { view(node.path) } },
                    onDownload = { onDownload(node.path) },
                    onNewFile = { onNewFileIn(node) },
                    onNewFolder = { onNewFolderIn(node) },
                    onRename = { onRename(node) },
                    onDelete = { onDelete(node) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    node: FileNode,
    subtitle: String?,
    selected: Boolean,
    leadingHistory: Boolean,
    menuExpanded: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDismissMenu: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onViewReadOnly: (() -> Unit)?,
    onDownload: () -> Unit,
    onNewFile: (() -> Unit)? = null,
    onNewFolder: (() -> Unit)? = null,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = OcTheme.colors
    val clipboard = LocalClipboardManager.current
    val toaster = LocalToaster.current
    val isDir = node.type == "directory"
    val hidden = FileSearchModel.isHiddenName(node.name)
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = OcSize.touch + 4.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(OcRadius.control))
                .background(if (selected) c.accentSoft else Color.Transparent)
                .focusRing(RoundedCornerShape(OcRadius.control))
                .combinedClickable(
                    role = Role.Button,
                    onClick = onClick,
                    onLongClick = onLongClick,
                    onLongClickLabel = "File actions",
                )
                .padding(horizontal = OcSpace.sm, vertical = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                when {
                    leadingHistory -> Icons.Filled.History
                    isDir -> Icons.Filled.Folder
                    else -> Icons.Filled.Description
                },
                contentDescription = null,
                tint = when {
                    leadingHistory -> c.textSecondary
                    isDir -> c.link
                    else -> fileTint(node.name)
                },
                modifier = Modifier.size(OcSize.icon).then(if (hidden) Modifier.alpha(0.55f) else Modifier),
            )
            Spacer(Modifier.width(OcSpace.md))
            Column(Modifier.weight(1f)) {
                Text(
                    node.name,
                    fontSize = 14.sp,
                    color = if (node.ignored) c.textSecondary else c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) FilePathLabel(subtitle)
                else if (node.ignored) Text("ignored", color = c.faint, fontSize = 10.sp)
            }
            if (isDir) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = c.faint,
                    modifier = Modifier.size(OcSize.iconSmall),
                )
            }
        }
        FileEntryMenu(
            expanded = menuExpanded,
            isDirectory = isDir,
            onDismiss = onDismissMenu,
            onOpen = onClick,
            onEdit = onEdit,
            onViewReadOnly = onViewReadOnly,
            onDownload = if (isDir) null else onDownload,
            onNewFile = onNewFile ?: {},
            onNewFolder = onNewFolder ?: {},
            onRename = onRename,
            onDelete = onDelete,
            onCopyPath = {
                clipboard.setText(AnnotatedString(node.path))
                toaster.show("Path copied")
            },
        )
    }
}

@Composable
private fun FileSearchResults(
    ui: FilesViewModel.UiState,
    onOpenFile: (String, Int?) -> Unit,
    onViewReadOnly: ((String) -> Unit)?,
    onEditFile: ((String) -> Unit)?,
    onRetry: () -> Unit,
    onMenu: (String) -> Unit,
    onDismissMenu: () -> Unit,
    onRename: (FileNode) -> Unit,
    onDelete: (FileNode) -> Unit,
    onDownload: (String) -> Unit,
    menuFor: String?,
) {
    Column(Modifier.fillMaxSize()) {
        when {
            ui.searching -> {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = OcTheme.colors.accent)
                    Spacer(Modifier.width(OcSpace.sm))
                    Text("Searching…", color = OcTheme.colors.textSecondary, fontSize = 12.sp)
                }
            }
            ui.searchError != null -> {
                Banner(
                    ui.searchError,
                    error = true,
                    onAction = onRetry,
                    actionLabel = "Retry",
                    onDismiss = null,
                    modifier = Modifier.padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
                )
                return@Column
            }
            ui.helperRequired && ui.mode == SearchMode.CONTENT -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        Icons.Outlined.Terminal,
                        "Content search needs the Mac helper",
                        body = "opencode 2.x has no server-side grep. Start the helper on the Mac and pair this phone (Settings → Mac helper).",
                        tint = OcTheme.colors.textSecondary,
                    )
                }
                return@Column
            }
        }
        if (ui.mode == SearchMode.FILES) {
            val groups = FileSearchModel.groupFiles(ui.fileResults)
            if (!ui.searching && groups.isEmpty() && ui.searchError == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        Icons.Filled.Search,
                        "No matching files",
                        body = "Try a shorter or different name.",
                        tint = OcTheme.colors.textSecondary,
                    )
                }
                return@Column
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = OcSpace.lg)) {
                for (group in groups) {
                    item(key = "g:${group.folder}") {
                        SectionHeader(
                            group.folder.ifEmpty { "Project root" },
                            Modifier.padding(horizontal = OcSpace.md),
                            trailing = { Text("${group.files.size}", color = OcTheme.colors.faint, fontSize = 11.sp) },
                        )
                    }
                    items(group.files, key = { "f:$it" }) { path ->
                        val node = FileNode(name = path.substringAfterLast('/'), path = path, type = "file")
                        FileRow(
                            node = node,
                            subtitle = path,
                            selected = false,
                            leadingHistory = false,
                            menuExpanded = menuFor == path,
                            onClick = { onOpenFile(path, null) },
                            onLongClick = { onMenu(path) },
                            onDismissMenu = onDismissMenu,
                            onEdit = onEditFile?.let { edit -> { edit(path) } },
                            onViewReadOnly = onViewReadOnly?.let { view -> { view(path) } },
                            onDownload = { onDownload(path) },
                            onRename = { onRename(node) },
                            onDelete = { onDelete(node) },
                        )
                    }
                }
                if (ui.fileTruncated) {
                    item(key = "truncated") {
                        Text(
                            "Showing the first ${FileSearchModel.MAX_FILE_RESULTS} files",
                            color = OcTheme.colors.textSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(OcSpace.md),
                        )
                    }
                }
            }
        } else {
            val groups = FileSearchModel.groupMatches(ui.contentResults)
            if (!ui.searching && groups.isEmpty() && ui.searchError == null && !ui.helperRequired) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        Icons.Filled.Search,
                        "No matches",
                        body = "Try fewer words, a different case option or a glob.",
                        tint = OcTheme.colors.textSecondary,
                    )
                }
                return@Column
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = OcSpace.lg)) {
                for (group in groups) {
                    item(key = "ch:${group.path}") {
                        SectionHeader(
                            group.path,
                            Modifier.padding(horizontal = OcSpace.md),
                            trailing = { Text("${group.matches.size}", color = OcTheme.colors.faint, fontSize = 11.sp) },
                        )
                    }
                    items(
                        group.matches,
                        key = { "cm:${group.path}:${it.lineNumber}:${it.submatches.firstOrNull()?.start ?: 0}" },
                    ) { match ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = OcSize.touch)
                                .combinedClickable(
                                    role = Role.Button,
                                    onClick = { onOpenFile(match.path.text, match.lineNumber) },
                                )
                                .padding(horizontal = OcSpace.sm, vertical = OcSpace.xs),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                "${match.lineNumber}",
                                fontSize = 11.sp,
                                color = OcTheme.colors.link,
                                modifier = Modifier.width(40.dp).padding(top = 2.dp),
                            )
                            Text(
                                match.lines.text.trim().ifEmpty { " " },
                                fontSize = 12.sp,
                                color = OcTheme.colors.textBody,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (ui.searchTruncated || ui.contentResults.size >= FileSearchModel.MAX_CONTENT_MATCHES) {
                    item(key = "truncated") {
                        Text(
                            "Showing the first ${minOf(ui.contentResults.size, FileSearchModel.MAX_CONTENT_MATCHES)} matches" +
                                (ui.searchEngine?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                            color = OcTheme.colors.textSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(OcSpace.md),
                        )
                    }
                }
            }
        }
    }
}
