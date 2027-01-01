package dev.opencode.mobile.ui.shell

import android.net.Uri
import android.util.Log
import dev.opencode.mobile.Routes

/** A parsed debug deep link (`oc://<route>?…`), before a server id is chosen. */
internal data class DebugLink(
    val target: Target,
    val server: String? = null,
    val dir: String? = null,
    val session: String? = null,
    val path: String? = null,
    val line: Int? = null,
) {
    enum class Target(val slug: String) {
        CODE("code"),
        SESSIONS("sessions"),
        BEADS("beads"),
        CHAT("chat"),
        FILE("file"),
        SETTINGS("settings"),
    }
}

/**
 * Debug-build deep links (the `oc` intent filter lives in `app/src/debug/AndroidManifest.xml`):
 * `oc://chat?server=<id>&session=<id>`, `oc://code?dir=<path>`, `oc://file?path=<path>&line=<n>`, …
 * Kept total: anything malformed is ignored with a log line instead of failing the launch.
 */
internal object DebugRoutes {
    private const val TAG = "DebugRoutes"

    fun parse(uri: Uri?): DebugLink? {
        if (uri == null || !"oc".equals(uri.scheme, ignoreCase = true)) return null
        val host = uri.host?.lowercase()
        // `oc://route/chat…` is accepted too, next to the direct `oc://chat…` form.
        val slug = if (host == "route") uri.pathSegments.firstOrNull()?.lowercase() else host
        val target = DebugLink.Target.entries.firstOrNull { it.slug == slug }
        if (target == null) {
            Log.w(TAG, "Ignoring unknown deep link: $uri")
            return null
        }
        fun param(name: String): String? =
            runCatching { uri.getQueryParameter(name)?.trim()?.ifBlank { null } }.getOrNull()
        return DebugLink(
            target = target,
            server = param("server"),
            dir = param("dir"),
            session = param("session"),
            path = param("path"),
            line = param("line")?.toIntOrNull(),
        )
    }

    /** The nav destination for [link] on [serverId], or null when a required argument is missing. */
    fun destination(link: DebugLink, serverId: String): String? = when (link.target) {
        DebugLink.Target.CODE -> Routes.code(serverId)
        DebugLink.Target.SESSIONS -> Routes.sessions(serverId)
        DebugLink.Target.BEADS -> Routes.beads(serverId)
        DebugLink.Target.CHAT -> link.session?.let { Routes.chat(serverId, it) }
        DebugLink.Target.FILE -> link.path?.let { Routes.file(serverId, it, link.line) }
        DebugLink.Target.SETTINGS -> Routes.settings(serverId)
    }

    /**
     * [link]'s server when the app knows it, else the active server. Null only when the link names
     * an unknown server and no server is active yet (nothing to navigate to).
     */
    fun serverFor(link: DebugLink, activeId: String?, knownIds: Collection<String>): String? {
        val requested = link.server
        if (requested != null && requested in knownIds) return requested
        if (activeId.isNullOrBlank()) {
            Log.w(TAG, "Deep link for server ${requested ?: "(none)"} and no active server; ignoring")
            return null
        }
        Log.i(TAG, "Deep link server ${requested ?: "(none)"} → active $activeId")
        return activeId
    }
}
