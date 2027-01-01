package dev.opencode.mobile.ui.chat

import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.SharedAttachment
import dev.opencode.mobile.data.model.Agent
import dev.opencode.mobile.data.model.Command
import dev.opencode.mobile.data.model.CommandBody
import dev.opencode.mobile.data.model.ForkBody
import dev.opencode.mobile.data.model.Message
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.ModelRef
import dev.opencode.mobile.data.model.Part
import dev.opencode.mobile.data.model.PartInput
import dev.opencode.mobile.data.model.RevertBody
import dev.opencode.mobile.data.model.SendMessageBody
import dev.opencode.mobile.data.model.Session
import dev.opencode.mobile.data.model.SessionStatus
import dev.opencode.mobile.data.model.SummarizeBody
import dev.opencode.mobile.data.model.Todo
import dev.opencode.mobile.data.net.OcEvent
import dev.opencode.mobile.data.net.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import dev.opencode.mobile.data.cache.OutboxItem
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.io.IOException

data class ModelOption(
    val providerId: String,
    val modelId: String,
    val label: String,
    val contextLimit: Long = 0,
    val variants: List<String> = emptyList(),
    val shortLabel: String = label,
)

private fun modelRef(providerId: String, modelId: String, variant: String?): String =
    "$providerId/$modelId" + (variant?.takeIf { it.isNotBlank() }?.let { "#$it" } ?: "")

data class Attachment(
    val uri: String,
    val name: String,
    val mime: String,
    /** Set for images added from the transcript, so asking about the same one keeps a single chip. */
    val sourceKey: String? = null,
)

/** Outcome of "Ask agent about this image". */
sealed interface MediaAttachResult {
    /** [alreadyPresent] means the composer already had this image and nothing was added. */
    data class Attached(val attachment: Attachment, val alreadyPresent: Boolean = false) : MediaAttachResult
    data class Failed(val message: String) : MediaAttachResult
}

