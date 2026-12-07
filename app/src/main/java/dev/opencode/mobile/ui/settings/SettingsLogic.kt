package dev.opencode.mobile.ui.settings

import dev.opencode.mobile.data.model.UsageWindow
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

/**
 * Pure wording/formatting for Settings. Kept out of the composables so labels and edge cases
 * (unknown versions, negative percentages, bad ISO timestamps) are unit-tested.
 */
object SettingsLogic {

    /** "v0.1.65 (66) · release" — never blank, even when PackageManager can't read the app. */
    fun versionLine(name: String?, code: Long, debuggable: Boolean): String {
        val build = if (debuggable) "debug" else "release"
        val version = name?.trim()?.takeIf { it.isNotEmpty() } ?: return "unknown ($code) · $build"
        return "v$version ($code) · $build"
    }

    fun fontLabel(sp: Float): String = "${sp.roundToInt()} sp"

    /** 0..100; a malformed/negative server value can't draw outside the bar. */
    fun usagePercent(window: UsageWindow): Int = window.percent.coerceIn(0, 100)

    /**
     * A pill label for a non-normal window status ("warning", "exceeded", "limited", …). "ok" and
     * blank mean there is nothing to call out, so they return null.
     */
    fun statusLabel(status: String?): String? {
        val clean = status?.trim()?.replace('_', ' ')?.replace('-', ' ')?.takeIf { it.isNotEmpty() } ?: return null
        if (clean.equals("ok", ignoreCase = true) || clean.equals("active", ignoreCase = true) ||
            clean.equals("normal", ignoreCase = true)
        ) return null
        return clean.split(' ').joinToString(" ") { part ->
            part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }

    /** "resets in 2h 5m"; null when the server sent no (or an unreadable) timestamp. */
    fun resetLabel(resetsAt: String?, now: Instant = Instant.now()): String? {
        val raw = resetsAt?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val reset = runCatching { Instant.parse(raw) }.getOrNull() ?: return null
        val minutes = Duration.between(now, reset).toMinutes()
        if (minutes <= 0) return "resets now"
        val text = when {
            minutes < 60 -> "${minutes}m"
            minutes < 1440 -> "${minutes / 60}h ${minutes % 60}m"
            else -> "${minutes / 1440}d ${(minutes % 1440) / 60}h"
        }
        return "resets in $text"
    }

    /** "just now", "5m ago", "2h ago" for the last successful usage fetch. */
    fun updatedLabel(updatedAt: Long?, now: Long = System.currentTimeMillis()): String? {
        val at = updatedAt ?: return null
        val minutes = ((now - at) / 60_000).coerceAtLeast(0)
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "${minutes}m ago"
            else -> "${minutes / 60}h ago"
        }
    }

    data class Transport(val secure: Boolean, val endpoint: String)

    /** "https://100.x.y.z:4096" → secure transport + "100.x.y.z:4096" (no credentials). */
    fun transport(baseUrl: String?): Transport? {
        val raw = baseUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val secure = raw.startsWith("https://", ignoreCase = true)
        val endpoint = raw
            .substringAfter("://", raw)
            .substringBefore('/')
            .substringAfterLast('@')
        return Transport(secure = secure, endpoint = endpoint.ifBlank { raw })
    }
}
