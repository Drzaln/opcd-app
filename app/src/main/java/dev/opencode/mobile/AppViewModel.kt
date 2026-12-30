package dev.opencode.mobile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opencode.mobile.data.model.PermissionReplyBody
import dev.opencode.mobile.data.model.PermissionReplyV2Body
import dev.opencode.mobile.data.model.PermissionRequest
import dev.opencode.mobile.data.model.QuestionReplyBody
import dev.opencode.mobile.data.model.QuestionRequest
import dev.opencode.mobile.data.net.ConnectionDoctor
import dev.opencode.mobile.data.net.NsdDiscovery
import dev.opencode.mobile.data.net.OpenCodeRepository
import dev.opencode.mobile.data.net.ProbeErrors
import dev.opencode.mobile.data.net.ServerAddress
import dev.opencode.mobile.data.net.ServerAddressCheck
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.data.net.ServerStore
import dev.opencode.mobile.notify.NotificationPermission
import dev.opencode.mobile.notify.NotificationReadiness
import dev.opencode.mobile.notify.NotificationStatus
import dev.opencode.mobile.notify.NotifyGate
import dev.opencode.mobile.notify.NotifyScheduler
import dev.opencode.mobile.notify.SessionWatchService
import dev.opencode.mobile.update.UpdateLogic
import dev.opencode.mobile.update.UpdateState
import dev.opencode.mobile.update.Updater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.File

class AppViewModel(private val app: OpenCodeApp) : ViewModel() {

    private val store: ServerStore = app.serverStore
    private val repository: OpenCodeRepository = app.repository
    val nsd = NsdDiscovery(app)
    private val updater = Updater(app)

    val servers: StateFlow<List<ServerConfig>> =
        store.servers.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val activeServer: StateFlow<ServerConfig?> =
        combine(store.activeId, store.servers) { id, list -> list.firstOrNull { it.id == id } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _currentDirectory = MutableStateFlow<String?>(null)
    val currentDirectory: StateFlow<String?> = _currentDirectory

    /** True while any app activity is started (foreground). Background work is left to the watcher. */
    private val _foreground = MutableStateFlow(true)
    val foreground: StateFlow<Boolean> = _foreground

    fun setForeground(value: Boolean) {
        // Always sync the notification gate (the first ON_START must win even when the default is
        // already "foreground", otherwise the watcher would think the app is in the background).
        NotifyGate.setForeground(value)
        if (_foreground.value == value) return
        _foreground.value = value
        // Don't wait up to the background interval to refresh the chip when coming back.
        if (value) {
            refreshConnection()
            // A permission revoked in system settings while we were away must stop the watcher.
            refreshNotificationState()
        }
    }

    private val _connection = MutableStateFlow(ConnectionState())
    val connection: StateFlow<ConnectionState> = _connection

    data class Prompts(
        val permissions: List<PermissionRequest> = emptyList(),
        val questions: List<QuestionRequest> = emptyList(),
    )

    private val _prompts = MutableStateFlow(Prompts())
    val prompts: StateFlow<Prompts> = _prompts

    private val promptJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    val themeMode: StateFlow<dev.opencode.mobile.ui.theme.ThemeMode> =
        store.theme.map { dev.opencode.mobile.ui.theme.themeModeFrom(it) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, dev.opencode.mobile.ui.theme.ThemeMode.SYSTEM)

    fun setThemeMode(mode: dev.opencode.mobile.ui.theme.ThemeMode) {
        viewModelScope.launch { store.setTheme(mode.name.lowercase()) }
    }

    val helper: StateFlow<dev.opencode.mobile.data.net.HelperState> get() = app.helper.state

    fun refreshHelper() = app.helper.refresh()

    fun pairHelper(onCode: (String) -> Unit, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val device = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim()
            val error = try {
                app.helper.pair(device, onCode)
                null
            } catch (e: Exception) {
                e.message ?: "Pairing failed"
            }
            onDone(error)
        }
    }

    fun unpairHelper() {
        viewModelScope.launch { app.helper.unpair() }
    }

    val notificationsEnabled: StateFlow<Boolean> =
        store.notificationsEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /**
     * Whether alerts can actually be posted right now (permission granted, app notifications on,
     * toggle on). Settings (.5.3) uses this to explain a disabled/blocked toggle; the watcher and
     * the fallback worker use it to refuse background work that could never notify.
     */
    private val _notificationReadiness = MutableStateFlow(NotificationReadiness.READY)
    val notificationReadiness: StateFlow<NotificationReadiness> = _notificationReadiness

