@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.opencode.mobile.ui.diff

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.net.GitBranch
import dev.opencode.mobile.data.net.GitChange
import dev.opencode.mobile.data.net.GitRunner
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.AgentPrompt
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.DiffKind
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.SavedCopyNote
import dev.opencode.mobile.ui.common.SectionHeader
import dev.opencode.mobile.ui.common.SheetDivider
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import kotlinx.coroutines.launch

/**
 * The Git surface: branch list/switch/create, the working-tree changed count, per-file stage /
 * unstage / discard and a commit that either takes the index only or stages everything first.
 * Discard and commit both confirm; nothing is pushed.
 */
@Composable
fun GitPanel(
    vm: GitViewModel,
    modifier: Modifier = Modifier,
    /** Open the file in the editor (from the per-file diff sheet). */
    onOpenFile: ((String) -> Unit)? = null,
    /** Prefill the chat with a file's patch; never sends. */
    onAskAgent: ((String) -> Unit)? = null,
    /** Open this file's working-tree diff once the status arrives (file viewer entry point). */
    initialPath: String? = null,
) {
    val ui by vm.ui.collectAsState()
    val c = OcTheme.colors
    val scope = rememberCoroutineScope()
    val staged = remember(ui.changes) { ui.changes.filter { it.staged } }
    val unstaged = remember(ui.changes) { ui.changes.filter { it.unstaged } }
    val offline = ui.savedAt != null

    var branchSheet by remember { mutableStateOf(false) }
    var commitOpen by remember { mutableStateOf(false) }
    var discardFor by remember { mutableStateOf<GitChange?>(null) }
    var detailFor by remember { mutableStateOf<GitChange?>(null) }
    var detail by remember { mutableStateOf<GitFileDiff?>(null) }
    var discardDiff by remember { mutableStateOf<GitFileDiff?>(null) }
    var initialOpened by remember(initialPath) { mutableStateOf(false) }
    var missingInitial by remember(initialPath) { mutableStateOf(false) }

    LaunchedEffect(ui.changes, ui.loading, initialPath) {
        if (initialOpened || initialPath == null) return@LaunchedEffect
        if (ui.changes.isEmpty()) {
            if (!ui.loading) {
                missingInitial = true
                initialOpened = true
            }
            return@LaunchedEffect
        }
        val match = ui.changes.firstOrNull { it.path == initialPath || it.originalPath == initialPath }
        if (match != null) detailFor = match else missingInitial = true
        initialOpened = true
    }
    LaunchedEffect(detailFor) {
        val change = detailFor ?: return@LaunchedEffect
        detail = GitFileDiff(loading = true)
        detail = vm.diff(change)
    }
    LaunchedEffect(discardFor) {
        val change = discardFor ?: return@LaunchedEffect
        discardDiff = GitFileDiff(loading = true)
        discardDiff = vm.diff(change)
    }

    Column(modifier.fillMaxSize()) {
        BranchBar(
            branch = ui.branch,
            repo = ui.repo,
            changed = ui.changes.size,
            staged = staged.size,
            busy = ui.busy,
            onBranches = { branchSheet = true },
            onRefresh = vm::refresh,
        )
        HorizontalDivider(color = c.border)
        ui.savedAt?.let { SavedCopyNote(it, onRetry = vm::refresh, modifier = Modifier.padding(horizontal = OcSpace.list, vertical = OcSpace.xs)) }
        ui.error?.let { error ->
            Banner(
                text = error,
                error = true,
                onDismiss = vm::dismissError,
                actionLabel = "Retry",
                onAction = vm::refresh,
                modifier = Modifier.padding(horizontal = OcSpace.list, vertical = OcSpace.xs),
            )
        }
        ui.notice?.let { notice ->
            Banner(
                text = notice,
                error = false,
                onDismiss = vm::dismissNotice,
                modifier = Modifier.padding(horizontal = OcSpace.list, vertical = OcSpace.xs),
            )
        }
        if (missingInitial) {
            Banner(
                text = "No working-tree changes for $initialPath.",
                error = false,
                onDismiss = { missingInitial = false },
                modifier = Modifier.padding(horizontal = OcSpace.list, vertical = OcSpace.xs),
            )
        }
        Box(Modifier.weight(1f)) {
            when {
                ui.loading && ui.changes.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.height(OcSpace.sm))
                        Text("Reading git status…", style = OcType.meta(), color = c.textSecondary)
                    }
                }
                !ui.repo -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.AutoMirrored.Outlined.Undo,
                        title = "No git repository",
                        body = "This project folder isn't a git repository on the server.",
                    )
                }
                ui.error != null && ui.changes.isEmpty() && ui.savedAt == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.AutoMirrored.Outlined.Undo,
                        title = "Couldn't read the working tree",
                        body = "The server didn't answer. Check the connection and retry.",
                        action = "Retry",
                        onAction = vm::refresh,
                        tint = c.errorText,
                    )
                }
                ui.changes.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Filled.Check,
                        title = "Working tree clean",
                        body = "Every change on the server is committed.",
                        tint = c.green,
                    )
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = OcSpace.sm),
                ) {
                    if (staged.isNotEmpty()) {
                        item(key = "staged-header") {
                            SectionHeader("Staged · ${staged.size}") {
                                TextButton(
                                    enabled = !ui.busy && !offline,
                                    onClick = {
                                        val paths = staged.flatMap { it.paths }.distinct()
                                        scope.launch { vm.unstagePaths(paths) }
                                    },
                                    modifier = Modifier.heightIn(min = OcSize.touch),
                                ) { Text("Unstage all", fontSize = 12.sp) }
                            }
                        }
                        items(staged, key = { "s:${it.path}" }) { change ->
                            GitChangeRow(
                                change = change,
                                busy = ui.busy,
                                offline = offline,
                                onOpen = { detailFor = change },
                                onUnstage = { scope.launch { vm.unstage(change) } },
                                onStage = null,
                                onDiscard = null,
                            )
                        }
                    }
                    if (unstaged.isNotEmpty()) {
                        item(key = "changes-header") {
                            SectionHeader("Changes · ${unstaged.size}") {
                                TextButton(
                                    enabled = !ui.busy && !offline,
                                    onClick = {
                                        val paths = unstaged.flatMap { it.paths }.distinct()
                                        scope.launch { vm.stagePaths(paths) }
                                    },
                                    modifier = Modifier.heightIn(min = OcSize.touch),
                                ) { Text("Stage all", fontSize = 12.sp) }
                            }
                        }
                        items(unstaged, key = { "u:${it.path}" }) { change ->
                            GitChangeRow(
                                change = change,
                                busy = ui.busy,
                                offline = offline,
                                onOpen = { detailFor = change },
                                onStage = { scope.launch { vm.stage(change) } },
                                onDiscard = {
                                    vm.dismissError()
                                    discardFor = change
                                },
                                onUnstage = null,
                            )
                        }
                    }
                }
            }
        }
        if (ui.repo && ui.changes.isNotEmpty()) {
            CommitBar(
                stagedCount = staged.size,
                enabled = !ui.busy && !offline,
                onCommit = {
                    vm.dismissError()
                    commitOpen = true
                },
            )
        }
    }

    if (branchSheet) {
        BranchSheet(
            branches = ui.branches,
            current = ui.branch,
            busy = ui.busy,
            offline = offline,
            error = ui.error,
            onClose = { branchSheet = false },
            onSwitch = { name ->
                scope.launch { if (vm.switchBranch(name).ok) branchSheet = false }
            },
            onCreate = { name ->
                scope.launch { if (vm.createBranch(name).ok) branchSheet = false }
            },
        )
    }

    detailFor?.let { change ->
        FileDiffSheet(
            change = change,
            diff = detail,
            onDismiss = { detailFor = null },
            onAskAgent = onAskAgent,
            onOpenFile = onOpenFile,
        )
    }

    discardFor?.let { change ->
        DiscardDialog(
            change = change,
            diff = discardDiff,
            busy = ui.busy,
            offline = offline,
            error = ui.error,
            onDismiss = { if (!ui.busy) discardFor = null },
            onConfirm = {
                scope.launch {
                    if (vm.discard(change).ok) discardFor = null
                }
            },
        )
    }

    if (commitOpen) {
        CommitDialog(
            stagedCount = staged.size,
            changedCount = ui.changes.size,
            busy = ui.busy,
            error = ui.error,
            defaultStageAll = staged.isEmpty(),
            onDismiss = { if (!ui.busy) commitOpen = false },
            onCommit = { message, stageAll ->
                scope.launch {
                    if (vm.commit(message, stageAll).ok) commitOpen = false
                }
            },
        )
    }
}

