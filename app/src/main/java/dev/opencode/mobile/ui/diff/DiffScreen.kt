package dev.opencode.mobile.ui.diff

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.FileDiff
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.AgentPrompt
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.DiffKind
import dev.opencode.mobile.ui.common.DiffLine
import dev.opencode.mobile.ui.common.DiffLines
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.SavedCopyNote
import dev.opencode.mobile.ui.common.Segmented
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.theme.OcBreakpoints
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull

private const val MAX_SAVED = 1_500_000

class DiffViewModel(
    private val app: OpenCodeApp,
    private val server: ServerConfig,
    private val sessionId: String,
    private val messageId: String?,
    private val projectDir: () -> String?,
) : ViewModel() {

    data class UiState(
        val diffs: List<FileDiff> = emptyList(),
        val loading: Boolean = true,
        val error: String? = null,
        /** Set when showing the copy saved on the phone (the server didn't answer). */
        val savedAt: Long? = null,
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private val api = app.repository.apiFor(server)
    private val cache = app.cacheStore
    private val cacheKey = "diff:${server.id}:$sessionId:${messageId.orEmpty()}"
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    private var refreshJob: kotlinx.coroutines.Job? = null
    private var eventsJob: kotlinx.coroutines.Job? = null

    init {
        refresh()
        startEvents()
    }

    /** Follows `session.diff` only while the screen is visible. */
    fun setActive(active: Boolean) {
        if (active) {
            if (eventsJob == null) {
                startEvents()
                refresh()
            }
        } else {
            eventsJob?.cancel()
            eventsJob = null
        }
    }

    private fun startEvents() {
        if (eventsJob != null) return
        eventsJob = viewModelScope.launch {
            app.repository.events(server, projectDir()).collect { event ->
                if (event.type != "session.diff") return@collect
                val id = ((event.data as? kotlinx.serialization.json.JsonObject)
                    ?.get("sessionID") as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                if (!id.isNullOrEmpty() && id != sessionId) return@collect
                refreshJob?.cancel()
                refreshJob = viewModelScope.launch {
                    kotlinx.coroutines.delay(500)
                    refresh()
                }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            // Keep the current rows on screen for an event-driven refresh; only a first load blocks.
            _ui.update { it.copy(loading = it.diffs.isEmpty(), error = null) }
            try {
                val diffs = api.sessionDiff(sessionId, messageId = messageId, directory = projectDir())
                _ui.update { it.copy(diffs = diffs, loading = false, savedAt = null, error = null) }
                val encoded = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(FileDiff.serializer()), diffs)
                if (encoded.length <= MAX_SAVED) cache.put(cacheKey, encoded)
            } catch (e: Exception) {
                val saved = cache.getEntry(cacheKey)?.let { entry ->
                    runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(FileDiff.serializer()), entry.json) }
                        .getOrNull()?.let { it to entry.updatedAt }
                }
                _ui.update {
                    if (saved != null) it.copy(diffs = saved.first, loading = false, savedAt = saved.second, error = null)
                    else it.copy(loading = false, error = e.message ?: "Failed to load diff")
                }
            }
        }
    }

    fun dismissError() = _ui.update { it.copy(error = null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiffScreen(
    appVm: AppViewModel,
    serverId: String,
    sessionId: String,
    messageId: String?,
    onBack: () -> Unit,
    onOpenFile: ((path: String, line: Int?) -> Unit)? = null,
    /** Rendered inside the wide review pane: no app bar or scaffolding of its own. */
    embedded: Boolean = false,
    /** "Ask agent" for one file's changes (a prefilled prompt with the file's patch). */
    onAskAgent: ((String) -> Unit)? = null,
    /** Open on this file's diff (file viewer / Git entry points). */
    initialPath: String? = null,
) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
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

    val vm: DiffViewModel = viewModel(
        key = "diff_${serverId}_${sessionId}_${messageId ?: "all"}",
        factory = viewModelFactory {
            initializer {
                DiffViewModel(app, server, sessionId, messageId, projectDir = { appVm.currentDirectory.value })
            }
        },
    )
    val ui by vm.ui.collectAsState()
    var tab by rememberSaveable(serverId, sessionId, messageId) { mutableIntStateOf(0) }

    // Follow session.diff only while on screen; stop the subscription when the tab/app is hidden.
    LaunchedEffect(vm) { vm.setActive(true) }
    DisposableEffect(vm) { onDispose { vm.setActive(false) } }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.setActive(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.setActive(false) }

    if (embedded) {
        DiffBody(
            appVm = appVm,
            server = server,
            sessionId = sessionId,
            messageId = messageId,
            vm = vm,
            ui = ui,
            embedded = true,
            tab = 0,
            onTabChange = {},
            initialPath = initialPath,
            onOpenFile = onOpenFile,
            onAskAgent = onAskAgent,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    val counts = remember(ui.diffs) { DiffModel.summary(ui.diffs) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            when {
                                tab == 1 -> "Git"
                                messageId != null -> "This message"
                                else -> "Changes"
                            },
                            style = OcType.appBarTitle(),
                            maxLines = 1,
                        )
                        Text(
                            when {
                                tab == 1 -> "Working tree · nothing is pushed"
                                counts.files == 0 -> "Session changes"
                                counts.hasStats -> "${counts.files} file${if (counts.files == 1) "" else "s"} · +${counts.additions} −${counts.deletions}"
                                else -> "${counts.files} changed file${if (counts.files == 1) "" else "s"}"
                            },
                            style = OcType.meta(),
                            color = OcTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                navigationIcon = {
                    OcIconButton(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", onClick = onBack)
                },
                actions = {
                    if (tab == 0) {
                        OcIconButton(Icons.Filled.Refresh, contentDescription = "Refresh changes", onClick = vm::refresh)
                    }
                },
            )
        },
    ) { padding ->
        DiffBody(
            appVm = appVm,
            server = server,
            sessionId = sessionId,
            messageId = messageId,
            vm = vm,
            ui = ui,
            embedded = false,
            tab = tab,
            onTabChange = { tab = it },
            initialPath = initialPath,
            onOpenFile = onOpenFile,
            onAskAgent = onAskAgent,
            modifier = Modifier.fillMaxSize().padding(padding),
        )
    }
}

@Composable
private fun DiffBody(
    appVm: AppViewModel,
    server: ServerConfig,
    sessionId: String,
    messageId: String?,
    vm: DiffViewModel,
    ui: DiffViewModel.UiState,
    embedded: Boolean,
    tab: Int,
    onTabChange: (Int) -> Unit,
    initialPath: String?,
    onOpenFile: ((String, Int?) -> Unit)?,
    onAskAgent: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val c = OcTheme.colors
    var selectedPath by rememberSaveable(server.id, sessionId, messageId) { mutableStateOf(initialPath) }
    var missingDismissed by rememberSaveable(server.id, sessionId, messageId) { mutableStateOf(false) }
    val missingInitial = initialPath != null && !missingDismissed && !ui.loading && ui.diffs.none { it.file == initialPath }
    val openGit = !embedded && messageId == null

    Column(modifier.background(c.bg)) {
        if (openGit) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = OcSpace.list, vertical = OcSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Segmented(
                    labels = listOf("Changes", "Git"),
                    selected = tab,
                    onSelect = onTabChange,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (tab == 0) "Session diff" else "Working tree",
                    style = OcType.meta(),
                    color = c.textSecondary,
                    maxLines = 1,
                )
            }
            HorizontalDivider(color = c.border)
        }

        if (openGit && tab == 1) {
            GitPane(
                appVm = appVm,
                server = server,
                onOpenFile = onOpenFile,
                onAskAgent = onAskAgent,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            return@Column
        }

        Column(Modifier.weight(1f).fillMaxWidth()) {
            ui.savedAt?.let {
                SavedCopyNote(it, onRetry = vm::refresh, modifier = Modifier.padding(horizontal = OcSpace.list, vertical = OcSpace.xs))
            }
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
            if (missingInitial) {
                Banner(
                    text = "No session changes for $initialPath.",
                    error = false,
                    onDismiss = { missingDismissed = true },
                    modifier = Modifier.padding(horizontal = OcSpace.list, vertical = OcSpace.xs),
                )
            }
            when {
                ui.loading && ui.diffs.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.height(OcSpace.sm))
                        Text("Loading changes…", style = OcType.meta(), color = c.textSecondary)
                    }
                }
                ui.diffs.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Filled.Check,
                        title = if (ui.error != null) "Couldn't load changes" else if (messageId != null) "No changes from this message" else "No changes in this session",
                        body = if (ui.error != null) "The server didn't answer and there's no saved copy for this diff."
                        else "Files opencode edits show up here, line by line.",
                        action = if (ui.error != null) "Retry" else null,
                        onAction = if (ui.error != null) vm::refresh else null,
                        tint = if (ui.error != null) c.errorText else c.green,
                    )
                }
                else -> DiffBrowser(
                    diffs = ui.diffs,
                    messageMode = messageId != null,
                    embedded = embedded,
                    selectedPath = selectedPath,
                    onSelect = { selectedPath = it },
                    onRefresh = vm::refresh,
                    onOpenFile = onOpenFile,
                    onAskAgent = onAskAgent,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun DiffBrowser(
    diffs: List<FileDiff>,
    messageMode: Boolean,
    embedded: Boolean,
    selectedPath: String?,
    onSelect: (String?) -> Unit,
    onRefresh: () -> Unit,
    onOpenFile: ((String, Int?) -> Unit)?,
    onAskAgent: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val counts = remember(diffs) { DiffModel.summary(diffs) }
    BoxWithConstraints(modifier) {
        val twoPane = !embedded && maxWidth >= OcBreakpoints.WIDE.dp
        val selected = diffs.firstOrNull { it.file == selectedPath }

        LaunchedEffect(diffs, selectedPath) {
            if (selectedPath != null && selected == null) onSelect(null)
        }
        if (twoPane) {
            LaunchedEffect(diffs) {
                if (selectedPath == null) onSelect(diffs.firstOrNull()?.file)
            }
            Row(Modifier.fillMaxSize()) {
                DiffFileList(
                    diffs = diffs,
                    counts = counts,
                    embedded = false,
                    selectedPath = selectedPath,
                    onSelect = { onSelect(it) },
                    onRefresh = onRefresh,
                    modifier = Modifier.widthIn(min = 280.dp, max = 380.dp).width(320.dp).fillMaxHeight(),
                )
                VerticalDivider(color = OcTheme.colors.border)
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (selected != null) {
                        DiffFileDetail(
                            diff = selected,
                            messageMode = messageMode,
                            showBack = false,
                            embedded = false,
                            onBack = { onSelect(null) },
                            onRefresh = onRefresh,
                            onOpenFile = onOpenFile,
                            onAskAgent = onAskAgent,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Pick a changed file", color = OcTheme.colors.textSecondary)
                        }
                    }
                }
            }
        } else if (selected != null) {
            DiffFileDetail(
                diff = selected,
                messageMode = messageMode,
                showBack = true,
                embedded = embedded,
                onBack = { onSelect(null) },
                onRefresh = onRefresh,
                onOpenFile = onOpenFile,
                onAskAgent = onAskAgent,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            DiffFileList(
                diffs = diffs,
                counts = counts,
                embedded = embedded,
                selectedPath = selectedPath,
                onSelect = { onSelect(it) },
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun DiffFileList(
    diffs: List<FileDiff>,
    counts: DiffCounts,
    embedded: Boolean,
    selectedPath: String?,
    onSelect: (String) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = OcTheme.colors
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = OcSpace.lg)) {
        if (embedded) {
            item(key = "summary") {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = OcSize.touch).padding(start = OcSpace.md, end = OcSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${counts.files} changed file${if (counts.files == 1) "" else "s"}",
                        style = OcType.meta(),
                        fontWeight = FontWeight.SemiBold,
                        color = c.textSecondary,
                    )
                    if (counts.hasStats) {
                        Spacer(Modifier.width(OcSpace.sm))
                        DiffStats(counts.additions, counts.deletions)
                    }
                    Spacer(Modifier.weight(1f))
                    OcIconButton(Icons.Filled.Refresh, contentDescription = "Refresh changes", onClick = onRefresh)
                }
                HorizontalDivider(color = c.border)
            }
        }
        items(diffs, key = { it.file }) { diff ->
            DiffFileRow(
                diff = diff,
                selected = diff.file == selectedPath,
                onClick = { onSelect(diff.file) },
            )
            HorizontalDivider(color = c.border.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun DiffFileRow(diff: FileDiff, selected: Boolean, onClick: () -> Unit) {
    val c = OcTheme.colors
    val meta = remember(diff.patch, diff.before, diff.after) { DiffModel.meta(diff) }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (selected) Modifier.background(c.accentSoft) else Modifier)
            .heightIn(min = 60.dp)
            .focusRing()
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Open file diff", onClick = onClick)
            .padding(horizontal = OcSpace.md, vertical = OcSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DiffStatusBadge(meta.status)
        Spacer(Modifier.width(OcSpace.sm))
        Column(Modifier.weight(1f)) {
            if (meta.oldPath != null) {
                Text(
                    meta.oldPath,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = c.faint,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
            DiffPathText(diff.file)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    meta.status.label,
                    style = OcType.meta(),
                    color = statusColor(meta.status),
                    maxLines = 1,
                )
            }
        }
        if (diff.additions > 0 || diff.deletions > 0) {
            DiffStats(diff.additions, diff.deletions)
        }
        Spacer(Modifier.width(OcSpace.xxs))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = c.faint,
            modifier = Modifier.size(OcSize.iconSmall),
        )
    }
}

@Composable
private fun DiffFileDetail(
    diff: FileDiff,
    messageMode: Boolean,
    showBack: Boolean,
    embedded: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenFile: ((String, Int?) -> Unit)?,
    onAskAgent: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val c = OcTheme.colors
    val computation by produceState<DiffComputation?>(initialValue = null, diff.file, diff.patch, diff.before, diff.after) {
        value = withContext(Dispatchers.Default) { DiffModel.lines(diff) }
    }
    val meta = remember(diff.patch, diff.before, diff.after) { DiffModel.meta(diff) }
    val computed = computation
    val patch = remember(diff, computed) {
        if (computed == null) "" else DiffModel.unifiedPatch(diff, computed.lines)
    }
    val firstLine = remember(computed) {
        computed?.lines?.firstOrNull { it.kind == DiffKind.ADD }?.newNo
            ?: computed?.lines?.firstOrNull()?.newNo
    }

    Column(modifier) {
        if (showBack) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = OcSize.touch).padding(horizontal = OcSpace.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack, modifier = Modifier.heightIn(min = OcSize.touch)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(OcSize.iconSmall))
                    Spacer(Modifier.width(OcSpace.xs))
                    Text(if (embedded) "Changes" else "All files", fontSize = 13.sp)
                }
                Spacer(Modifier.weight(1f))
                if (embedded) {
                    OcIconButton(Icons.Filled.Refresh, contentDescription = "Refresh changes", onClick = onRefresh)
                }
            }
            HorizontalDivider(color = c.border)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = OcSpace.md, vertical = OcSpace.sm)) {
            if (meta.oldPath != null) {
                Text(
                    meta.oldPath,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = c.faint,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
            DiffPathText(diff.file, fontSize = 14.sp, weight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(meta.status.label, style = OcType.meta(), color = statusColor(meta.status))
                val adds = computed?.additions ?: diff.additions
                val dels = computed?.deletions ?: diff.deletions
                if (adds > 0 || dels > 0) {
                    Spacer(Modifier.width(OcSpace.sm))
                    DiffStats(adds, dels)
                }
                if (messageMode) {
                    Spacer(Modifier.width(OcSpace.sm))
                    Text("this message", style = OcType.meta(), color = c.faint)
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onAskAgent != null) {
                    TextButton(
                        enabled = computed != null && patch.isNotBlank(),
                        onClick = { onAskAgent(AgentPrompt.diff(diff.file, patch)) },
                        modifier = Modifier.heightIn(min = OcSize.touch),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, modifier = Modifier.size(OcSize.iconSmall))
                        Spacer(Modifier.width(OcSpace.xs))
                        Text("Ask agent", fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.weight(1f))
                if (onOpenFile != null) {
                    TextButton(
                        enabled = computed != null,
                        onClick = { onOpenFile(diff.file, firstLine) },
                        modifier = Modifier.heightIn(min = OcSize.touch),
                    ) { Text("Open file", fontSize = 13.sp) }
                }
            }
        }
        HorizontalDivider(color = c.border)
        when {
            computed == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
            computed.lines.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(
                    icon = Icons.Filled.Check,
                    title = when {
                        computed.tooLarge -> "Diff too large"
                        meta.status == DiffFileStatus.BINARY -> "Binary file"
                        else -> "No text changes"
                    },
                    body = when {
                        computed.tooLarge -> "This file has more than ${DiffModel.MAX_LINES} lines. Open it to review the change."
                        meta.status == DiffFileStatus.BINARY -> "This file can't be shown as a line diff."
                        else -> "The file's contents are unchanged."
                    },
                    tint = c.textSecondary,
                )
            }
            else -> DiffLinesView(lines = computed.lines, modifier = Modifier.weight(1f))
        }
        if (computed?.truncated == true && computed?.tooLarge != true) {
            Text(
                "Showing the first ${DiffModel.MAX_LINES} lines. Open the file to see the rest.",
                fontSize = 12.sp,
                color = c.warning,
                modifier = Modifier.fillMaxWidth().background(c.surface).padding(horizontal = OcSpace.md, vertical = OcSpace.sm),
            )
        }
    }
}

/** The virtualized line view; also used by the Git sheet's discard preview. */
@Composable
internal fun DiffLinesView(
    lines: List<DiffLine>,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
) {
    val c = OcTheme.colors
    val rows = remember(lines) { DiffModel.collapse(lines) }
    var expanded by remember(lines) { mutableStateOf(emptySet<Int>()) }
    val shown = remember(rows, expanded, lines) {
        if (expanded.isEmpty()) rows
        else rows.flatMap { row ->
            if (row is DiffRow.Gap && row.gapKey in expanded) {
                (row.gapKey until row.gapKey + row.hidden).map { index -> DiffRow.Line(lines[index], "l:$index") }
            } else {
                listOf(row)
            }
        }
    }
    val maxLine = remember(lines) {
        lines.maxOfOrNull { maxOf(it.oldNo ?: 0, it.newNo ?: 0) } ?: 0
    }
    val numberWidth = remember(maxLine) {
        val digits = maxLine.toString().length.coerceAtLeast(3)
        (digits * 8 + 8).coerceIn(36, 56).dp
    }
    LazyColumn(state = state, modifier = modifier.fillMaxSize()) {
        items(shown, key = { it.key }) { row ->
            when (row) {
                is DiffRow.Line -> DiffRowView(row.line, numberWidth)
                is DiffRow.Gap -> Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = OcSize.touch)
                        .background(c.surfaceVariant.copy(alpha = 0.45f))
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Show unchanged lines") {
                            expanded = expanded + row.gapKey
                        }
                        .padding(horizontal = OcSpace.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("⋯", color = c.faint, fontSize = 14.sp)
                    Spacer(Modifier.width(OcSpace.sm))
                    Text(
                        "${row.hidden} unchanged line${if (row.hidden == 1) "" else "s"}",
                        style = OcType.meta(),
                        color = c.textSecondary,
                    )
                    Spacer(Modifier.weight(1f))
                    Text("Show", style = OcType.meta(), color = c.link)
                    Icon(Icons.Filled.ExpandMore, contentDescription = null, tint = c.link, modifier = Modifier.size(OcSize.iconSmall))
                }
            }
        }
    }
}

