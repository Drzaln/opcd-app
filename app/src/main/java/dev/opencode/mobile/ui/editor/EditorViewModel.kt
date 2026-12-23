package dev.opencode.mobile.ui.editor

import android.graphics.Bitmap
import android.net.ConnectivityManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.net.EditorFiles
import dev.opencode.mobile.data.net.FileWriter
import dev.opencode.mobile.data.net.GitChange
import dev.opencode.mobile.data.net.GitResult
import dev.opencode.mobile.data.net.GitRunner
import dev.opencode.mobile.data.net.LoadedFile
import dev.opencode.mobile.data.net.ReadResult
import dev.opencode.mobile.data.net.SaveResult
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.DiffLine
import dev.opencode.mobile.ui.common.DiffLines
import dev.opencode.mobile.ui.common.loadProjectImage
import dev.opencode.mobile.ui.file.PreviewPolicy
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put

/**
 * How a language marks comments. The editor's toggle drives CodeMirror's own language data; this
 * mirror is used for the UI (disabled actions + feedback) and is unit-tested against the same rules.
 */
enum class CommentSyntax(val line: String? = null, val blockOpen: String? = null, val blockClose: String? = null) {
    SLASH(line = "//", blockOpen = "/*", blockClose = "*/"),
    HASH(line = "#"),
    BLOCK(blockOpen = "/*", blockClose = "*/"),
    HTML(blockOpen = "<!--", blockClose = "-->"),
    NONE;

    val supported: Boolean get() = line != null || blockOpen != null
    val label: String
        get() = when (this) {
            SLASH -> "//"
            HASH -> "#"
            BLOCK -> "/* */"
            HTML -> "<!-- -->"
            NONE -> ""
        }
}

enum class EditorLanguage(
    val id: String,
    val label: String,
    val comment: CommentSyntax,
) {
    TYPESCRIPT("typescript", "TypeScript", CommentSyntax.SLASH),
    TSX("tsx", "TSX", CommentSyntax.SLASH),
    JAVASCRIPT("javascript", "JavaScript", CommentSyntax.SLASH),
    JSX("jsx", "JSX", CommentSyntax.SLASH),
    JSON("json", "JSON", CommentSyntax.NONE),
    KOTLIN("kotlin", "Kotlin", CommentSyntax.SLASH),
    MARKDOWN("markdown", "Markdown", CommentSyntax.HTML),
    CSS("css", "CSS", CommentSyntax.BLOCK),
    YAML("yaml", "YAML", CommentSyntax.HASH),
    XML("xml", "XML", CommentSyntax.HTML),
    DOTENV("dotenv", "Dotenv", CommentSyntax.HASH),
    PLAIN("plain", "Plain text", CommentSyntax.NONE),
    IMAGE("image", "Image", CommentSyntax.NONE);

    companion object {
        fun forPath(path: String): EditorLanguage {
            val name = path.substringAfterLast('/').lowercase()
            if (name == ".env" || name.startsWith(".env.") || name.endsWith(".env")) return DOTENV
            if (PreviewPolicy.isImage(name)) return IMAGE
            return when (name.substringAfterLast('.', "")) {
                "ts", "mts", "cts" -> TYPESCRIPT
                "tsx" -> TSX
                "js", "mjs", "cjs" -> JAVASCRIPT
                "jsx" -> JSX
                "json", "jsonc", "json5" -> JSON
                "kt", "kts" -> KOTLIN // includes build.gradle.kts / settings.gradle.kts
                "md", "markdown", "mdx" -> MARKDOWN
                "css", "scss", "less" -> CSS
                "yml", "yaml" -> YAML
                "xml", "svg", "plist" -> XML
                else -> PLAIN
            }
        }
    }
}

enum class SaveStatus { IDLE, SAVING, SAVED, FAILED }

/** TypeScript language server through the Mac helper. */
enum class LspStatus { OFF, STARTING, READY, FAILED }

data class EditorTab(
    val path: String,
    val language: EditorLanguage,
    val dirty: Boolean = false,
    val status: SaveStatus = SaveStatus.IDLE,
    val message: String? = null,
) {
    val name: String get() = path.substringAfterLast('/')
    /** Raster images open as read-only previews: no CodeMirror document, no saving. */
    val isImage: Boolean get() = language == EditorLanguage.IMAGE
}

/** The file changed on the Mac since it was opened; the save was refused. */
data class SaveConflict(
    val path: String,
    val local: String,
    val remote: LoadedFile?,
    val showDiff: Boolean = false,
) {
    val diff: List<DiffLine> by lazy { DiffLines.compute(remote?.text.orEmpty(), local) }
}

