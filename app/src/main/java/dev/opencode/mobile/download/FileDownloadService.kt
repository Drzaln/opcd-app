package dev.opencode.mobile.download

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.notify.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps the process alive while downloads run and mirrors their progress to the notification
 * shade. The downloads themselves live in [FileDownloads]; this service only observes their state
 * and owns the foreground notification.
 */
class FileDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)
        ServiceCompat.startForeground(
            this,
            Notifications.DOWNLOAD_ID,
            Notifications.downloadProgress(this, "Downloading…", 0L, -1L),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        val downloads = (applicationContext as OpenCodeApp).fileDownloads
        scope.launch {
            downloads.states.collectLatest { states ->
                val running = states.values.filterIsInstance<FileDownloadState.Running>()
                if (running.isEmpty()) {
                    stopSelf()
                    return@collectLatest
                }
                val bytes = running.sumOf { it.bytes }
                val total = if (running.all { it.total > 0 }) running.sumOf { it.total } else -1L
                val title = if (running.size == 1) {
                    "Downloading ${running.first().fileName}"
                } else {
                    "Downloading ${running.size} files"
                }
                val notification = Notifications.downloadProgress(this@FileDownloadService, title, bytes, total)
                runCatching {
                    getSystemService(android.app.NotificationManager::class.java)?.notify(Notifications.DOWNLOAD_ID, notification)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onDestroy() {
        scope.cancel()
        Notifications.cancel(this, Notifications.DOWNLOAD_ID)
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, FileDownloadService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
