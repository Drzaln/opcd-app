package dev.opencode.mobile.ui.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.FileNode
import dev.opencode.mobile.data.net.FileOps
import dev.opencode.mobile.data.net.FileOpsScripts
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.LocalToaster
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.common.SearchField
import dev.opencode.mobile.ui.common.SectionHeader
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface TreeItem {
    data class Row(val node: FileNode, val depth: Int) : TreeItem
    data class Loading(val path: String, val depth: Int) : TreeItem
    data class Failure(val path: String, val reason: String, val depth: Int) : TreeItem
}

/**
 * Reusable project file tree for the Code tab (wide phones/tablets). Loads folders on demand,
 * expands/collapses in place, hides dotfiles unless asked, and offers new/rename/delete/read-only
 * actions. Published API kept parameter-compatible with the [FilesScreen] call in `CodeScreen`;
 * the phone Code tab keeps the drill-down browser.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProjectFileTree(
    appVm: AppViewModel,
    serverId: String,
    dir: String,
    onOpenDir: (String) -> Unit,
    onOpenFile: (String, Int?) -> Unit,
    onViewReadOnly: ((String) -> Unit)? = null,
    onEditFile: ((String) -> Unit)? = null,
    selectedPath: String? = null,
    recentFiles: List<String> = emptyList(),
    title: String? = null,
    actions: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    val servers by appVm.servers.collectAsState()
    val server = remember(servers, serverId) { servers.firstOrNull { it.id == serverId } }
    if (server == null) {
        Box(Modifier.fillMaxSize().padding(OcSpace.xl)) { Text("Server not found.", color = OcTheme.colors.textSecondary) }
        return
    }
    val api = remember(server) { app.repository.apiFor(server) }
    val ops = remember(server) { FileOps(server, api) }
    val scope = rememberCoroutineScope()
    val projectDir = { appVm.currentDirectory.value }
    val downloadFile = rememberFileDownload(app, server) { projectDir() }
    val clipboard = LocalClipboardManager.current
    val toaster = LocalToaster.current
    val copyPath: (String) -> Unit = { path ->
        clipboard.setText(AnnotatedString(path))
        toaster.show("Path copied")
    }

    var children by remember(server.id, dir) { mutableStateOf<Map<String, List<FileNode>>>(emptyMap()) }
    var loading by remember(server.id, dir) { mutableStateOf<Set<String>>(emptySet()) }
    var errors by remember(server.id, dir) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var expanded by rememberSaveable(server.id, dir) { mutableStateOf<Set<String>>(emptySet()) }
    var showHidden by rememberSaveable(server.id, dir) { mutableStateOf(false) }
    var query by rememberSaveable(server.id, dir) { mutableStateOf("") }
    var results by remember(server.id, dir) { mutableStateOf<List<String>>(emptyList()) }
    var searching by remember(server.id, dir) { mutableStateOf(false) }
    var searchError by remember(server.id, dir) { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var nameTarget by remember { mutableStateOf<NameTarget?>(null) }
    var deleteTarget by remember { mutableStateOf<FileNode?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var actionBusy by remember { mutableStateOf(false) }

    suspend fun load(path: String, force: Boolean = false) {
        if (!force && (path in children || path in loading)) return
        loading = loading + path
        errors = errors - path
        try {
            val list = withContext(Dispatchers.IO) { api.listFiles(path, projectDir()) }
            children = children + (path to list.sortedWith(compareBy({ it.type != "directory" }, { it.name.lowercase() })))
        } catch (e: Exception) {
            errors = errors + (path to (e.message ?: "Couldn't list this folder"))
            if (path in expanded) expanded = expanded - path
        } finally {
            loading = loading - path
        }
    }

    fun reloadAll() {
        val keepExpanded = expanded.toList()
        children = emptyMap()
        errors = emptyMap()
        scope.launch {
            load(dir, force = true)
            for (path in keepExpanded) if (path != dir) load(path)
        }
    }

    LaunchedEffect(server.id, dir) {
        load(dir, force = true)
        for (path in expanded) if (path != dir) load(path)
    }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            results = emptyList()
            searching = false
            searchError = null
            return@LaunchedEffect
        }
        delay(250)
        searching = true
        searchError = null
        try {
            results = withContext(Dispatchers.IO) {
                FileSearchModel.normalizeFiles(api.findFiles(q, FileSearchModel.MAX_FILE_RESULTS, projectDir()))
            }
        } catch (e: Exception) {
            searchError = e.message ?: "Search failed"
            results = emptyList()
        } finally {
            searching = false
        }
    }

    fun toggleFolder(path: String) {
        val expanding = path !in expanded
        expanded = if (expanding) expanded + path else expanded - path
        if (expanding && path !in children) scope.launch { load(path) }
    }

    fun nameDialog(target: NameTarget) {
        nameTarget = target
    }

    fun runAction(success: () -> Unit, block: suspend () -> FileOps.Result) {
        actionBusy = true
        actionError = null
        scope.launch {
            when (val result = block()) {
                is FileOps.Result.Ok -> success()
                is FileOps.Result.Failed -> actionError = result.reason
            }
            actionBusy = false
        }
    }

    fun create(kind: NameKind, parent: String, name: String) {
        val path = FileOpsScripts.childPath(parent, name) ?: run {
            actionError = "That name isn't allowed"
            return
        }
        runAction(
            success = {
                if (parent !in children) expanded = expanded + parent
                scope.launch { load(parent, force = true) }
            },
        ) {
            if (kind == NameKind.NEW_FILE) ops.createFile(path, projectDir())
            else ops.createDirectory(path, projectDir())
        }
    }

    fun rename(node: FileNode, name: String) {
        val target = FileOpsScripts.renamePath(node.path, name) ?: run {
            actionError = "That name isn't allowed"
            return
        }
        if (target == node.path) return
        runAction(
            success = {
                val parent = node.path.substringBeforeLast('/', "")
                val old = node.path
                expanded = expanded.map { path ->
                    when {
                        path == old -> target
                        path.startsWith("$old/") -> target + path.removePrefix(old)
                        else -> path
                    }
                }.toSet()
                children = children.filterKeys { path -> path != old && !path.startsWith("$old/") }
                scope.launch {
                    load(parent, force = true)
                    for (path in expanded) if (path != parent) load(path)
                }
            },
        ) { ops.rename(node.path, target, projectDir()) }
    }

    fun delete(node: FileNode) {
        runAction(
            success = {
                expanded = expanded.filterNot { it == node.path || it.startsWith("${node.path}/") }.toSet()
                children = children.filterKeys { it != node.path && !it.startsWith("${node.path}/") }
                scope.launch { load(node.path.substringBeforeLast('/', ""), force = true) }
            },
        ) { ops.delete(node.path, projectDir()) }
    }

    val rows = remember(children, expanded, showHidden, dir, errors, loading) {
        buildList {
            fun walk(path: String, depth: Int) {
                val list = FileSearchModel.visibleNodes(children[path].orEmpty(), showHidden)
                for (node in list) {
                    add(TreeItem.Row(node, depth))
                    if (node.type == "directory" && node.path in expanded) {
                        when {
                            children[node.path] != null -> walk(node.path, depth + 1)
                            node.path in errors -> add(TreeItem.Failure(node.path, errors.getValue(node.path), depth + 1))
                            else -> add(TreeItem.Loading(node.path, depth + 1))
                        }
                    }
                }
            }
            walk(dir, 0)
        }
    }
    val rootError = errors[dir]
    val rootLoading = children[dir] == null && rootError == null
    val searchingActive = query.isNotBlank()

    Column(modifier.fillMaxSize().background(OcTheme.colors.bg).testTag(OcTags.CODE_TREE)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = OcSize.appBar).padding(start = OcSpace.md, end = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OcSpace.xxs),
        ) {
            Text(
                (title ?: "Explorer").uppercase(),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = OcTheme.colors.faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            actions()
            if (actionBusy) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = OcTheme.colors.accent)
            }
            FileUploadAction(
                server = server,
                dir = dir,
                projectDir = projectDir,
                existingNames = { children[dir].orEmpty().map { it.name }.toSet() },
                onUploaded = { actionError = null; reloadAll() },
                onError = { actionError = it },
            )
            OcIconButton(Icons.Filled.Refresh, contentDescription = "Refresh files", onClick = { reloadAll() })
            Box {
                OcIconButton(Icons.Filled.MoreVert, contentDescription = "File actions", onClick = { menuOpen = true })
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("New file…") },
                        onClick = { menuOpen = false; nameDialog(NameTarget(NameKind.NEW_FILE, dir)) },
                    )
                    DropdownMenuItem(
                        text = { Text("New folder…") },
                        onClick = { menuOpen = false; nameDialog(NameTarget(NameKind.NEW_FOLDER, dir)) },
                    )
                    DropdownMenuItem(
                        text = { Text(if (showHidden) "Hide hidden files" else "Show hidden files") },
                        onClick = { menuOpen = false; showHidden = !showHidden },
                    )
                    DropdownMenuItem(
                        text = { Text("Refresh") },
                        onClick = { menuOpen = false; reloadAll() },
                    )
                }
            }
        }
        SearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = "Search files",
            leadingIcon = true,
            modifier = Modifier.padding(horizontal = OcSpace.sm, vertical = OcSpace.xxs),
        )
        actionError?.let {
            Banner(it, error = true, onDismiss = { actionError = null }, modifier = Modifier.padding(horizontal = OcSpace.sm, vertical = OcSpace.xxs))
        }
        if (!searchingActive) {
            if (dir.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = OcSize.touch).padding(horizontal = OcSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "…/" + dir.substringAfterLast('/'),
                        color = OcTheme.colors.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text("Tap a folder to expand", color = OcTheme.colors.faint, fontSize = 10.sp)
                }
            }
        }
        if (searchingActive) {
            if (searching) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = OcTheme.colors.accent)
                    Spacer(Modifier.width(OcSpace.sm))
                    Text("Searching…", color = OcTheme.colors.textSecondary, fontSize = 12.sp)
                }
            }
            searchError?.let {
                Banner(it, error = true, onDismiss = { searchError = null }, modifier = Modifier.padding(horizontal = OcSpace.sm, vertical = OcSpace.xxs))
            }
            if (!searching && searchError == null && results.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(Icons.Outlined.Search, "No matching files", body = "Try a shorter name.", tint = OcTheme.colors.textSecondary)
                }
            } else {
                val groups = FileSearchModel.groupFiles(results)
                LazyColumn(Modifier.fillMaxSize()) {
                    for (group in groups) {
                        item(key = "g:${group.folder}") {
                            SectionHeader(group.folder.ifEmpty { "Project root" }, Modifier.padding(horizontal = OcSpace.md))
                        }
                        items(group.files, key = { "r:$it" }) { path ->
                            val node = FileNode(name = path.substringAfterLast('/'), path = path, type = "file")
                            Box {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = OcSize.touch)
                                        .combinedClickable(
                                            role = Role.Button,
                                            onClick = { onOpenFile(path, null) },
                                            onLongClick = { menuFor = path },
                                        )
                                        .padding(horizontal = OcSpace.sm),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Filled.Description,
                                        contentDescription = null,
                                        tint = fileTint(node.name),
                                        modifier = Modifier.size(OcSize.iconSmall),
                                    )
                                    Spacer(Modifier.width(OcSpace.sm))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            node.name,
                                            color = OcTheme.colors.textPrimary,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        FilePathLabel(path)
                                    }
                                }
                                FileEntryMenu(
                                    expanded = menuFor == path,
                                    isDirectory = false,
                                    onDismiss = { menuFor = null },
                                    onOpen = { onOpenFile(path, null) },
                                    onEdit = onEditFile?.let { edit -> { edit(path) } },
                                    onViewReadOnly = onViewReadOnly?.let { view -> { view(path) } },
                                    onDownload = { downloadFile(path) },
                                    onNewFile = {},
                                    onNewFolder = {},
                                    onRename = { nameDialog(NameTarget(NameKind.RENAME, path.substringBeforeLast('/', ""), node)) },
                                    onDelete = { deleteTarget = node },
                                    onCopyPath = { copyPath(path) },
                                )
                            }
                        }
                    }
                }
            }
        } else if (rootError != null && children[dir] == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    Icons.Outlined.ErrorOutline,
                    "Couldn't list this folder",
                    body = rootError,
                    action = "Try again",
                    onAction = { reloadAll() },
                    tint = OcTheme.colors.red,
                )
            }
        } else if (rootLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = OcTheme.colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = OcSpace.lg)) {
                if (dir.isEmpty() && recentFiles.isNotEmpty()) {
                    item(key = "recent_header") {
                        SectionHeader("Recent", Modifier.padding(horizontal = OcSpace.md))
                    }
                    items(recentFiles.take(5), key = { "recent:$it" }) { path ->
                        val node = FileNode(name = path.substringAfterLast('/'), path = path, type = "file")
                        Box {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = OcSize.touch)
                                    .combinedClickable(
                                        role = Role.Button,
                                        onClick = { onOpenFile(path, null) },
                                        onLongClick = { menuFor = path },
                                        onLongClickLabel = "File actions",
                                    )
                                    .padding(horizontal = OcSpace.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.History, contentDescription = null, tint = OcTheme.colors.textSecondary, modifier = Modifier.size(OcSize.iconSmall))
                                Spacer(Modifier.width(OcSpace.sm))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        path.substringAfterLast('/'),
                                        color = OcTheme.colors.textPrimary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    FilePathLabel(path)
                                }
                            }
                            FileEntryMenu(
                                expanded = menuFor == path,
                                isDirectory = false,
                                onDismiss = { menuFor = null },
                                onOpen = { onOpenFile(path, null) },
                                onEdit = onEditFile?.let { edit -> { edit(path) } },
                                onViewReadOnly = onViewReadOnly?.let { view -> { view(path) } },
                                onDownload = { downloadFile(path) },
                                onNewFile = {},
                                onNewFolder = {},
                                onRename = { nameDialog(NameTarget(NameKind.RENAME, path.substringBeforeLast('/', ""), node)) },
                                onDelete = { deleteTarget = node },
                                onCopyPath = { copyPath(path) },
                            )
                        }
                    }
                    item(key = "files_header") {
                        SectionHeader("Files", Modifier.padding(horizontal = OcSpace.md))
                    }
                }
                if (rows.isEmpty()) {
                    item(key = "empty") {
                        Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyState(
                                Icons.Outlined.FolderOpen,
                                "No files here",
                                body = "Upload from the Files screen or create a file.",
                                tint = OcTheme.colors.textSecondary,
                            )
                        }
                    }
                }
                items(rows, key = { item ->
                    when (item) {
                        is TreeItem.Row -> "row:${item.node.path}"
                        is TreeItem.Loading -> "load:${item.path}"
                        is TreeItem.Failure -> "err:${item.path}"
                    }
                }) { item ->
                    when (item) {
                        is TreeItem.Loading -> Row(
                            Modifier.fillMaxWidth().heightIn(min = OcSize.touch).padding(start = (OcSpace.sm.value + 14 * item.depth).dp, end = OcSpace.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp, color = OcTheme.colors.accent)
                            Spacer(Modifier.width(OcSpace.sm))
                            Text("Loading…", color = OcTheme.colors.textSecondary, fontSize = 11.sp)
                        }
                        is TreeItem.Failure -> Row(
                            Modifier.fillMaxWidth().heightIn(min = OcSize.touch).padding(horizontal = OcSpace.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(item.reason, color = OcTheme.colors.errorText, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Text(
                                "Retry",
                                color = OcTheme.colors.link,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .heightIn(min = OcSize.touch)
                                    .combinedClickable { scope.launch { load(item.path, force = true) } }
                                    .padding(horizontal = OcSpace.sm, vertical = OcSpace.md),
                            )
                        }
                        is TreeItem.Row -> TreeRow(
                            node = item.node,
                            depth = item.depth,
                            expanded = item.node.path in expanded,
                            selected = item.node.path == selectedPath,
                            showMenu = menuFor == item.node.path,
                            onOpen = {
                                if (item.node.type == "directory") toggleFolder(item.node.path)
                                else onOpenFile(item.node.path, null)
                            },
                            onLongPress = { menuFor = item.node.path },
                            onDismissMenu = { menuFor = null },
                            onEdit = onEditFile?.let { edit -> { edit(item.node.path) } },
                            onViewReadOnly = onViewReadOnly?.let { view -> { view(item.node.path) } },
                            onDownload = { downloadFile(item.node.path) },
                            onNewFile = { nameDialog(NameTarget(NameKind.NEW_FILE, item.node.path)) },
                            onNewFolder = { nameDialog(NameTarget(NameKind.NEW_FOLDER, item.node.path)) },
                            onRename = { nameDialog(NameTarget(NameKind.RENAME, item.node.path.substringBeforeLast('/', ""), item.node)) },
                            onDelete = { deleteTarget = item.node },
                            onCopyPath = { copyPath(item.node.path) },
                        )
                    }
                }
            }
        }
    }

    nameTarget?.let { target ->
        val initial = target.node?.name.orEmpty()
        val parentNames = (children[target.parentDir].orEmpty().ifEmpty {
            if (target.parentDir == dir) children[dir].orEmpty() else emptyList()
        }).map { it.name }.toSet()
        FileNameDialog(
            title = when (target.kind) {
                NameKind.NEW_FILE -> "New file"
                NameKind.NEW_FOLDER -> "New folder"
                NameKind.RENAME -> "Rename ${if (target.node?.type == "directory") "folder" else "file"}"
            },
            initial = initial,
            confirmLabel = when (target.kind) {
                NameKind.RENAME -> "Rename"
                else -> "Create"
            },
            existingNames = if (target.kind == NameKind.RENAME) parentNames - initial else parentNames,
            onDismiss = { nameTarget = null },
            onConfirm = { name ->
                nameTarget = null
                when (target.kind) {
                    NameKind.NEW_FILE -> create(NameKind.NEW_FILE, target.parentDir, name)
                    NameKind.NEW_FOLDER -> create(NameKind.NEW_FOLDER, target.parentDir, name)
                    NameKind.RENAME -> target.node?.let { rename(it, name) }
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
                delete(node)
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TreeRow(
    node: FileNode,
    depth: Int,
    expanded: Boolean,
    selected: Boolean,
    showMenu: Boolean,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
    onDismissMenu: () -> Unit,
    onEdit: (() -> Unit)?,
    onViewReadOnly: (() -> Unit)?,
    onDownload: () -> Unit,
    onNewFile: () -> Unit,
    onNewFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onCopyPath: () -> Unit,
) {
    val c = OcTheme.colors
    val isDir = node.type == "directory"
    val hidden = FileSearchModel.isHiddenName(node.name)
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = OcSize.touch)
                .clip(RoundedCornerShape(OcRadius.control))
                .background(if (selected) c.accentSoft else Color.Transparent)
                .focusRing(RoundedCornerShape(OcRadius.control))
                .combinedClickable(
                    role = Role.Button,
                    onClick = onOpen,
                    onLongClick = onLongPress,
                    onLongClickLabel = "File actions",
                )
                .padding(start = (OcSpace.sm.value + 12 * depth).dp, end = OcSpace.xs)
                .semantics { contentDescription = node.name },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isDir) {
                Icon(
                    if (expanded) Icons.Filled.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = c.faint,
                    modifier = Modifier.size(14.dp),
                )
            } else {
                Spacer(Modifier.size(16.dp))
            }
            Spacer(Modifier.width(4.dp))
            Icon(
                if (isDir) Icons.Filled.Folder else Icons.Filled.Description,
                contentDescription = null,
                tint = if (isDir) c.link else fileTint(node.name),
                modifier = Modifier.size(OcSize.iconSmall).then(if (hidden) Modifier.alpha(0.6f) else Modifier),
            )
            Spacer(Modifier.width(OcSpace.sm))
            Text(
                node.name,
                fontSize = 14.sp,
                fontWeight = if (isDir) FontWeight.Medium else FontWeight.Normal,
                color = if (node.ignored) c.textSecondary else if (selected) c.textPrimary else c.textBody,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (node.ignored) {
                Text("ignored", color = c.faint, fontSize = 9.sp, modifier = Modifier.padding(end = 4.dp))
            }
        }
        FileEntryMenu(
            expanded = showMenu,
            isDirectory = isDir,
            onDismiss = onDismissMenu,
            onOpen = onOpen,
            onEdit = onEdit,
            onViewReadOnly = onViewReadOnly,
            onDownload = onDownload,
            onNewFile = onNewFile,
            onNewFolder = onNewFolder,
            onRename = onRename,
            onDelete = onDelete,
            onCopyPath = onCopyPath,
        )
    }
}
