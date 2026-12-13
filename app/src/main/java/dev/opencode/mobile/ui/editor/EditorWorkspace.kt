package dev.opencode.mobile.ui.editor

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One restored tab: the path plus the active tab's cursor line (others restore at the top). */
@Serializable
internal data class WorkspaceTab(val path: String, val line: Int = 0)

/** What survives process death: open files, the selected one and its cursor line. */
@Serializable
internal data class EditorWorkspace(
    val tabs: List<WorkspaceTab> = emptyList(),
    val active: String? = null,
    val activeLine: Int = 0,
)

private val workspaceJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

internal fun encodeWorkspace(workspace: EditorWorkspace): String = workspaceJson.encodeToString(EditorWorkspace.serializer(), workspace)

internal fun decodeWorkspace(text: String): EditorWorkspace? =
    runCatching { workspaceJson.decodeFromString(EditorWorkspace.serializer(), text) }
        .getOrNull()
        ?.takeIf { it.tabs.isNotEmpty() }

/** SharedPreferences key for one server + project folder; folders can move, so both are in the key. */
internal fun workspaceKey(serverId: String, dir: String?): String = "$serverId|${dir.orEmpty()}"

/**
 * Remembers editor tabs across process death (the ViewModel is activity-scoped, the WebView is
 * disposable). Small and synchronous: a handful of paths, written at most every debounce window.
 */
internal class EditorWorkspaceStore(context: Context, private val serverId: String) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(dir: String?): EditorWorkspace? = prefs.getString(workspaceKey(serverId, dir), null)?.let(::decodeWorkspace)

    fun save(dir: String?, workspace: EditorWorkspace) {
        val key = workspaceKey(serverId, dir)
        if (workspace.tabs.isEmpty()) prefs.edit().remove(key).apply()
        else prefs.edit().putString(key, encodeWorkspace(workspace)).apply()
    }

    companion object {
        private const val PREFS = "editor_workspace"
    }
}
