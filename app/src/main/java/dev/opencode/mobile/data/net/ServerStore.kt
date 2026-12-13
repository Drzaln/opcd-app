package dev.opencode.mobile.data.net

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.opencode.mobile.data.security.KeystoreSecretCipher
import dev.opencode.mobile.data.security.SecretBox
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "opencode_servers")

@Serializable
data class ServerConfig(
    val id: String = "",
    val name: String = "",
    val baseUrl: String = "",
    val username: String = "opencode",
    val password: String = "",
)

class ServerStore(
    private val context: Context,
    private val secretBox: SecretBox = SecretBox(KeystoreSecretCipher()),
) {

    private val json = Json { ignoreUnknownKeys = true }

    private val serversKey = stringPreferencesKey("servers")
    private val activeKey = stringPreferencesKey("active")
    private val selectedModelKey = stringPreferencesKey("selected_model")
    private val selectedAgentKey = stringPreferencesKey("selected_agent")
    private val sessionModelKey = stringPreferencesKey("session_selected_model")
    private val sessionAgentKey = stringPreferencesKey("session_selected_agent")
    private val notifyKey = androidx.datastore.preferences.core.booleanPreferencesKey("notifications_enabled")
    private val directoryKey = stringPreferencesKey("current_directory")
    private val skippedUpdateKey = stringPreferencesKey("skipped_update_version")
    private val themeKey = stringPreferencesKey("theme_mode")
    private val busySessionsKey = androidx.datastore.preferences.core.stringSetPreferencesKey("busy_sessions")
    private val goApiKey = stringPreferencesKey("opencode_go_api_key")
    private val terminalRendererKey = stringPreferencesKey("terminal_renderer")
    private val terminalProfilesKey = stringPreferencesKey("terminal_profiles")
    private val terminalDefaultProfileKey = stringPreferencesKey("terminal_default_profile")
    private val recentFilesKey = stringPreferencesKey("recent_files")
    private val helperPairingsKey = stringPreferencesKey("helper_pairings")
    private val helperPortsKey = stringPreferencesKey("helper_ports")
    private val formatOnSaveKey = androidx.datastore.preferences.core.booleanPreferencesKey("editor_format_on_save")
    private val editorWrapKey = androidx.datastore.preferences.core.booleanPreferencesKey("editor_soft_wrap")
    private val editorFontSizeKey = androidx.datastore.preferences.core.floatPreferencesKey("editor_font_size")
    private val terminalFontSizeKey = androidx.datastore.preferences.core.floatPreferencesKey("terminal_font_size")
    private val paneShortcutsKey = androidx.datastore.preferences.core.booleanPreferencesKey("editor_pane_shortcuts")
    private val appShortcutsKey = androidx.datastore.preferences.core.booleanPreferencesKey("navigation_shortcuts")
    private val codeChatDockKey = androidx.datastore.preferences.core.booleanPreferencesKey("code_chat_dock")

    val servers: Flow<List<ServerConfig>> = context.dataStore.data.map { prefs ->
        val stored = decodeServers(prefs[serversKey])
        var migrate = false
        val opened = stored.map { config ->
            val password = secretBox.open(config.password)
            if (password.migrated) migrate = true
            config.copy(password = password.value.orEmpty())
        }
        // Legacy plaintext passwords are returned as-is and sealed once, not on every read.
        if (migrate) migrateServerPasswords()
        opened
    }

    val activeId: Flow<String?> = context.dataStore.data.map { it[activeKey] }

    val selectedModels: Flow<Map<String, String>> = context.dataStore.data.map {
        decodeStringMap(it[selectedModelKey])
    }

    val selectedAgents: Flow<Map<String, String>> = context.dataStore.data.map {
        decodeStringMap(it[selectedAgentKey])
    }

    // Per-session overrides, keyed "<serverId>|<sessionId>". Selecting in a session also updates the
    // per-server value, which stays the default for new sessions.
    private val sessionModels: Flow<Map<String, String>> = context.dataStore.data.map {
        decodeStringMap(it[sessionModelKey])
    }

    private val sessionAgents: Flow<Map<String, String>> = context.dataStore.data.map {
        decodeStringMap(it[sessionAgentKey])
    }

    suspend fun sessionModel(serverId: String, sessionId: String): String? =
        sessionModels.first()["$serverId|$sessionId"]

    suspend fun sessionAgent(serverId: String, sessionId: String): String? =
        sessionAgents.first()["$serverId|$sessionId"]

    val notificationsEnabled: Flow<Boolean> = context.dataStore.data.map { it[notifyKey] ?: false }

    val currentDirectory: Flow<String?> = context.dataStore.data.map { it[directoryKey] }

    val skippedUpdateVersion: Flow<String?> = context.dataStore.data.map { it[skippedUpdateKey] }

    val theme: Flow<String?> = context.dataStore.data.map { it[themeKey] }

    val busySessions: Flow<Set<String>> = context.dataStore.data.map { it[busySessionsKey] ?: emptySet() }

    val openCodeGoApiKey: Flow<String> = context.dataStore.data.map { prefs ->
        val opened = secretBox.open(prefs[goApiKey])
        if (opened.migrated) migrateGoApiKey(opened.value.orEmpty())
        opened.value.orEmpty()
    }

    /** "xterm" (WebView + vendored xterm.js, default) or "native" (the Compose canvas renderer). */
    val terminalRenderer: Flow<String> = context.dataStore.data.map { it[terminalRendererKey] ?: "xterm" }

    suspend fun setTerminalRenderer(value: String) {
        context.dataStore.edit { it[terminalRendererKey] = value }
    }

    val terminalProfiles: Flow<List<dev.opencode.mobile.data.model.TerminalProfile>> = context.dataStore.data.map { prefs ->
        val raw = prefs[terminalProfilesKey]
        val opened = secretBox.open(raw)
        if (opened.migrated) migrateTerminalProfiles(raw, opened.value.orEmpty())
        dev.opencode.mobile.data.model.TerminalProfiles.decodeProfiles(opened.value)
    }

    val defaultTerminalProfile: Flow<String?> = context.dataStore.data.map { it[terminalDefaultProfileKey] }

    suspend fun saveTerminalProfile(profile: dev.opencode.mobile.data.model.TerminalProfile) {
        context.dataStore.edit { prefs ->
            val list = dev.opencode.mobile.data.model.TerminalProfiles.decodeProfiles(
                secretBox.open(prefs[terminalProfilesKey]).value,
            )
            prefs[terminalProfilesKey] = secretBox.sealOrPlain(
                dev.opencode.mobile.data.model.TerminalProfiles.encodeProfiles(
                    dev.opencode.mobile.data.model.TerminalProfiles.upsert(list, profile),
                ),
            )
        }
    }

    suspend fun deleteTerminalProfile(id: String) {
        context.dataStore.edit { prefs ->
            val list = dev.opencode.mobile.data.model.TerminalProfiles.decodeProfiles(
                secretBox.open(prefs[terminalProfilesKey]).value,
            )
            prefs[terminalProfilesKey] = secretBox.sealOrPlain(
                dev.opencode.mobile.data.model.TerminalProfiles.encodeProfiles(
                    dev.opencode.mobile.data.model.TerminalProfiles.without(list, id),
                ),
            )
            if (prefs[terminalDefaultProfileKey] == id) prefs.remove(terminalDefaultProfileKey)
        }
    }

    suspend fun setDefaultTerminalProfile(id: String?) {
        context.dataStore.edit { prefs ->
            if (id == null) prefs.remove(terminalDefaultProfileKey) else prefs[terminalDefaultProfileKey] = id
        }
    }

    suspend fun setOpenCodeGoApiKey(value: String?) {
        val clean = value?.trim()?.takeIf { it.isNotEmpty() }
        context.dataStore.edit { prefs ->
            if (clean == null) prefs.remove(goApiKey) else prefs[goApiKey] = secretBox.sealOrPlain(clean)
        }
    }

    suspend fun setBusySessions(ids: Set<String>) {
        context.dataStore.edit { it[busySessionsKey] = ids }
    }

    suspend fun setTheme(value: String?) {
        context.dataStore.edit { prefs ->
            if (value == null) prefs.remove(themeKey) else prefs[themeKey] = value
        }
    }

    suspend fun setSkippedUpdateVersion(version: String?) {
        context.dataStore.edit { prefs ->
            if (version == null) prefs.remove(skippedUpdateKey) else prefs[skippedUpdateKey] = version
        }
    }

    suspend fun setCurrentDirectory(directory: String?) {
        context.dataStore.edit { prefs ->
            if (directory == null) prefs.remove(directoryKey) else prefs[directoryKey] = directory
        }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[notifyKey] = enabled }
    }

    suspend fun setSelectedModel(serverId: String, value: String?) {
        context.dataStore.edit { prefs ->
            val map = decodeStringMap(prefs[selectedModelKey]).toMutableMap()
            if (value == null) map.remove(serverId) else map[serverId] = value
            prefs[selectedModelKey] = json.encodeToString(map)
        }
    }

    suspend fun setSelectedAgent(serverId: String, value: String?) {
        context.dataStore.edit { prefs ->
            val map = decodeStringMap(prefs[selectedAgentKey]).toMutableMap()
            if (value == null) map.remove(serverId) else map[serverId] = value
            prefs[selectedAgentKey] = json.encodeToString(map)
        }
    }

    suspend fun setSessionModel(serverId: String, sessionId: String, value: String?) {
        context.dataStore.edit { prefs ->
            val map = decodeStringMap(prefs[sessionModelKey]).toMutableMap()
            val key = "$serverId|$sessionId"
            if (value == null) map.remove(key) else map[key] = value
            prefs[sessionModelKey] = json.encodeToString(map)
        }
    }

    suspend fun setSessionAgent(serverId: String, sessionId: String, value: String?) {
        context.dataStore.edit { prefs ->
            val map = decodeStringMap(prefs[sessionAgentKey]).toMutableMap()
            val key = "$serverId|$sessionId"
            if (value == null) map.remove(key) else map[key] = value
            prefs[sessionAgentKey] = json.encodeToString(map)
        }
    }

    /** Recently opened editor files, newest first, keyed "<serverId>|<project dir>". */
    fun recentFiles(serverId: String, dir: String?): Flow<List<String>> = context.dataStore.data.map { prefs ->
        decodeListMap(prefs[recentFilesKey])["$serverId|${dir.orEmpty()}"].orEmpty()
    }

    suspend fun addRecentFile(serverId: String, dir: String?, path: String) {
        context.dataStore.edit { prefs ->
            val map = decodeListMap(prefs[recentFilesKey]).toMutableMap()
            val key = "$serverId|${dir.orEmpty()}"
            map[key] = (listOf(path) + map[key].orEmpty().filter { it != path }).take(12)
            prefs[recentFilesKey] = json.encodeToString(map)
        }
    }

    val editorSoftWrap: Flow<Boolean> = context.dataStore.data.map { it[editorWrapKey] ?: false }

    suspend fun setEditorSoftWrap(value: Boolean) {
        context.dataStore.edit { it[editorWrapKey] = value }
    }

    /** Device-wide editor text size (sp) and terminal text size, clamped by the UI. */
    val editorFontSize: Flow<Float> = context.dataStore.data.map {
        (it[editorFontSizeKey] ?: dev.opencode.mobile.ui.common.FontScale.DEFAULT_EDITOR)
            .coerceIn(dev.opencode.mobile.ui.common.FontScale.MIN, dev.opencode.mobile.ui.common.FontScale.MAX)
    }

    suspend fun setEditorFontSize(value: Float) {
        context.dataStore.edit { it[editorFontSizeKey] = dev.opencode.mobile.ui.common.FontScale.clamp(value) }
    }

    val terminalFontSize: Flow<Float> = context.dataStore.data.map {
        (it[terminalFontSizeKey] ?: dev.opencode.mobile.ui.common.FontScale.DEFAULT_TERMINAL)
            .coerceIn(dev.opencode.mobile.ui.common.FontScale.MIN, dev.opencode.mobile.ui.common.FontScale.MAX)
    }

    suspend fun setTerminalFontSize(value: Float) {
        context.dataStore.edit { it[terminalFontSizeKey] = dev.opencode.mobile.ui.common.FontScale.clamp(value) }
    }

    /** Ctrl+B / Ctrl+J / Ctrl+` pane shortcuts in the Code layout (off while using tmux). */
    val paneShortcuts: Flow<Boolean> = context.dataStore.data.map { it[paneShortcutsKey] ?: true }

    suspend fun setPaneShortcuts(value: Boolean) {
        context.dataStore.edit { it[paneShortcutsKey] = value }
    }

    /** Ctrl+1–4 / Ctrl+Tab tab switching (off while a shell wants those keys). */
    val appShortcuts: Flow<Boolean> = context.dataStore.data.map { it[appShortcutsKey] ?: true }

    suspend fun setAppShortcuts(value: Boolean) {
        context.dataStore.edit { it[appShortcutsKey] = value }
    }

    /** Agent chat dock/sidebar in the Code tab (off by default; Ask agent opens the session chat). */
    val codeChatDock: Flow<Boolean> = context.dataStore.data.map { it[codeChatDockKey] ?: false }

    suspend fun setCodeChatDock(value: Boolean) {
        context.dataStore.edit { it[codeChatDockKey] = value }
    }

    /** Mac-helper pairing for a server (host, port, bearer token), or null when not paired. */
    suspend fun helperPairing(serverId: String): HelperPairing? {
        val raw = context.dataStore.data.first()[helperPairingsKey] ?: return null
        val pairing = runCatching {
            json.decodeFromString<Map<String, HelperPairing>>(raw)[serverId]
        }.getOrNull() ?: return null
        val opened = secretBox.open(pairing.token)
        if (opened.migrated) {
            val sealed = secretBox.seal(pairing.token)
            if (sealed != null) {
                bestEffortEdit { prefs ->
                    val current = decodePairings(prefs[helperPairingsKey]).toMutableMap()
                    val stored = current[serverId] ?: return@bestEffortEdit
                    if (stored.token == pairing.token) {
                        current[serverId] = stored.copy(token = sealed)
                        prefs[helperPairingsKey] = json.encodeToString(current)
                    }
                }
            }
        }
        val token = opened.value
        return if (token.isNullOrEmpty()) null else pairing.copy(token = token)
    }

    suspend fun setHelperPairing(serverId: String, pairing: HelperPairing?) {
        context.dataStore.edit { prefs ->
            val map = decodePairings(prefs[helperPairingsKey]).toMutableMap()
            if (pairing == null) {
                map.remove(serverId)
            } else {
                map[serverId] = pairing.copy(token = secretBox.sealOrPlain(pairing.token))
            }
            prefs[helperPairingsKey] = json.encodeToString(map)
        }
    }

    /** Optional per-server helper port override (default [HelperManager.DEFAULT_PORT]). */
    suspend fun helperPort(serverId: String): Int? =
        decodeStringMap(context.dataStore.data.first()[helperPortsKey])[serverId]?.toIntOrNull()

    val formatOnSave: Flow<Boolean> = context.dataStore.data.map { it[formatOnSaveKey] ?: true }

    suspend fun setFormatOnSave(value: Boolean) {
        context.dataStore.edit { it[formatOnSaveKey] = value }
    }

    suspend fun add(config: ServerConfig) {
        val clean = config.copy(
            name = config.name.trim(),
            baseUrl = ServerAddress.normalized(config.baseUrl) ?: config.baseUrl.trim(),
            password = secretBox.sealOrPlain(config.password),
        )
        context.dataStore.edit { prefs ->
            val current = decodeServers(prefs[serversKey])
            prefs[serversKey] = json.encodeToString(current.filter { it.id != clean.id } + clean)
        }
    }

    suspend fun remove(id: String) {
        context.dataStore.edit { prefs ->
            val current = decodeServers(prefs[serversKey])
            prefs[serversKey] = json.encodeToString(current.filter { it.id != id })
            if (prefs[activeKey] == id) prefs.remove(activeKey)
        }
    }

    suspend fun setActive(id: String) {
        context.dataStore.edit { it[activeKey] = id }
    }

    suspend fun clearActive() {
        context.dataStore.edit { it.remove(activeKey) }
    }

    suspend fun get(id: String): ServerConfig? {
        val all = servers.first()
        return all.firstOrNull { it.id == id }
    }

    private suspend fun migrateServerPasswords() {
        bestEffortEdit { prefs ->
            val stored = decodeServers(prefs[serversKey])
            val sealed = stored.map { config ->
                if (!secretBox.needsSeal(config.password)) config
                else secretBox.seal(config.password)?.let { config.copy(password = it) } ?: config
            }
            if (sealed != stored) prefs[serversKey] = json.encodeToString(sealed)
        }
    }

    private suspend fun migrateGoApiKey(plain: String) {
        if (plain.isEmpty()) return
        val sealed = secretBox.seal(plain) ?: return
        bestEffortEdit { prefs ->
            // Only seal the value we opened; a newer key written meanwhile wins.
            if (prefs[goApiKey] == plain) prefs[goApiKey] = sealed
        }
    }

    private suspend fun migrateTerminalProfiles(raw: String?, plain: String) {
        if (raw == null || plain.isEmpty()) return
        val sealed = secretBox.seal(plain) ?: return
        bestEffortEdit { prefs ->
            if (prefs[terminalProfilesKey] == raw) prefs[terminalProfilesKey] = sealed
        }
    }

    /** Migration runs on a read path: a failed write must not break the read that triggered it. */
    private suspend fun bestEffortEdit(block: suspend (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        try {
            context.dataStore.edit(block)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // The value is already open in memory; the next read retries the migration.
        }
    }

    private fun decodeServers(raw: String?): List<ServerConfig> =
        runCatching { json.decodeFromString<List<ServerConfig>>(raw ?: "[]") }.getOrDefault(emptyList())

    private fun decodePairings(raw: String?): Map<String, HelperPairing> =
        runCatching { json.decodeFromString<Map<String, HelperPairing>>(raw ?: "{}") }.getOrDefault(emptyMap())

    private fun decodeListMap(raw: String?): Map<String, List<String>> =
        runCatching { json.decodeFromString<Map<String, List<String>>>(raw ?: "{}") }.getOrDefault(emptyMap())

    private fun decodeStringMap(raw: String?): Map<String, String> =
        runCatching { json.decodeFromString<Map<String, String>>(raw ?: "{}") }.getOrDefault(emptyMap())
}