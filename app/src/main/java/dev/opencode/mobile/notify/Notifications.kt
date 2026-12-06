package dev.opencode.mobile.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import dev.opencode.mobile.MainActivity
import dev.opencode.mobile.R
import dev.opencode.mobile.data.model.PermissionRequest

object Notifications {
    const val CHANNEL_WATCH = "watch"
    const val CHANNEL_DONE = "done"
    const val WATCH_ID = 1

    const val ACTION_PERMISSION = "dev.opencode.mobile.PERMISSION_ACTION"
    const val EXTRA_SERVER = "server"
    const val EXTRA_SESSION = "session"
    const val EXTRA_REQUEST = "request"
    const val EXTRA_DECISION = "decision"
    const val EXTRA_NOTIFY_ID = "notify_id"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_WATCH, "Background watch", NotificationManager.IMPORTANCE_MIN),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, "Turn finished", NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    fun watchNotification(context: Context, text: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_WATCH)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("opencode watch")
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()

    fun post(context: Context, id: Int, title: String, text: String) =
        post(context, id, title, text, emptyList())

    fun post(
        context: Context,
        id: Int,
        title: String,
        text: String,
        actions: List<NotificationCompat.Action>,
    ) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val builder = NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openApp(context))
        for (action in actions) builder.addAction(action)
        manager.notify(id, builder.build())
    }

    /** Permission notification with Allow once / Always / Deny actions (no secrets in the intents). */
    fun postPermission(context: Context, id: Int, request: PermissionRequest, serverId: String) {
        if (request.id.isBlank() || request.sessionID.isBlank()) {
            post(context, id, "opencode needs you", request.label)
            return
        }
        val command = request.metadata?.get("command")?.toString()?.trim('"')
        val text = listOf(request.label, command?.takeIf { it.isNotBlank() })
            .filterNotNull()
            .joinToString(" · ")
        val actions = listOf(
            "once" to "Allow once",
            "always" to "Always",
            "reject" to "Deny",
        ).map { (decision, label) ->
            NotificationCompat.Action(
                R.drawable.ic_launcher_foreground,
                label,
                action(context, id, serverId, request.sessionID, request.id, decision),
            )
        }
        post(context, id, "opencode needs permission", text, actions)
    }

    fun cancel(context: Context, id: Int) {
        context.getSystemService(NotificationManager::class.java)?.cancel(id)
    }

    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            7000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun action(
        context: Context,
        notifyId: Int,
        serverId: String,
        sessionId: String,
        requestId: String,
        decision: String,
    ): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java)
            .setAction(ACTION_PERMISSION)
            .putExtra(EXTRA_SERVER, serverId)
            .putExtra(EXTRA_SESSION, sessionId)
            .putExtra(EXTRA_REQUEST, requestId)
            .putExtra(EXTRA_DECISION, decision)
            .putExtra(EXTRA_NOTIFY_ID, notifyId)
        return PendingIntent.getBroadcast(
            context,
            notifyId * 31 + decision.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