@Composable
private fun DiffRowView(line: DiffLine, numberWidth: androidx.compose.ui.unit.Dp) {
    val c = OcTheme.colors
    val bg = when (line.kind) {
        DiffKind.ADD -> c.greenBg
        DiffKind.DEL -> c.redBg
        DiffKind.CONTEXT -> Color.Transparent
    }
    val fg = when (line.kind) {
        DiffKind.ADD -> c.green
        DiffKind.DEL -> c.red
        DiffKind.CONTEXT -> c.textBody
    }
    Row(Modifier.fillMaxWidth().background(bg)) {
        Text(
            (line.oldNo?.toString() ?: "").padStart(4),
            color = c.lineNumber.copy(alpha = 0.65f),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            modifier = Modifier.width(numberWidth).padding(vertical = 2.dp),
        )
        Text(
            (line.newNo?.toString() ?: "").padStart(4),
            color = c.lineNumber.copy(alpha = 0.65f),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            modifier = Modifier.width(numberWidth).padding(vertical = 2.dp),
        )
        Text(
            when (line.kind) {
                DiffKind.ADD -> "+"
                DiffKind.DEL -> "-"
                DiffKind.CONTEXT -> " "
            },
            color = fg,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(14.dp).padding(vertical = 2.dp),
        )
        Text(
            line.text.ifEmpty { " " },
            color = fg,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f).padding(end = OcSpace.sm, top = 2.dp, bottom = 2.dp),
        )
    }
}

