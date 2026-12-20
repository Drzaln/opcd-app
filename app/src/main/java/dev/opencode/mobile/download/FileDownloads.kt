package dev.opencode.mobile.download

import android.net.Uri
import android.os.SystemClock
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.net.FileWriter
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.notify.Notifications
import dev.opencode.mobile.notify.NotifyGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface FileDownloadState {
    val key: String
    val fileName: String

    data class Running(
        override val key: String,
        override val fileName: String,
        val bytes: Long = 0L,
        val total: Long = -1L,
    ) : FileDownloadState

    data class Done(
        override val key: String,
        override val fileName: String,
        val bytes: Long,
    ) : FileDownloadState

    data class Failed(
        override val key: String,
        override val fileName: String,
        val reason: String,
    ) : FileDownloadState
}

/**
 * App-scoped file downloads. Work runs on an application-owned scope and keeps going when the
 * viewer leaves composition or the app is backgrounded; a foreground service keeps the process
 * alive and shows progress in the notification shade.
 */
class FileDownloads(private val app: OpenCodeApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = HashMap<String, Job>()

    private val _states = MutableStateFlow<Map<String, FileDownloadState>>(emptyMap())
    val states: StateFlow<Map<String, FileDownloadState>> = _states

    fun start(
        key: String,
        server: ServerConfig,
        path: String,
        directory: String?,
        target: Uri,
        fileName: String = FileDownloadLogic.fileName(path),
    ) {
        if (jobs[key]?.isActive == true) return
        _states.update { it + (key to FileDownloadState.Running(key, fileName)) }
        FileDownloadService.start(app)
        val job = scope.launch {
            val writer = FileWriter(server, app.repository.apiFor(server))
            var lastPercent = -1
            var lastTotal = Long.MIN_VALUE
            var lastEmit = 0L
            val onProgress: (Long, Long) -> Unit = { bytes, total ->
                val now = SystemClock.elapsedRealtime()
                val percent = FileDownloadLogic.percent(bytes, total)
                if (percent != lastPercent || total != lastTotal || now - lastEmit >= FileDownloadLogic.UPDATE_INTERVAL_MS) {
                    lastPercent = percent
                    lastTotal = total
                    lastEmit = now
                    _states.update { current ->
                        val running = current[key] as? FileDownloadState.Running ?: return@update current
                        current + (key to running.copy(bytes = bytes, total = total))
                    }
                }
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openOutputStream(target)?.use { out ->
                        writer.downloadTo(path, directory, out, onProgress)
                    } ?: FileWriter.DownloadResult.Failed("Could not open the destination")
                }.getOrElse { FileWriter.DownloadResult.Failed(it.message ?: "Download failed") }
            }
            when (result) {
                is FileWriter.DownloadResult.Ok -> {
                    _states.update { it + (key to FileDownloadState.Done(key, fileName, result.bytes)) }
                    if (NotifyGate.shouldAlert()) {
                        Notifications.postDownloadDone(app, fileName, result.bytes)
                    }
                }
                is FileWriter.DownloadResult.Failed -> {
                    runCatching { app.contentResolver.delete(target, null, null) }
                    _states.update { it + (key to FileDownloadState.Failed(key, fileName, result.reason)) }
                    if (NotifyGate.shouldAlert()) {
                        Notifications.postDownloadFailed(app, fileName, result.reason)
                    }
                }
            }
            jobs.remove(key)
        }
        jobs[key] = job
    }

    /** Clears a finished/failed entry after the UI acknowledges it. Never removes a running download. */
    fun clear(key: String) {
        _states.update { current ->
            if (current[key] is FileDownloadState.Running) current else current - key
        }
    }
}
