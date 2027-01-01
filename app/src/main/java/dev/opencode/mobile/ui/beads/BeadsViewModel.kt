package dev.opencode.mobile.ui.beads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.BeadComment
import dev.opencode.mobile.data.model.BeadIssue
import dev.opencode.mobile.data.model.BeadsBoard
import dev.opencode.mobile.data.net.BeadsJson
import dev.opencode.mobile.data.net.HelperState
import dev.opencode.mobile.data.net.ServerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Beads kanban board for one opencode server + project folder. Reads and writes through the Mac
 * helper (`beads.list`, `beads.setStatus`, `beads.create`), keeps the last good board in
 * [dev.opencode.mobile.data.cache.CacheStore] and never polls on its own (the screen drives refresh
 * only in the foreground).
 */
class BeadsViewModel(
    private val app: OpenCodeApp,
    private val server: ServerConfig,
    private val projectDir: () -> String?,
) : ViewModel() {

    data class UiState(
        val directory: String? = null,
        val board: BeadsBoard = BeadsBoard(),
        /** First load for this folder, or an explicit refresh with nothing to show yet. */
        val loading: Boolean = true,
        val refreshing: Boolean = false,
        /** Last load failure; the board may still be the saved copy. */
        val error: String? = null,
        /** A failed mutation/create, shown in the sheet that triggered it. */
        val actionError: String? = null,
        /** When [board] came from the offline cache rather than the helper. */
        val cachedAt: Long? = null,
        val mutatingId: String? = null,
        val creating: Boolean = false,
        val createdId: String? = null,
        val query: String = "",
        val resolvedRoot: String? = null,
        /** The ticket whose full `bd show` detail is loading/shown in the sheet. */
        val detailId: String? = null,
        val detail: BeadIssue? = null,
        val detailComments: List<BeadComment> = emptyList(),
        val detailCommentsError: String? = null,
        val detailLoading: Boolean = false,
        val detailError: String? = null,
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val api = app.repository.apiFor(server)
    private var opened = false
    private var generation = 0
    private var refreshToken = 0
    private var rootCacheKey: String? = null
    private var rootCacheValue: String? = null
    private var detailJob: Job? = null

    private fun cacheKey(dir: String?): String = "beads:${server.id}:${dir.orEmpty()}"

    /** Called when the screen opens or the selected project folder changes. */
    fun openDirectory() {
        val dir = projectDir()?.takeIf { it.isNotBlank() }
        if (opened && dir == _ui.value.directory) return
        opened = true
        generation++
        refreshToken++
        detailJob?.cancel()
        rootCacheKey = null
        rootCacheValue = null
        _ui.value = UiState(directory = dir, loading = true)
        loadCached(cacheKey(dir), generation)
    }

    private fun loadCached(key: String, gen: Int) {
        viewModelScope.launch {
            val entry = app.cacheStore.getEntry(key) ?: return@launch
            if (gen != generation || _ui.value.board.issues.isNotEmpty()) return@launch
            val board = BeadsJson.decodeBoard(entry.json) ?: return@launch
            if (gen != generation || _ui.value.board.issues.isNotEmpty()) return@launch
            _ui.value = _ui.value.copy(board = board, cachedAt = entry.updatedAt, loading = false)
        }
    }

    private suspend fun resolveRoot(): String? {
        projectDir()?.takeIf { it.isNotBlank() }?.let { dir ->
            if (rootCacheKey == dir) return rootCacheValue
            rootCacheKey = dir
            rootCacheValue = dir
            return dir
        }
        val key = projectDir().orEmpty()
        if (rootCacheKey == key && rootCacheValue != null) return rootCacheValue
        val resolved = runCatching {
            (api.currentPath(null)["directory"] as? JsonPrimitive)?.contentOrNull
        }.getOrNull()?.takeIf { it.startsWith("/") }
        rootCacheKey = key
        rootCacheValue = resolved
        return resolved
    }

    /**
     * Fetches the board. [quiet] is the background poll: no loading/refreshing indicator, board
     * stays on screen if the call fails.
     */
    fun refresh(quiet: Boolean = false) {
        val dir = projectDir()?.takeIf { it.isNotBlank() }
        val gen = generation
        val token = ++refreshToken
        val state = app.helper.state.value
        if (state !is HelperState.Ready || "beads" !in state.info.features) {
            _ui.value = _ui.value.copy(loading = false, refreshing = false)
            return
        }
        if (!quiet) {
            _ui.value = _ui.value.copy(
                loading = _ui.value.board.issues.isEmpty(),
                refreshing = _ui.value.board.issues.isNotEmpty(),
                error = null,
            )
        }
        viewModelScope.launch {
            try {
                val root = resolveRoot()
                if (root == null) {
                    if (token == refreshToken && gen == generation) {
                        _ui.value = _ui.value.copy(loading = false, refreshing = false, error = "Pick a project folder first")
                    }
                    return@launch
                }
                val result = app.helper.request("beads.list", BeadsJson.listParams(root), timeoutMs = 30_000)
                val board = BeadsJson.parseList(result)
                if (token != refreshToken || gen != generation || dir != projectDir()?.takeIf { it.isNotBlank() }) return@launch
                _ui.value = _ui.value.copy(
                    board = board,
                    loading = false,
                    refreshing = false,
                    error = null,
                    cachedAt = null,
                    resolvedRoot = root,
                )
                runCatching { app.cacheStore.put(cacheKey(dir), BeadsJson.encodeBoard(board)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != refreshToken || gen != generation) return@launch
                _ui.value = _ui.value.copy(
                    loading = false,
                    refreshing = false,
                    error = e.message ?: "Couldn't load tickets",
                )
            }
        }
    }

    fun setStatus(issueId: String, status: String, from: String) {
        if (_ui.value.mutatingId != null || _ui.value.creating) return
        if (status == from) return
        _ui.value = _ui.value.copy(mutatingId = issueId, actionError = null)
        viewModelScope.launch {
            val root = resolveRoot()
            if (root == null) {
                _ui.value = _ui.value.copy(mutatingId = null, actionError = "Pick a project folder first")
                return@launch
            }
            try {
                app.helper.request(
                    "beads.setStatus",
                    BeadsJson.setStatusParams(root, issueId, status, from),
                    timeoutMs = 30_000,
                )
                _ui.value = _ui.value.copy(mutatingId = null)
                refresh(quiet = true)
                reloadDetailIfOpen(issueId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(
                    mutatingId = null,
                    actionError = e.message ?: "Couldn't update the ticket",
                )
                // The ticket may have changed under us (status guard): resync the board, keep the error.
                refresh(quiet = true)
                reloadDetailIfOpen(issueId)
            }
        }
    }

    private fun reloadDetailIfOpen(issueId: String) {
        if (_ui.value.detailId == issueId) loadDetail(issueId)
    }

    /** Loads the full `bd show` + comments for the ticket sheet (best-effort; board data stays). */
    fun loadDetail(id: String) {
        detailJob?.cancel()
        if (_ui.value.detailId != id) {
            _ui.value = _ui.value.copy(
                detailId = id,
                detail = null,
                detailComments = emptyList(),
                detailCommentsError = null,
                detailLoading = false,
                detailError = null,
            )
        }
        val state = app.helper.state.value
        if (state !is HelperState.Ready || "beads" !in state.info.features) return
        _ui.value = _ui.value.copy(detailLoading = true, detailError = null)
        detailJob = viewModelScope.launch {
            try {
                val root = resolveRoot() ?: throw IllegalStateException("Pick a project folder first")
                val result = app.helper.request("beads.show", BeadsJson.showParams(root, id), timeoutMs = 30_000)
                val detail = BeadsJson.parseDetail(result)
                if (_ui.value.detailId != id) return@launch
                _ui.value = _ui.value.copy(
                    detail = detail.issue,
                    detailComments = detail.comments,
                    detailCommentsError = detail.commentsError.ifBlank { null },
                    detailLoading = false,
                    detailError = null,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_ui.value.detailId != id) return@launch
                _ui.value = _ui.value.copy(
                    detailLoading = false,
                    detailError = e.message ?: "Couldn't load ticket details",
                )
            }
        }
    }

    fun closeDetail() {
        detailJob?.cancel()
        detailJob = null
        if (_ui.value.detailId != null || _ui.value.detail != null || _ui.value.detailComments.isNotEmpty()) {
            _ui.value = _ui.value.copy(
                detailId = null,
                detail = null,
                detailComments = emptyList(),
                detailCommentsError = null,
                detailLoading = false,
                detailError = null,
            )
        }
    }

    fun createTicket(title: String, description: String, priority: Int, type: String) {
        if (_ui.value.creating) return
        _ui.value = _ui.value.copy(creating = true, actionError = null)
        viewModelScope.launch {
            val root = resolveRoot()
            if (root == null) {
                _ui.value = _ui.value.copy(creating = false, actionError = "Pick a project folder first")
                return@launch
            }
            try {
                val result = app.helper.request(
                    "beads.create",
                    BeadsJson.createParams(root, title, description, priority, type),
                    timeoutMs = 30_000,
                )
                val id = BeadsJson.parseCreatedId(result)
                _ui.value = _ui.value.copy(creating = false, createdId = id.ifBlank { "ticket" })
                refresh(quiet = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(creating = false, actionError = e.message ?: "Couldn't create the ticket")
            }
        }
    }

    fun setQuery(query: String) {
        _ui.value = _ui.value.copy(query = query)
    }

    fun clearActionError() {
        if (_ui.value.actionError != null) _ui.value = _ui.value.copy(actionError = null)
    }

    fun clearError() {
        if (_ui.value.error != null) _ui.value = _ui.value.copy(error = null)
    }

    fun consumeCreated() {
        if (_ui.value.createdId != null) _ui.value = _ui.value.copy(createdId = null)
    }
}
