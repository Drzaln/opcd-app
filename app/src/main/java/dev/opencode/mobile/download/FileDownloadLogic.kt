package dev.opencode.mobile.download

import dev.opencode.mobile.data.net.FileTransfer

/** Pure download rules (progress math, stable keys, labels) kept JVM-testable. */
object FileDownloadLogic {
    const val UPDATE_INTERVAL_MS = 200L

    fun key(serverId: String, directory: String?, path: String): String =
        "${serverId}|${directory.orEmpty()}|$path"

    fun fileName(path: String): String =
        path.substringAfterLast('/').substringAfterLast('\\').ifBlank { "file" }

    /** 0..100; unknown/total <= 0 stays 0. */
    fun percent(bytes: Long, total: Long): Int {
        if (total <= 0) return 0
        return ((bytes.coerceAtLeast(0) * 100) / total).coerceIn(0, 100).toInt()
    }

    fun fraction(bytes: Long, total: Long): Float {
        if (total <= 0) return 0f
        return (bytes.coerceAtLeast(0).toDouble() / total.toDouble()).coerceIn(0.0, 1.0).toFloat()
    }

    fun progressText(bytes: Long, total: Long): String = when {
        total > 0 -> "${percent(bytes, total)}% · ${FileTransfer.sizeLabel(bytes)} of ${FileTransfer.sizeLabel(total)}"
        bytes > 0 -> FileTransfer.sizeLabel(bytes)
        else -> "Starting…"
    }
}
