package dev.opencode.mobile.data.net

/** Bounds and pure path rules for tablet↔project file transfers. Unit-tested. */
object FileTransfer {
    const val MAX_BYTES = 16L * 1024 * 1024

    /** Project-relative target for an uploaded file name, or null for an unsafe/blank name. */
    fun targetPath(dir: String, name: String): String? {
        val clean = name.substringAfterLast('/').substringAfterLast('\\').trim()
        if (clean.isEmpty() || clean == "." || clean == "..") return null
        if (clean.any { it == '\u0000' || it == '\n' || it == '\r' }) return null
        return if (dir.isBlank()) clean else "${dir.trimEnd('/')}/$clean"
    }

    fun sizeLabel(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        bytes >= 1024 -> "${bytes / 1024} KB"
        else -> "$bytes B"
    }
}