/**
 * A Git surface for a server, with its own ViewModel. Entry points (Code tab, file viewer) call
 * this; [GitScreen] adds the app bar a pushed route needs.
 */
@Composable
fun GitPane(
    appVm: AppViewModel,
    server: ServerConfig,
    modifier: Modifier = Modifier,
    initialPath: String? = null,
    onOpenFile: ((String, Int?) -> Unit)? = null,
    onAskAgent: ((String) -> Unit)? = null,
) {
    val vm = rememberGitViewModel(appVm, server)
    GitPanel(
        vm = vm,
        modifier = modifier,
        onOpenFile = onOpenFile?.let { open -> { path -> open(path, null) } },
        onAskAgent = onAskAgent,
        initialPath = initialPath,
    )
}

/** Same surface from a route/screen that only has the server id. */
@Composable
fun GitPane(
    appVm: AppViewModel,
    serverId: String,
    modifier: Modifier = Modifier,
    initialPath: String? = null,
    onOpenFile: ((String, Int?) -> Unit)? = null,
    onAskAgent: ((String) -> Unit)? = null,
) {
    val servers by appVm.servers.collectAsState()
    val server = remember(servers, serverId) { servers.firstOrNull { it.id == serverId } }
    if (server == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Server not found.", color = OcTheme.colors.textSecondary)
        }
        return
    }
    GitPane(appVm, server, modifier, initialPath, onOpenFile, onAskAgent)
}