data class EditorUi(    val tabs: List<EditorTab> = emptyList(),
    val active: String? = null,
    val loading: String? = null,
    val error: String? = null,
    /** A file that couldn't be fetched but has a copy saved on the phone: the screen opens it read-only. */
    val offlineCopy: String? = null,
    val cursor: Pair<Int, Int>? = null,
    val conflict: SaveConflict? = null,
    val branch: String? = null,
    /** `git status` entries, or null when the folder isn't a repository (or git couldn't run). */
    val changes: List<GitChange>? = null,
    val softWrap: Boolean = false,
    val paletteOpen: Boolean = false,
    /** A tab whose close is waiting on "discard unsaved changes?". */
    val pendingClose: String? = null,
    /** CodeMirror has focus — the soft keyboard (if up) is typing into the editor. */
    val editorFocused: Boolean = false,
    val lsp: LspStatus = LspStatus.OFF,
    val lspMessage: String? = null,
    /** Rename dialog open for this word. */
    val renameWord: String? = null,
    /** Neutral, dismissible message (rename results, format notes). */
    val notice: String? = null,
) {
    val activeTab: EditorTab? get() = tabs.firstOrNull { it.path == active }
    val dirtyTabs: List<EditorTab> get() = tabs.filter { it.dirty }
}

/** Live Markdown preview of the active editor tab: content comes from the WebView, debounced. */
data class EditorPreview(
    val open: Boolean = false,
    val path: String? = null,
    val text: String? = null,
    /** The document is too big to render in Compose (see [EditorViewModel.MAX_PREVIEW_CHARS]). */
    val tooLarge: Boolean = false,
)

/** What the WebView should do next; delivered in order, buffered while the page is (re)loading. */
sealed interface EditorCommand {
    data class Load(val path: String, val text: String, val language: EditorLanguage, val line: Int, val savedText: String?) : EditorCommand
    data class Show(val path: String, val line: Int) : EditorCommand
    data class Close(val path: String) : EditorCommand
    data class GetText(val id: Int, val path: String) : EditorCommand
    data class Saved(val id: Int, val path: String) : EditorCommand
    data class Insert(val text: String) : EditorCommand
    data class Run(val name: String) : EditorCommand
    data class Wrap(val on: Boolean) : EditorCommand
    /** Ctrl+B / Ctrl+J / Ctrl+` pane shortcuts on or off (tmux uses Ctrl+B). */
    data class PaneShortcuts(val on: Boolean) : EditorCommand
    data class LspStart(val rootUri: String) : EditorCommand
    data class LspRecv(val message: String) : EditorCommand
    data object LspStop : EditorCommand
    data class RenameTo(val name: String) : EditorCommand
    /** Format-on-save changed the text about to be saved (request [id]). */
    data class Replace(val id: Int, val path: String, val text: String) : EditorCommand
    /** Drop CodeMirror focus (opening the preview hides the editor; the IME must go with it). */
    data object Blur : EditorCommand
}

/**
 * Editor state for one server. Activity-scoped (see [rememberEditorViewModel]) so the Code tab, the
 * editor route and the tablet layout share the same open tabs.
 *
 * The WebView is disposable (it goes away whenever its screen leaves composition), so the ViewModel
 * keeps what's needed to rebuild it: the on-disk text and hash of every tab, plus the latest unsaved
 * snapshot the page reported.
 */
internal val LSP_LANGUAGES = setOf(EditorLanguage.TYPESCRIPT, EditorLanguage.TSX, EditorLanguage.JAVASCRIPT, EditorLanguage.JSX)
private val FORMATTABLE = setOf("ts", "tsx", "mts", "cts", "js", "jsx", "mjs", "cjs", "json", "css", "scss", "less", "md", "mdx", "yml", "yaml", "html", "vue", "graphql")

/** Above this the Compose Markdown renderer would jank; the pane offers source instead. */
private const val MAX_PREVIEW_CHARS = 200_000
private const val PREVIEW_DEBOUNCE_MS = 350L
private const val WORKSPACE_DEBOUNCE_MS = 500L

/** `file://` URI with each segment percent-encoded the way the editor's LSP client builds them. */
internal fun fileUri(path: String): String = "file://" + path.split('/').joinToString("/") { seg ->
    java.net.URLEncoder.encode(seg, "UTF-8").replace("+", "%20").replace("%7E", "~")
}

