package dev.opencode.mobile.ui.beads

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewKanban
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
import dev.opencode.mobile.data.model.BeadComment
import dev.opencode.mobile.data.model.BeadDependency
import dev.opencode.mobile.data.model.BeadIssue
import dev.opencode.mobile.data.model.BeadsBoard
import dev.opencode.mobile.data.net.HelperState
import dev.opencode.mobile.ui.common.AppBottomBar
import dev.opencode.mobile.ui.common.AppTab
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.LocalToaster
import dev.opencode.mobile.ui.common.MarkdownText
import dev.opencode.mobile.ui.common.MutedLabel
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.OnAppShortcut
import dev.opencode.mobile.ui.common.SearchField
import dev.opencode.mobile.ui.common.Segmented
import dev.opencode.mobile.ui.common.SheetDivider
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.common.Ui
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.common.isCtrlShortcut
import dev.opencode.mobile.ui.shell.LocalShellInfo
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import kotlinx.coroutines.delay

/** Space kept under a lane so the extended FAB never covers its last card. */
private val FabClearance = 96.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BeadsScreen(
    appVm: AppViewModel,
    serverId: String,
    onTab: (AppTab) -> Unit,
) {
    val servers by appVm.servers.collectAsState()
    val server = servers.firstOrNull { it.id == serverId }
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    if (server == null) {
        Column(Modifier.fillMaxSize().padding(OcSpace.xl)) {
            Text("Server not found.", color = OcTheme.colors.textSecondary)
        }
        return
    }

    val vm: BeadsViewModel = viewModel(
        key = "beads_$serverId",
        factory = viewModelFactory { initializer { BeadsViewModel(app, server) { appVm.currentDirectory.value } } },
    )
    val ui by vm.ui.collectAsState()
    val helperState by appVm.helper.collectAsState()
    val foreground by appVm.foreground.collectAsState()
    val directory by appVm.currentDirectory.collectAsState()
    val helper = helperState as? HelperState.Ready
    val beadsAvailable = helper != null && "beads" in helper.info.features
    val toaster = LocalToaster.current
    val searchFocus = remember { FocusRequester() }
    var selectedTicket by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }

    OnAppShortcut(priority = 20) { event ->
        if (!event.isCtrlShortcut()) return@OnAppShortcut false
        when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_F -> { searchFocus.requestFocus(); true }
            android.view.KeyEvent.KEYCODE_R -> {
                if (!beadsAvailable) return@OnAppShortcut false
                vm.refresh()
                true
            }
            android.view.KeyEvent.KEYCODE_N -> {
                if (!beadsAvailable) return@OnAppShortcut false
                vm.clearActionError()
                showCreate = true
                true
            }
            else -> false
        }
    }

    // One foreground-gated loader/poller: immediate load on open/directory change, then a quiet
    // refresh every 10 s while the tab and app are visible. Stopped in the background and when the
    // helper goes away, so Beads never wakes the radio on its own.
    LaunchedEffect(beadsAvailable, directory, foreground, serverId) {
        vm.openDirectory()
        if (!beadsAvailable || !foreground) return@LaunchedEffect
        vm.refresh()
        while (true) {
            delay(10_000)
            vm.refresh(quiet = true)
        }
    }

    LaunchedEffect(ui.createdId) {
        val created = ui.createdId ?: return@LaunchedEffect
        showCreate = false
        toaster.show("Created $created")
        vm.consumeCreated()
    }

    LaunchedEffect(selectedTicket, beadsAvailable) {
        val id = selectedTicket
        when {
            id == null -> vm.closeDetail()
            beadsAvailable -> vm.loadDetail(id)
        }
    }

    val visibleCount = remember(ui.board, ui.query) { BeadsModel.visibleCount(ui.board, ui.query) }
    val columns = remember(ui.board, ui.query) { BeadsModel.columns(ui.board, ui.query) }
    val folder = folderLabel(directory)
    val subtitle = buildString {
        append(folder)
        if (ui.board.issues.isNotEmpty()) {
            append(" · ")
            append(if (ui.query.isBlank()) "${ui.board.issues.size} tickets" else "$visibleCount / ${ui.board.issues.size} tickets")
        }
    }

    Scaffold(
        containerColor = OcTheme.colors.bg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Beads", style = OcType.appBarTitle(), color = OcTheme.colors.textPrimary, maxLines = 1)
                        Text(
                            subtitle,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = OcTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (beadsAvailable && (ui.loading || ui.refreshing)) {
                        CircularProgressIndicator(
                            Modifier.padding(horizontal = OcSpace.md).size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        OcIconButton(
                            Icons.Filled.Refresh,
                            contentDescription = if (beadsAvailable) "Refresh tickets" else "Reconnect Mac helper",
                            onClick = { if (beadsAvailable) vm.refresh() else appVm.refreshHelper() },
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = OcTheme.colors.bg),
            )
        },
        floatingActionButton = {
            if (beadsAvailable) {
                ExtendedFloatingActionButton(
                    onClick = {
                        vm.clearActionError()
                        showCreate = true
                    },
                    modifier = Modifier.testTag(OcTags.BEADS_NEW),
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("New ticket") },
                )
            }
        },
        bottomBar = { AppBottomBar(AppTab.BEADS, onTab) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (beadsAvailable && ui.board.issues.isNotEmpty()) {
                SearchField(
                    value = ui.query,
                    onValueChange = vm::setQuery,
                    placeholder = "Filter tickets",
                    trailingHint = "Ctrl F",
                    focusRequester = searchFocus,
                    testTag = OcTags.BEADS_SEARCH,
                    modifier = Modifier.padding(horizontal = OcSpace.list, vertical = OcSpace.xs),
                )
            }
            val bannerModifier = Modifier.padding(horizontal = OcSpace.list, vertical = OcSpace.xs)
            if (!beadsAvailable && ui.board.issues.isNotEmpty()) {
                val saved = ui.cachedAt?.let { " · saved ${savedAgo(it)}" }.orEmpty()
                val (label, action) = helperBannerAction(helperState, onSettings = { onTab(AppTab.SETTINGS) }, onRetry = { appVm.refreshHelper() })
                Banner(
                    "Showing the saved board$saved · ${helperShort(helperState)}",
                    error = false,
                    actionLabel = label,
                    onAction = action,
                    modifier = bannerModifier,
                )
            } else if (beadsAvailable && ui.error != null && ui.board.issues.isNotEmpty()) {
                Banner(
                    "Couldn't refresh: ${ui.error}",
                    error = true,
                    actionLabel = "Retry",
                    onAction = { vm.refresh() },
                    onDismiss = vm::clearError,
                    modifier = bannerModifier,
                )
            }

            Box(Modifier.fillMaxSize().weight(1f)) {
                when {
                    !beadsAvailable && ui.board.issues.isEmpty() -> BeadsCentered {
                        BeadsHelperEmpty(
                            state = helperState,
                            onOpenSettings = { onTab(AppTab.SETTINGS) },
                            onRetry = { appVm.refreshHelper() },
                        )
                    }
                    ui.loading && ui.board.issues.isEmpty() -> BeadsLoading("Loading tickets…")
                    ui.error != null && ui.board.issues.isEmpty() -> BeadsCentered {
                        EmptyState(
                            icon = Icons.Outlined.ViewKanban,
                            title = "Couldn't load tickets",
                            body = ui.error,
                            action = "Retry",
                            onAction = { vm.refresh() },
                            tint = OcTheme.colors.red,
                        )
                    }
                    ui.board.issues.isEmpty() -> BeadsCentered {
                        EmptyState(
                            icon = Icons.Outlined.ViewKanban,
                            title = "No tickets yet",
                            body = "This project has no Beads tickets. Create one here or run bd create on the Mac.",
                            action = if (beadsAvailable) "New ticket" else null,
                            onAction = if (beadsAvailable) {
                                {
                                    vm.clearActionError()
                                    showCreate = true
                                }
                            } else null,
                        )
                    }
                    visibleCount == 0 -> BeadsCentered {
                        EmptyState(
                            icon = Icons.Outlined.Search,
                            title = "No matches",
                            body = "No ticket matches \"${ui.query.trim()}\".",
                            action = "Clear search",
                            onAction = { vm.setQuery("") },
                            tint = OcTheme.colors.textSecondary,
                        )
                    }
                    else -> KanbanBoard(
                        columns = columns,
                        board = ui.board,
                        modifier = Modifier.fillMaxSize().testTag(OcTags.BEADS_BOARD),
                        onOpen = { issue ->
                            vm.clearActionError()
                            selectedTicket = issue.id
                        },
                    )
                }
            }
        }
    }

    val detailed = selectedTicket?.let { id -> ui.detail?.takeIf { it.id == id } }
    val detailIssue = selectedTicket?.let { id -> detailed ?: ui.board.issues.firstOrNull { it.id == id } }
    if (detailIssue != null) {
        BeadsDetailSheet(
            issue = detailIssue,
            board = ui.board,
            comments = if (detailed != null) ui.detailComments else emptyList(),
            commentsError = if (detailed != null) ui.detailCommentsError else null,
            detailLoaded = detailed != null,
            detailLoading = ui.detailLoading,
            detailError = ui.detailError,
            editable = beadsAvailable,
            busy = ui.mutatingId != null,
            actionError = ui.actionError,
            onRetryDetail = { vm.loadDetail(detailIssue.id) },
            onDismissError = vm::clearActionError,
            onMove = { target -> vm.setStatus(detailIssue.id, target, detailIssue.status) },
            onDismiss = {
                vm.clearActionError()
                selectedTicket = null
            },
        )
    }

    if (showCreate) {
        BeadsCreateSheet(
            creating = ui.creating,
            actionError = ui.actionError,
            onDismissError = vm::clearActionError,
            onCreate = { title, description, priority, type ->
                vm.createTicket(title, description, priority, type)
            },
            onDismiss = {
                vm.clearActionError()
                showCreate = false
            },
        )
    }
}

