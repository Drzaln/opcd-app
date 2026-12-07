package dev.opencode.mobile.notify

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.PermissionRequest
import dev.opencode.mobile.data.net.ServerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

/**
 * One connection for notifications while the app is in the background. Notifications are only
 * posted when the app is not foreground (the permission/question sheet and session status cover the
 * foreground) and only while the system still allows them; the same stream keeps the home-screen
 * widget fresh either way.
 */
class SessionWatchService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val json = Json { ignoreUnknownKeys = true }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        Notifications.ensureChannels(this)
        ServiceCompat.startForeground(
            this,
            Notifications.WATCH_ID,
            Notifications.watchNotification(this, "Watching for finished turns…"),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        // No permission or the toggle was turned off: don't keep a live connection for alerts
        // that can never be shown. The app still has its own foreground connection.
        if (!NotificationPermission.canPost(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        startWatch()
        return START_STICKY
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun startWatch() {
        job?.cancel()
        val app = applicationContext as OpenCodeApp
        job = scope.launch {
            // A direct start (Settings' permission callback) can arrive just before the preference
            // write lands; give it a moment so a fresh enable is not mistaken for "turned off".
            kotlinx.coroutines.delay(1_000)
            if (!app.serverStore.notificationsEnabled.first()) {
                stopSelf()
                return@launch
            }
            app.serverStore.activeId
                .flatMapLatest { id ->
                    app.serverStore.servers.map { list -> list.firstOrNull { it.id == id } }
                }
                .filterNotNull()
                .combine(app.serverStore.currentDirectory) { server, dir -> server to dir }
                .distinctUntilChanged()
                .collectLatest { (server, dir) -> watchServer(app, server, dir) }
        }
    }

    private val busySessions = mutableSetOf<String>()

    private suspend fun watchServer(app: OpenCodeApp, server: ServerConfig, directory: String?) {
        val api = app.repository.apiFor(server)
        app.repository.events(server, directory).collect { event ->
            val data = event.data as? JsonObject
            val sessionId = data?.get("sessionID")?.jsonPrimitive?.contentOrNull
            when (event.type) {
                "session.status" -> {
                    val status = (data?.get("status") as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull
                    if (sessionId != null) {
                        when (status) {
                            "busy", "retry" -> {
                                busySessions.add(sessionId)
                                updateWidget(api, sessionId, "busy")
                            }
                            "idle" -> if (busySessions.remove(sessionId)) {
                                finishTurn(api, sessionId)
                            }
                        }
                    }
                }
                "session.idle" -> {
                    if (sessionId != null && busySessions.remove(sessionId)) {
                        finishTurn(api, sessionId)
                    }
                }
                "permission.updated", "permission.asked" -> {
                    val request = data?.let {
                        runCatching { json.decodeFromJsonElement<PermissionRequest>(it) }.getOrNull()
                    }
                    if (request != null && request.id.isNotBlank() && request.sessionID.isNotBlank()) {
                        val id = Notifications.permissionId(request.id)
                        if (NotifyGate.shouldAlert()) {
                            Notifications.postPermission(this@SessionWatchService, id, request, server.id)
                        }
                    } else if (NotifyGate.shouldAlert()) {
                        val label = data?.get("permission")?.jsonPrimitive?.contentOrNull
                            ?: data?.get("title")?.jsonPrimitive?.contentOrNull
                            ?: "Permission requested"
                        Notifications.post(
                            this@SessionWatchService,
                            NotificationActions.notificationId(
                                NotifyKind.PERMISSION,
                                "unknown-${sessionId.orEmpty()}",
                            ),
                            "opencode needs you",
                            label,
                        )
                    }
                }
                "permission.replied" -> {
                    val requestId = data?.get("requestID")?.jsonPrimitive?.contentOrNull
                        ?: data?.get("permissionID")?.jsonPrimitive?.contentOrNull
                        ?: data?.get("id")?.jsonPrimitive?.contentOrNull
                    requestId?.let { Notifications.cancel(this@SessionWatchService, Notifications.permissionId(it)) }
                }
                "question.asked", "question.v2.asked" -> {
                    val first = (data?.get("questions") as? JsonArray)?.firstOrNull() as? JsonObject
                    val header = first?.get("header")?.jsonPrimitive?.contentOrNull
                    val question = first?.get("question")?.jsonPrimitive?.contentOrNull
                    val requestId = data?.get("id")?.jsonPrimitive?.contentOrNull ?: "question-${sessionId.orEmpty()}"
                    val text = listOfNotNull(header, question).firstOrNull { it.isNotBlank() } ?: "Question requested"
                    if (NotifyGate.shouldAlert()) {
                        Notifications.postQuestion(
                            this@SessionWatchService,
                            requestId,
                            sessionTitle(api, sessionId),
                            text,
                        )
                    }
                }
                "question.replied", "question.v2.replied", "question.rejected", "question.v2.rejected" -> {
                    val requestId = data?.get("requestID")?.jsonPrimitive?.contentOrNull ?: return@collect
                    Notifications.cancel(
                        this@SessionWatchService,
                        NotificationActions.notificationId(NotifyKind.QUESTION, requestId),
                    )
                }
            }
        }
    }

    /** One session fetch feeds both the notification and the widget (was two HTTP calls). */
    private fun finishTurn(api: dev.opencode.mobile.data.net.OpenCodeApi, sessionId: String) {
        scope.launch {
            val title = runCatching { api.session(sessionId) }.getOrNull()?.title.orEmpty().ifEmpty { "Session" }
            if (NotifyGate.shouldAlert()) {
                Notifications.postTurnFinished(this@SessionWatchService, sessionId, title)
            }
            StatusWidget.update(this@SessionWatchService, title, "idle", "Turn finished")
        }
    }

    private fun updateWidget(api: dev.opencode.mobile.data.net.OpenCodeApi, sessionId: String, status: String) {
        scope.launch {
            val title = runCatching { api.session(sessionId) }.getOrNull()?.title.orEmpty().ifEmpty { "Session" }
            StatusWidget.update(
                this@SessionWatchService,
                title,
                status,
                if (status == "busy") "opencode is working…" else "Turn finished",
            )
        }
    }

    private suspend fun sessionTitle(api: dev.opencode.mobile.data.net.OpenCodeApi, sessionId: String?): String =
        sessionId?.let { runCatching { api.session(it) }.getOrNull()?.title }.orEmpty().ifEmpty { "Session" }

    override fun onDestroy() {
        running = false
        job?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "dev.opencode.mobile.STOP_WATCH"

        @Volatile
        private var running = false

        fun start(context: Context) {
            if (running || !NotificationPermission.canPost(context)) return
            val intent = Intent(context, SessionWatchService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SessionWatchService::class.java))
        }
    }
}