class EditorViewModel(
    private val app: OpenCodeApp,
    private val server: ServerConfig,
    private val projectDir: () -> String?,
) : ViewModel() {

    private val api = app.repository.apiFor(server)
    private val writer = FileWriter(server, api)
    private val git = GitRunner(server, api)

    private val _ui = MutableStateFlow(EditorUi())
    val ui: StateFlow<EditorUi> = _ui

    private val _preview = MutableStateFlow(EditorPreview())
    val preview: StateFlow<EditorPreview> = _preview
    private var pendingPreviewId = 0
    private var previewJob: Job? = null

    private val commandChannel = Channel<EditorCommand>(Channel.UNLIMITED)
    val commands: Flow<EditorCommand> = commandChannel.receiveAsFlow()

    private val savedText = HashMap<String, String>()
    private val baseHash = HashMap<String, String>()
    private val snapshots = HashMap<String, String>()
    private val pendingSaves = HashMap<Int, String>()
    private var nextRequest = 1
    private val workspace = EditorWorkspaceStore(app, server.id)
    /** Restored active-tab line, used once when the WebView becomes ready. */
    private var restoreLine: Int? = null
    /** Don't persist an empty workspace while the restore is still reading. */
    private var workspaceReady = false

    val recentFiles: Flow<List<String>> get() = app.serverStore.recentFiles(server.id, projectDir())

    private val helper = app.helper
    /** Metro for this project through the helper (Metro tab / sheet). */
    val metro = MetroController(viewModelScope, helper) { writer.projectRoot(projectDir()) }
    /** adb devices, build & run, logcat through the helper (Android tab / sheet). */
    val android = AndroidController(viewModelScope, helper) { writer.projectRoot(projectDir()) }
    /** Live device screen (scrcpy through the helper). */
    val screen = ScreenController(viewModelScope, helper) {
        app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true
    }
    private var webReady = false
    @Volatile private var lspSession: String? = null
    private var lspStarting = false
    private var paneShortcutsOn = true

    /** A prompt built from the editor selection, for the chat composer. */
    private val _askAgent = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    val askAgent: kotlinx.coroutines.flow.SharedFlow<String> = _askAgent

    init {
        viewModelScope.launch {
            val wrap = app.serverStore.editorSoftWrap.first()
            _ui.update { it.copy(softWrap = wrap) }
        }
        viewModelScope.launch {
            app.serverStore.paneShortcuts.collect { on ->
                paneShortcutsOn = on
                if (webReady) send(EditorCommand.PaneShortcuts(on))
            }
        }
        refreshGit()
        viewModelScope.launch {
            helper.state.collect { state ->
                if (state is dev.opencode.mobile.data.net.HelperState.Ready) maybeStartLsp()
                else if (lspSession != null || _ui.value.lsp != LspStatus.OFF) stopLsp(notifyHelper = false)
            }
        }
        viewModelScope.launch {
            helper.notifications.collect { msg ->
                val params = msg["params"] as? kotlinx.serialization.json.JsonObject ?: return@collect
                val session = (params["session"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                if (session == null || session != lspSession) return@collect
                when ((msg["method"] as? kotlinx.serialization.json.JsonPrimitive)?.content) {
                    "lsp.message" -> (params["message"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.let { send(EditorCommand.LspRecv(it)) }
                    "lsp.exit" -> {
                        lspSession = null
                        send(EditorCommand.LspStop)
                        _ui.update { it.copy(lsp = LspStatus.FAILED, lspMessage = "TypeScript server stopped") }
                    }
                }
            }
        }
        viewModelScope.launch { restoreWorkspace() }
        viewModelScope.launch {
            ui.collectLatest { state ->
                if (!workspaceReady) return@collectLatest
                delay(WORKSPACE_DEBOUNCE_MS)
                workspace.save(
                    projectDir(),
                    EditorWorkspace(
                        tabs = state.tabs.map { tab ->
                            WorkspaceTab(tab.path, if (tab.path == state.active) state.cursor?.first ?: 0 else 0)
                        },
                        active = state.active,
                        activeLine = state.cursor?.first ?: 0,
                    ),
                )
            }
        }
    }

    /** Reopens the previous session's tabs once, then lets the save collector take over. */
    private suspend fun restoreWorkspace() {
        val dir = projectDir()
        val saved = workspace.load(dir)
        if (saved != null && _ui.value.tabs.isEmpty()) {
            val tabs = ArrayList<EditorTab>()
            for (entry in saved.tabs) {
                if (EditorLanguage.forPath(entry.path) == EditorLanguage.IMAGE) {
                    if (tabs.none { it.path == entry.path }) tabs += EditorTab(entry.path, EditorLanguage.IMAGE)
                    continue
                }
                val read = runCatching { writer.read(entry.path, dir) }.getOrNull()
                if (read is ReadResult.Ok) {
                    val file = read.file
                    savedText[file.path] = file.text
                    baseHash[file.path] = file.hash
                    if (tabs.none { it.path == file.path }) {
                        tabs += EditorTab(file.path, EditorLanguage.forPath(file.path))
                    }
                }
            }
            // A user tap while the reads were in flight wins over the restored set.
            if (tabs.isNotEmpty() && _ui.value.tabs.isEmpty()) {
                val active = saved.active?.takeIf { path -> tabs.any { it.path == path } } ?: tabs.first().path
                restoreLine = saved.tabs.firstOrNull { it.path == active }?.line ?: saved.activeLine
                _ui.update { it.copy(tabs = tabs, active = active) }
                if (webReady) {
                    for (tab in tabs) {
                        val text = savedText[tab.path] ?: continue
                        send(EditorCommand.Load(tab.path, text, tab.language, if (tab.path == active) restoreLine ?: 0 else 0, null))
                    }
                }
                select(active, restoreLine ?: 0)
            }
        }
        workspaceReady = true
    }

    private fun hasLspTab() = _ui.value.tabs.any { it.language in LSP_LANGUAGES }

    /** Starts a fresh language-server session once the helper, the page and a TS/JS tab are all there. */
    private fun maybeStartLsp() {
        if (!webReady || lspSession != null || lspStarting || !hasLspTab()) return
        if (helper.state.value !is dev.opencode.mobile.data.net.HelperState.Ready) return
        lspStarting = true
        _ui.update { it.copy(lsp = LspStatus.STARTING, lspMessage = null) }
        viewModelScope.launch {
            try {
                val root = writer.projectRoot(projectDir()) ?: throw IllegalStateException("No project folder")
                val result = helper.request("lsp.start", kotlinx.serialization.json.buildJsonObject {
                    put("root", kotlinx.serialization.json.JsonPrimitive(root))
                })
                val session = (result as kotlinx.serialization.json.JsonObject)["session"]
                    ?.let { (it as kotlinx.serialization.json.JsonPrimitive).content } ?: throw IllegalStateException("No session")
                lspSession = session
                send(EditorCommand.LspStart(fileUri(root)))
                _ui.update { it.copy(lsp = LspStatus.READY) }
            } catch (e: Exception) {
                _ui.update { it.copy(lsp = LspStatus.FAILED, lspMessage = e.message) }
            } finally {
                lspStarting = false
            }
        }
    }

    private fun stopLsp(notifyHelper: Boolean) {
        val session = lspSession
        lspSession = null
        if (notifyHelper && session != null) {
            helper.send("lsp.stop", kotlinx.serialization.json.buildJsonObject { put("session", kotlinx.serialization.json.JsonPrimitive(session)) })
        }
        send(EditorCommand.LspStop)
        _ui.update { it.copy(lsp = LspStatus.OFF, lspMessage = null) }
    }

    /** "Retry" from the helper-required/failed banner: start a fresh helper relay + language client. */
    fun retryLsp() {
        stopLsp(notifyHelper = true)
        maybeStartLsp()
    }

    /** The page went away (screen left composition): its language client is gone too. */
    fun onEditorGone() {
        webReady = false
        stopLsp(notifyHelper = true)
    }

    /** JS → server, in order. */
    fun lspSend(message: String) {
        val session = lspSession ?: return
        helper.send("lsp.send", kotlinx.serialization.json.buildJsonObject {
            put("session", kotlinx.serialization.json.JsonPrimitive(session))
            put("message", kotlinx.serialization.json.JsonPrimitive(message))
        })
    }

    override fun onCleared() {
        stopLsp(notifyHelper = true)
    }

    private fun send(command: EditorCommand) {
        commandChannel.trySend(command)
    }

    /** The page (re)started: drop stale queued commands and rebuild every tab from our copies. */
    fun onEditorReady() {
        while (commandChannel.tryReceive().isSuccess) Unit
        // A fresh page has a fresh language client: the server session must be fresh too.
        val oldSession = lspSession
        lspSession = null
        if (oldSession != null) helper.send("lsp.stop", kotlinx.serialization.json.buildJsonObject { put("session", kotlinx.serialization.json.JsonPrimitive(oldSession)) })
        webReady = true
        val state = _ui.value
        send(EditorCommand.Wrap(state.softWrap))
        send(EditorCommand.PaneShortcuts(paneShortcutsOn))
        for (tab in state.tabs) {
            val saved = savedText[tab.path] ?: continue
            val snapshot = snapshots[tab.path]
            send(EditorCommand.Load(tab.path, snapshot ?: saved, tab.language, 0, if (snapshot != null) saved else null))
        }
        state.activeTab?.takeIf { !it.isImage }?.let { send(EditorCommand.Show(it.path, restoreLine ?: 0)) }
        restoreLine = null
        // A save in flight when the page went away can't be answered any more.
        if (pendingSaves.isNotEmpty()) {
            pendingSaves.clear()
            _ui.update { ui -> ui.copy(tabs = ui.tabs.map { if (it.status == SaveStatus.SAVING) it.copy(status = SaveStatus.IDLE) else it }) }
        }
        _ui.update { it.copy(lsp = LspStatus.OFF) }
        maybeStartLsp()
        refreshPreview(immediate = true)
    }

    fun open(path: String, line: Int? = null) {
        val target = line ?: 0
        val existing = _ui.value.tabs.firstOrNull { it.path == path || path.endsWith("/${it.path}") }
        if (existing != null) {
            select(existing.path, target)
            return
        }
        _ui.update { it.copy(loading = path, error = null) }
        viewModelScope.launch {
            if (EditorLanguage.forPath(path) == EditorLanguage.IMAGE) {
                openImage(path)
                return@launch
            }
            when (val result = writer.read(path, projectDir())) {
                is ReadResult.Ok -> {
                    val file = result.file
                    savedText[file.path] = file.text
                    baseHash[file.path] = file.hash
                    snapshots.remove(file.path)
                    val language = EditorLanguage.forPath(file.path)
                    _ui.update { ui ->
                        val tabs = if (ui.tabs.any { it.path == file.path }) ui.tabs else ui.tabs + EditorTab(file.path, language)
                        ui.copy(tabs = tabs, active = file.path, loading = null)
                    }
                    send(EditorCommand.Load(file.path, file.text, language, target, null))
                    app.serverStore.addRecentFile(server.id, projectDir(), file.path)
                    saveOfflineCopy(listOf(path, file.path).distinct(), file.text)
                    maybeStartLsp()
                    refreshPreview()
                }
                is ReadResult.Failed -> {
                    // Can't fetch it: fall back to the copy saved on the phone (read-only), if any.
                    // Only for "couldn't reach it" — not when the Mac answered (deleted file, HTTP error).
                    val answered = "not found" in result.reason || result.reason.startsWith("Read failed (HTTP")
                    val saved = !answered && app.cacheStore.get(offlineKey(path)) != null
                    _ui.update {
                        if (saved) it.copy(loading = null, offlineCopy = path)
                        else it.copy(loading = null, error = "${path.substringAfterLast('/')}: ${result.reason}")
                    }
                }
            }
        }
    }

    /** Images open as preview tabs without the text read (the preview loads their bytes itself). */
    private suspend fun openImage(path: String) {
        val root = writer.projectRoot(projectDir())
        if (root == null) {
            _ui.update { it.copy(loading = null, error = "${path.substringAfterLast('/')}: Pick a project folder first") }
            return
        }
        val relative = when (val check = EditorFiles.resolve(root, path)) {
            is EditorFiles.PathCheck.Ok -> check.relative
            is EditorFiles.PathCheck.Rejected -> {
                _ui.update { it.copy(loading = null, error = "${path.substringAfterLast('/')}: ${check.reason}") }
                return
            }
        }
        val existing = _ui.value.tabs.firstOrNull { it.path == relative }
        if (existing != null) {
            _ui.update { it.copy(loading = null) }
            select(existing.path)
            return
        }
        _ui.update { ui ->
            val tabs = if (ui.tabs.any { it.path == relative }) ui.tabs else ui.tabs + EditorTab(relative, EditorLanguage.IMAGE)
            ui.copy(tabs = tabs, active = relative, loading = null, cursor = null)
        }
        send(EditorCommand.Blur)
        app.serverStore.addRecentFile(server.id, projectDir(), relative)
        refreshPreview()
    }

    fun offlineCopyShown() = _ui.update { it.copy(offlineCopy = null) }

    /** Markdown preview image: relative refs were resolved against the active tab's folder. */
    suspend fun loadPreviewImage(path: String): Bitmap? = loadProjectImage(writer, path, projectDir())

    /** Same key the read-only viewer uses, so either one's copy works offline. */
    private fun offlineKey(path: String) = "file:${server.id}:${projectDir().orEmpty()}:$path"

    private suspend fun saveOfflineCopy(paths: List<String>, text: String) {
        if (text.length > 400_000) return
        val encoded = kotlinx.serialization.json.Json.encodeToString(
            dev.opencode.mobile.data.model.FileContent.serializer(),
            dev.opencode.mobile.data.model.FileContent(type = "text", content = text),
        )
        for (p in paths) app.cacheStore.put(offlineKey(p), encoded)
    }

    fun onRenameRequest(word: String) = _ui.update { it.copy(renameWord = word) }

    fun renameTo(name: String?) {
        _ui.update { it.copy(renameWord = null) }
        val trimmed = name?.trim().orEmpty()
        if (trimmed.isNotEmpty()) send(EditorCommand.RenameTo(trimmed))
    }

    fun onInfo(message: String) = _ui.update { it.copy(notice = message) }

    fun clearNotice() = _ui.update { it.copy(notice = null) }

    /** Go-to-definition into a file that isn't open yet. */
    fun onOpenFile(path: String) = open(path)

    fun select(path: String, line: Int = 0) {
        val image = _ui.value.tabs.firstOrNull { it.path == path }?.isImage == true
        _ui.update { it.copy(active = path) }
        if (image) send(EditorCommand.Blur) else send(EditorCommand.Show(path, line))
        refreshPreview()
    }

    /** Show or hide the live Markdown preview of the active tab. */
    fun togglePreview() {
        if (_preview.value.open) {
            previewJob?.cancel()
            pendingPreviewId = 0
            _preview.value = EditorPreview()
            return
        }
        if (_ui.value.activeTab?.language != EditorLanguage.MARKDOWN) return
        _preview.value = EditorPreview(open = true, path = _ui.value.active)
        // The preview covers the editor (and blurs it): don't leave the IME typing into hidden CodeMirror.
        send(EditorCommand.Blur)
        refreshPreview(immediate = true)
    }

    /** Ask the page for the active tab's text; the pane is debounced so typing stays smooth. */
    private fun refreshPreview(immediate: Boolean = false) {
        if (!_preview.value.open) return
        val path = _ui.value.active?.takeIf { EditorLanguage.forPath(it) == EditorLanguage.MARKDOWN }
        previewJob?.cancel()
        if (path == null) {
            pendingPreviewId = 0
            _preview.value = EditorPreview()
            return
        }
        if (_preview.value.path != path) {
            _preview.value = _preview.value.copy(path = path, text = null, tooLarge = false)
        }
        previewJob = viewModelScope.launch {
            if (!immediate) delay(PREVIEW_DEBOUNCE_MS)
            if (!_preview.value.open || _ui.value.active != path) return@launch
            val id = nextRequest++
            pendingPreviewId = id
            send(EditorCommand.GetText(id, path))
        }
    }

    fun clearError() = _ui.update { it.copy(error = null) }

    fun requestClose(path: String) {
        val tab = _ui.value.tabs.firstOrNull { it.path == path } ?: return
        if (tab.dirty) _ui.update { it.copy(pendingClose = path) } else close(path)
    }

    fun cancelClose() = _ui.update { it.copy(pendingClose = null) }

    fun close(path: String) {
        val closing = _ui.value.tabs.firstOrNull { it.path == path }
        savedText.remove(path)
        baseHash.remove(path)
        snapshots.remove(path)
        if (closing?.isImage != true) send(EditorCommand.Close(path))
        _ui.update { ui ->
            val index = ui.tabs.indexOfFirst { it.path == path }
            val tabs = ui.tabs.filterNot { it.path == path }
            val active = if (ui.active == path) tabs.getOrNull((index - 1).coerceAtLeast(0))?.path else ui.active
            ui.copy(tabs = tabs, active = active, pendingClose = null)
        }
        _ui.value.activeTab?.takeIf { !it.isImage }?.let { send(EditorCommand.Show(it.path, 0)) }
        refreshPreview()
    }

    fun closeActive() {
        _ui.value.active?.let { requestClose(it) }
    }

    /** Back with unsaved tabs → "Discard & leave": drop every dirty tab. */
    fun discardDirty() {
        _ui.value.dirtyTabs.forEach { close(it.path) }
    }

    // ---- bridge callbacks (called on the WebView's JS thread; StateFlow updates are thread-safe) ----

    fun onChange(path: String, dirty: Boolean) {
        if (!dirty) snapshots.remove(path)
        _ui.update { ui ->
            ui.copy(tabs = ui.tabs.map { tab ->
                if (tab.path != path || tab.dirty == dirty) tab
                else tab.copy(dirty = dirty, status = if (dirty && tab.status == SaveStatus.SAVED) SaveStatus.IDLE else tab.status)
            })
        }
        if (_preview.value.open && path == _ui.value.active) refreshPreview()
    }

    fun onSnapshot(path: String, text: String) {
        if (savedText.containsKey(path)) snapshots[path] = text
    }

    fun onFocus(focused: Boolean) = _ui.update { it.copy(editorFocused = focused) }

    /** The JS side reported a selected range ("Ask agent"): build the prompt for the chat composer. */
    fun onAskAgent(path: String, startLine: Int, endLine: Int, text: String) {
        if (path.isBlank() || text.isBlank()) return
        val language = EditorLanguage.forPath(path).id
        _askAgent.tryEmit(dev.opencode.mobile.ui.common.AgentPrompt.editor(path, startLine, endLine, text, language))
    }

    /** IDE layout shortcuts from the editor's keymap (Ctrl+B / Ctrl+J / Ctrl+Alt+B), for the wide Code layout. */
    private val _layoutCommands = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 8)
    val layoutCommands: kotlinx.coroutines.flow.SharedFlow<String> = _layoutCommands
    fun layoutCommand(name: String) { _layoutCommands.tryEmit(name) }

    fun onCursor(line: Int, col: Int) = _ui.update { it.copy(cursor = line to col) }

    fun onText(id: Int, path: String, text: String) {
        val savePath = pendingSaves.remove(id)
        if (savePath != null) {
            if (savePath == path) performSave(id, path, text, force = false)
            return
        }
        if (id != pendingPreviewId) return
        pendingPreviewId = 0
        if (_preview.value.path != path) return
        if (text.length > MAX_PREVIEW_CHARS) {
            _preview.update { it.copy(text = null, tooLarge = true) }
        } else {
            _preview.update { it.copy(text = text, tooLarge = false) }
        }
    }

    // ---- saving ----

    fun save(path: String? = _ui.value.active) {
        val target = path ?: return
        val tab = _ui.value.tabs.firstOrNull { it.path == target } ?: return
        if (tab.isImage) return
        if (tab.status == SaveStatus.SAVING) return
        val id = nextRequest++
        pendingSaves[id] = target
        setStatus(target, SaveStatus.SAVING, null)
        send(EditorCommand.GetText(id, target))
    }

    private fun performSave(id: Int, path: String, original: String, force: Boolean) {
        setStatus(path, SaveStatus.SAVING, null)
        viewModelScope.launch {
            val text = formatBeforeSave(id, path, original)
            when (val result = writer.save(path, text, baseHash[path], projectDir(), force)) {
                is SaveResult.Saved -> {
                    baseHash[path] = result.hash
                    savedText[path] = text
                    if (snapshots[path] == text) snapshots.remove(path)
                    send(EditorCommand.Saved(id, path))
                    setStatus(path, SaveStatus.SAVED, null)
                    refreshGit()
                }
                is SaveResult.Conflict -> {
                    setStatus(path, SaveStatus.IDLE, "File changed on the Mac")
                    _ui.update { it.copy(conflict = SaveConflict(path, text, result.remote)) }
                    pendingConflictId = id
                }
                is SaveResult.Failed -> setStatus(path, SaveStatus.FAILED, result.reason)
            }
        }
    }

    private var pendingConflictId = 0

    /**
     * Prettier (+ ESLint --fix) through the helper when it's connected and "Format on save" is on.
     * Any failure just saves the text as typed.
     */
    private suspend fun formatBeforeSave(id: Int, path: String, text: String): String {
        if (helper.state.value !is dev.opencode.mobile.data.net.HelperState.Ready) return text
        if (!app.serverStore.formatOnSave.first()) return text
        if (path.substringAfterLast('.', "").lowercase() !in FORMATTABLE) return text
        return try {
            val root = writer.projectRoot(projectDir()) ?: return text
            val result = helper.request("format", kotlinx.serialization.json.buildJsonObject {
                put("root", kotlinx.serialization.json.JsonPrimitive(root))
                put("path", kotlinx.serialization.json.JsonPrimitive(path))
                put("text", kotlinx.serialization.json.JsonPrimitive(text))
            }, timeoutMs = 15_000) as kotlinx.serialization.json.JsonObject
            val formatted = (result["text"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return text
            if (formatted != text) send(EditorCommand.Replace(id, path, formatted))
            formatted
        } catch (e: Exception) {
            text
        }
    }

    fun conflictShowDiff() = _ui.update { ui -> ui.copy(conflict = ui.conflict?.copy(showDiff = true)) }

    fun conflictDismiss() = _ui.update { it.copy(conflict = null) }

    fun conflictOverwrite() {
        val conflict = _ui.value.conflict ?: return
        _ui.update { it.copy(conflict = null) }
        performSave(pendingConflictId, conflict.path, conflict.local, force = true)
    }

    fun conflictReload() {
        val conflict = _ui.value.conflict ?: return
        _ui.update { it.copy(conflict = null) }
        val remote = conflict.remote
        if (remote == null) {
            _ui.update { it.copy(error = "${conflict.path} no longer exists on the Mac") }
            return
        }
        savedText[conflict.path] = remote.text
        baseHash[conflict.path] = remote.hash
        snapshots.remove(conflict.path)
        val language = EditorLanguage.forPath(conflict.path)
        send(EditorCommand.Load(conflict.path, remote.text, language, _ui.value.cursor?.first ?: 0, null))
        _ui.update { ui -> ui.copy(tabs = ui.tabs.map { if (it.path == conflict.path) it.copy(dirty = false, status = SaveStatus.IDLE, message = null) else it }) }
    }

    private fun setStatus(path: String, status: SaveStatus, message: String?) {
        _ui.update { ui -> ui.copy(tabs = ui.tabs.map { if (it.path == path) it.copy(status = status, message = message) else it }) }
    }

    // ---- editor commands ----

    fun insert(text: String) {
        if (_ui.value.activeTab?.isImage == true) return
        send(EditorCommand.Insert(text))
    }

    fun command(name: String) {
        if (_ui.value.activeTab?.isImage == true) return
        send(EditorCommand.Run(name))
    }

    /** Language-aware comment toggle; JSON/plain get a notice instead of a silent no-op. */
    fun toggleComment() {
        val tab = _ui.value.activeTab ?: return
        if (tab.isImage) return
        if (!tab.language.comment.supported) {
            _ui.update { it.copy(notice = "${tab.language.label} files don't support comments") }
            return
        }
        command("toggleComment")
    }

    fun toggleWrap() {
        val on = !_ui.value.softWrap
        _ui.update { it.copy(softWrap = on) }
        send(EditorCommand.Wrap(on))
        viewModelScope.launch { app.serverStore.setEditorSoftWrap(on) }
    }

    fun showPalette(open: Boolean) = _ui.update { it.copy(paletteOpen = open) }

    suspend fun findFiles(query: String): List<String> =
        runCatching { api.findFiles(query, limit = 40, directory = projectDir()) }.getOrDefault(emptyList())

    // ---- git ----

    fun refreshGit() {
        viewModelScope.launch {
            val dir = projectDir()
            val branch = runCatching { api.vcs(dir).branch }.getOrNull()
            val changes = if (branch != null) git.status(dir) else null
            _ui.update { it.copy(branch = branch, changes = changes) }
        }
    }

    suspend fun diff(change: GitChange): List<DiffLine> {
        val result = git.diff(change, projectDir())
        return DiffLines.parsePatch(result.output)
    }

    suspend fun commit(message: String): GitResult {
        val result = runCatching { git.commitAll(message, projectDir()) }
            .getOrElse { GitResult(it.message ?: "Commit failed", -1) }
        refreshGit()
        return result
    }

    suspend fun commitStaged(message: String): GitResult {
        val result = runCatching { git.commitStaged(message, projectDir()) }
            .getOrElse { GitResult(it.message ?: "Commit failed", -1) }
        refreshGit()
        return result
    }

    suspend fun stage(paths: List<String>): GitResult {
        val result = runCatching { git.stage(paths, projectDir()) }
            .getOrElse { GitResult(it.message ?: "Stage failed", -1) }
        refreshGit()
        return result
    }

    suspend fun unstage(paths: List<String>): GitResult {
        val result = runCatching { git.unstage(paths, projectDir()) }
            .getOrElse { GitResult(it.message ?: "Unstage failed", -1) }
        refreshGit()
        return result
    }

    suspend fun discard(change: GitChange): GitResult {
        val result = runCatching {
            if (change.untracked) git.discardUntracked(change.paths, projectDir())
            else git.discardTracked(change.paths, projectDir())
        }.getOrElse { GitResult(it.message ?: "Discard failed", -1) }
        refreshGit()
        return result
    }
}