private fun folderLabel(directory: String?): String {
    if (directory.isNullOrBlank()) return "Server default"
    val trimmed = directory.trim().trimEnd('/')
    return trimmed.substringAfterLast('/').ifEmpty { trimmed }
}

private fun savedAgo(at: Long): String =
    android.text.format.DateUtils.getRelativeTimeSpanString(
        at,
        System.currentTimeMillis(),
        android.text.format.DateUtils.MINUTE_IN_MILLIS,
    ).toString()

private fun helperShort(state: HelperState): String = when (state) {
    HelperState.Idle -> "no server selected"
    HelperState.Checking -> "looking for the Mac helper"
    is HelperState.Absent -> "Mac helper not running"
    is HelperState.Unpaired -> "Mac helper not paired"
    is HelperState.Pairing -> "pairing the Mac helper"
    is HelperState.Connecting -> "connecting to the Mac helper"
    is HelperState.Failed -> "Mac helper unavailable: ${state.message}"
    is HelperState.Ready -> if ("beads" in state.info.features) "" else "restart the Mac helper for Beads support"
}

private fun helperBannerAction(
    state: HelperState,
    onSettings: () -> Unit,
    onRetry: () -> Unit,
): Pair<String?, (() -> Unit)?> = when (state) {
    is HelperState.Unpaired -> "Open Settings" to onSettings
    is HelperState.Absent, is HelperState.Failed -> "Retry" to onRetry
    is HelperState.Ready -> "Open Settings" to onSettings
    HelperState.Idle -> null to null
    HelperState.Checking, is HelperState.Pairing, is HelperState.Connecting -> null to null
}

