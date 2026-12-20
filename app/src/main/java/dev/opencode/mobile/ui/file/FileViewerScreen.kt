package dev.opencode.mobile.ui.file

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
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
import dev.opencode.mobile.data.model.FileContent
import dev.opencode.mobile.data.net.FileTransfer
import dev.opencode.mobile.data.net.FileWriter
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.download.FileDownloadLogic
import dev.opencode.mobile.download.FileDownloadState
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.CodeHighlighter
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.FontScale
import dev.opencode.mobile.ui.common.MarkdownPreview
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.SavedCopyNote
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.common.languageForPath
import dev.opencode.mobile.ui.common.loadProjectImage
import dev.opencode.mobile.ui.common.shareText
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.max

class FileViewModel(
    app: OpenCodeApp,
    private val server: ServerConfig,
    private val path: String,
    private val projectDir: () -> String?,
) : ViewModel() {

    data class UiState(
        val content: FileContent? = null,
        val loading: Boolean = true,
        val error: String? = null,
        /** Set when showing the copy saved on the phone (the server didn't answer). */
        val savedAt: Long? = null,
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private val api = app.repository.apiFor(server)
    private val cache = app.cacheStore
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private fun cacheKey() = "file:${server.id}:${projectDir().orEmpty()}:$path"

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(loading = true, error = null)
            if (PreviewPolicy.kindFor(path) == PreviewKind.IMAGE) {
                // ImagePreview reads the bytes once itself; /file/content would load them a second time.
                _ui.value = UiState(
                    content = FileContent(type = "binary", mimeType = previewMimeType(path)),
                    loading = false,
                )
                return@launch
            }
            try {
                val content = api.fileContent(path, projectDir())
                _ui.value = _ui.value.copy(content = content, loading = false, savedAt = null)
                // Keep text files (up to ~400 KB) readable offline.
                if (content.type != "binary" && content.content.length <= 400_000) {
                    cache.put(cacheKey(), json.encodeToString(FileContent.serializer(), content))
                }
            } catch (e: Exception) {
                val saved = cache.getEntry(cacheKey())?.let { entry ->
                    runCatching { json.decodeFromString(FileContent.serializer(), entry.json) }.getOrNull()?.let { it to entry.updatedAt }
                }
                _ui.value = if (saved != null) {
                    _ui.value.copy(content = saved.first, loading = false, savedAt = saved.second, error = null)
                } else {
                    _ui.value.copy(loading = false, error = e.message ?: "Failed to read file")
                }
            }
        }
    }
}

