package dev.opencode.mobile.ui.sessions

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import dev.opencode.mobile.data.model.Session
import dev.opencode.mobile.data.model.SessionStatus
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.AppBottomBar
import dev.opencode.mobile.ui.common.AppTab
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.ConnectionIndicator
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.MutedLabel
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.OfflineBanner
import dev.opencode.mobile.ui.common.OnAppShortcut
import dev.opencode.mobile.ui.common.SavedCopyNote
import dev.opencode.mobile.ui.common.SearchField
import dev.opencode.mobile.ui.common.SectionHeader
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.common.Ui
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.common.shortenPath
import dev.opencode.mobile.ui.shell.LocalShellInfo
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType

/** Space kept under the list so the extended FAB never covers the last card. */
private val FabClearance = 96.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(
    appVm: AppViewModel,
    serverId: String,
    onChat: (String) -> Unit,
    /** Opens the Code tab. */
    onFiles: () -> Unit,
    /** Opens the Beads ticket board. */
    onBeads: () -> Unit,
    onSettings: () -> Unit,
    onTerminal: () -> Unit,
    onDiff: (String) -> Unit,
    onBack: () -> Unit,
    /** The session open beside the list (wide two-pane layout), highlighted. */
    selectedId: String? = null,
) {
    val servers by appVm.servers.collectAsState()
    val server = servers.firstOrNull { it.id == serverId }
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    val wide = LocalShellInfo.current.wide

    if (server == null) {
        Column(Modifier.fillMaxSize().padding(OcSpace.xl)) {
            Text("Server not found.", color = OcTheme.colors.textSecondary)
            TextButton(onClick = onBack) { Text("Go back") }
        }
        return
    }

    val vm: SessionsViewModel = viewModel(
        key = "sessions_$serverId",
        factory = viewModelFactory {
            initializer { SessionsViewModel(app, server, projectDir = { appVm.currentDirectory.value }) }
        },
    )
    val ui by vm.ui.collectAsState()
    val projectDir by appVm.currentDirectory.collectAsState()
    val connection by appVm.connection.collectAsState()
    val searchFocus = remember { FocusRequester() }

    OnAppShortcut(priority = 20) { event ->
        if (event.action != android.view.KeyEvent.ACTION_DOWN || !event.isCtrlPressed ||
            event.isAltPressed || event.isMetaPressed
        ) {
            return@OnAppShortcut false
        }
        when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_F -> { searchFocus.requestFocus(); true }
            android.view.KeyEvent.KEYCODE_N -> {
                if (!ui.creating) vm.createSession { onChat(it) }
                true
            }
            android.view.KeyEvent.KEYCODE_R -> { vm.refresh(); vm.refreshBranch(); true }
            else -> false
        }
    }

    var showProjectSheet by remember { mutableStateOf(false) }
    var showBranchSheet by remember { mutableStateOf(false) }
    var actionsTarget by remember { mutableStateOf<Session?>(null) }
    var renameTarget by remember { mutableStateOf<Session?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<Session?>(null) }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(projectDir) {
        vm.openDirectory()
    }

    val sharedUrl = ui.shareUrl
    LaunchedEffect(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            clipboard.setText(AnnotatedString(sharedUrl))
            Toast.makeText(context, "Share link copied", Toast.LENGTH_SHORT).show()
            vm.consumeSharedUrl()
        }
    }

    val visible = ui.visibleSessions
    Scaffold(
        containerColor = OcTheme.colors.bg,
        topBar = {
            SessionsTopBar(
                server = server,
                servers = servers,
                wide = wide,
                connection = connection,
                onBack = onBack,
                onSelectServer = { id -> if (id != serverId) appVm.setActive(id) },
                onRecheck = { appVm.refreshConnection() },
                onRefresh = {
                    vm.refresh()
                    vm.refreshBranch()
                },
            )
        },
        floatingActionButton = {
            if (visible.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { vm.createSession { onChat(it) } },
                    modifier = Modifier.testTag(OcTags.SESSIONS_NEW),
                    icon = {
                        if (ui.creating) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Add, contentDescription = null)
                        }
                    },
                    text = { Text(if (ui.creating) "Creating…" else "New session") },
                )
            }
        },
        bottomBar = {
            AppBottomBar(AppTab.SESSIONS) { tab ->
                when (tab) {
                    AppTab.CODE -> onFiles()
                    AppTab.BEADS -> onBeads()
                    AppTab.TERMINAL -> onTerminal()
                    AppTab.SETTINGS -> onSettings()
                    AppTab.SESSIONS -> Unit
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SessionContextBar(
                directory = projectDir,
                branch = ui.branch,
                branchKnown = ui.branchKnown,
                changedCount = ui.changedCount,
                onProject = {
                    vm.refreshProjects()
                    showProjectSheet = true
                },
                onBranch = {
                    vm.clearBranchError()
                    showBranchSheet = true
                    vm.loadBranches()
                },
            )
            SearchField(
                value = ui.query,
                onValueChange = { vm.setQuery(it) },
                placeholder = "Filter sessions",
                trailingHint = "Ctrl F",
                focusRequester = searchFocus,
                testTag = OcTags.SESSIONS_SEARCH,
                modifier = Modifier.fillMaxWidth().padding(horizontal = OcSpace.list, vertical = OcSpace.xs),
            )
            SectionHeader(
                if (ui.query.isBlank()) "Sessions" else "Matches",
                Modifier.padding(horizontal = OcSpace.list - 4.dp),
            ) {
                Text(
                    "${visible.size} ${if (visible.size == 1) "session" else "sessions"}",
                    style = OcType.meta(),
                    color = OcTheme.colors.faint,
                )
            }
            when {
                connection.status == ConnectionStatus.OFFLINE -> OfflineBanner(
                    connection,
                    onRetry = { appVm.refreshConnection(); vm.refresh() },
                )
                ui.actionError != null -> Banner(
                    ui.actionError!!,
                    error = true,
                    onDismiss = { vm.clearError() },
                )
                ui.error != null && ui.cachedAt != null -> SavedCopyNote(ui.cachedAt!!, onRetry = vm::refresh)
                ui.error != null -> Banner(
                    ui.error!!,
                    error = true,
                    actionLabel = "Retry",
                    onAction = { vm.refresh() },
                    onDismiss = { vm.clearError() },
                )
            }
            Box(Modifier.fillMaxSize()) {
                when {
                    ui.loading && ui.sessions.isEmpty() -> Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                    visible.isEmpty() -> SessionListEmpty(
                        query = ui.query,
                        directory = projectDir,
                        onCreate = { vm.createSession { onChat(it) } },
                        onClearQuery = { vm.setQuery("") },
                    )
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize().testTag(OcTags.SESSIONS_LIST),
                        contentPadding = PaddingValues(
                            start = OcSpace.list,
                            end = OcSpace.list,
                            top = OcSpace.xs,
                            bottom = FabClearance,
                        ),
                        verticalArrangement = Arrangement.spacedBy(OcSpace.sm),
                    ) {
                        items(visible, key = { it.id }) { session ->
                            SessionCard(
                                modifier = Modifier.animateItem(),
                                session = session,
                                showPath = session.directory.isNotBlank() && session.directory != projectDir,
                                status = ui.statuses[session.id],
                                selected = session.id == selectedId,
                                onClick = { onChat(session.id) },
                                onActions = { actionsTarget = session },
                                onDiff = { onDiff(session.id) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showProjectSheet) {
        ProjectSheet(
            projects = ui.projects.map { it.worktree }.filter { it.isNotBlank() }.distinct(),
            recent = ui.recentDirs,
            current = projectDir,
            onDismiss = { showProjectSheet = false },
            onSelect = { dir ->
                showProjectSheet = false
                if (dir != projectDir) appVm.setDirectory(dir)
            },
        )
    }

    if (showBranchSheet) {
        BranchSheet(
            directory = projectDir,
            current = ui.branch,
            branchKnown = ui.branchKnown,
            changedCount = ui.changedCount,
            branches = ui.branches,
            loading = ui.branchLoading,
            running = ui.branchOpRunning,
            error = ui.branchError,
            onDismiss = { showBranchSheet = false },
            onClearError = vm::clearBranchError,
            onCheckout = { vm.checkoutBranch(it) },
            onCreate = { vm.createBranch(it) },
        )
    }

    actionsTarget?.let { session ->
        SessionActionsSheet(
            session = session,
            shareSupported = ui.shareSupported,
            onDismiss = { actionsTarget = null },
            onRename = {
                actionsTarget = null
                renameValue = session.title
                renameTarget = session
            },
            onFork = {
                actionsTarget = null
                vm.forkSession(session.id) { onChat(it) }
            },
            onShare = {
                actionsTarget = null
                vm.shareSession(session.id)
            },
            onCopyLink = {
                actionsTarget = null
                vm.copyShareUrl(session)
            },
            onUnshare = {
                actionsTarget = null
                vm.unshareSession(session.id)
            },
            onDelete = {
                actionsTarget = null
                deleteTarget = session
            },
            onDiff = {
                actionsTarget = null
                onDiff(session.id)
            },
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename session") },
            text = {
                OutlinedTextField(
                    value = renameValue,
                    onValueChange = { renameValue = it },
                    singleLine = true,
                    placeholder = { Text("Session title") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameValue.isNotBlank(),
                    onClick = {
                        vm.updateTitle(target.id, renameValue)
                        renameTarget = null
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete session?") },
            text = {
                Column {
                    Text(
                        target.title.ifBlank { "Untitled session" },
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.size(OcSpace.xs))
                    Text(
                        "This removes the session from opencode. It can't be undone.",
                        fontSize = 13.sp,
                        color = OcTheme.colors.textSecondary,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = OcTheme.colors.red),
                    onClick = {
                        vm.deleteSession(target.id)
                        deleteTarget = null
                    },
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionsTopBar(
    server: ServerConfig,
    servers: List<ServerConfig>,
    wide: Boolean,
    connection: ConnectionState,
    onBack: () -> Unit,
    onSelectServer: (String) -> Unit,
    onRecheck: () -> Unit,
    onRefresh: () -> Unit,
) {
    val c = OcTheme.colors
    var serverMenu by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            Box {
                Row(
                    Modifier
                        .heightIn(min = OcSize.touch)
                        .clip(RoundedCornerShape(OcRadius.control))
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Server ${server.name}. Change server"
                        }
                        .clickable(role = Role.Button, onClickLabel = "Change server") { serverMenu = true }
                        .padding(horizontal = OcSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        server.name,
                        style = OcType.appBarTitle(),
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        tint = c.textSecondary,
                        modifier = Modifier.size(OcSize.iconSmall),
                    )
                }
                DropdownMenu(expanded = serverMenu, onDismissRequest = { serverMenu = false }) {
                    for (s in servers) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    s.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (s.id == server.id) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            trailingIcon = if (s.id == server.id) {
                                { Icon(Icons.Filled.Check, contentDescription = "Current server") }
                            } else {
                                null
                            },
                            onClick = {
                                serverMenu = false
                                onSelectServer(s.id)
                            },
                        )
                    }
                }
            }
        },
        navigationIcon = {
            if (wide) {
                OcIconButton(Icons.Filled.Computer, "Servers", onBack)
            } else {
                OcIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back to servers", onBack)
            }
        },
        actions = {
            ConnectionIndicator(connection, onRecheck = onRecheck)
            OcIconButton(Icons.Filled.Refresh, "Refresh sessions", onRefresh)
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = c.bg),
    )
}

/** One bar, two buttons: project/folder and branch (with the working-tree change count). */
@Composable
private fun SessionContextBar(
    directory: String?,
    branch: String?,
    branchKnown: Boolean,
    changedCount: Int?,
    onProject: () -> Unit,
    onBranch: () -> Unit,
) {
    val c = OcTheme.colors
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = OcSpace.list, vertical = OcSpace.sm),
    ) {
        // The tablet list pane is ~300 dp: keep the branch readable and the count compact there.
        val compact = maxWidth < 380.dp
        val segmentPadding = if (compact) OcSpace.sm else OcSpace.md
        Row(
            Modifier
                .fillMaxWidth()
                .clip(Ui.cardShape)
                .background(c.surface)
                .border(1.dp, c.border, Ui.cardShape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = OcSize.touch)
                    .semantics(mergeDescendants = true) {
                        contentDescription = buildString {
                            append("Project folder: ${folderName(directory)}")
                            directory?.takeIf { it.isNotBlank() }?.let { append(", ${shortenPath(it, keep = 3)}") }
                        }
                    }
                    .clickable(role = Role.Button, onClickLabel = "Change project folder", onClick = onProject)
                    .padding(horizontal = segmentPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Folder, contentDescription = null, tint = c.link, modifier = Modifier.size(OcSize.icon))
                Spacer(Modifier.width(OcSpace.sm))
                Text(
                    folderName(directory),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(OcSpace.xs))
                Icon(
                    Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    tint = c.textSecondary,
                    modifier = Modifier.size(OcSize.iconSmall),
                )
            }
            Box(Modifier.width(1.dp).height(26.dp).background(c.border))
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = OcSize.touch)
                    .semantics(mergeDescendants = true) {
                        contentDescription = buildString {
                            append("Branch: ${branch ?: if (branchKnown) "none" else "unknown"}")
                            if (changedCount != null && changedCount > 0) append(", $changedCount changed")
                        }
                    }
                    .clickable(role = Role.Button, onClickLabel = "Switch branch", onClick = onBranch)
                    .padding(horizontal = segmentPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.AccountTree, contentDescription = null, tint = c.link, modifier = Modifier.size(OcSize.icon))
                Spacer(Modifier.width(OcSpace.sm))
                Text(
                    branch ?: if (branchKnown) "No branch" else "Branch",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = if (branch == null) c.textSecondary else c.textBody,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (changedCount != null && changedCount > 0) {
                    Spacer(Modifier.width(OcSpace.xs))
                    Text(
                        if (compact) "$changedCount" else "$changedCount changed",
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        color = c.orange,
                        maxLines = 1,
                    )
                }
                if (!compact) {
                    Spacer(Modifier.width(OcSpace.xxs))
                    Icon(
                        Icons.Filled.SwapHoriz,
                        contentDescription = null,
                        tint = c.textSecondary,
                        modifier = Modifier.size(OcSize.iconSmall),
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionListEmpty(
    query: String,
    directory: String?,
    onCreate: () -> Unit,
    onClearQuery: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val minHeight = (maxHeight - FabClearance).coerceAtLeast(0.dp)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = OcSpace.list,
                end = OcSpace.list,
                bottom = FabClearance,
            ),
        ) {
            item {
                Box(
                    Modifier.fillMaxWidth().heightIn(min = minHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    if (query.isBlank()) {
                        EmptyState(
                            icon = Icons.AutoMirrored.Filled.Chat,
                            title = "No sessions here yet",
                            body = "Start one to ask opencode about ${folderName(directory)}.",
                            action = "New session",
                            onAction = onCreate,
                        )
                    } else {
                        EmptyState(
                            icon = Icons.Filled.Search,
                            title = "No matches",
                            body = "No session matches \"${query.trim()}\".",
                            action = "Clear search",
                            onAction = onClearQuery,
                            tint = OcTheme.colors.textSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionCard(
    session: Session,
    status: SessionStatus?,
    onClick: () -> Unit,
    onActions: () -> Unit,
    onDiff: () -> Unit,
    modifier: Modifier = Modifier,
    /** Only when the session lives in another folder than the one shown. */
    showPath: Boolean = false,
    selected: Boolean = false,
) {
    val c = OcTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .testTag(OcTags.SESSION_ROW)
            .clip(Ui.cardShape)
            .background(if (selected) c.accentSoft else c.surface)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) c.link else c.border,
                shape = Ui.cardShape,
            )
            .semantics { if (selected) this.selected = true }
            .focusRing(Ui.cardShape)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = "Open session",
                onLongClickLabel = "Session actions",
                onLongClick = onActions,
                onClick = onClick,
            )
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                session.title.ifEmpty { "Untitled session" },
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(OcSpace.md))
            Text(
                relativeTime(sessionTimestamp(session)),
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = c.textSecondary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (showPath) {
            MutedLabel(shortenPath(session.directory), Modifier.padding(top = 2.dp))
        }
        Row(Modifier.padding(top = OcSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            when (status?.type) {
                "busy" -> {
                    StatusPill("Working", c.orange)
                    Spacer(Modifier.width(OcSpace.sm))
                }
                "retry" -> {
                    StatusPill("Retrying", c.red)
                    Spacer(Modifier.width(OcSpace.sm))
                }
            }
            if (!session.share?.url.isNullOrBlank()) {
                StatusPill("Shared", c.purple, dot = false)
                Spacer(Modifier.width(OcSpace.sm))
            }
            val summary = session.summary
            val meta = buildList {
                session.tokens?.let { t ->
                    val total = t.input + t.output
                    if (total > 0) add("${compactCount(total)} tok")
                }
                session.cost?.let { cost -> if (cost > 0) add("$" + if (cost >= 0.01) "%.2f".format(cost) else "%.4f".format(cost)) }
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                if (summary != null && (summary.additions > 0 || summary.deletions > 0)) {
                    Text("+${summary.additions}", color = c.green, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text(" −${summary.deletions}", color = c.red, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    if (meta.isNotEmpty()) Text("  ·  ", color = c.textSecondary, fontSize = 11.sp)
                }
                Text(
                    meta.joinToString("  ·  "),
                    color = c.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(
                onClick = onDiff,
                contentPadding = PaddingValues(horizontal = OcSpace.md),
                colors = ButtonDefaults.textButtonColors(contentColor = c.link),
                modifier = Modifier.focusRing(),
            ) {
                Text("Diff", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            OcIconButton(
                icon = Icons.Filled.MoreVert,
                contentDescription = "Session actions: ${session.title.ifBlank { "Untitled session" }}",
                onClick = onActions,
            )
        }
    }
}
