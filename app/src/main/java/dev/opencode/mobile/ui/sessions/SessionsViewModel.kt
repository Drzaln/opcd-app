package dev.opencode.mobile.ui.sessions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.CreateSessionBody
import dev.opencode.mobile.data.model.Project
import dev.opencode.mobile.data.model.Session
import dev.opencode.mobile.data.model.SessionStatus
import dev.opencode.mobile.data.model.SessionUpdateBody
import dev.opencode.mobile.data.net.GitResult
import dev.opencode.mobile.data.net.GitRunner
import dev.opencode.mobile.data.net.Protocol
import dev.opencode.mobile.data.net.ServerConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json as KxJson

class SessionsViewModel(
    private val app: OpenCodeApp,
    private val server: ServerConfig,
    private val projectDir: () -> String?,
) : ViewModel() {

    data class UiState(
        val sessions: List<Session> = emptyList(),
        /** The folder the list belongs to; sessions from other folders are filtered out. */
        val directory: String? = null,
        val projects: List<Project> = emptyList(),
        val recentDirs: List<String> = emptyList(),
        val statuses: Map<String, SessionStatus> = emptyMap(),
        val loading: Boolean = true,
        /** A refresh/load failure (offline copy may still be showing). */
        val error: String? = null,
        /** A one-off action failure (rename, fork, share); cleared by dismiss, not by refresh. */
        val actionError: String? = null,
        /** When the list on screen came from the offline copy; cleared by a successful refresh. */
        val cachedAt: Long? = null,
        val creating: Boolean = false,
        val query: String = "",
        val shareUrl: String? = null,
        /** False on opencode 2.x, where share links were removed from the server. */
        val shareSupported: Boolean = true,
        val branch: String? = null,
        /** True once /vcs answered: distinguishes "not a git repo" from "couldn't ask". */
        val branchKnown: Boolean = false,
        val branches: List<String> = emptyList(),
        val branchLoading: Boolean = false,
        val branchOpRunning: Boolean = false,
        val branchError: String? = null,
        val changedCount: Int? = null,
    ) {
        val visibleSessions: List<Session>
            get() = SessionFilters.apply(sessions, directory, query)
    }

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private val api = app.repository.apiFor(server)
    private val git = GitRunner(server, api)
    private val unshared = mutableSetOf<String>()

    @Volatile private var generation = 0
    @Volatile private var remoteLoaded = false
    private var refreshToken = 0
    private var opened = false

    private val jsonCache = KxJson { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val sessionsKey: String get() = "sessions:${server.id}:${projectDir() ?: ""}"

    init {
        detectShareSupport()
        refreshProjects()
    }

    private fun detectShareSupport() {
        viewModelScope.launch {
            val protocol = runCatching { api.protocol() }.getOrNull()
            if (protocol == Protocol.V2) _ui.value = _ui.value.copy(shareSupported = false)
        }
    }

    private fun loadCached() {
        val key = sessionsKey
        val gen = generation
        viewModelScope.launch {
            val entry = app.cacheStore.getEntry(key) ?: return@launch
            if (gen != generation || remoteLoaded || _ui.value.sessions.isNotEmpty()) return@launch
            val sessions = runCatching { jsonCache.decodeFromString<List<Session>>(entry.json) }.getOrNull()
                ?: return@launch
            _ui.value = _ui.value.copy(
                sessions = SessionFilters.sort(sessions).map { if (it.id in unshared) it.copy(share = null) else it },
                loading = false,
                cachedAt = entry.updatedAt,
            )
        }
    }

    fun refresh() {
        val token = ++refreshToken
        val dir = projectDir()
        val gen = generation
        viewModelScope.launch {
            _ui.value = _ui.value.copy(loading = _ui.value.sessions.isEmpty(), error = null)
            try {
                val sessions = SessionFilters.sort(api.sessions(dir))
                    .map { if (it.id in unshared) it.copy(share = null) else it }
                val statuses = runCatching { api.sessionStatus(dir) }.getOrDefault(emptyMap())
                if (token != refreshToken || gen != generation || dir != projectDir()) return@launch
                remoteLoaded = true
                runCatching { app.cacheStore.put(sessionsKey, jsonCache.encodeToString(sessions)) }
                _ui.value = _ui.value.copy(
                    sessions = sessions,
                    statuses = statuses,
                    loading = false,
                    error = null,
                    cachedAt = null,
                )
            } catch (e: Exception) {
                if (token != refreshToken || gen != generation) return@launch
                _ui.value = _ui.value.copy(
                    loading = false,
                    error = e.message ?: "Failed to load sessions",
                )
            }
        }
    }

    /**
     * Called when the screen opens or the selected folder changes. A layout change or a return
     * from chat keeps the current list, search and scroll; only a different folder resets them.
     */
    fun openDirectory() {
        val dir = projectDir()?.takeIf { it.isNotBlank() }
        if (opened && dir == _ui.value.directory) {
            refresh()
            refreshBranch()
            return
        }
        switchDirectory()
    }

    private fun switchDirectory() {
        opened = true
        generation++
        refreshToken++
        remoteLoaded = false
        val dir = projectDir()?.takeIf { it.isNotBlank() }
        _ui.value = _ui.value.copy(
            sessions = emptyList(),
            directory = dir,
            statuses = emptyMap(),
            loading = true,
            error = null,
            cachedAt = null,
            query = "",
            branch = null,
            branchKnown = false,
            branches = emptyList(),
            branchLoading = false,
            branchOpRunning = false,
            branchError = null,
            changedCount = null,
            recentDirs = if (dir == null) _ui.value.recentDirs
            else (listOf(dir) + _ui.value.recentDirs).distinct().take(RECENT_LIMIT),
        )
        loadCached()
        refresh()
        refreshBranch()
    }

    fun refreshBranch() {
        viewModelScope.launch {
            val dir = projectDir()
            val result = runCatching { api.vcs(dir) }
            if (dir != projectDir()) return@launch
            result.getOrNull()?.let { info ->
                _ui.value = _ui.value.copy(branch = info.branch, branchKnown = true)
            } ?: run {
                _ui.value = _ui.value.copy(branchKnown = false)
            }
            refreshChangedCount(dir)
        }
    }

    private fun refreshChangedCount(dir: String?) {
        viewModelScope.launch {
            val changes = runCatching { git.status(dir) }.getOrNull()
            if (dir != projectDir()) return@launch
            _ui.value = _ui.value.copy(changedCount = changes?.size)
        }
    }

    fun refreshProjects() {
        viewModelScope.launch {
            runCatching { api.projects() }.getOrNull()?.let { projects ->
                _ui.value = _ui.value.copy(projects = projects)
            }
        }
    }

    fun updateTitle(id: String, title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching { api.updateSession(id, SessionUpdateBody(title = trimmed), projectDir()) }
                .onFailure { e -> _ui.value = _ui.value.copy(actionError = e.message ?: "Rename failed") }
                .onSuccess { refresh() }
        }
    }

    fun loadBranches() {
        _ui.value = _ui.value.copy(branchLoading = true, branchError = null)
        viewModelScope.launch {
            val dir = projectDir()
            val result = runCatching {
                git.run("git --no-pager -c color.ui=false branch --format='%(refname:short)'", dir)
            }.getOrNull()
            if (dir != projectDir()) return@launch
            if (result == null) {
                _ui.value = _ui.value.copy(branchLoading = false, branchError = "Could not reach the server to list branches")
                return@launch
            }
            val branches = if (result.ok) {
                result.output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted().toList()
            } else {
                emptyList()
            }
            _ui.value = _ui.value.copy(
                branches = branches,
                branchLoading = false,
                branchError = if (result.ok) null else result.output.ifBlank { "git branch failed (exit ${result.exitCode})" },
            )
        }
    }

    fun checkoutBranch(name: String) = runBranchOp(name) {
        git.run("git --no-pager -c color.ui=false checkout ${GitRunner.quote(name)}", projectDir())
    }

    fun createBranch(name: String) = runBranchOp(name, creating = true) {
        git.run("git --no-pager -c color.ui=false checkout -b ${GitRunner.quote(name)}", projectDir())
    }

    fun clearBranchError() {
        _ui.value = _ui.value.copy(branchError = null)
    }

    private fun runBranchOp(name: String, creating: Boolean = false, op: suspend () -> GitResult) {
        val trimmed = name.trim()
        val error = if (creating) branchNameError(trimmed, _ui.value.branches)
        else if (GitRunner.isValidBranch(trimmed)) null else "Invalid branch name"
        if (error != null) {
            _ui.value = _ui.value.copy(branchError = error)
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(branchOpRunning = true, branchError = null)
            val result = runCatching { op() }.getOrNull()
            if (result == null) {
                _ui.value = _ui.value.copy(branchOpRunning = false, branchError = "Could not reach the server to run git")
                return@launch
            }
            if (result.ok) {
                _ui.value = _ui.value.copy(branchOpRunning = false)
                refreshBranch()
                loadBranches()
            } else {
                _ui.value = _ui.value.copy(
                    branchOpRunning = false,
                    branchError = result.output.ifBlank { "git exited with code ${result.exitCode}" },
                )
            }
        }
    }

    fun createSession(onCreated: (String) -> Unit) {
        if (_ui.value.creating) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(creating = true, actionError = null)
            val dir = projectDir()
            try {
                val session = api.createSession(CreateSessionBody(), dir)
                if (dir != projectDir()) {
                    _ui.value = _ui.value.copy(creating = false)
                    return@launch
                }
                _ui.value = _ui.value.copy(creating = false, query = "")
                refresh()
                onCreated(session.id)
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(creating = false, actionError = e.message ?: "Failed to create session")
            }
        }
    }

    fun deleteSession(id: String) {
        viewModelScope.launch {
            runCatching { api.deleteSession(id, projectDir()) }
                .onFailure { e -> _ui.value = _ui.value.copy(actionError = e.message ?: "Delete failed") }
                .onSuccess { refresh() }
        }
    }

    fun setQuery(query: String) {
        _ui.value = _ui.value.copy(query = query)
    }

    fun clearError() {
        _ui.value = _ui.value.copy(error = null, actionError = null)
    }

    fun shareSession(id: String) {
        viewModelScope.launch {
            if (!ensureShareSupported()) return@launch
            val session = runCatching { api.shareSession(id, projectDir()) }.getOrNull()
            val url = session?.share?.url
            if (url.isNullOrBlank()) {
                _ui.value = _ui.value.copy(actionError = "Could not create share link")
            } else {
                _ui.value = _ui.value.copy(shareUrl = url)
                refresh()
            }
        }
    }

    fun unshareSession(id: String) {
        viewModelScope.launch {
            if (!ensureShareSupported()) return@launch
            runCatching { api.unshareSession(id, projectDir()) }
            // 1.18.31 keeps `session.share` populated after unshare, so mask it locally too.
            unshared.add(id)
            refresh()
        }
    }

    fun copyShareUrl(session: Session) {
        val url = session.share?.url
        if (!url.isNullOrBlank()) _ui.value = _ui.value.copy(shareUrl = url)
    }

    fun consumeSharedUrl() {
        _ui.value = _ui.value.copy(shareUrl = null)
    }

    fun forkSession(id: String, onForked: (String) -> Unit) {
        viewModelScope.launch {
            val forked = runCatching { api.forkSession(id, directory = projectDir()) }.getOrNull()
            if (forked == null) {
                _ui.value = _ui.value.copy(actionError = "Fork failed")
            } else {
                refresh()
                onForked(forked.id)
            }
        }
    }

    private suspend fun ensureShareSupported(): Boolean {
        val protocol = runCatching { api.protocol() }.getOrNull()
        if (protocol != Protocol.V2) return true
        _ui.value = _ui.value.copy(
            shareSupported = false,
            actionError = "Share links aren't available on opencode 2.x.",
        )
        return false
    }

    private companion object {
        const val RECENT_LIMIT = 6
    }
}