    /** OFF / ON / PERMISSION_MISSING / BLOCKED — the single model Settings should render. */
    val notificationStatus: StateFlow<NotificationStatus> =
        combine(store.notificationsEnabled, _notificationReadiness) { enabled, readiness ->
            NotificationPermission.status(enabled, readiness)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, NotificationStatus.OFF)

    init {
        // AppViewModel is created by the activity, so the process is foreground until ON_STOP.
        NotifyGate.setForeground(true)
        watchNetwork()
        viewModelScope.launch {
            store.currentDirectory.collect { dir ->
                if (_currentDirectory.value != dir) _currentDirectory.value = dir
            }
        }
        // Must run after the notification state properties above: Main.immediate can resume this
        // before the constructor finished, and a null _notificationReadiness crashed fresh installs.
        refreshNotificationState()
        watchPrompts()
        startConnectionWatch()
        viewModelScope.launch { activeServer.collect { app.helper.attach(it) } }
    }

    /**
     * Persists the intent and (re)starts the watcher only when the system allows it. Enabling
     * without the Android 13 permission is a no-op: Settings asks first and calls this again on
     * grant, so the toggle can never show "on" while every notification is silently dropped.
     */
    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled && !NotificationPermission.canPost(app)) {
                store.setNotificationsEnabled(false)
                refreshNotificationState()
                return@launch
            }
            store.setNotificationsEnabled(enabled)
            if (enabled) {
                SessionWatchService.start(app)
                NotifyScheduler.enable(app)
            } else {
                SessionWatchService.stop(app)
                NotifyScheduler.disable(app)
            }
            refreshNotificationState()
        }
    }

    /** Called on foreground return and after the permission sheet resolves. */
    fun refreshNotificationState() {
        viewModelScope.launch {
            val wants = store.notificationsEnabled.first()
            if (!wants) {
                _notificationReadiness.value = NotificationReadiness.READY
                SessionWatchService.stop(app)
                NotifyScheduler.disable(app)
                return@launch
            }
            val readiness = NotificationPermission.current(app)
            _notificationReadiness.value = readiness
            if (readiness == NotificationReadiness.READY) {
                SessionWatchService.start(app)
                NotifyScheduler.enable(app)
            } else {
                // Permission revoked / channel muted: don't keep a foreground service and a live
                // connection for alerts that can't be shown.
                SessionWatchService.stop(app)
                NotifyScheduler.disable(app)
            }
        }
    }

    private val _update = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val update: StateFlow<UpdateState> = _update

    private var updateChecked = false

    private val _checkingUpdate = MutableStateFlow(false)
    val checkingUpdate: StateFlow<Boolean> = _checkingUpdate

    private val _updateMessage = MutableStateFlow<String?>(null)
    val updateMessage: StateFlow<String?> = _updateMessage

    fun checkForUpdate(force: Boolean = false) {
        if (updateChecked && !force) return
        if (_checkingUpdate.value) return
        updateChecked = true
        _checkingUpdate.value = true
        if (force) {
            // Clear stale feedback right away so the tap always visibly does something. Leave a live
            // download/install prompt alone.
            _updateMessage.value = null
            if (_update.value is UpdateState.Available || _update.value is UpdateState.Failed) {
                _update.value = UpdateState.Idle
            }
        }
        viewModelScope.launch {
            try {
                when (val check = updater.check()) {
                    is UpdateLogic.Check.Newer -> {
                        if (!force && store.skippedUpdateVersion.first() == check.version) return@launch
                        _update.value = UpdateState.Available(check.version)
                        if (force) _updateMessage.value = "v${check.version} is available"
                    }
                    UpdateLogic.Check.Latest -> {
                        if (force) _updateMessage.value = "You're on the latest version (v${updater.currentVersion})"
                    }
                    is UpdateLogic.Check.Failed -> {
                        if (force) _updateMessage.value = check.message
                    }
                }
            } finally {
                _checkingUpdate.value = false
            }
        }
    }

    fun downloadUpdate(version: String) {
        if (_update.value is UpdateState.Downloading) return
        viewModelScope.launch {
            _update.value = UpdateState.Downloading(version, 0)
            try {
                val file = updater.download { percent ->
                    _update.value = UpdateState.Downloading(version, percent)
                }
                _update.value = UpdateState.Ready(version, file)
            } catch (e: Exception) {
                _update.value = UpdateState.Failed(e.message ?: "Download failed", version)
            }
        }
    }

    fun installUpdate(file: File) {
        val version = (_update.value as? UpdateState.Ready)?.version
        if (!updater.canRequestInstalls()) {
            updater.openInstallSettings()
            return
        }
        runCatching { updater.install(file) }
            .onFailure { _update.value = UpdateState.Failed(it.message ?: "Install failed", version) }
    }

    /**
     * "Later" — from Available or Ready, so a downloaded-but-not-installed update doesn't re-prompt
     * on every launch. The shell passes null for Ready; fall back to the state's own version.
     */
    fun dismissUpdate(version: String?) {
        val state = _update.value
        val target = version ?: when (state) {
            is UpdateState.Available -> state.version
            is UpdateState.Ready -> state.version
            else -> null
        }
        _update.value = UpdateState.Idle
        if (target != null) {
            viewModelScope.launch { store.setSkippedUpdateVersion(target) }
        }
    }

    // ---- Blocking prompts (permissions + questions) are app-wide so they are never missed,
    //      including when the server is the TUI on another port or the app is not in the chat.

    private fun watchPrompts() {
        viewModelScope.launch {
            combine(store.activeId, store.servers, store.currentDirectory) { id, list, dir ->
                Triple(list.firstOrNull { it.id == id }, id, dir)
            }
                .combine(_foreground) { triple, foreground -> triple to foreground }
                .distinctUntilChanged()
                .collectLatest { (triple, foreground) ->
                    val (server, _, dir) = triple
                    if (server == null) {
                        _prompts.value = Prompts()
                        return@collectLatest
                    }
                    // In the background the notification watcher (when enabled) owns the event
                    // stream; keeping this subscription would hold the SSE connection open and wake
                    // the app for prompts the UI can't show. Refresh on return instead.
                    if (!foreground) return@collectLatest
                    // Re-fetch on every (re)subscribe so prompts raised while disconnected show up.
                    refreshPrompts(server, dir)
                    app.repository.events(server, dir).collect { event -> applyPromptEvent(event) }
                }
        }
    }

    fun refreshPrompts() {
        viewModelScope.launch {
            val server = activeServer.value ?: return@launch
            refreshPrompts(server, currentDirectory.value)
        }
    }

    private suspend fun refreshPrompts(server: ServerConfig, dir: String?) {
        val api = repository.apiFor(server)
        val permissions = runCatching { api.pendingPermissions(dir) }.getOrNull()
        val questions = runCatching { api.pendingQuestions(dir) }.getOrNull()
        _prompts.update {
            it.copy(
                permissions = permissions ?: it.permissions,
                questions = questions ?: it.questions,
            )
        }
    }

    private fun applyPromptEvent(event: dev.opencode.mobile.data.net.OcEvent) {
        val properties = event.data as? kotlinx.serialization.json.JsonObject
        when (event.type) {
            "permission.updated", "permission.asked" -> {
                val request = properties?.let {
                    runCatching { promptJson.decodeFromJsonElement<PermissionRequest>(it) }.getOrNull()
                } ?: return
                if (request.id.isEmpty()) return
                _prompts.update { if (it.permissions.any { p -> p.id == request.id }) it else it.copy(permissions = it.permissions + request) }
            }
            "permission.replied" -> {
                val id = properties?.promptId("requestID", "permissionID", "id")
                if (id == null) {
                    refreshPrompts()
                    return
                }
                _prompts.update { p -> p.copy(permissions = p.permissions.filterNot { it.id == id }) }
            }
            "question.asked", "question.v2.asked" -> {
                val request = properties?.let {
                    runCatching { promptJson.decodeFromJsonElement<QuestionRequest>(it) }.getOrNull()
                } ?: return
                if (request.id.isEmpty()) return
                _prompts.update { if (it.questions.any { q -> q.id == request.id }) it else it.copy(questions = it.questions + request) }
            }
            "question.replied", "question.v2.replied", "question.rejected", "question.v2.rejected" -> {
                val id = properties?.promptId("requestID", "id")
                if (id == null) {
                    refreshPrompts()
                    return
                }
                _prompts.update { p -> p.copy(questions = p.questions.filterNot { it.id == id }) }
            }
        }
    }

    private fun kotlinx.serialization.json.JsonObject.promptId(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            (get(key) as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        }

    fun respondPermission(request: PermissionRequest, response: String) {
        viewModelScope.launch {
            _prompts.update { p -> p.copy(permissions = p.permissions.filterNot { it.id == request.id }) }
            val server = activeServer.value ?: return@launch
            val dir = currentDirectory.value
            val api = repository.apiFor(server)
            val legacy = runCatching {
                api.replyPermission(request.sessionID, request.id, PermissionReplyBody(response), dir)
            }.getOrNull()
            val ok = legacy?.isSuccessful == true || runCatching {
                api.replyPermissionV2(request.id, PermissionReplyV2Body(response), dir).isSuccessful
            }.getOrDefault(false)
            if (!ok) _prompts.update { p -> p.copy(permissions = p.permissions + request) }
        }
    }

    fun answerQuestion(request: QuestionRequest, answers: List<List<String>>) {
        viewModelScope.launch {
            _prompts.update { p -> p.copy(questions = p.questions.filterNot { it.id == request.id }) }
            val server = activeServer.value ?: return@launch
            val ok = runCatching {
                repository.apiFor(server)
                    .replyQuestion(request, answers, currentDirectory.value)
                    .isSuccessful
            }.getOrDefault(false)
            if (!ok) _prompts.update { p -> p.copy(questions = p.questions + request) }
        }
    }

    fun rejectQuestion(request: QuestionRequest) {
        viewModelScope.launch {
            _prompts.update { p -> p.copy(questions = p.questions.filterNot { it.id == request.id }) }
            val server = activeServer.value ?: return@launch
            runCatching {
                repository.apiFor(server).rejectQuestion(request, currentDirectory.value)
            }
        }
    }

    fun setDirectory(directory: String?) {
        _currentDirectory.value = directory
        viewModelScope.launch { store.setCurrentDirectory(directory) }
    }

    fun apiFor(server: ServerConfig) = repository.apiFor(server)

    fun events(server: ServerConfig) = repository.events(server)

    // ---- "Ask agent": a prefilled draft waiting for the chat composer ----

    data class Draft(
        val serverId: String,
        val text: String,
        val attachments: List<SharedAttachment> = emptyList(),
        /** When set, only that chat consumes the draft; older chats ignore it during navigation. */
        val sessionId: String? = null,
    )

    private val _draft = MutableStateFlow<Draft?>(null)
    /** A prompt produced by a selection or outside share, to be prefilled in the composer. */
    val draft: StateFlow<Draft?> = _draft

    fun setDraft(
        serverId: String,
        text: String,
        attachments: List<SharedAttachment> = emptyList(),
        sessionId: String? = null,
    ) {
        _draft.value = Draft(serverId, text, attachments, sessionId)
    }

    fun consumeDraft(draft: Draft) {
        if (_draft.value == draft) _draft.value = null
    }

    /** The chat that was last on screen, so "Ask agent" from another tab can reuse it. */
    data class ChatRef(val serverId: String, val sessionId: String, val directory: String?)

    private val _lastChat = MutableStateFlow<ChatRef?>(null)
    val lastChat: StateFlow<ChatRef?> = _lastChat

    fun noteChat(serverId: String, sessionId: String, directory: String?) {
        _lastChat.value = ChatRef(serverId, sessionId, directory)
    }

    /** Creates an empty session for a project (used when "Ask agent" has no chat to land in). */
    suspend fun createSession(serverId: String, directory: String?): String? {
        val server = servers.value.firstOrNull { it.id == serverId } ?: return null
        return runCatching {
            repository.apiFor(server).createSession(dev.opencode.mobile.data.model.CreateSessionBody(), directory).id
        }.getOrNull()
    }

    private fun startConnectionWatch() {
        viewModelScope.launch {
            activeServer.collectLatest { server ->
                if (server == null) {
                    _connection.value = ConnectionState(status = ConnectionStatus.OFFLINE, error = "No server selected")
                    return@collectLatest
                }
                _connection.value = ConnectionState(status = ConnectionStatus.CHECKING)
                while (true) {
                    refreshConnection(server)
                    // Foreground: keep the chip live. Background: cheap heartbeat only — the
                    // notification watcher (if enabled) is what has to stay responsive there.
                    val interval = when {
                        !_foreground.value -> 5 * 60_000L
                        _connection.value.status == ConnectionStatus.OFFLINE -> 15_000L
                        else -> 30_000L
                    }
                    kotlinx.coroutines.delay(interval)
                }
            }
        }
    }

    fun refreshConnection(server: ServerConfig? = activeServer.value) {
        val target = server ?: return
        viewModelScope.launch {
            val result = probe(target)
            if (activeServer.value?.id != target.id) return@launch
            _connection.value = if (result.ok) {
                ConnectionState(
                    status = ConnectionStatus.CONNECTED,
                    version = result.version.takeIf { it.isNotBlank() },
                    latencyMs = result.latencyMs,
                    checkedAt = System.currentTimeMillis(),
                )
            } else {
                ConnectionState(
                    status = ConnectionStatus.OFFLINE,
                    error = result.error.ifBlank { result.advice ?: result.title },
                    latencyMs = result.latencyMs,
                    checkedAt = System.currentTimeMillis(),
                    diagnosis = result.diagnosis,
                )
            }
            if (result.ok) app.outbox.flush(target)
        }
    }

    /** Re-checks the moment the phone's network changes (signal back, Wi-Fi ↔ data, VPN on/off). */
    private fun watchNetwork() {
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) { recheckSoon() }
            override fun onLost(network: android.net.Network) { recheckSoon() }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
        addCloseable { runCatching { cm.unregisterNetworkCallback(callback) } }
    }

    private var recheckJob: kotlinx.coroutines.Job? = null
    private fun recheckSoon() {
        recheckJob?.cancel()
        recheckJob = viewModelScope.launch {
            kotlinx.coroutines.delay(1_500) // let the new network (and Tailscale) settle
            refreshConnection()
        }
    }

    /**
     * Health-checks exactly the values in the form (never a cached client) and maps any failure to a
     * sentence the user can act on. A malformed address is rejected before Retrofit sees it.
     */
    suspend fun probe(server: ServerConfig): ServerProbeResult {
        val address = ServerAddress.check(server.baseUrl)
        if (address !is ServerAddressCheck.Valid) {
            val message = (address as ServerAddressCheck.Invalid).message
            return ServerProbeResult(
                ok = false,
                error = message,
                title = "Check the server address",
                advice = message,
            )
        }
        val target = server.copy(baseUrl = (address as ServerAddressCheck.Valid).url)
        val start = System.currentTimeMillis()
        return try {
            val api = repository.probeApi(target)
            val health = api.health()
            val latency = System.currentTimeMillis() - start
            if (health.healthy) {
                ServerProbeResult(ok = true, version = health.version, latencyMs = latency)
            } else {
                ServerProbeResult(
                    ok = false,
                    title = "opencode isn't ready",
                    advice = "The server answered but reported that it can't serve requests. Restart it on the Mac, then test again.",
                    latencyMs = latency,
                )
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            val diagnosis = runCatching { ConnectionDoctor.diagnose(app, target, e.message) }.getOrNull()
            val problem = ProbeErrors.describe(e.message, e.javaClass.simpleName)
            ServerProbeResult(
                ok = false,
                error = e.message ?: e.javaClass.simpleName,
                title = diagnosis?.title ?: problem?.title.orEmpty(),
                advice = diagnosis?.advice ?: problem?.advice,
                latencyMs = latency,
                diagnosis = diagnosis,
            )
        }
    }

    fun setActive(id: String) {
        viewModelScope.launch { store.setActive(id) }
    }

    fun addServer(config: ServerConfig) {
        repository.forget(config.id)
        viewModelScope.launch {
            store.add(config)
            if (activeServer.value?.id == config.id) refreshConnection(config)
        }
    }

    suspend fun addServerSync(config: ServerConfig) {
        repository.forget(config.id)
        store.add(config)
    }

    suspend fun setActiveSync(id: String) {
        store.setActive(id)
    }

    fun removeServer(id: String) {
        repository.forget(id)
        viewModelScope.launch { store.remove(id) }
    }

    fun clearActive() {
        viewModelScope.launch { store.clearActive() }
    }
}

data class ServerProbeResult(
    val ok: Boolean,
    val version: String = "",
    /** Raw transport text, shown as a details line under the friendly [title]/[advice]. */
    val error: String = "",
    val title: String = "",
    val advice: String? = null,
    val latencyMs: Long? = null,
    val diagnosis: dev.opencode.mobile.data.net.Diagnosis? = null,
)

enum class ConnectionStatus { CHECKING, CONNECTED, OFFLINE }

data class ConnectionState(
    val status: ConnectionStatus = ConnectionStatus.CHECKING,
    val version: String? = null,
    val error: String? = null,
    val latencyMs: Long? = null,
    val checkedAt: Long = 0L,
    /** Why it's offline, when it is (filled in by [dev.opencode.mobile.data.net.ConnectionDoctor]). */
    val diagnosis: dev.opencode.mobile.data.net.Diagnosis? = null,
)