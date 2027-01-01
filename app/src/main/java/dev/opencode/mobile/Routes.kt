package dev.opencode.mobile

import dev.opencode.mobile.ui.common.AppTab

/**
 * The app's navigation contract. Foundation owns this object; feature agents must not add routes
 * to `MainActivity` themselves — request a route here instead. Arguments are URL-encoded so ids and
 * paths can contain `/`, spaces or `?`.
 */
object Routes {
    const val SERVERS = "servers"
    const val SETTINGS = "settings?serverId={serverId}&tab={tab}"
    const val TERMINAL = "terminal/{serverId}"
    const val SESSIONS = "sessions/{serverId}"
    const val CHAT = "chat/{serverId}/{sessionId}"
    const val FILES = "files/{serverId}?dir={dir}"
    const val FILE = "file/{serverId}?path={path}&line={line}"
    const val DIFF = "diff/{serverId}/{sessionId}?messageID={messageID}"
    const val GIT = "git/{serverId}?path={path}"
    const val CODE = "code/{serverId}"
    const val EDITOR = "editor/{serverId}?path={path}&line={line}"
    const val BEADS = "beads/{serverId}"

    /** Settings as a tab inside a server (bottom bar), or from the server list (back arrow). */
    // `tab` is explicit: a server's id can be the empty string (servers saved by older versions).
    fun settings(serverId: String? = null) = "settings?serverId=${java.net.URLEncoder.encode(serverId.orEmpty(), "UTF-8")}&tab=${serverId != null}"
    fun sessions(serverId: String) = "sessions/$serverId"

    /** The five bottom-bar destinations switch with a crossfade; everything else slides. */
    fun isTab(route: String?) = route != null && (route.startsWith("sessions/") || route.startsWith("code/") ||
        route.startsWith("beads/") || route.startsWith("terminal/") || route.startsWith("settings"))

    fun terminal(serverId: String) = "terminal/$serverId"
    fun chat(serverId: String, sessionId: String) = "chat/$serverId/$sessionId"
    fun files(serverId: String, dir: String) = "files/$serverId?dir=${java.net.URLEncoder.encode(dir, "UTF-8")}"
    fun file(serverId: String, path: String, line: Int? = null) = "file/$serverId?path=${java.net.URLEncoder.encode(path, "UTF-8")}&line=${line ?: -1}"
    fun code(serverId: String) = "code/$serverId"
    fun beads(serverId: String) = "beads/$serverId"
    fun editor(serverId: String, path: String? = null, line: Int? = null) =
        "editor/$serverId?path=${java.net.URLEncoder.encode(path.orEmpty(), "UTF-8")}&line=${line ?: -1}"
    fun diff(serverId: String, sessionId: String, messageId: String? = null) =
        "diff/$serverId/$sessionId?messageID=${messageId ?: ""}"
    fun git(serverId: String, path: String? = null) =
        "git/$serverId?path=${java.net.URLEncoder.encode(path.orEmpty(), "UTF-8")}"
}

/**
 * Pure navigation rules, shared by the shell and tests. Destination *patterns* (with `{args}`)
 * identify a tab; concrete routes are handled by [Routes.isTab] for transition selection.
 */
object RouteContract {
    /** Which tab a destination pattern belongs to, or null for pushed screens (chat, diff, …). */
    fun tabFor(route: String?, settingsAsTab: Boolean = false): AppTab? = when (route) {
        Routes.SESSIONS -> AppTab.SESSIONS
        // On wide screens a file link (editor route) opens the IDE layout, which is the Code tab.
        Routes.CODE, Routes.EDITOR -> AppTab.CODE
        Routes.BEADS -> AppTab.BEADS
        Routes.TERMINAL -> AppTab.TERMINAL
        Routes.SETTINGS -> if (settingsAsTab) AppTab.SETTINGS else null
        else -> null
    }

    /** The concrete route for a tab; Sessions is the root tab. */
    fun tabRoute(tab: AppTab, serverId: String): String = when (tab) {
        AppTab.SESSIONS -> Routes.sessions(serverId)
        AppTab.CODE -> Routes.code(serverId)
        AppTab.BEADS -> Routes.beads(serverId)
        AppTab.TERMINAL -> Routes.terminal(serverId)
        AppTab.SETTINGS -> Routes.settings(serverId)
    }
}
