package dev.opencode.mobile.ui.diff

import androidx.compose.ui.text.withStyle
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import dev.opencode.mobile.ui.theme.OcTheme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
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
import dev.opencode.mobile.ui.common.DiffKind
import dev.opencode.mobile.ui.common.DiffLine
import dev.opencode.mobile.ui.common.DiffLines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

    /**
     * Follows `session.diff` only while the screen is visible. The diff sits in a long-lived
     * ViewModel (review pane), so without this it kept an SSE subscriber alive in the background.
     */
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
            _ui.value = _ui.value.copy(loading = true, error = null)
            try {
                val diffs = api.sessionDiff(sessionId, messageId = messageId, directory = projectDir())
                _ui.value = _ui.value.copy(diffs = diffs, loading = false, savedAt = null)
                val encoded = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(FileDiff.serializer()), diffs)
                if (encoded.length <= MAX_SAVED) cache.put(cacheKey, encoded)
            } catch (e: Exception) {
                val saved = cache.getEntry(cacheKey)?.let { entry ->
                    runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(FileDiff.serializer()), entry.json) }.getOrNull()?.let { it to entry.updatedAt }
                }
                _ui.value = if (saved != null) _ui.value.copy(diffs = saved.first, loading = false, savedAt = saved.second)
                else _ui.value.copy(loading = false, error = e.message ?: "Failed to load diff")
            }
        }
    }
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
) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    val servers by appVm.servers.collectAsState()
    val server = remember(servers, serverId) { servers.firstOrNull { it.id == serverId } }

    if (server == null) {
        Column(Modifier.fillMaxSize().padding(24.dp)) { Text("Server not found.", color = OcTheme.colors.textSecondary) }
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

    // Follow session.diff only while on screen; stop the subscription when the tab/app is hidden.
    LaunchedEffect(vm) { vm.setActive(true) }
    DisposableEffect(vm) { onDispose { vm.setActive(false) } }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.setActive(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.setActive(false) }

    if (embedded) {
        DiffBody(vm = vm, ui = ui, embedded = true, onOpenFile = onOpenFile, onAskAgent = onAskAgent, modifier = Modifier.fillMaxSize(), messageId = messageId)
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (messageId != null) "Changes · this message" else "Changes") },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh") }
                },
            )
        },
    ) { padding ->
        DiffBody(vm = vm, ui = ui, embedded = false, onOpenFile = onOpenFile, onAskAgent = onAskAgent, modifier = Modifier.fillMaxSize().padding(padding), messageId = messageId)
    }
}

@Composable
private fun DiffBody(
    vm: DiffViewModel,
    ui: DiffViewModel.UiState,
    embedded: Boolean,
    onOpenFile: ((path: String, line: Int?) -> Unit)?,
    onAskAgent: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
    messageId: String? = null,
) {
    Column(modifier) {
        if (embedded) {
            Row(
                Modifier.fillMaxWidth().background(OcTheme.colors.surface).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (ui.diffs.isEmpty()) "No changes" else "${ui.diffs.size} changed file${if (ui.diffs.size == 1) "" else "s"}",
                    fontSize = 12.sp,
                    color = OcTheme.colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { vm.refresh() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh changes", tint = OcTheme.colors.textSecondary, modifier = Modifier.size(18.dp))
                }
            }
            androidx.compose.material3.HorizontalDivider(color = OcTheme.colors.border)
        }
        ui.savedAt?.let { dev.opencode.mobile.ui.common.SavedCopyNote(it, onRetry = vm::refresh) }
        if (ui.error != null) {
            dev.opencode.mobile.ui.common.Banner(ui.error!!, error = true, onDismiss = {})
        }
        if (ui.loading && ui.diffs.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
        }
        if (!ui.loading && ui.diffs.isEmpty() && ui.error == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                dev.opencode.mobile.ui.common.EmptyState(
                    icon = androidx.compose.material.icons.Icons.Filled.Check,
                    title = if (messageId != null) "No changes from this message" else "No changes in this session",
                    body = "Files opencode edits show up here, line by line.",
                    tint = OcTheme.colors.green,
                )
            }
        }
        val scope = rememberCoroutineScope()
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            for (diff in ui.diffs) {
                stickyHeader(key = "header_${diff.file}") {
                    val firstChange = remember(diff.patch) { firstHunkNewLine(diff.patch) }
                    DiffHeader(
                        diff,
                        onOpen = onOpenFile?.let { open -> { open(diff.file, firstChange) } },
                        onAsk = onAskAgent?.let { ask ->
                            {
                                if (diff.patch.isNotBlank()) {
                                    ask(dev.opencode.mobile.ui.common.AgentPrompt.diff(diff.file, diff.patch))
                                } else {
                                    scope.launch {
                                        val body = withContext(Dispatchers.Default) {
                                            DiffLines.compute(diff.before, diff.after).joinToString("\n") { line ->
                                                when (line.kind) {
                                                    DiffKind.ADD -> "+${line.text}"
                                                    DiffKind.DEL -> "-${line.text}"
                                                    DiffKind.CONTEXT -> " ${line.text}"
                                                }
                                            }
                                        }
                                        ask(dev.opencode.mobile.ui.common.AgentPrompt.diff(diff.file, body))
                                    }
                                }
                            }
                        },
                    )
                }
                // One lazy item per file: only files scrolled into view compute their line diff,
                // off the main thread. Previously every file was diffed eagerly during composition.
                item(key = "lines_${diff.file}", contentType = "diff-lines") {
                    FileDiffLines(diff = diff, onOpenFile = onOpenFile)
                }
            }
        }
    }
}

