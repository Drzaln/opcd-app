package dev.opencode.mobile.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.opencode.mobile.MainActivity
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.PermissionReplyBody
import dev.opencode.mobile.data.model.PermissionReplyV2Body
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections

/**
 * Notification → permission reply. Intents carry only server/session/request IDs and the decision;
 * the server config (and password) is loaded locally. The request must still be pending for the same
 * session before anything is sent. Offline/401/stale requests open the app instead.
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Notifications.ACTION_PERMISSION) return
        val serverId = intent.getStringExtra(Notifications.EXTRA_SERVER).orEmpty()
        val sessionId = intent.getStringExtra(Notifications.EXTRA_SESSION).orEmpty()
        val requestId = intent.getStringExtra(Notifications.EXTRA_REQUEST).orEmpty()
        val decision = intent.getStringExtra(Notifications.EXTRA_DECISION)
        val notifyId = intent.getIntExtra(Notifications.EXTRA_NOTIFY_ID, -1)
        if (!NotificationActions.isValidDecision(decision)) return
        val key = "$requestId|$decision"
        synchronized(handled) {
            if (handled.size > 200) handled.clear()
            if (!handled.add(key)) return
        }
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            var replied = false
            try {
                val app = context.applicationContext as? OpenCodeApp
                if (app != null) {
                    val server = app.serverStore.servers.first().firstOrNull { it.id == serverId }
                    val dir = app.serverStore.currentDirectory.first()
                    if (server != null) {
                        val api = app.repository.apiFor(server)
                        val pending = withTimeoutOrNull(8_000) { api.pendingPermissions(dir) }.orEmpty()
                        val request = NotificationActions.findRequest(pending, requestId, sessionId)
                        if (request != null) {
                            val legacy = runCatching {
                                api.replyPermission(sessionId, requestId, PermissionReplyBody(decision!!), dir)
                            }.getOrNull()
                            replied = legacy?.isSuccessful == true || runCatching {
                                api.replyPermissionV2(requestId, PermissionReplyV2Body(decision!!), dir).isSuccessful
                            }.getOrDefault(false)
                        }
                    }
                }
            } catch (_: Exception) {
                replied = false
            } finally {
                if (notifyId >= 0) Notifications.cancel(context, notifyId)
                if (!replied) openApp(context)
                pendingResult.finish()
            }
        }
    }

    private fun openApp(context: Context) {
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }
    }

    private companion object {
        val handled: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())
    }
}
