package dev.opencode.mobile.ui.chat

/**
 * Pure URL/size rules for remote chat images. Kept separate from the loader so they are JVM-testable.
 * Only http(s) is allowed; credentials from the opencode server are never attached.
 */
object RemoteImagePolicy {
    const val MAX_BYTES = 10L * 1024 * 1024
    const val MAX_DISK_BYTES = 32L * 1024 * 1024
    const val MAX_PIXELS = 24_000_000L
    const val TARGET_MAX_DIM = 1600

    fun isAllowed(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return runCatching {
            val uri = java.net.URI(url)
            (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun exceedsSize(length: Long): Boolean = length > MAX_BYTES

    /** Power-of-two downsample so the longest side is at most [TARGET_MAX_DIM]. */
    fun sampleSize(width: Int, height: Int): Int {
        if (width <= 0 || height <= 0) return 1
        var sample = 1
        while (maxOf(width, height) / sample > TARGET_MAX_DIM) sample *= 2
        return sample
    }

    fun tooManyPixels(width: Int, height: Int): Boolean =
        width.toLong() * height.toLong() > MAX_PIXELS
}