/** Full-screen Git route target (branch/stage/commit). Publish via `Routes.GIT` in integration. */
@Composable
fun GitScreen(
    appVm: AppViewModel,
    serverId: String,
    onBack: () -> Unit,
    initialPath: String? = null,
    onOpenFile: ((String, Int?) -> Unit)? = null,
    onAskAgent: ((String) -> Unit)? = null,
) {
    val servers by appVm.servers.collectAsState()
    val server = remember(servers, serverId) { servers.firstOrNull { it.id == serverId } }
    if (server == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                icon = Icons.Filled.Check,
                title = "Server not found",
                body = "This server was removed. Pick another one from the server list.",
                action = "Back",
                onAction = onBack,
            )
        }
        return
    }
    val vm = rememberGitViewModel(appVm, server)
    val ui by vm.ui.collectAsState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Git", style = OcType.appBarTitle(), maxLines = 1)
                        Text(
                            (ui.branch ?: "Working tree") + if (ui.changes.isEmpty()) "" else " · ${ui.changes.size} changed",
                            style = OcType.meta(),
                            color = OcTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    OcIconButton(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", onClick = onBack)
                },
                actions = {
                    OcIconButton(Icons.Filled.Refresh, contentDescription = "Refresh git changes", onClick = vm::refresh)
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        GitPanel(
            vm = vm,
            modifier = Modifier.fillMaxSize().padding(padding),
            onOpenFile = onOpenFile?.let { open -> { path -> open(path, null) } },
            onAskAgent = onAskAgent,
            initialPath = initialPath,
        )
    }
}

@Composable
private fun rememberGitViewModel(appVm: AppViewModel, server: ServerConfig): GitViewModel {
    val app = LocalContext.current.applicationContext as OpenCodeApp
    val directory by appVm.currentDirectory.collectAsState()
    return viewModel(
        key = "git_${server.id}_${directory.orEmpty()}",
        factory = viewModelFactory {
            initializer { GitViewModel(app, server, projectDir = { appVm.currentDirectory.value }) }
        },
    )
}