/**
 * Read-only viewer: syntax-highlighted text with a line target, a device-wide text size control,
 * and previews for Markdown, sandboxed HTML and raster images. Preview state is remembered per path.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileViewerScreen(
    appVm: AppViewModel,
    serverId: String,
    path: String,
    line: Int?,
    onBack: () -> Unit,
    /** Inside the wide review pane: no app bar, the pane supplies its own header. */
    embedded: Boolean = false,
    /** Optional entry point to this file's Git working-tree diff. */
    onViewChanges: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    val servers by appVm.servers.collectAsState()
    val server = remember(servers, serverId) { servers.firstOrNull { it.id == serverId } }

    if (server == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(Icons.Filled.ErrorOutline, "Server not found", body = "It may have been removed.", action = "Back", onAction = onBack)
        }
        return
    }

    val vm: FileViewModel = viewModel(
        key = "file_${serverId}_$path",
        factory = viewModelFactory {
            initializer { FileViewModel(app, server, path, projectDir = { appVm.currentDirectory.value }) }
        },
    )
    val ui by vm.ui.collectAsState()
    val scope = rememberCoroutineScope()
    val writer = remember(server) { FileWriter(server, app.repository.apiFor(server)) }
    val projectImageLoader: suspend (String) -> Bitmap? = remember(writer, appVm) {
        { imagePath -> loadProjectImage(writer, imagePath, appVm.currentDirectory.value) }
    }
    val currentDirectory by appVm.currentDirectory.collectAsState()
    val downloadKey = remember(server.id, currentDirectory, path) {
        FileDownloadLogic.key(server.id, currentDirectory, path)
    }
    val downloadStates by app.fileDownloads.states.collectAsState()
    val download = downloadStates[downloadKey]
    val downloading = download is FileDownloadState.Running
    val previewKind = remember(path) { PreviewPolicy.kindFor(path) }
    val isMarkdown = previewKind == PreviewKind.MARKDOWN
    val isHtml = previewKind == PreviewKind.HTML
    val isImage = previewKind == PreviewKind.IMAGE
    var preview by rememberSaveable(path) { mutableStateOf(isImage) }
    var previewFullscreen by rememberSaveable(path) { mutableStateOf(false) }
    val fontSp by app.serverStore.editorFontSize.collectAsState(initial = FontScale.DEFAULT_EDITOR)
    val rootView = LocalView.current
    DisposableEffect(previewFullscreen) {
        val window = (context as? android.app.Activity)?.window
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, rootView) }
        if (previewFullscreen) {
            controller?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
    BackHandler(enabled = previewFullscreen) { previewFullscreen = false }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { target ->
        if (target == null) return@rememberLauncherForActivityResult
        app.fileDownloads.start(
            key = downloadKey,
            server = server,
            path = path,
            directory = currentDirectory ?: appVm.currentDirectory.value,
            target = target,
            fileName = FileDownloadLogic.fileName(path),
        )
    }
    fun changeFont(delta: Float) {
        scope.launch { app.serverStore.setEditorFontSize(FontScale.clamp(fontSp + delta)) }
    }

    Scaffold(
        contentWindowInsets = if (embedded || previewFullscreen) androidx.compose.foundation.layout.WindowInsets(0) else androidx.compose.material3.ScaffoldDefaults.contentWindowInsets,
        topBar = {
            if (!embedded && !previewFullscreen) {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                path.substringAfterLast('/'),
                                style = MaterialTheme.typography.titleMedium,
                                color = OcTheme.colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val dir = path.substringBeforeLast('/', "")
                            if (dir.isNotEmpty()) {
                                Text(
                                    dir,
                                    fontSize = 11.sp,
                                    color = OcTheme.colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.StartEllipsis,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    },
                    actions = {
                        if (onViewChanges != null) {
                            OcIconButton(
                                Icons.Filled.Difference,
                                contentDescription = "View changes",
                                onClick = { onViewChanges(path) },
                            )
                        }
                        val running = download as? FileDownloadState.Running
                        if (running != null) {
                            Box(
                                Modifier.size(OcSize.touch),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (running.total > 0) {
                                    CircularProgressIndicator(
                                        progress = { FileDownloadLogic.fraction(running.bytes, running.total) },
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                }
                            }
                        } else {
                            OcIconButton(
                                Icons.Filled.Download,
                                contentDescription = "Save to Downloads",
                                enabled = !downloading,
                                onClick = { saveLauncher.launch(FileDownloadLogic.fileName(path)) },
                            )
                        }
                        val text = ui.content?.takeIf { it.type != "binary" }?.content
                        if (!text.isNullOrBlank()) {
                            OcIconButton(
                                Icons.Filled.Share,
                                contentDescription = "Share file",
                                onClick = {
                                    val fenced = "```" + (languageForPath(path) ?: "") + "\n" + text + "\n```"
                                    shareText(context, fenced, path)
                                },
                            )
                        }
                    },
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = OcTheme.colors.surface),
                )
            }
        },
        floatingActionButton = {
            if (previewFullscreen) {
                SmallFloatingActionButton(onClick = { previewFullscreen = false }) {
                    Icon(Icons.Outlined.FullscreenExit, contentDescription = "Exit fullscreen")
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (val active = download) {
                is FileDownloadState.Running -> DownloadProgressRow(active)
                is FileDownloadState.Done -> Banner(
                    text = "Saved ${active.fileName} (${FileTransfer.sizeLabel(active.bytes)})",
                    error = false,
                    onDismiss = { app.fileDownloads.clear(downloadKey) },
                    modifier = Modifier.padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
                )
                is FileDownloadState.Failed -> Banner(
                    text = active.reason,
                    error = true,
                    onDismiss = { app.fileDownloads.clear(downloadKey) },
                    modifier = Modifier.padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
                )
                null -> Unit
            }
            val content = ui.content
            val error = ui.error
            if (content == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (error != null) {
                        EmptyState(
                            Icons.Filled.ErrorOutline,
                            "Couldn't open this file",
                            body = error,
                            action = "Try again",
                            onAction = vm::refresh,
                            tint = OcTheme.colors.red,
                        )
                    } else if (ui.loading) {
                        androidx.compose.material3.CircularProgressIndicator(
                            color = OcTheme.colors.accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }
            if (content != null) {
                if (error != null) Banner(error, error = true, onDismiss = vm::refresh)
                ui.savedAt?.let { SavedCopyNote(it, onRetry = vm::refresh) }
                val text = content.content
                val binary = content.type == "binary"
                if (binary && !isImage) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState(
                            Icons.AutoMirrored.Filled.InsertDriveFile,
                            "No preview for this file",
                            body = "It's a binary file (${content.mimeType ?: "unknown type"}).",
                            tint = OcTheme.colors.textSecondary,
                        )
                    }
                } else {
                    val lines = remember(text) { text.split('\n').map { it.replace("\t", "    ") } }
                    val lineCount = lines.size
                    val language = languageForPath(path)
                    val light = OcTheme.colors.bg.luminance() > 0.5f
                    ViewerStatusBar(
                        language = language,
                        lineCount = lineCount,
                        fontSp = fontSp,
                        previewKind = previewKind,
                        preview = preview,
                        fullscreen = previewFullscreen,
                        showFullscreen = !embedded && previewKind != null,
                        onChangeFont = ::changeFont,
                        onTogglePreview = {
                            preview = !preview
                            if (!preview) previewFullscreen = false
                        },
                        onToggleFullscreen = { previewFullscreen = !previewFullscreen },
                    )
                    HorizontalDivider(color = OcTheme.colors.border)
                    when {
                        isHtml && preview -> HtmlPreview(
                            html = text,
                            basePath = path,
                            server = server,
                            projectDir = { appVm.currentDirectory.value },
                            modifier = Modifier.fillMaxSize(),
                        )
                        isMarkdown && preview -> MarkdownPreview(
                            markdown = text,
                            imageBasePath = path,
                            loadProjectImage = projectImageLoader,
                        )
                        isImage && preview -> ImagePreview(
                            path = path,
                            server = server,
                            projectDir = { appVm.currentDirectory.value },
                            modifier = Modifier.fillMaxSize(),
                        )
                        isImage -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyState(
                                Icons.Outlined.Visibility,
                                "Image preview hidden",
                                body = "Toggle the eye to show it.",
                                action = "Show image",
                                onAction = { preview = true },
                                tint = OcTheme.colors.textSecondary,
                            )
                        }
                        text.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyState(
                                Icons.AutoMirrored.Filled.InsertDriveFile,
                                "This file is empty",
                                body = path.substringAfterLast('/'),
                                tint = OcTheme.colors.textSecondary,
                            )
                        }
                        else -> CodeBody(
                            lines = lines,
                            line = line,
                            language = language,
                            light = light,
                            fontSp = fontSp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadProgressRow(download: FileDownloadState.Running, modifier: Modifier = Modifier) {
    val c = OcTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .background(c.surfaceVariant.copy(alpha = 0.65f))
            .padding(horizontal = OcSpace.md, vertical = OcSpace.sm)
            .testTag(OcTags.FILE_DOWNLOAD_PROGRESS),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Download,
                contentDescription = null,
                tint = c.link,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(OcSpace.xs))
            Text(
                "Downloading ${download.fileName}",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(OcSpace.sm))
            Text(
                FileDownloadLogic.progressText(download.bytes, download.total),
                fontSize = 11.sp,
                color = c.textSecondary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(OcSpace.xs))
        if (download.total > 0) {
            LinearProgressIndicator(
                progress = { FileDownloadLogic.fraction(download.bytes, download.total) },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ViewerStatusBar(
    language: String?,
    lineCount: Int,
    fontSp: Float,
    previewKind: PreviewKind?,
    preview: Boolean,
    fullscreen: Boolean,
    showFullscreen: Boolean,
    onChangeFont: (Float) -> Unit,
    onTogglePreview: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    val c = OcTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .background(c.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = OcSpace.sm, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        StatusPill(language ?: "plain text", c.link, dot = false)
        Spacer(Modifier.width(6.dp))
        Text(
            if (previewKind == PreviewKind.IMAGE && preview) "Image" else if (lineCount == 1) "1 line" else "$lineCount lines",
            color = c.textSecondary,
            fontSize = 11.sp,
        )
        Spacer(Modifier.width(OcSpace.sm))
        OcIconButton(
            Icons.Filled.Remove,
            contentDescription = "Smaller text",
            enabled = fontSp > FontScale.MIN,
            onClick = { onChangeFont(-1f) },
            tint = c.textSecondary,
        )
        Text("${fontSp.toInt()}", color = c.textSecondary, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.width(20.dp))
        OcIconButton(
            Icons.Filled.Add,
            contentDescription = "Larger text",
            enabled = fontSp < FontScale.MAX,
            onClick = { onChangeFont(1f) },
            tint = c.textSecondary,
        )
        if (previewKind != null) {
            OcIconButton(
                if (preview) Icons.Outlined.Code else Icons.Outlined.Visibility,
                contentDescription = when {
                    preview -> "Show source"
                    previewKind == PreviewKind.IMAGE -> "Show image"
                    previewKind == PreviewKind.HTML -> "Show HTML preview"
                    else -> "Show Markdown preview"
                },
                onClick = onTogglePreview,
                tint = if (preview) c.link else c.textSecondary,
            )
        }
        if (showFullscreen && preview) {
            OcIconButton(
                if (fullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                contentDescription = if (fullscreen) "Exit fullscreen" else "Fullscreen preview",
                onClick = onToggleFullscreen,
                tint = c.textSecondary,
            )
        }
        Text("Read only", color = c.textSecondary, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
private fun CodeBody(
    lines: List<String>,
    line: Int?,
    language: String?,
    light: Boolean,
    fontSp: Float,
) {
    val lineCount = lines.size
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(line, lineCount) {
        val target = (line ?: return@LaunchedEffect) - 1
        if (target in 0 until lineCount) listState.scrollToItem(target)
    }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val monoStyle = remember(fontSp) {
        TextStyle(fontFamily = FontFamily.Monospace, fontSize = fontSp.sp, lineHeight = (fontSp * 1.45f).sp)
    }
    val charWidthPx = remember(measurer, monoStyle) {
        measurer.measure(androidx.compose.ui.text.AnnotatedString("M"), monoStyle, softWrap = false).size.width.toFloat()
    }
    val maxChars = remember(lines) { lines.maxOfOrNull { it.length } ?: 1 }
    val gutter = max(52f, fontSp * 4.2f).dp
    // Compose packs a Constraints size into 31 bits shared by both axes (~262k px max fixed size).
    // A minified file with one very long line asked for a wider column and crashed the viewer with
    // "Can't represent a width of … in Constraints"; past the cap the column wraps instead of
    // scrolling, so nothing is unreachable.
    val wrapped = codeColumnNeedsWrap(charWidthPx, maxChars)
    val contentWidth = with(density) {
        codeContentWidthPx(charWidthPx, maxChars, gutter.toPx() + 24.dp.toPx()).toDp()
    }
    val hScroll = rememberScrollState()
    Box(
        Modifier
            .fillMaxSize()
            .background(OcTheme.colors.bg)
            .then(if (wrapped) Modifier else Modifier.horizontalScroll(hScroll)),
    ) {
        androidx.compose.foundation.lazy.LazyColumn(
            state = listState,
            modifier = if (wrapped) Modifier.fillMaxSize() else Modifier.width(contentWidth).fillMaxHeight(),
        ) {
            items(count = lineCount, key = { it }) { index ->
                val isTarget = line != null && index == line - 1
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (isTarget) OcTheme.colors.accent.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent)
                        .padding(vertical = 2.dp),
                ) {
                    Text(
                        "${index + 1}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = (fontSp * 0.92f).sp,
                        lineHeight = (fontSp * 1.45f).sp,
                        color = OcTheme.colors.textSecondary,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(gutter).padding(end = 8.dp),
                    )
                    val highlighted = remember(language, lines[index], light) {
                        CodeHighlighter.highlight(lines[index], language, light)
                    }
                    Text(
                        text = highlighted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = fontSp.sp,
                        lineHeight = (fontSp * 1.45f).sp,
                        color = OcTheme.colors.textBody,
                        softWrap = wrapped,
                        modifier = Modifier.padding(end = 16.dp),
                    )
                }
            }
        }
    }
}

/**
 * Compose packs a fixed `Constraints` size into 31 bits shared by both axes, so `Modifier.width`
 * cannot represent much more than ~262k px. Stay clear of that limit.
 */
internal const val MAX_CODE_COLUMN_PX = 250_000f

/** True when the longest line is too wide for a representable fixed size, so the column wraps. */
internal fun codeColumnNeedsWrap(charWidthPx: Float, maxChars: Int): Boolean {
    val text = charWidthPx * maxChars
    return text.isNaN() || text > MAX_CODE_COLUMN_PX
}

/** Width of the scrollable code column: the longest line, capped so the column stays measurable. */
internal fun codeContentWidthPx(charWidthPx: Float, maxChars: Int, chromePx: Float): Float {
    val text = charWidthPx * maxChars
    val capped = if (text.isNaN() || text < 0f) 0f else text.coerceAtMost(MAX_CODE_COLUMN_PX)
    return capped + chromePx
}
