package dev.opencode.mobile.ui.files

import androidx.compose.foundation.layout.size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.OpenableColumns
import dev.opencode.mobile.ui.theme.OcTheme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.FileNode
import dev.opencode.mobile.data.model.FindMatch
import dev.opencode.mobile.data.net.FileTransfer
import dev.opencode.mobile.data.net.FileWriter
import dev.opencode.mobile.data.net.SaveResult
import dev.opencode.mobile.data.net.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put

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
        val contentResults: List<FindMatch> = emptyList(),
        val searching: Boolean = false,
        val caseSensitive: Boolean = false,
        val glob: String = "",
        /** Helper content search was requested but the Mac helper isn't paired/ready. */
        val helperRequired: Boolean = false,
        val searchTruncated: Boolean = false,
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
    private var searchJob: kotlinx.coroutines.Job? = null
    private var searchToken: String? = null
    private val cache = app.cacheStore
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private fun cacheKey() = "ls:${server.id}:${projectDir().orEmpty()}:$dir"
    private val listSerializer = kotlinx.serialization.builtins.ListSerializer(FileNode.serializer())

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(loading = true, error = null)
            try {
                val files = api.listFiles(dir, projectDir()).sortedWith(compareBy({ it.type != "directory" }, { it.name.lowercase() }))
                _ui.value = _ui.value.copy(files = files, loading = false, savedAt = null)
                cache.put(cacheKey(), json.encodeToString(listSerializer, files))
            } catch (e: Exception) {
                val saved = cache.getEntry(cacheKey())?.let { entry ->
                    runCatching { json.decodeFromString(listSerializer, entry.json) }.getOrNull()?.let { it to entry.updatedAt }
                }
                _ui.value = if (saved != null) _ui.value.copy(files = saved.first, loading = false, savedAt = saved.second)
                else _ui.value.copy(loading = false, error = e.message ?: "Failed to list files")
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
        searchToken?.let { token ->
            runCatching { helper.send("search.cancel", kotlinx.serialization.json.buildJsonObject { put("token", token) }) }
        }
        searchToken = null
    }

    private fun runSearch(query: String) {
        cancelSearch()
        if (query.isBlank()) {
            _ui.value = _ui.value.copy(
                fileResults = emptyList(),
                contentResults = emptyList(),
                searching = false,
                helperRequired = false,
                searchTruncated = false,
                searchEngine = null,
            )
            return
        }
        searchJob = viewModelScope.launch {
            delay(300)
            _ui.value = _ui.value.copy(searching = true, helperRequired = false)
            try {
                if (_ui.value.mode == SearchMode.FILES) {
                    val results = api.findFiles(query, limit = 50, directory = projectDir())
                    _ui.value = _ui.value.copy(fileResults = results, contentResults = emptyList(), searching = false)
                } else {
                    val root = projectDir()
                    if (root.isNullOrBlank()) {
                        _ui.value = _ui.value.copy(searching = false, error = "Pick a project folder first")
                        return@launch
                    }
                    if (helper.state.value is dev.opencode.mobile.data.net.HelperState.Ready) {
                        val token = java.util.UUID.randomUUID().toString()
                        searchToken = token
                        val result = helper.request(
                            "search.content",
                            dev.opencode.mobile.data.net.HelperSearch.params(
                                root = root,
                                query = query,
                                glob = _ui.value.glob,
                                caseSensitive = _ui.value.caseSensitive,
                                maxResults = 500,
                                token = token,
                            ),
                            timeoutMs = 30_000,
                        )
                        if (searchToken != token) return@launch
                        searchToken = null
                        val page = dev.opencode.mobile.data.net.HelperSearch.parse(result)
                        _ui.value = _ui.value.copy(
                            contentResults = page.matches,
                            fileResults = emptyList(),
                            searching = false,
                            searchTruncated = page.truncated,
                            searchEngine = page.engine,
                            helperRequired = false,
                        )
                    } else if (api.protocol() == dev.opencode.mobile.data.net.Protocol.V1) {
                        val results = api.findText(query, root)
                        _ui.value = _ui.value.copy(
                            contentResults = results,
                            fileResults = emptyList(),
                            searching = false,
                            searchTruncated = false,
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
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(searching = false, error = e.message ?: "Search failed")
            }
        }
    }

    override fun onCleared() {
        cancelSearch()
        super.onCleared()
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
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
    selectedPath: String? = null,
    title: String? = null,
    bottomBar: @Composable () -> Unit = {},
    /** Side-pane tree (tablet / landscape): small section header instead of an app bar, no mode chips. */
    compact: Boolean = false,
    /** Extra app-bar actions before Refresh (the Code tab's Metro button). */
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

    val vm: FilesViewModel = viewModel(
        key = "files_${serverId}_$dir",
        factory = viewModelFactory {
            initializer { FilesViewModel(app, server, dir, projectDir = { appVm.currentDirectory.value }) }
        },
    )
    val ui by vm.ui.collectAsState()
    val parent = dir.substringBeforeLast('/', "")
    val scope = rememberCoroutineScope()
    val writer = remember(server) { FileWriter(server, app.repository.apiFor(server)) }
    var pendingUploads by remember { mutableStateOf<List<UploadPick>>(emptyList()) }
    var uploadProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var uploadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val picks = withContext(Dispatchers.IO) { uris.mapNotNull { describeUpload(context, it) } }
            val tooBig = picks.firstOrNull { it.size > FileTransfer.MAX_BYTES }
            when {
                tooBig != null -> uploadError = "${tooBig.name} is larger than ${FileTransfer.sizeLabel(FileTransfer.MAX_BYTES)}"
                picks.isNotEmpty() -> {
                    uploadError = null
                    pendingUploads = picks
                }
            }
        }
    }

    fun startUpload() {
        val picks = pendingUploads
        if (picks.isEmpty()) return
        pendingUploads = emptyList()
        uploadJob = scope.launch {
            var failure: String? = null
            try {
                for ((index, pick) in picks.withIndex()) {
                    uploadProgress = (index + 1) to picks.size
                    val bytes = withContext(Dispatchers.IO) {
                        runCatching { context.contentResolver.openInputStream(pick.uri)?.use { it.readBytes() } }.getOrNull()
                    }
                    if (bytes == null) {
                        failure = "Couldn't read ${pick.name}"
                        break
                    }
                    if (bytes.size > FileTransfer.MAX_BYTES) {
                        failure = "${pick.name} is too large"
                        break
                    }
                    val target = FileTransfer.targetPath(dir, pick.name) ?: continue
                    when (val result = writer.writeBytes(target, bytes, baseHash = null, dir = appVm.currentDirectory.value, force = true)) {
                        is SaveResult.Saved -> Unit
                        is SaveResult.Failed -> { failure = "${pick.name}: ${result.reason}"; break }
                        is SaveResult.Conflict -> { failure = "${pick.name} changed on the Mac"; break }
                    }
                }
            } finally {
                uploadProgress = null
                uploadJob = null
            }
            if (failure != null) uploadError = failure
            vm.refresh()
        }
    }

    LaunchedEffect(dir) {
        vm.refresh()
    }

    var menuFor by remember { mutableStateOf<String?>(null) }
    @Composable
    fun ReadOnlyMenu(path: String) {
        DropdownMenu(expanded = menuFor == path, onDismissRequest = { menuFor = null }) {
            DropdownMenuItem(text = { Text("Open in editor") }, onClick = { menuFor = null; onOpenFile(path, null) })
            onViewReadOnly?.let { view ->
                DropdownMenuItem(text = { Text("View read-only") }, onClick = { menuFor = null; view(path) })
            }
        }
    }
    fun Modifier.fileClicks(path: String, line: Int? = null) = combinedClickable(
        onClick = { onOpenFile(path, line) },
        onLongClick = if (onViewReadOnly != null) ({ menuFor = path }) else null,
    )

    Scaffold(
        bottomBar = bottomBar,
        contentWindowInsets = if (compact) androidx.compose.foundation.layout.WindowInsets(0) else androidx.compose.material3.ScaffoldDefaults.contentWindowInsets,
        topBar = {
            if (compact) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (dir.isNotEmpty()) {
                        IconButton(onClick = { onOpenDir(parent) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Up one folder", modifier = Modifier.padding(0.dp))
                        }
                    }
                    Text(
                        if (dir.isEmpty()) (title ?: "Explorer").uppercase() else dir.substringAfterLast('/'),
                        style = MaterialTheme.typography.labelMedium,
                        color = OcTheme.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { uploadLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Filled.Upload, contentDescription = "Upload files", tint = OcTheme.colors.textSecondary)
                    }
                    IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = OcTheme.colors.textSecondary) }
                }
            } else TopAppBar(
                title = {
                    Text(
                        if (dir.isEmpty() && title != null) title else "/${dir.ifEmpty { "project root" }}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    if (dir.isNotEmpty() || onBack != null) {
                        IconButton(onClick = { if (dir.isNotEmpty()) onOpenDir(parent) else onBack?.invoke() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    actions()
                    IconButton(onClick = { uploadLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Filled.Upload, contentDescription = "Upload files")
                    }
                    IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SearchBar(
                query = ui.query,
                mode = ui.mode,
                caseSensitive = ui.caseSensitive,
                glob = ui.glob,
                onQueryChange = { vm.onQueryChange(it) },
                onModeChange = { vm.setMode(it) },
                onCaseSensitiveChange = { vm.setCaseSensitive(it) },
                onGlobChange = { vm.setGlob(it) },
                showModes = true,
            )
            ui.savedAt?.let { dev.opencode.mobile.ui.common.SavedCopyNote(it, onRetry = vm::refresh) }
            uploadError?.let { dev.opencode.mobile.ui.common.Banner(it, error = true, onDismiss = { uploadError = null }) }
            if (ui.error != null) {
                dev.opencode.mobile.ui.common.Banner(ui.error!!, error = true, onDismiss = vm::refresh)
            }
            if (ui.searchingActive) {
                if (ui.searching) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.padding(16.dp))
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp),
                ) {
                    if (ui.mode == SearchMode.FILES) {
                        items(ui.fileResults, key = { it }) { path ->
                            Row(
                                Modifier.fillMaxWidth().animateItem().fileClicks(path).padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ReadOnlyMenu(path)
                                Icon(Icons.Filled.Description, contentDescription = null, tint = OcTheme.colors.textSecondary)
                                Spacer(Modifier.width(12.dp))
                                Text(path, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    } else if (ui.helperRequired) {
                        item {
                            Column(Modifier.padding(16.dp)) {
                                Text("Content search needs the Mac helper", color = OcTheme.colors.textBody, style = MaterialTheme.typography.bodyLarge)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Start the helper on the Mac and pair this phone (Settings → Mac helper).",
                                    color = OcTheme.colors.textSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    } else {
                        val grouped = ui.contentResults.groupBy { it.path.text }
                        for ((path, matches) in grouped) {
                            item(key = "header:$path") {
                                dev.opencode.mobile.ui.common.SectionHeader(path, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                            }
                            items(
                                matches,
                                key = { "m:${it.path.text}:${it.lineNumber}:${it.submatches.firstOrNull()?.start ?: 0}" },
                            ) { match ->
                                Row(
                                    Modifier.fillMaxWidth().fileClicks(match.path.text, match.lineNumber).padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Text(
                                        "${match.lineNumber}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.width(36.dp),
                                    )
                                    Text(match.lines.text.trim(), style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (!ui.searching && ui.contentResults.isEmpty()) {
                            item { Text("No results", color = OcTheme.colors.textSecondary, modifier = Modifier.padding(16.dp)) }
                        }
                        if (ui.searchTruncated) item {
                            Text(
                                "Showing the first ${ui.contentResults.size} matches" + (ui.searchEngine?.let { " · $it" } ?: ""),
                                color = OcTheme.colors.textSecondary,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    if (!ui.searching && ui.mode == SearchMode.FILES && ui.fileResults.isEmpty()) {
                        item { Text("No results", color = OcTheme.colors.textSecondary, modifier = Modifier.padding(16.dp)) }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp),
                ) {
                    if (dir.isEmpty() && recentFiles.isNotEmpty()) {
                        item(key = "recent_header") {
                            dev.opencode.mobile.ui.common.SectionHeader("Recent", Modifier.padding(horizontal = 12.dp))
                        }
                        items(recentFiles.take(5), key = { "recent_$it" }) { path ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .fileClicks(path)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ReadOnlyMenu(path)
                                Icon(Icons.Filled.History, contentDescription = null, tint = OcTheme.colors.textSecondary)
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(path.substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium, color = OcTheme.colors.textPrimary, maxLines = 1)
                                    Text(path, style = MaterialTheme.typography.labelSmall, color = OcTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                                }
                            }
                        }
                        item(key = "files_header") {
                            dev.opencode.mobile.ui.common.SectionHeader("Files", Modifier.padding(horizontal = 12.dp).padding(top = 8.dp))
                        }
                    }
                    items(ui.files, key = { it.path }) { node ->
                        val isDir = node.type == "directory"
                        if (!isDir) ReadOnlyMenu(node.path)
                        androidx.compose.material3.ListItem(
                            colors = androidx.compose.material3.ListItemDefaults.colors(
                                containerColor = if (node.path == selectedPath) OcTheme.colors.accentSoft else androidx.compose.ui.graphics.Color.Transparent,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem()
                                .then(if (isDir) Modifier.clickable { onOpenDir(node.path) } else Modifier.fileClicks(node.path)),
                            leadingContent = {
                                Icon(
                                    if (isDir) Icons.Filled.Folder else Icons.Filled.Description,
                                    contentDescription = null,
                                    tint = if (isDir) OcTheme.colors.link else fileTint(node.name),
                                    modifier = Modifier.size(22.dp),
                                )
                            },
                            headlineContent = {
                                Text(
                                    node.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (node.ignored) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
    val pending = pendingUploads
    if (pending.isNotEmpty()) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingUploads = emptyList() },
            title = { Text(if (pending.size == 1) "Upload this file?" else "Upload ${pending.size} files?") },
            text = {
                Column {
                    Text("To /${dir.ifEmpty { "project root" }}. Files with the same name are overwritten.")
                    Spacer(Modifier.height(6.dp))
                    for (pick in pending.take(5)) {
                        Text(
                            "${pick.name} · ${if (pick.size > 0) FileTransfer.sizeLabel(pick.size) else "?"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = OcTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (pending.size > 5) Text("…and ${pending.size - 5} more", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = { TextButton(onClick = { startUpload() }) { Text("Upload") } },
            dismissButton = { TextButton(onClick = { pendingUploads = emptyList() }) { Text("Cancel") } },
        )
    }
    uploadProgress?.let { (done, total) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {},
            title = { Text("Uploading") },
            text = {
                Column {
                    Text("$done of $total")
                    androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = { uploadJob?.cancel() }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SearchBar(
    query: String,
    mode: SearchMode,
    caseSensitive: Boolean,
    glob: String,
    onQueryChange: (String) -> Unit,
    onModeChange: (SearchMode) -> Unit,
    onCaseSensitiveChange: (Boolean) -> Unit,
    onGlobChange: (String) -> Unit,
    showModes: Boolean = true,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        androidx.compose.material3.OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text(if (mode == SearchMode.FILES) "Search files" else "Search in files") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (showModes) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = mode == SearchMode.FILES,
                onClick = { onModeChange(SearchMode.FILES) },
                label = { Text("Files") },
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = mode == SearchMode.CONTENT,
                onClick = { onModeChange(SearchMode.CONTENT) },
                label = { Text("Content") },
            )
            if (mode == SearchMode.CONTENT) {
                Spacer(Modifier.width(8.dp))
                FilterChip(
                    selected = caseSensitive,
                    onClick = { onCaseSensitiveChange(!caseSensitive) },
                    label = { Text("Aa") },
                )
            }
        }
        if (showModes && mode == SearchMode.CONTENT) {
            androidx.compose.material3.OutlinedTextField(
                value = glob,
                onValueChange = onGlobChange,
                placeholder = { Text("glob filter (optional, e.g. src/**/*.ts)", style = MaterialTheme.typography.labelSmall) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                textStyle = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

private data class UploadPick(val uri: android.net.Uri, val name: String, val size: Long)

private fun describeUpload(context: android.content.Context, uri: android.net.Uri): UploadPick? {
    val resolver = context.contentResolver
    var name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: return null
    var size = -1L
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = cursor.getString(it) ?: name }
                cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }?.let { size = cursor.getLong(it) }
            }
        }
    }
    return UploadPick(uri, name, size)
}

/** A quiet color per file type, so a long listing scans faster (code blue, data amber, docs grey). */
@Composable
private fun fileTint(name: String): androidx.compose.ui.graphics.Color {
    val c = OcTheme.colors
    return when (name.substringAfterLast('.', "").lowercase()) {
        "ts", "tsx", "js", "jsx", "mjs", "cjs", "kt", "kts", "java", "swift", "py", "go", "rs" -> c.syntax.number
        "json", "yaml", "yml", "toml", "xml", "gradle", "properties", "lock" -> c.orange
        "css", "scss", "html", "svg" -> c.purple
        "png", "jpg", "jpeg", "gif", "webp", "ico" -> c.green
        else -> c.textSecondary
    }
}