@Composable
private fun BranchBar(
    branch: String?,
    repo: Boolean,
    changed: Int,
    staged: Int,
    busy: Boolean,
    onBranches: () -> Unit,
    onRefresh: () -> Unit,
) {
    val c = OcTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = OcSize.touch).padding(horizontal = OcSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = OcSize.touch)
                .clip(RoundedCornerShape(OcRadius.control))
                .clickable(enabled = repo, role = Role.Button, onClick = onBranches)
                .padding(horizontal = OcSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.CallSplit,
                contentDescription = null,
                tint = if (repo) c.link else c.faint,
                modifier = Modifier.size(OcSize.icon),
            )
            Spacer(Modifier.width(OcSpace.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    branch ?: if (repo) "No branch" else "No git repository",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (repo) {
                    Text(
                        "$changed changed" + if (staged > 0) " · $staged staged" else "",
                        style = OcType.meta(),
                        color = if (changed > 0) c.orange else c.textSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
        OcIconButton(Icons.Filled.Refresh, contentDescription = "Refresh git changes", onClick = onRefresh, enabled = !busy)
    }
}

@Composable
private fun GitChangeRow(
    change: GitChange,
    busy: Boolean,
    offline: Boolean,
    onOpen: () -> Unit,
    onStage: (() -> Unit)?,
    onUnstage: (() -> Unit)?,
    onDiscard: (() -> Unit)?,
) {
    val c = OcTheme.colors
    val actionsEnabled = !busy && !offline
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = OcSize.touch)
            .focusRing()
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(start = OcSpace.md, end = OcSpace.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val statusColor = when (change.label) {
            "A", "U" -> c.green
            "D" -> c.red
            else -> c.orange
        }
        Text(
            change.label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = statusColor,
            modifier = Modifier.width(18.dp),
        )
        Column(Modifier.weight(1f)) {
            if (change.originalPath != null) {
                Text(
                    change.originalPath,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = c.faint,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
            Text(
                change.path,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                color = c.textBody,
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis,
            )
        }
        if (onStage != null) {
            OcIconButton(
                Icons.Filled.Add,
                contentDescription = "Stage ${change.path}",
                onClick = onStage,
                enabled = actionsEnabled,
                tint = c.green,
            )
        }
        if (onUnstage != null) {
            OcIconButton(
                Icons.Outlined.Remove,
                contentDescription = "Unstage ${change.path}",
                onClick = onUnstage,
                enabled = actionsEnabled,
            )
        }
        if (onDiscard != null) {
            OcIconButton(
                Icons.Outlined.DeleteOutline,
                contentDescription = if (change.untracked) "Delete ${change.path}" else "Discard changes to ${change.path}",
                onClick = onDiscard,
                enabled = actionsEnabled,
                tint = c.red,
            )
        }
    }
}

@Composable
private fun CommitBar(stagedCount: Int, enabled: Boolean, onCommit: () -> Unit) {
    val c = OcTheme.colors
    HorizontalDivider(color = c.border)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (stagedCount > 0) "$stagedCount staged" else "Nothing staged",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary,
            )
            Text("Nothing is pushed", style = OcType.meta(), color = c.textSecondary)
        }
        Button(
            onClick = onCommit,
            enabled = enabled,
            shape = RoundedCornerShape(OcRadius.control),
            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
            modifier = Modifier.heightIn(min = OcSize.touch),
        ) { Text(if (stagedCount > 0) "Commit…" else "Commit all…") }
    }
}