/** Centers content in the available space, but lets long messages scroll instead of clipping. */
@Composable
private fun BeadsCentered(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val minHeight = maxHeight
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Box(
                    Modifier.fillMaxWidth().heightIn(min = minHeight),
                    contentAlignment = Alignment.Center,
                ) { content() }
            }
        }
    }
}

@Composable
private fun BeadsLoading(text: String) {
    Column(
        Modifier.fillMaxSize().padding(OcSpace.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BeadsLoadingInline(text)
    }
}

@Composable
private fun BeadsLoadingInline(text: String) {
    Column(
        Modifier.padding(OcSpace.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
        Spacer(Modifier.height(OcSpace.md))
        Text(text, fontSize = 13.sp, color = OcTheme.colors.textSecondary)
    }
}

@Composable
private fun BeadsHelperEmpty(
    state: HelperState,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
) {
    val c = OcTheme.colors
    when (state) {
        HelperState.Idle, HelperState.Checking, is HelperState.Connecting, is HelperState.Pairing ->
            BeadsLoadingInline(if (state is HelperState.Pairing) "Pairing the Mac helper…" else "Looking for the Mac helper…")
        is HelperState.Absent -> EmptyState(
            icon = Icons.Outlined.CloudOff,
            title = "Mac helper not running",
            body = "Nothing answered at ${state.url}. On the Mac run `cd helper && npm start`, then retry or pair in Settings.",
            action = "Retry",
            onAction = onRetry,
        )
        is HelperState.Unpaired -> EmptyState(
            icon = Icons.Outlined.LinkOff,
            title = "Pair the Mac helper",
            body = "Open Settings → Mac helper and pair this phone to load Beads tickets.",
            action = "Open Settings",
            onAction = onOpenSettings,
        )
        is HelperState.Failed -> EmptyState(
            icon = Icons.Outlined.CloudOff,
            title = "Mac helper unavailable",
            body = state.message,
            action = "Retry",
            onAction = onRetry,
            tint = c.red,
        )
        is HelperState.Ready -> EmptyState(
            icon = Icons.Outlined.ViewKanban,
            title = "Restart the Mac helper",
            body = "This helper version has no Beads support. Restart it on the Mac (cd helper && npm start); the app reconnects automatically.",
            action = "Open Settings",
            onAction = onOpenSettings,
        )
    }
}

@Composable
private fun KanbanBoard(
    columns: List<BeadsColumnItems>,
    board: BeadsBoard,
    onOpen: (BeadIssue) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = OcTheme.colors
    val wide = LocalShellInfo.current.wide
    val columnWidth = if (wide) 300.dp else 272.dp
    val scroll = rememberScrollState()
    Row(
        modifier.horizontalScroll(scroll).padding(start = OcSpace.list, end = OcSpace.list, top = OcSpace.xs),
        horizontalArrangement = Arrangement.spacedBy(OcSpace.sm),
    ) {
        for (col in columns) {
            val accent = beadsColumnColor(col.column)
            Column(
                Modifier
                    .width(columnWidth)
                    .fillMaxHeight()
                    .clip(Ui.cardShape)
                    .background(c.surface.copy(alpha = 0.55f))
                    .border(1.dp, c.borderSoft.copy(alpha = 0.75f), Ui.cardShape),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                    Spacer(Modifier.width(OcSpace.sm))
                    Text(
                        col.column.label,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        col.issues.size.toString(),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textSecondary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(c.surfaceVariant)
                            .padding(horizontal = OcSpace.sm, vertical = 2.dp),
                    )
                }
                if (col.issues.isEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().weight(1f).padding(OcSpace.lg),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Text("No tickets", fontSize = 12.sp, color = c.faint)
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(start = OcSpace.sm, end = OcSpace.sm, bottom = FabClearance),
                        verticalArrangement = Arrangement.spacedBy(OcSpace.sm),
                    ) {
                        items(col.issues, key = { it.id }) { issue ->
                            BeadCard(
                                issue = issue,
                                blockedBy = board.blockedBy[issue.id].orEmpty(),
                                onClick = { onOpen(issue) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BeadCard(
    issue: BeadIssue,
    blockedBy: List<String>,
    onClick: () -> Unit,
) {
    val c = OcTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .testTag(OcTags.beadCard(issue.id))
            .clip(Ui.cardShape)
            .background(c.surface)
            .border(1.dp, c.border, Ui.cardShape)
            .focusRing(Ui.cardShape)
            .clickable(role = Role.Button, onClickLabel = "Open ticket", onClick = onClick)
            .padding(OcSpace.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BeadsPriorityBadge(issue.priority)
            Spacer(Modifier.width(6.dp))
            Text(
                issue.id,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = c.faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                issue.type,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = c.textSecondary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            issue.title.ifBlank { "Untitled ticket" },
            fontSize = 14.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.textPrimary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (blockedBy.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Blocked by ${blockedBy.joinToString(", ")}",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Medium,
                color = c.orange,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (issue.labels.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                issue.labels.take(3).joinToString(" · ") { "#$it" },
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = OcSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(
                issue.assignee.ifBlank { "Unassigned" },
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (issue.commentCount > 0) {
                Text(
                    "${issue.commentCount} comments",
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = c.faint,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BeadsPriorityBadge(priority: Int?) {
    val color = beadsPriorityColor(priority)
    Text(
        beadsPriorityLabel(priority),
        fontSize = 10.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Bold,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(OcRadius.control))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun beadsPriorityColor(priority: Int?): Color {
    val c = OcTheme.colors
    return when (priority) {
        0 -> c.red
        1 -> c.orange
        2 -> c.link
        3 -> c.textSecondary
        else -> c.faint
    }
}

@Composable
private fun beadsColumnColor(column: BeadsColumn): Color {
    val c = OcTheme.colors
    return when (column) {
        BeadsColumn.OPEN -> c.link
        BeadsColumn.IN_PROGRESS -> c.orange
        BeadsColumn.BLOCKED -> c.red
        BeadsColumn.DEFERRED -> c.purple
        BeadsColumn.CLOSED -> c.green
    }
}

@Composable
private fun beadsStatusColor(status: String): Color {
    val c = OcTheme.colors
    return when (status) {
        "closed" -> c.green
        "deferred" -> c.purple
        "in_progress" -> c.orange
        "blocked" -> c.red
        else -> c.link
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun BeadsDetailSheet(
    issue: BeadIssue,
    board: BeadsBoard,
    comments: List<BeadComment>,
    commentsError: String?,
    detailLoaded: Boolean,
    detailLoading: Boolean,
    detailError: String?,
    editable: Boolean,
    busy: Boolean,
    actionError: String?,
    onRetryDetail: () -> Unit,
    onDismissError: () -> Unit,
    onMove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = OcTheme.colors
    val blockers = board.blockedBy[issue.id].orEmpty()
    val issueById = remember(board.issues) { board.issues.associateBy { it.id } }
    val dependents = remember(board, issue.id) { BeadsModel.dependentsOf(issue.id, board) }
    val now = remember(issue.id) { System.currentTimeMillis() }
    fun resolved(id: String): String {
        val linked = issueById[id] ?: return id
        return "$id · ${linked.title.ifBlank { "Untitled" }} · ${beadsStatusLabel(linked.status)}"
    }
    OcSheet(title = issue.id, onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BeadsPriorityBadge(issue.priority)
                StatusPill(beadsStatusLabel(issue.status), beadsStatusColor(issue.status), dot = true)
                StatusPill(
                    if (blockers.isNotEmpty() && issue.status == "open") "Blocked" else issue.type,
                    if (blockers.isNotEmpty() && issue.status == "open") c.red else c.textSecondary,
                    dot = false,
                )
            }
            Spacer(Modifier.height(OcSpace.sm))
            Text(
                issue.title.ifBlank { "Untitled ticket" },
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary,
            )
            if (BeadsModel.isOverdue(issue, now)) {
                BeadsNotice("Overdue · due ${shortStamp(issue.dueAt.orEmpty())}", c.red)
            }
            if (BeadsModel.isLeaseExpired(issue, now)) {
                val heartbeat = issue.heartbeatAt?.let { " · heartbeat ${shortStamp(it)}" }.orEmpty()
                BeadsNotice("Claim lease expired ${shortStamp(issue.leaseExpiresAt.orEmpty())}$heartbeat", c.orange)
            }
            if (detailLoading) {
                Row(Modifier.padding(top = OcSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(OcSpace.sm))
                    MutedLabel("Loading full details & comments…")
                }
            }
            if (detailError != null) {
                Spacer(Modifier.height(OcSpace.sm))
                Banner(
                    "Couldn't load full details: $detailError",
                    error = true,
                    actionLabel = "Retry",
                    onAction = onRetryDetail,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            BeadsSectionHeader("Status")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(OcSpace.sm),
                verticalArrangement = Arrangement.spacedBy(OcSpace.xs),
            ) {
                for (status in BeadsStatuses) {
                    val selected = issue.status == status.wire
                    BeadsStatusChip(
                        label = status.label,
                        color = beadsStatusColor(status.wire),
                        selected = selected,
                        enabled = editable && !busy,
                        testTag = OcTags.beadStatus(status.wire),
                        onClick = { onMove(status.wire) },
                    )
                }
            }
            if (!editable) {
                MutedLabel("Connect the Mac helper to move tickets.", Modifier.padding(top = OcSpace.xs))
            }
            if (busy) {
                Row(Modifier.padding(top = OcSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(OcSpace.sm))
                    MutedLabel("Updating ticket…")
                }
            }
            if (actionError != null) {
                Spacer(Modifier.height(OcSpace.sm))
                Banner(
                    actionError,
                    error = true,
                    onDismiss = onDismissError,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            BeadsSectionHeader("Details")
            BeadsMetaRow("Assignee", issue.assignee.ifBlank { "Unassigned" })
            if (issue.owner.isNotBlank()) BeadsMetaRow("Owner", issue.owner)
            if (issue.createdBy.isNotBlank()) BeadsMetaRow("Created by", issue.createdBy)
            if (issue.labels.isNotEmpty()) BeadsMetaRow("Labels", issue.labels.joinToString("  ") { "#$it" })
            if (issue.externalRef.isNotBlank()) BeadsMetaRow("External ref", issue.externalRef)
            if (issue.pinned) BeadsMetaRow("Pinned", "Yes")
            if (issue.parent.isNotBlank()) BeadsMetaRow("Parent", resolved(issue.parent))
            beadsEstimateLabel(issue.estimatedMinutes)?.let { BeadsMetaRow("Estimate", it) }
            issue.dueAt?.let {
                BeadsMetaRow(
                    "Due",
                    shortStamp(it),
                    valueColor = if (BeadsModel.isOverdue(issue, now)) c.red else c.textBody,
                )
            }
            issue.deferUntil?.let { BeadsMetaRow("Defer until", shortStamp(it)) }
            issue.startedAt?.let { BeadsMetaRow("Started", shortStamp(it)) }
            issue.closedAt?.let { BeadsMetaRow("Closed", shortStamp(it)) }
            issue.updatedAt?.let { BeadsMetaRow("Updated", shortStamp(it)) }
            issue.createdAt?.let { BeadsMetaRow("Created", shortStamp(it)) }
            BeadsMetaRow(
                "Links",
                "${issue.dependencyCount} dependencies · ${issue.dependentCount} dependent · ${issue.commentCount} comments",
            )
            if (issue.metadata.isNotEmpty()) {
                BeadsMetaRow(
                    "Metadata",
                    issue.metadata.toSortedMap().entries.joinToString("\n") { "${it.key}: ${it.value}" },
                )
            }
            if (issue.revision.isNotBlank()) BeadsMetaRow("Revision", issue.revision)

            BeadsSectionHeader("Description")
            if (issue.description.isBlank()) {
                MutedLabel("No description")
            } else {
                MarkdownText(issue.description, Modifier.fillMaxWidth(), bodySize = 14.sp)
            }
            if (issue.acceptanceCriteria.isNotBlank()) {
                BeadsSectionHeader("Acceptance criteria")
                MarkdownText(issue.acceptanceCriteria, Modifier.fillMaxWidth(), bodySize = 14.sp)
            }
            if (issue.design.isNotBlank()) {
                BeadsSectionHeader("Design")
                MarkdownText(issue.design, Modifier.fillMaxWidth(), bodySize = 14.sp)
            }

            if (blockers.isNotEmpty() || issue.dependencies.isNotEmpty() || dependents.isNotEmpty()) {
                BeadsSectionHeader("Relations")
                if (blockers.isNotEmpty()) {
                    BeadsMetaRow(
                        "Blocked by",
                        blockers.joinToString("\n") { resolved(it) },
                        valueColor = c.orange,
                    )
                }
                if (issue.dependencies.isNotEmpty()) {
                    BeadsMetaRow(
                        "Dependencies",
                        issue.dependencies.joinToString("\n") { dependencyLine(it, issueById) },
                    )
                }
                if (dependents.isNotEmpty()) {
                    BeadsMetaRow(
                        "Dependents",
                        dependents.joinToString("\n") {
                            "${it.id} · ${it.title.ifBlank { "Untitled" }} · ${beadsStatusLabel(it.status)}"
                        },
                    )
                }
            }

            if (issue.notes.isNotBlank()) {
                BeadsSectionHeader("Notes")
                Text(
                    issue.notes,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = c.textBody,
                )
            }

            BeadsSectionHeader(if (comments.isNotEmpty()) "Comments (${comments.size})" else "Comments")
            when {
                comments.isNotEmpty() -> comments.forEachIndexed { index, comment ->
                    if (index > 0) SheetDivider(Modifier.padding(vertical = OcSpace.sm))
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                comment.author.ifBlank { "Unknown" },
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            comment.createdAt?.takeIf { it.isNotBlank() }?.let {
                                Text(shortStamp(it), fontSize = 11.sp, color = c.faint)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(comment.text, fontSize = 13.sp, lineHeight = 19.sp, color = c.textBody)
                    }
                }
                commentsError != null -> MutedLabel("Couldn't load comments: $commentsError")
                detailLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(OcSpace.sm))
                    MutedLabel("Loading comments…")
                }
                detailError != null -> MutedLabel("Comments couldn't be loaded.")
                issue.commentCount > 0 && !detailLoaded ->
                    MutedLabel("${issue.commentCount} comments · connect the Mac helper to load them.")
                else -> MutedLabel("No comments")
            }
            Spacer(Modifier.height(OcSpace.md))
        }
    }
}

private fun dependencyLine(dependency: BeadDependency, issueById: Map<String, BeadIssue>): String {
    val linked = issueById[dependency.dependsOnId]
    val title = dependency.title.ifBlank { linked?.title.orEmpty() }
    val status = dependency.status.ifBlank { linked?.status.orEmpty() }
    return buildString {
        if (dependency.type.isNotBlank()) append(dependency.type).append(" · ")
        append(dependency.dependsOnId)
        if (title.isNotBlank()) append(" · ").append(title)
        if (status.isNotBlank()) append(" · ").append(beadsStatusLabel(status))
    }
}

@Composable
private fun BeadsSectionHeader(text: String) {
    Text(
        text,
        style = OcType.section(),
        color = OcTheme.colors.faint,
        modifier = Modifier.padding(top = OcSpace.lg, bottom = OcSpace.xs),
    )
}

@Composable
private fun BeadsNotice(text: String, color: Color) {
    val shape = Ui.cardShape
    Text(
        text,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Medium,
        color = color,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = OcSpace.xs)
            .clip(shape)
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.35f), shape)
            .padding(horizontal = OcSpace.md, vertical = OcSpace.sm),
    )
}

@Composable
private fun BeadsStatusChip(
    label: String,
    color: Color,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control)
    val bg = if (selected) color.copy(alpha = 0.16f) else c.surfaceVariant.copy(alpha = 0.55f)
    val border = if (selected) color else c.border
    Row(
        Modifier
            .testTag(testTag)
            .heightIn(min = OcSize.touch)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .focusRing(shape)
            .clickable(enabled = enabled && !selected, role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (enabled || selected) color else c.faint))
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (enabled || selected) c.textPrimary else c.faint,
            maxLines = 1,
        )
    }
}

@Composable
private fun BeadsMetaRow(label: String, value: String, valueColor: Color = OcTheme.colors.textBody) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = OcType.meta(),
            color = OcTheme.colors.faint,
            modifier = Modifier.width(92.dp),
        )
        Text(
            value,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = valueColor,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun shortStamp(iso: String): String =
    iso.replace("T", " ").removeSuffix("Z").take(16)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun BeadsCreateSheet(
    creating: Boolean,
    actionError: String?,
    onDismissError: () -> Unit,
    onCreate: (title: String, description: String, priority: Int, type: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var priority by remember { mutableIntStateOf(2) }
    var typeIndex by remember { mutableIntStateOf(0) }
    var attempted by remember { mutableStateOf(false) }
    OcSheet(title = "New ticket", onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                placeholder = { Text("What needs doing?") },
                singleLine = true,
                enabled = !creating,
                isError = attempted && title.isBlank(),
                supportingText = if (attempted && title.isBlank()) {
                    { Text("Enter a title") }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(OcSpace.sm))
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Description (optional)") },
                minLines = 2,
                maxLines = 5,
                enabled = !creating,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(OcSpace.md))
            Text("Priority", style = OcType.section(), color = OcTheme.colors.faint, modifier = Modifier.padding(bottom = OcSpace.xs))
            Segmented(
                labels = listOf("P0", "P1", "P2", "P3", "P4"),
                selected = priority,
                onSelect = { priority = it },
            )
            Spacer(Modifier.height(OcSpace.md))
            Text("Type", style = OcType.section(), color = OcTheme.colors.faint, modifier = Modifier.padding(bottom = OcSpace.xs))
            Segmented(
                labels = BeadsCreateTypes.map { it.replaceFirstChar { ch -> ch.uppercaseChar() } },
                selected = typeIndex,
                onSelect = { typeIndex = it },
            )
            if (actionError != null) {
                Spacer(Modifier.height(OcSpace.md))
                Banner(
                    actionError,
                    error = true,
                    onDismiss = onDismissError,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(OcSpace.lg))
            Button(
                onClick = {
                    attempted = true
                    if (title.isNotBlank()) {
                        onCreate(
                            title.trim(),
                            description.trim(),
                            priority,
                            BeadsCreateTypes.getOrElse(typeIndex) { "task" },
                        )
                    }
                },
                enabled = !creating,
                modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
            ) {
                if (creating) {
                    CircularProgressIndicator(
                        Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = OcTheme.colors.onAccent,
                    )
                    Spacer(Modifier.width(OcSpace.sm))
                    Text("Creating…")
                } else {
                    Text("Create ticket")
                }
            }
            Spacer(Modifier.height(OcSpace.sm))
        }
    }
}
