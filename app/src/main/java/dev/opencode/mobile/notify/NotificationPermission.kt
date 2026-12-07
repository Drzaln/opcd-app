package dev.opencode.mobile.notify

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Why notifications can't be posted, in the terms Settings needs to explain. */
enum class NotificationReadiness {
    READY,
    /** Android 13+: POST_NOTIFICATIONS was never granted (or was revoked). */
    PERMISSION_MISSING,
    /** The app's notifications (or the channel) are turned off in system settings. */
    BLOCKED,
}

/** What Settings shows for the notification toggle (persisted intent + system readiness). */
enum class NotificationStatus { OFF, ON, PERMISSION_MISSING, BLOCKED }

/**
 * Android 13+ notification permission helpers. Requesting the permission needs an Activity (the
 * Settings screen owns the launcher); everything here is the check, the intent and the pure
 * readiness mapping so the rest of the app never posts into a revoked permission.
 */
object NotificationPermission {

    /** Runtime permission exists from Android 13 (API 33). */
    fun requiresRuntimePermission(sdk: Int): Boolean = sdk >= Build.VERSION_CODES.TIRAMISU

    fun readiness(sdk: Int, granted: Boolean, notificationsEnabled: Boolean): NotificationReadiness = when {
        requiresRuntimePermission(sdk) && !granted -> NotificationReadiness.PERMISSION_MISSING
        !notificationsEnabled -> NotificationReadiness.BLOCKED
        else -> NotificationReadiness.READY
    }

    fun status(enabled: Boolean, readiness: NotificationReadiness): NotificationStatus = when {
        !enabled -> NotificationStatus.OFF
        readiness == NotificationReadiness.PERMISSION_MISSING -> NotificationStatus.PERMISSION_MISSING
        readiness == NotificationReadiness.BLOCKED -> NotificationStatus.BLOCKED
        else -> NotificationStatus.ON
    }

    /** One-line explanation for the Settings toggle; null when nothing needs saying. */
    fun message(status: NotificationStatus): String? = when (status) {
        NotificationStatus.ON -> null
        NotificationStatus.OFF -> null
        NotificationStatus.PERMISSION_MISSING -> "Allow notifications so opencode can tell you when a turn finishes or needs an answer."
        NotificationStatus.BLOCKED -> "Notifications are turned off for opencode in Android settings."
    }

    fun isGranted(context: Context): Boolean =
        !requiresRuntimePermission(Build.VERSION.SDK_INT) ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /** Both the runtime permission and the app-level/system switch must allow a notification. */
    fun canPost(context: Context): Boolean =
        isGranted(context) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            !isChannelBlocked(context)

    fun current(context: Context): NotificationReadiness = when {
        !isGranted(context) -> NotificationReadiness.PERMISSION_MISSING
        !NotificationManagerCompat.from(context).areNotificationsEnabled() || isChannelBlocked(context) ->
            NotificationReadiness.BLOCKED
        else -> NotificationReadiness.READY
    }

    /** The system page for this app's notifications (used when permission is denied for good). */
    fun openSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:${context.packageName}"))
        }
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** True when the "Turn finished" channel itself was muted (the app switch can still be on). */
    fun isChannelBlocked(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.getNotificationChannel(Notifications.CHANNEL_DONE)?.importance ==
            NotificationManager.IMPORTANCE_NONE
    }
}