@Composable
private fun CommitDialog(
    stagedCount: Int,
    changedCount: Int,
    busy: Boolean,
    error: String?,
    defaultStageAll: Boolean,
    onDismiss: () -> Unit,
    onCommit: (String, Boolean) -> Unit,
) {
    val c = OcTheme.colors
    var message by remember { mutableStateOf("") }
    var stageAll by remember { mutableStateOf(defaultStageAll) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (stageAll) "Commit all changes" else "Commit staged changes") },
        text = {
            Column {
                Text(
                    if (stageAll) "Runs git add -A, then commits all $changedCount changed file(s). Nothing is pushed."
                    else "Commits the $stagedCount staged file(s). Nothing is pushed.",
                    fontSize = 13.sp,
                    color = c.textSecondary,
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = OcSize.touch)
                        .clickable(enabled = !busy, role = Role.Checkbox) { stageAll = !stageAll },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = stageAll, onCheckedChange = null, enabled = !busy)
                    Text("Stage all changes first", fontSize = 13.sp, color = c.textBody)
                }
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    label = { Text("Commit message") },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(it, fontSize = 12.sp, color = c.errorText, modifier = Modifier.padding(top = OcSpace.sm))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && message.isNotBlank() && (stageAll || stagedCount > 0),
                onClick = { onCommit(message, stageAll) },
                modifier = Modifier.heightIn(min = OcSize.touch),
            ) { Text(if (busy) "Committing…" else "Commit") }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss, modifier = Modifier.heightIn(min = OcSize.touch)) { Text("Cancel") }
        },
    )
}

@Composable
private fun DiscardDialog(
    change: GitChange,
    diff: GitFileDiff?,
    busy: Boolean,
    offline: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val c = OcTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (change.untracked) "Delete untracked file?" else "Discard changes?") },
        text = {
            Column {
                Text(
                    change.path,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = c.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (change.untracked) "The file is deleted from the server. This cannot be undone."
                    else "The working-tree changes are thrown away. This cannot be undone.",
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    modifier = Modifier.padding(top = OcSpace.xxs),
                )
                Spacer(Modifier.height(OcSpace.sm))
                val d = diff
                Box(Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 260.dp)) {
                    when {
                        d == null || d.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(20.dp), strokeWidth = 2.dp)
                        d.error != null && d.lines.isEmpty() -> Text(d.error, fontSize = 12.sp, color = c.errorText, modifier = Modifier.align(Alignment.Center))
                        else -> DiffLinesView(d.lines, modifier = Modifier.fillMaxSize())
                    }
                }
                if (d?.savedAt != null) {
                    Text("Showing the saved copy; reconnect to review again.", fontSize = 11.sp, color = c.warning)
                }
                error?.let {
                    Text(it, fontSize = 12.sp, color = c.errorText, modifier = Modifier.padding(top = OcSpace.xs))
                }
                if (offline) {
                    Text("Reconnect to discard.", fontSize = 11.sp, color = c.warning, modifier = Modifier.padding(top = OcSpace.xs))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && !offline,
                onClick = onConfirm,
                modifier = Modifier.heightIn(min = OcSize.touch),
            ) {
                Text(if (change.untracked) "Delete" else "Discard", color = c.red)
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss, modifier = Modifier.heightIn(min = OcSize.touch)) { Text("Cancel") }
        },
    )
}