@Composable
private fun DiffPathText(path: String, fontSize: androidx.compose.ui.unit.TextUnit = 13.sp, weight: FontWeight = FontWeight.SemiBold) {
    val c = OcTheme.colors
    val dir = path.substringBeforeLast('/', "")
    Text(
        buildAnnotatedString {
            if (dir.isNotEmpty()) withStyle(SpanStyle(color = c.textSecondary, fontWeight = FontWeight.Normal)) { append("$dir/") }
            withStyle(SpanStyle(color = c.textPrimary, fontWeight = weight)) { append(path.substringAfterLast('/')) }
        },
        fontSize = fontSize,
        fontFamily = FontFamily.Monospace,
        maxLines = 1,
        overflow = TextOverflow.StartEllipsis,
    )
}

@Composable
private fun DiffStatusBadge(status: DiffFileStatus) {
    val color = statusColor(status)
    Box(
        Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(OcRadius.control - 2.dp))
            .background(color.copy(alpha = 0.16f))
            .clearAndSetSemantics { contentDescription = status.label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            when (status) {
                DiffFileStatus.ADDED -> "A"
                DiffFileStatus.DELETED -> "D"
                DiffFileStatus.RENAMED -> "R"
                DiffFileStatus.BINARY -> "B"
                DiffFileStatus.MODIFIED -> "M"
            },
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = color,
        )
    }
}

@Composable
private fun statusColor(status: DiffFileStatus): Color = when (status) {
    DiffFileStatus.ADDED -> OcTheme.colors.green
    DiffFileStatus.DELETED -> OcTheme.colors.red
    DiffFileStatus.RENAMED -> OcTheme.colors.purple
    DiffFileStatus.BINARY -> OcTheme.colors.orange
    DiffFileStatus.MODIFIED -> OcTheme.colors.orange
}