private const val MAX_RENDERED_DIFF_LINES = 3000

@Composable
private fun FileDiffLines(diff: FileDiff, onOpenFile: ((String, Int?) -> Unit)?) {
    val lines by produceState<List<DiffLine>?>(initialValue = null, diff.patch, diff.before, diff.after) {
        value = withContext(Dispatchers.Default) {
            if (diff.patch.isNotBlank()) DiffLines.parsePatch(diff.patch)
            else DiffLines.compute(diff.before, diff.after)
        }
    }
    val rows = lines
    if (rows == null) {
        Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
        return
    }
    Column(Modifier.fillMaxWidth()) {
        val shown = if (rows.size > MAX_RENDERED_DIFF_LINES) rows.subList(0, MAX_RENDERED_DIFF_LINES) else rows
        for (line in shown) {
            Box(
                if (onOpenFile != null && line.kind != DiffKind.DEL) Modifier.clickable { onOpenFile(diff.file, line.newNo) } else Modifier,
            ) { DiffRow(line.kind, line.oldNo, line.newNo, line.text) }
        }
        if (rows.size > shown.size) {
            Text(
                "… ${rows.size - shown.size} more lines — open the file to see them",
                fontSize = 12.sp,
                color = OcTheme.colors.textSecondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

private fun firstHunkNewLine(patch: String): Int? {
    if (patch.isBlank()) return null
    val match = Regex("^@@ -\\d+(?:,\\d+)? \\+(\\d+)", RegexOption.MULTILINE).find(patch) ?: return null
    return match.groupValues.getOrNull(1)?.toIntOrNull()
}

@Composable
private fun DiffHeader(diff: FileDiff, onOpen: (() -> Unit)? = null, onAsk: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(OcTheme.colors.surface)
            .then(if (onOpen != null) Modifier.clickable(onClickLabel = "Open in editor", onClick = onOpen) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // "src/app/" muted, "index.tsx" bright: the file name is what you scan for.
        val dir = diff.file.substringBeforeLast('/', "")
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                if (dir.isNotEmpty()) withStyle(androidx.compose.ui.text.SpanStyle(color = OcTheme.colors.textSecondary)) { append("$dir/") }
                withStyle(androidx.compose.ui.text.SpanStyle(color = OcTheme.colors.textPrimary, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)) { append(diff.file.substringAfterLast('/')) }
            },
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.StartEllipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text("+${diff.additions}", color = OcTheme.colors.green, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
        Text("−${diff.deletions}", color = OcTheme.colors.red, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        if (onAsk != null) IconButton(onClick = onAsk, modifier = Modifier.size(36.dp)) {
            Icon(
                androidx.compose.material.icons.Icons.AutoMirrored.Outlined.Chat,
                contentDescription = "Ask agent about this file's changes",
                tint = OcTheme.colors.textSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
        if (onOpen != null) Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Open in editor", tint = OcTheme.colors.textSecondary, modifier = Modifier.padding(start = 4.dp).size(18.dp))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(OcTheme.colors.border))
}

@Composable
private fun DiffRow(kind: DiffKind, oldNo: Int?, newNo: Int?, text: String) {
    val bg = when (kind) {
        DiffKind.ADD -> OcTheme.colors.greenBg
        DiffKind.DEL -> OcTheme.colors.redBg
        DiffKind.CONTEXT -> androidx.compose.ui.graphics.Color.Transparent
    }
    val fg = when (kind) {
        DiffKind.ADD -> OcTheme.colors.green
        DiffKind.DEL -> OcTheme.colors.red
        DiffKind.CONTEXT -> MaterialTheme.colorScheme.onSurface
    }
    Row(Modifier.fillMaxWidth().background(bg)) {
        Text(
            (oldNo?.toString() ?: "").padStart(4),
            color = OcTheme.colors.textSecondary.copy(alpha = 0.6f),
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(44.dp).padding(vertical = 1.dp),
        )
        Text(
            (newNo?.toString() ?: "").padStart(4),
            color = OcTheme.colors.textSecondary.copy(alpha = 0.6f),
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(44.dp).padding(vertical = 1.dp),
        )
        Text(
            when (kind) {
                DiffKind.ADD -> "+"
                DiffKind.DEL -> "-"
                DiffKind.CONTEXT -> " "
            },
            color = fg,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(14.dp).padding(vertical = 1.dp),
        )
        Text(
            text.ifEmpty { " " },
            color = fg,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            lineHeight = 16.sp,
            modifier = Modifier.padding(vertical = 1.dp),
        )
    }
}