@Composable
private fun FileDiffSheet(
    change: GitChange,
    diff: GitFileDiff?,
    onDismiss: () -> Unit,
    onAskAgent: ((String) -> Unit)?,
    onOpenFile: ((String) -> Unit)?,
) {
    val c = OcTheme.colors
    OcSheet(title = change.path, onDismissRequest = onDismiss) {
        val d = diff
        if (d == null || d.loading) {
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
            return@OcSheet
        }
        d.savedAt?.let { SavedCopyNote(it, onRetry = onDismiss) }
        d.error?.let { Banner(it, error = true) }
        if (d.empty) {
            Text(
                "No working-tree diff for this file. It may only be staged, or it is binary.",
                fontSize = 13.sp,
                color = c.textSecondary,
                modifier = Modifier.padding(vertical = OcSpace.md),
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DiffStats(d.lines.count { it.kind == dev.opencode.mobile.ui.common.DiffKind.ADD }, d.lines.count { it.kind == dev.opencode.mobile.ui.common.DiffKind.DEL })
                Spacer(Modifier.weight(1f))
                Text(
                    if (change.staged && change.unstaged) "Staged + unstaged" else if (change.staged) "Staged" else "Working tree",
                    style = OcType.meta(),
                    color = c.textSecondary,
                )
            }
            if (d.truncated) {
                Text(
                    "Showing the first ${DiffModel.MAX_LINES} lines.",
                    fontSize = 11.sp,
                    color = c.warning,
                    modifier = Modifier.padding(top = OcSpace.xxs),
                )
            }
            Spacer(Modifier.height(OcSpace.xs))
            Box(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                DiffLinesView(d.lines, modifier = Modifier.fillMaxSize())
            }
        }
        if (onAskAgent != null || onOpenFile != null) {
            SheetDivider(Modifier.padding(top = OcSpace.sm))
            Row(Modifier.fillMaxWidth().heightIn(min = OcSize.touch), verticalAlignment = Alignment.CenterVertically) {
                if (onAskAgent != null) {
                    TextButton(
                        enabled = d.raw.isNotBlank(),
                        onClick = {
                            onAskAgent(AgentPrompt.diff(change.path, d.raw))
                            onDismiss()
                        },
                        modifier = Modifier.heightIn(min = OcSize.touch),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, modifier = Modifier.size(OcSize.iconSmall))
                        Spacer(Modifier.width(OcSpace.xs))
                        Text("Ask agent")
                    }
                }
                Spacer(Modifier.weight(1f))
                if (onOpenFile != null) {
                    TextButton(onClick = { onOpenFile(change.path); onDismiss() }, modifier = Modifier.heightIn(min = OcSize.touch)) { Text("Open file") }
                }
            }
        }
    }
}

@Composable
private fun BranchSheet(
    branches: List<GitBranch>,
    current: String?,
    busy: Boolean,
    offline: Boolean,
    error: String?,
    onClose: () -> Unit,
    onSwitch: (String) -> Unit,
    onCreate: (String) -> Unit,
) {
    val c = OcTheme.colors
    var name by remember { mutableStateOf("") }
    val valid = GitRunner.isValidBranch(name.trim()) && name.trim() != current
    OcSheet(title = "Branches", onDismissRequest = onClose, modifier = Modifier.imePadding()) {
        if (offline) {
            Text("Reconnect to switch or create branches.", fontSize = 12.sp, color = c.warning)
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
            items(branches, key = { "b:${it.name}" }) { branch ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = OcSize.touch)
                        .clickable(enabled = !busy && !offline && !branch.current && branch.name != current, role = Role.Button) {
                            onSwitch(branch.name)
                        }
                        .padding(horizontal = OcSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        branch.name,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        color = c.textBody,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (branch.current || branch.name == current) {
                        Icon(Icons.Filled.Check, contentDescription = "Current branch", tint = c.green, modifier = Modifier.size(OcSize.iconSmall))
                    }
                }
            }
        }
        if (branches.isEmpty() && current != null) Text(current, fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = c.textBody)
        error?.let { Text(it, fontSize = 12.sp, color = c.errorText, modifier = Modifier.padding(top = OcSpace.xs)) }
        SheetDivider(Modifier.padding(vertical = OcSpace.sm))
        Text("Create a branch", style = OcType.section(), color = c.faint)
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("New branch") },
            singleLine = true,
            enabled = !busy && !offline,
            isError = name.isNotBlank() && !GitRunner.isValidBranch(name.trim()),
            supportingText = {
                if (name.isNotBlank() && !GitRunner.isValidBranch(name.trim())) {
                    Text("Letters, numbers, / _ . - only (no spaces or ..)")
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth().heightIn(min = OcSize.touch), verticalAlignment = Alignment.CenterVertically) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.weight(1f))
            TextButton(enabled = valid && !busy && !offline, onClick = { onCreate(name.trim()) }, modifier = Modifier.heightIn(min = OcSize.touch)) { Text("Create & switch") }
        }
    }
}

/** A compact `+N −M` pair used by the diff list and the Git sheet. */
@Composable
internal fun DiffStats(additions: Int, deletions: Int, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("+$additions", color = OcTheme.colors.green, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text("−$deletions", color = OcTheme.colors.red, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