class ChatViewModel(
    private val app: OpenCodeApp,
    private val server: ServerConfig,
    private val sessionId: String,
    private val projectDir: () -> String?,
    /** The app's connection check says the server is unreachable right now. */
    private val isOffline: () -> Boolean = { false },
) : ViewModel() {

    data class UiState(
        val messages: List<MessageData> = emptyList(),
        val session: Session? = null,
        val status: SessionStatus? = null,
        val todos: List<Todo> = emptyList(),
        val agents: List<Agent> = emptyList(),
        val models: List<ModelOption> = emptyList(),
        val commands: List<Command> = emptyList(),
        val selectedAgent: String? = null,
        val selectedModel: ModelOption? = null,
        val selectedVariant: String? = null,
        val queued: Int = 0,
        val loading: Boolean = true,
        val loadingOlder: Boolean = false,
        /** The session no longer exists on the server (404): hosts return to their start state. */
        val sessionMissing: Boolean = false,
        val hasMore: Boolean = false,
        val error: String? = null,
        val sending: Boolean = false,
        /** When the conversation on screen came from the on-device cache instead of the server. */
        val savedCopyAt: Long? = null,
        /** Moves whenever a refresh settles, so pull-to-refresh can dismiss its spinner. */
        val refreshAt: Long = 0L,
    ) {
        val busy: Boolean get() = status?.type == "busy" || status?.type == "retry"
    }

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    /** Pauses the SSE subscription and polling while the app is in the background. */
    private val _foreground = MutableStateFlow(true)
    @Volatile private var subscribedOnce = false

    /**
     * Ref-counted so several surfaces can show one activity-scoped chat (the Code dock and the
     * Sessions pane). The chat only goes background when the last visible host drops it, which also
     * avoids a second SSE subscriber when a tab transition briefly overlaps both hosts.
     */
    private val foregroundHolders = mutableSetOf<Any>()

    fun holdForeground(owner: Any, active: Boolean) {
        val changed = if (active) foregroundHolders.add(owner) else foregroundHolders.remove(owner)
        if (changed && _foreground.value != foregroundHolders.isNotEmpty()) {
            _foreground.value = foregroundHolders.isNotEmpty()
        }
    }

    private val _input = MutableStateFlow("")
    val input: StateFlow<String> = _input

    private val _attachments = MutableStateFlow<List<Attachment>>(emptyList())
    val attachments: StateFlow<List<Attachment>> = _attachments

    private val api = app.repository.apiFor(server)
    private val json = Json { ignoreUnknownKeys = true }

    private var refreshJob: Job? = null
    private var nextCursor: String? = null
    @Volatile private var lastEventAt = 0L
    @Volatile private var lastRefreshAt = 0L
    /** A full page has been fetched once (sets the "load older" cursor); later refreshes fetch only the tail. */
    @Volatile private var loadedFull = false

    init {
        loadCached()
        refreshAll()
        loadMeta()
        startEvents(app)
        startPolling()
    }

    private val messagesKey: String get() = "messages:${server.id}:$sessionId"

    private fun loadCached() {
        viewModelScope.launch {
            val cached = app.cacheStore.get(messagesKey) ?: return@launch
            // A saved transcript can be megabytes (tool output, base64 images): decode off the main
            // thread so opening a big chat never blocks the first frame.
            val messages = withContext(Dispatchers.Default) {
                runCatching { json.decodeFromString<List<MessageData>>(cached) }.getOrNull()
                    ?.sortedBy { m -> m.info.time?.created ?: 0L }
            } ?: return@launch
            if (messages.isNotEmpty()) {
                _ui.update {
                    it.copy(
                        messages = messages,
                        loading = false,
                        savedCopyAt = System.currentTimeMillis(),
                    )
                }
            }
        }
        // The title etc. come from the saved session list, until the server answers.
        viewModelScope.launch {
            val list = app.cacheStore.get("sessions:${server.id}:${projectDir().orEmpty()}") ?: return@launch
            val saved = runCatching { json.decodeFromString<List<Session>>(list) }.getOrNull()?.firstOrNull { it.id == sessionId } ?: return@launch
            _ui.update { if (it.session == null) it.copy(session = saved) else it }
        }
    }

    fun selectAgent(name: String?) {
        _ui.update { it.copy(selectedAgent = name) }
        viewModelScope.launch {
            app.serverStore.setSessionAgent(server.id, sessionId, name)
            // Also remember it as the default for new sessions on this server.
            app.serverStore.setSelectedAgent(server.id, name)
        }
    }

    fun selectModel(model: ModelOption?) {
        val variant = model?.let { next -> ReasoningVariants.effective(_ui.value.selectedVariant, next.variants) }
        _ui.update { it.copy(selectedModel = model, selectedVariant = variant) }
        viewModelScope.launch {
            val ref = model?.let { modelRef(it.providerId, it.modelId, variant) }
            app.serverStore.setSessionModel(server.id, sessionId, ref)
            app.serverStore.setSelectedModel(server.id, ref)
        }
    }

    fun selectVariant(variant: String?) {
        val state = _ui.value
        val model = state.selectedModel ?: effectiveModelOption(state.messages, state.models) ?: return
        val next = ReasoningVariants.effective(variant, model.variants)
        _ui.update { it.copy(selectedModel = model, selectedVariant = next) }
        viewModelScope.launch {
            val ref = modelRef(model.providerId, model.modelId, next)
            app.serverStore.setSessionModel(server.id, sessionId, ref)
            app.serverStore.setSelectedModel(server.id, ref)
        }
    }

    private fun loadMeta() {
        viewModelScope.launch {
            val agents = runCatching { api.agents() }.getOrDefault(emptyList())
                .filter { it.mode == "primary" || it.mode == "all" }
            val commands = runCatching { api.commands() }.getOrDefault(emptyList())
            val providers = runCatching { api.providers() }.getOrNull()
            val connected = providers?.connected ?: emptyList()
            val models = providers?.all.orEmpty()
                .filter { it.id in connected }
                .flatMap { provider ->
                    provider.models.values.map { model ->
                        ModelOption(
                            provider.id,
                            model.id,
                            "${provider.name} · ${model.name}",
                            model.limit?.context ?: 0L,
                            model.variants.map { it.id }.filter { it.isNotBlank() },
                            model.name,
                        )
                    }
                }
            // Session-level pick wins; otherwise fall back to the server default set by the last pick.
            val storedModel = app.serverStore.sessionModel(server.id, sessionId)
                ?: app.serverStore.selectedModels.first()[server.id]
            val storedAgent = app.serverStore.sessionAgent(server.id, sessionId)
                ?: app.serverStore.selectedAgents.first()[server.id]
            val selectedModel = storedModel?.let { ref ->
                val parts = ref.split("/", limit = 2)
                if (parts.size == 2) {
                    val modelId = parts[1].substringBefore('#')
                    models.firstOrNull { it.providerId == parts[0] && it.modelId == modelId }
                } else null
            }
            val selectedVariant = storedModel
                ?.substringAfterLast('#', "")
                ?.ifBlank { null }
                ?.takeIf { variant -> selectedModel?.variants?.contains(variant) == true }
            _ui.update {
                it.copy(
                    agents = agents,
                    models = models,
                    commands = commands,
                    selectedAgent = storedAgent,
                    selectedModel = selectedModel,
                    selectedVariant = selectedVariant,
                )
            }
        }
    }

    fun onInputChange(value: String) {
        _input.value = value
    }

    /** "Ask agent" prefill: append below anything already typed (never auto-send). */
    fun prefill(text: String) {
        if (text.isBlank()) return
        _input.value = _input.value.let { if (it.isBlank()) text else "$it\n\n$text" }
    }

    fun addAttachment(uri: String) = addAttachments(listOf(uri))

    fun addAttachments(uris: List<String>) {
        val pending = uris.distinct().filter { uri -> _attachments.value.none { it.uri == uri } }
        if (pending.isEmpty()) return
        viewModelScope.launch {
            val resolved = withContext(Dispatchers.IO) {
                pending.mapNotNull { describe(it) }
            }
            if (resolved.isEmpty()) return@launch
            _attachments.update { current ->
                val existing = current.mapTo(HashSet()) { it.uri }
                current + resolved.filterNot { it.uri in existing }
            }
        }
    }

    /**
     * "Ask agent about this image": copies an image that is already in the transcript (a data URL
     * or a policy-allowed http(s) URL) into the composer attachments. Never sends, never focuses
     * the composer. Limits are the same as a picked image (10 MB / 24 MP), and the cache copy is
     * what the normal send path reads.
     */
    suspend fun attachImage(image: MediaImage): MediaAttachResult = withContext(Dispatchers.IO) {
        if (!MediaAttach.isEligible(image)) {
            return@withContext MediaAttachResult.Failed("That image can't be attached")
        }
        _attachments.value.firstOrNull { it.sourceKey == image.key }?.let {
            return@withContext MediaAttachResult.Attached(it, alreadyPresent = true)
        }
        val bytes = RemoteImages.readBytes(app, image.url)
            ?: return@withContext MediaAttachResult.Failed("Couldn't load image")
        val mime = MediaAttach.mimeFor(image, bytes)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) }
        val problem = MediaAttach.problem(mime, bytes.size.toLong(), bounds.outWidth, bounds.outHeight)
        if (problem != null) {
            return@withContext MediaAttachResult.Failed(MediaAttach.message(image, mime, problem))
        }
        val name = MediaAttach.nameFor(image, mime)
        val file = MediaFiles.writeAttachment(app, bytes, name)
            ?: return@withContext MediaAttachResult.Failed("Couldn't attach image")
        val attachment = Attachment(uri = Uri.fromFile(file).toString(), name = name, mime = mime, sourceKey = image.key)
        _attachments.update { list -> if (list.any { it.sourceKey == image.key }) list else list + attachment }
        MediaAttachResult.Attached(attachment)
    }

    /** Attachments copied by an incoming share (already resolved name/MIME, no content query needed). */
    fun addPreparedAttachments(items: List<SharedAttachment>) {
        if (items.isEmpty()) return
        _attachments.update { current ->
            val existing = current.mapTo(HashSet()) { it.uri }
            val fresh = items.filter { existing.add(it.uri) }
                .map { Attachment(uri = it.uri, name = it.name, mime = it.mime) }
            if (fresh.isEmpty()) current else current + fresh
        }
    }

    fun removeAttachment(uri: String) {
        _attachments.update { list -> list.filterNot { it.uri == uri } }
    }

    private fun describe(uri: String): Attachment? {
        val parsed = runCatching { Uri.parse(uri) }.getOrNull() ?: return null
        val resolver = app.contentResolver
        val mime = resolver.getType(parsed) ?: "application/octet-stream"
        var name = parsed.lastPathSegment?.substringAfterLast('/') ?: "file"
        runCatching {
            resolver.query(parsed, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx)?.let { name = it }
                }
            }
        }
        return Attachment(uri = uri, name = name, mime = mime)
    }

    private fun attachmentPart(attachment: Attachment): PartInput {
        val bytes = app.contentResolver.openInputStream(Uri.parse(attachment.uri))?.use { it.readBytes() }
            ?: throw IOException("Could not read ${attachment.name}")
        if (bytes.size > MAX_ATTACHMENT_BYTES) {
            throw IOException("${attachment.name} is larger than ${MAX_ATTACHMENT_BYTES / (1024 * 1024)} MB")
        }
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return PartInput(
            type = "file",
            mime = attachment.mime,
            filename = attachment.name,
            url = "data:${attachment.mime};base64,$encoded",
        )
    }

    fun loadOlder() {
        val cursor = nextCursor ?: return
        if (_ui.value.loadingOlder) return
        _ui.update { it.copy(loadingOlder = true) }
        viewModelScope.launch {
            try {
                val response = api.messagesPage(sessionId, PAGE_SIZE, cursor, projectDir())
                val body = response.body() ?: throw IOException("HTTP ${response.code()}")
                val older = withContext(Dispatchers.Default) {
                    body.mapNotNull { element ->
                        runCatching { json.decodeFromJsonElement<MessageData>(element) }.getOrNull()
                    }
                }
                nextCursor = response.headers()["X-Next-Cursor"]
                _ui.update { state ->
                    state.copy(
                        messages = mergeOlderMessages(state.messages, older),
                        loadingOlder = false,
                        hasMore = nextCursor != null,
                    )
                }
            } catch (e: Exception) {
                _ui.update { it.copy(loadingOlder = false, error = "Load older messages: ${e.message ?: "unknown error"}") }
            }
        }
    }

    fun send() {
        if (_ui.value.sessionMissing) return
        val pending = _attachments.value
        val plan = planSend(_input.value, pending.size, _ui.value.commands)
        if (plan is ComposerSend.Empty) return
        val wasBusy = _ui.value.busy
        val text = (plan as? ComposerSend.Prompt)?.text.orEmpty()
        // Plain text prompts can wait in the outbox; commands and attachments need the server now.
        val queueable = plan is ComposerSend.Prompt && plan.canQueueOffline
        if (queueable && isOffline()) {
            enqueue(text)
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(sending = true, queued = queuedAfterSend(wasBusy, it.queued)) }
            var ok = true
            try {
                if (plan is ComposerSend.Command) {
                    api.command(
                        sessionId,
                        CommandBody(
                            agent = _ui.value.selectedAgent,
                            model = _ui.value.selectedModel?.modelId,
                            providerID = _ui.value.selectedModel?.providerId,
                            variant = _ui.value.selectedVariant,
                            command = plan.name,
                            arguments = plan.arguments,
                        ),
                        projectDir(),
                    )
                } else {
                    val parts = buildList {
                        if (text.isNotEmpty()) add(PartInput(type = "text", text = text))
                        for (attachment in pending) {
                            add(withContext(Dispatchers.IO) { attachmentPart(attachment) })
                        }
                    }
                    val response = api.sendMessageAsync(
                        sessionId,
                        SendMessageBody(
                            agent = _ui.value.selectedAgent,
                            model = _ui.value.selectedModel?.let { ModelRef(it.providerId, it.modelId, _ui.value.selectedVariant) },
                            parts = parts,
                        ),
                        projectDir(),
                    )
                    if (!response.isSuccessful) {
                        ok = false
                        val body = response.errorBody()?.string().orEmpty()
                        throw IOException("Send failed: HTTP ${response.code()} $body")
                    }
                }
                _input.value = ""
                _attachments.value = emptyList()
            } catch (e: Exception) {
                if (queueable && e.isUnreachable()) {
                    enqueue(text)
                    _ui.update { it.copy(sending = false, queued = queuedAfterFailedSend(wasBusy, it.queued)) }
                    return@launch
                }
                ok = false
                _ui.value = _ui.value.copy(sending = false, error = e.message ?: "Send failed: unknown error")
            }
            // The user message is persisted async; reconcile once, then SSE patches the rest.
            delay(400)
            refreshAll()
            _ui.value = if (ok) _ui.value.copy(sending = false, error = null) else _ui.value.copy(sending = false)
        }
    }

    fun abort() {
        viewModelScope.launch {
            runCatching { api.abort(sessionId, projectDir()) }
            refreshAll()
        }
    }

    fun retryOnError() {
        _ui.value = _ui.value.copy(error = null)
        refreshAll()
    }

    fun deleteMessage(messageId: String) {
        viewModelScope.launch {
            runCatching { api.deleteMessage(sessionId, messageId, projectDir()) }
            refreshAll()
        }
    }

    fun revertTo(messageId: String) {
        viewModelScope.launch {
            runCatching { api.revertSession(sessionId, RevertBody(messageId), projectDir()) }
            refreshAll()
        }
    }

    fun unrevert() {
        viewModelScope.launch {
            runCatching { api.unrevertSession(sessionId, projectDir()) }
            refreshAll()
        }
    }

    fun forkFrom(messageId: String?, onForked: (String) -> Unit) {
        viewModelScope.launch {
            val forked = runCatching { api.forkSession(sessionId, ForkBody(messageId), projectDir()) }.getOrNull()
            if (forked == null) {
                _ui.update { it.copy(error = "Fork failed") }
            } else {
                onForked(forked.id)
            }
        }
    }

    fun summarize() {
        val selected = _ui.value.selectedModel
        val last = _ui.value.messages.lastOrNull { it.info.role == "assistant" }?.info
        val provider = selected?.providerId ?: last?.providerID
        val model = selected?.modelId ?: last?.modelID
        if (provider.isNullOrBlank() || model.isNullOrBlank()) {
            _ui.update { it.copy(error = "Select a model before summarizing") }
            return
        }
        viewModelScope.launch {
            val response = runCatching {
                api.summarizeSession(sessionId, SummarizeBody(provider, model), projectDir())
            }.getOrNull()
            if (response != true) {
                _ui.update { it.copy(error = "Summarize failed") }
            }
            refreshAll()
        }
    }

    // Messages typed while the session is busy are queued server-side; aborting clears that queue.
    fun cancelQueued() {
        viewModelScope.launch {
            runCatching { api.abort(sessionId, projectDir()) }
            _ui.update { it.copy(queued = 0) }
            refreshAll()
        }
    }

    fun refresh() {
        refreshAll()
    }

    fun dismissError() {
        _ui.value = _ui.value.copy(error = null)
    }

    private fun startEvents(app: OpenCodeApp) {
        viewModelScope.launch {
            // Resubscribe when the project folder changes (the SSE stream is scoped by directory),
            // and only while foregrounded: in the background the notification watcher owns the
            // stream. Returning refreshes once to pick up anything missed.
            combine(app.serverStore.currentDirectory.distinctUntilChanged(), _foreground) { dir, foreground -> dir to foreground }
                .distinctUntilChanged()
                .collectLatest { (dir, foreground) ->
                    if (!foreground) return@collectLatest
                    if (subscribedOnce) refreshAll() else subscribedOnce = true
                    app.repository.events(server, dir).collect { event ->
                        // Heartbeats alone must not suppress polling — only chat-relevant traffic proves
                        // this stream is actually delivering for our instance.
                        if (event.type != "server.heartbeat") lastEventAt = System.currentTimeMillis()
                        when (event.type) {
                            "message.part.updated" -> applyPartUpdated(event)
                            "message.updated" -> applyMessageUpdated(event)
                            "message.part.removed" -> applyPartRemoved(event)
                            "message.removed" -> applyMessageRemoved(event)
                            "session.status" -> applyStatus(event)
                            "session.idle" -> if (isOwnSession(event)) {
                                _ui.update { it.copy(status = SessionStatus(type = "idle"), queued = 0) }
                                // One reconciling fetch per turn: swaps live parts for the stored message.
                                scheduleFullRefresh()
                            }
                            "todo.updated" -> applyTodos(event)
                            "server.connected" -> {
                                scheduleFullRefresh(full = true)
                                app.outbox.flush(server)
                            }
                            "session.updated", "session.diff", "session.compacted" ->
                                if (isOwnSession(event)) scheduleFullRefresh()
                        }
                    }
                }
        }
    }

    // ---- Incremental patching (no network) ----

    private fun isOwnSession(event: OcEvent): Boolean {
        val id = (event.data as? JsonObject)?.get("sessionID")?.jsonPrimitive?.contentOrNull
        return isOwnSession(id)
    }

    private fun isOwnSession(id: String?): Boolean = belongsToSession(id, sessionId)

    private fun applyPartUpdated(event: OcEvent) {
        val properties = event.data as? JsonObject ?: return
        val partJson = properties["part"] ?: return
        val part = runCatching { json.decodeFromJsonElement<Part>(partJson) }.getOrNull() ?: return
        if (!isOwnSession(part.sessionID)) return
        val delta = properties["delta"]?.jsonPrimitive?.contentOrNull
        val messageId = part.messageID
        _ui.update { state ->
            val idx = state.messages.indexOfFirst { it.info.id == messageId }
            if (idx == -1) return@update state
            val message = state.messages[idx]
            val existingIdx = message.parts.indexOfFirst { it.id == part.id }
            val newParts = if (delta != null) {
                val base = if (existingIdx == -1) part.copy(text = "") else message.parts[existingIdx]
                val updated = if (base.type == "text" || base.type == "reasoning") base.copy(text = base.text + delta) else part
                if (existingIdx == -1) message.parts + updated else message.parts.toMutableList().also { it[existingIdx] = updated }
            } else {
                if (existingIdx == -1) message.parts + part else message.parts.toMutableList().also { it[existingIdx] = part }
            }
            val list = state.messages.toMutableList()
            list[idx] = message.copy(parts = newParts)
            state.copy(messages = list)
        }
    }

    private fun applyMessageUpdated(event: OcEvent) {
        val properties = event.data as? JsonObject ?: return
        val info = properties["info"] ?: return
        val message = runCatching { json.decodeFromJsonElement<Message>(info) }.getOrNull() ?: return
        if (!isOwnSession(message.sessionID)) return
        _ui.update { state ->
            val idx = state.messages.indexOfFirst { it.info.id == message.id }
            val list = state.messages.toMutableList()
            if (idx == -1) {
                list.add(MessageData(info = message))
            } else {
                list[idx] = list[idx].copy(info = message)
            }
            state.copy(messages = list)
        }
    }

    private fun applyPartRemoved(event: OcEvent) {
        if (!isOwnSession(event)) return
        val properties = event.data as? JsonObject ?: return
        val messageId = properties["messageID"]?.jsonPrimitive?.contentOrNull ?: return
        val partId = properties["partID"]?.jsonPrimitive?.contentOrNull ?: return
        _ui.update { state ->
            val idx = state.messages.indexOfFirst { it.info.id == messageId }
            if (idx == -1) return@update state
            val message = state.messages[idx]
            val list = state.messages.toMutableList()
            list[idx] = message.copy(parts = message.parts.filterNot { it.id == partId })
            state.copy(messages = list)
        }
    }

    private fun applyMessageRemoved(event: OcEvent) {
        if (!isOwnSession(event)) return
        val properties = event.data as? JsonObject ?: return
        val messageId = properties["messageID"]?.jsonPrimitive?.contentOrNull ?: return
        _ui.update { state -> state.copy(messages = state.messages.filterNot { it.info.id == messageId }) }
    }

    private fun applyStatus(event: OcEvent) {
        if (!isOwnSession(event)) return
        val properties = event.data as? JsonObject ?: return
        val statusJson = properties["status"] ?: return
        val status = runCatching { json.decodeFromJsonElement<SessionStatus>(statusJson) }.getOrNull() ?: return
        _ui.update { it.copy(status = status, queued = if (status.type == "idle") 0 else it.queued) }
    }

    private fun applyTodos(event: OcEvent) {
        if (!isOwnSession(event)) return
        val properties = event.data as? JsonObject ?: return
        val todosJson = properties["todos"] as? JsonArray ?: return
        val todos = runCatching { json.decodeFromJsonElement<List<Todo>>(todosJson) }.getOrNull() ?: return
        _ui.update { it.copy(todos = todos) }
    }

    private fun scheduleFullRefresh(full: Boolean = false) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            delay(400)
            refreshAll(full)
        }
    }

    // ---- Polling: adaptive + power aware ----

    private fun startPolling() {
        viewModelScope.launch {
            while (true) {
                if (_ui.value.sessionMissing) return@launch
                // Background: no polling at all. Wait (without a timer) until the app is back; the
                // SSE subscription restart (startEvents) does the one reconciling fetch.
                if (!_foreground.value) {
                    _foreground.first { it }
                    continue
                }
                val interval = if (_ui.value.busy) 3000L else 15_000L
                delay(interval)
                if (_ui.value.sessionMissing) return@launch
                if (!_foreground.value) continue
                // The SSE stream (including server.heartbeat) already keeps us live — skip the
                // network round-trip while it is healthy. Resume polling after a heartbeat gap.
                if (sseLive()) continue
                refreshAll()
            }
        }
    }

    private fun sseLive(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastEventAt > SSE_TIMEOUT_MS) return false
        // Safety net: reconcile once every few minutes even while connected.
        if (now - lastRefreshAt > 5 * 60_000L) return false
        return true
    }

    /**
     * Reconciles with the server. After the first full page, only the newest messages are fetched
     * (enough to cover anything streamed live) and merged in; if that tail doesn't overlap what we
     * have — the stream was down for a while — it falls back to a full page. The side requests run
     * in parallel, so a refresh costs one round trip instead of four.
     */
    private fun refreshAll(full: Boolean = false) {
        viewModelScope.launch {
            lastRefreshAt = System.currentTimeMillis()
            try {
                val existing = _ui.value.messages
                val tail = !full && loadedFull && existing.isNotEmpty()
                val live = existing.count { m -> m.parts.any { ":live:" in it.id } }
                val limit = refreshLimit(tail, live, PAGE_SIZE, TAIL_SIZE)
                val dir = projectDir()
                coroutineScope {
                    val statusD = async { runCatching { api.sessionStatus(dir)[sessionId] }.getOrNull() }
                    val sessionD = async { runCatching { api.session(sessionId, dir) }.getOrNull() }
                    val todosD = async { runCatching { api.todos(sessionId, dir) }.getOrNull() }
                    val page = api.messagesPage(sessionId, limit, null, dir)
                    if (page.code() == 404) {
                        statusD.cancel(); sessionD.cancel(); todosD.cancel()
                        markSessionMissing()
                        return@coroutineScope
                    }
                    val body = page.body() ?: throw IOException("HTTP ${page.code()}")
                    // Mapping the page, checking for a gap, merging and encoding the cache copy can
                    // touch megabytes (tool output, base64 images). None of it belongs on the main
                    // thread: a refresh must not jank a frame the stream is painting.
                    val prepared = withContext(Dispatchers.Default) {
                        val decoded = body.mapNotNull { element ->
                            runCatching { json.decodeFromJsonElement<MessageData>(element) }.getOrNull()
                        }
                        val gap = tailHasGap(
                            tail = tail,
                            pageCount = decoded.size,
                            limit = limit,
                            pageFirstId = decoded.firstOrNull()?.info?.id,
                            existingIds = existing.mapTo(HashSet(existing.size)) { it.info.id },
                        )
                        decoded to gap
                    }
                    val messages = prepared.first
                    // A full tail with nothing we already have means a gap: fetch a whole page instead.
                    if (prepared.second) {
                        statusD.cancel(); sessionD.cancel(); todosD.cancel()
                        refreshAll(full = true)
                        return@coroutineScope
                    }
                    if (!tail) {
                        nextCursor = page.headers()["X-Next-Cursor"]
                        loadedFull = true
                    }
                    val status = statusD.await()
                    val session = sessionD.await()
                    val todos = todosD.await()
                    val current = _ui.value.messages
                    val (merged, cached) = withContext(Dispatchers.Default) {
                        val merged = mergeNewestMessages(current, messages)
                        // Newest messages win when the page has to shrink to stay readable.
                        merged to chatCachePayload(json, merged.takeLast(PAGE_SIZE))
                    }
                    if (cached != null) runCatching { app.cacheStore.put(messagesKey, cached) }
                    // Preserve existing error so the banner stays visible until dismissed or a send succeeds.
                    _ui.value = _ui.value.copy(
                        messages = merged,
                        session = session ?: _ui.value.session,
                        status = status,
                        queued = queuedAfterStatus(status?.type, _ui.value.queued),
                        todos = todos ?: _ui.value.todos,
                        hasMore = nextCursor != null,
                        loading = false,
                        savedCopyAt = null,
                        refreshAt = System.currentTimeMillis(),
                    )
                    updateWidget(session, status, merged)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // A deleted session is not a network failure: hosts go back to their start state.
                if (e is HttpException && e.code() == 404) {
                    markSessionMissing()
                    return@launch
                }
                // Unreachable: keep the saved copy on screen; the offline banner says why.
                val now = System.currentTimeMillis()
                _ui.value = if (e.isUnreachable()) _ui.value.copy(loading = false, refreshAt = now)
                else _ui.value.copy(loading = false, refreshAt = now, error = "Load messages: ${e.message ?: "unknown error"}")
            }
        }
    }

    /** 404 from the messages/session route: the session was deleted (here or on another device). */
    private fun markSessionMissing() {
        _ui.update {
            it.copy(
                loading = false,
                loadingOlder = false,
                sessionMissing = true,
                error = null,
                refreshAt = System.currentTimeMillis(),
            )
        }
    }

    // ---- Outbox: prompts typed while offline ----

    /** This session's queued prompts, oldest first. */
    val outbox: StateFlow<List<OutboxItem>> = app.outbox.items
        .map { list -> list.filter { it.serverId == server.id && it.sessionId == sessionId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun enqueue(text: String) {
        val state = _ui.value
        app.outbox.add(
            OutboxItem(
                serverId = server.id,
                sessionId = sessionId,
                directory = projectDir(),
                body = SendMessageBody(
                    agent = state.selectedAgent,
                    model = state.selectedModel?.let { ModelRef(it.providerId, it.modelId, state.selectedVariant) },
                    parts = listOf(PartInput(type = "text", text = text)),
                ),
                text = text,
            ),
        )
        _input.value = ""
    }

    fun removeQueued(id: String) = app.outbox.remove(id)
    fun retryQueued(id: String) = app.outbox.retry(id, server)

    private fun updateWidget(session: Session?, status: SessionStatus?, messages: List<MessageData>) {
        val snippet = messages.lastOrNull { it.info.role == "assistant" }
            ?.parts?.firstOrNull { it.type == "text" }?.text?.trim()?.take(160)
        val widget = dev.opencode.mobile.notify.StatusWidget
        try {
            widget.update(
                app,
                session?.title.orEmpty(),
                status?.type ?: "idle",
                snippet ?: "No messages yet",
            )
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val PAGE_SIZE = 50
        /** Messages fetched by a routine refresh once the first page is loaded. */
        private const val TAIL_SIZE = 6
        private const val MAX_ATTACHMENT_BYTES = 16 * 1024 * 1024
        private const val SSE_TIMEOUT_MS = 45_000L
    }
}

/** A failure to reach the server at all (as opposed to the server answering with an error). */
private fun Throwable.isUnreachable(): Boolean = this is java.net.ConnectException ||
    this is java.net.SocketTimeoutException || this is java.net.UnknownHostException ||
    this is java.net.NoRouteToHostException || this is java.net.PortUnreachableException ||
    (this is IOException && message?.contains("Failed to connect", ignoreCase = true) == true)
