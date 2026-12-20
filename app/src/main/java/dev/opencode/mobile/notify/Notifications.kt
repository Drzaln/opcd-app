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
import dev.opencode.mobile.data.net.FileTransfer
import dev.opencode.mobile.download.FileDownloadLogic

object Notifications {
    const val CHANNEL_WATCH = "watch"
    const val CHANNEL_DONE = "done"
    const val CHANNEL_DOWNLOAD = "downloads"
    const val WATCH_ID = 1
    const val DOWNLOAD_ID = 2
    const val DOWNLOAD_DONE_ID = 3

    const val ACTION_PERMISSION = "dev.opencode.mobile.PERMISSION_ACTION"
    const val EXTRA_SERVER = "server"
    const val EXTRA_SESSION = "session"
    const val EXTRA_REQUEST = "request"
    const val EXTRA_DECISION = "decision"
    const val EXTRA_NOTIFY_ID = "notify_id"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_WATCH, "Background watch", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Keeps the connection open so turns and prompts can notify you."
                setShowBadge(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, "Turns & prompts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A turn finished, or opencode needs an answer."
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_DOWNLOAD, "File downloads", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progress for background file downloads."
                setShowBadge(false)
            },
        )
    }

    /** Ongoing progress notification for [FileDownloadService]. */
    fun downloadProgress(context: Context, title: String, bytes: Long, total: Long): Notification {
        val text = FileDownloadLogic.progressText(bytes, total)
        val builder = NotificationCompat.Builder(context, CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (total > 0) {
            builder.setProgress(100, FileDownloadLogic.percent(bytes, total), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    fun postDownloadDone(context: Context, fileName: String, bytes: Long) {
        post(context, DOWNLOAD_DONE_ID, "Download complete", "Saved $fileName (${FileTransfer.sizeLabel(bytes)})")
    }

    fun postDownloadFailed(context: Context, fileName: String, reason: String) {
        post(context, DOWNLOAD_DONE_ID, "Download failed", "$fileName\n$reason")
    }

    fun watchNotification(context: Context, text: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_WATCH)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("opencode watch")
            .setContentText(text)
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setShowWhen(false)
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
        onlyAlertOnce: Boolean = false,
    ) {
        if (!NotificationPermission.canPost(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val builder = NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(openApp(context))
        for (action in actions) builder.addAction(action)
        runCatching { manager.notify(id, builder.build()) }
    }

    /** A turn finished; stable per session so a later turn replaces the earlier notification. */
    fun postTurnFinished(context: Context, sessionId: String, sessionTitle: String, snippet: String? = null) {
        val text = snippet?.trim()?.takeIf { it.isNotBlank() } ?: "Tap to open the session."
        post(
            context,
            NotificationActions.notificationId(NotifyKind.TURN, sessionId),
            "opencode finished",
            "$sessionTitle\n$text",
        )
    }

    /** A question is blocking the turn; answer it in the app. */
    fun postQuestion(context: Context, requestId: String, sessionTitle: String, text: String) {
        post(
            context,
            NotificationActions.notificationId(NotifyKind.QUESTION, requestId),
            "opencode has a question",
            "$sessionTitle\n$text",
            emptyList(),
            onlyAlertOnce = true,
        )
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
        val actions = NotificationActions.permissionDecisions.map { decision ->
            NotificationCompat.Action(
                R.drawable.ic_launcher_foreground,
                decision.label,
                action(context, id, serverId, request.sessionID, request.id, decision.value),
            )
        }
        post(context, id, "opencode needs permission", text, actions, onlyAlertOnce = true)
    }

    /** The stable ID a permission notification uses, so repeated events replace rather than stack. */
    fun permissionId(requestId: String): Int = NotificationActions.notificationId(NotifyKind.PERMISSION, requestId)

    fun cancel(context: Context, id: Int) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(id) }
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
