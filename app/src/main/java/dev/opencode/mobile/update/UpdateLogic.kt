package dev.opencode.mobile.update

/**
 * Pure update rules: version ordering, which release to prompt for, download progress and the
 * cheap sanity check on the downloaded APK. Kept out of [Updater] so they run in JVM unit tests.
 *
 * The check uses GitHub's web endpoints (no REST API, no rate limit): `/releases/latest` redirects
 * to `/releases/tag/v<version>` and `/releases/latest/download/app-release.apk` always serves the
 * newest asset. Nothing here polls.
 */
object UpdateLogic {

    sealed interface Check {
        /** The downloaded release is newer than the installed app. */
        data class Newer(val version: String) : Check

        /** The installed app is current (or newer than the release). */
        data object Latest : Check

        /** The check itself failed; [message] is safe to show. */
        data class Failed(val message: String) : Check
    }

    /** The release prompt is newer, and not a version the user already dismissed ("Later"). */
    fun availableVersion(latest: String?, current: String, skipped: String? = null): String? {
        val found = latest?.trim()?.removePrefix("v")?.takeIf { it.isNotBlank() } ?: return null
        if (!isNewer(found, current)) return null
        if (skipped != null && skipped.removePrefix("v") == found) return null
        return found
    }

    fun isNewer(remote: String, current: String): Boolean {
        val a = parts(remote)
        val b = parts(current)
        if (a.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Numeric segments only, so `v1.2.3`, `1.2.3` and `1.2.3 (build)` all compare. */
    private fun parts(value: String): List<Int> =
        value.trim().removePrefix("v").split('.', '-', '+', ' ')
            .mapNotNull { it.toIntOrNull() }

    /** GitHub assets are ~20 MB; anything under this is an error page, not an APK. */
    const val MIN_APK_BYTES = 64L * 1024

    fun isPlausibleApkSize(bytes: Long): Boolean = bytes >= MIN_APK_BYTES

    /** Every APK is a ZIP; a GitHub HTML error page starts with `<`. */
    fun looksLikeApk(header: ByteArray): Boolean =
        header.size >= 2 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()

    /** 0..100, monotonic input; unknown totals stay at 0 rather than producing NaN. */
    fun progress(read: Long, total: Long): Int {
        if (total <= 0) return 0
        return ((read.coerceAtLeast(0) * 100) / total).coerceIn(0, 100).toInt()
    }

    fun versionLabel(version: String): String = "v${version.trim().removePrefix("v")}"

    /** Text for the Settings row after a manual check. */
    fun manualCheckMessage(check: Check, current: String): String = when (check) {
        is Check.Newer -> "${versionLabel(check.version)} is available"
        Check.Latest -> "You're on the latest version (${versionLabel(current)})"
        is Check.Failed -> check.message
    }
}
