package dev.opencode.mobile.ui.diff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.net.GitBranch
import dev.opencode.mobile.data.net.GitChange
import dev.opencode.mobile.data.net.GitResult
import dev.opencode.mobile.data.net.GitRunner
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.DiffLine
import dev.opencode.mobile.ui.common.DiffLines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One cached `git status` snapshot, so the Git tab still explains itself offline. */
@Serializable
internal data class GitSnapshot(
    val branch: String? = null,
    val branches: List<GitBranch> = emptyList(),
    val changes: List<GitChange> = emptyList(),
)

/** One file's `git diff`, parsed for the review sheet. */
data class GitFileDiff(
    val lines: List<DiffLine> = emptyList(),
    val raw: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    /** Set when the patch is the copy saved on the phone (git could not run). */
    val savedAt: Long? = null,
    /** Only the first [DiffModel.MAX_LINES] rows are in [lines]. */
    val truncated: Boolean = false,
) {
    val empty: Boolean get() = !loading && error == null && lines.isEmpty()
}

/**
 * Working-tree Git state for the Diff/Git screens: branch list, changed files, stage/unstage/
 * discard and a staged-only or stage-all commit. The server has no git mutation route, so every
 * action goes through [GitRunner] (a one-shot PTY); nothing here pushes.
 */
class GitViewModel(
    private val app: OpenCodeApp,
    private val server: ServerConfig,
    private val projectDir: () -> String?,
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val repo: Boolean = true,
        val branch: String? = null,
        val branches: List<GitBranch> = emptyList(),
        val changes: List<GitChange> = emptyList(),
        val error: String? = null,
        /** The snapshot is the cached copy: git could not be reached. Actions are disabled. */
        val savedAt: Long? = null,
        val busy: Boolean = false,
        val notice: String? = null,
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private val api = app.repository.apiFor(server)
    private val cache = app.cacheStore
    private val git = GitRunner(server, api)
    private val json = Json { ignoreUnknownKeys = true }
    private val dirKey = (projectDir() ?: "default").replace(':', '_')
    private val cacheKey = "git:${server.id}:$dirKey"
    private val diffKeyPrefix = "gitdiff:${server.id}:$dirKey:"
    private var job: kotlinx.coroutines.Job? = null

    init {
        refresh()
    }

    fun refresh() {
        job?.cancel()
        job = viewModelScope.launch {
            if (_ui.value.changes.isEmpty()) _ui.value = _ui.value.copy(loading = true, error = null)
            load()
        }
    }

    private suspend fun load() {
        val dir = projectDir()
        val hadData = _ui.value.changes.isNotEmpty()
        try {
            val branch = api.vcs(dir).branch
            val status = git.status(dir)
            if (branch == null && status == null) {
                _ui.value = _ui.value.copy(
                    loading = false,
                    repo = false,
                    branch = null,
                    branches = emptyList(),
                    changes = emptyList(),
                    error = null,
                    savedAt = null,
                )
                return
            }
            val branches = runCatching { git.branches(dir) }.getOrNull().orEmpty()
            if (status == null) throw IllegalStateException("Couldn't run git status.")
            val snapshot = GitSnapshot(branch, branches.ifEmpty { branch?.let { listOf(GitBranch(it, true)) }.orEmpty() }, status)
            _ui.value = _ui.value.copy(
                loading = false,
                repo = true,
                branch = branch,
                branches = snapshot.branches,
                changes = status,
                error = null,
                savedAt = null,
            )
            runCatching { cache.put(cacheKey, json.encodeToString(GitSnapshot.serializer(), snapshot)) }
        } catch (e: Exception) {
            val saved = cache.getEntry(cacheKey)?.let { entry ->
                runCatching { json.decodeFromString(GitSnapshot.serializer(), entry.json) }.getOrNull()
                    ?.let { it to entry.updatedAt }
            }
            _ui.value = if (saved != null) {
                _ui.value.copy(
                    loading = false,
                    repo = true,
                    branch = saved.first.branch,
                    branches = saved.first.branches,
                    changes = saved.first.changes,
                    error = null,
                    savedAt = saved.second,
                )
            } else {
                _ui.value.copy(
                    loading = false,
                    error = if (hadData) null else (e.message ?: "Couldn't load git changes."),
                    savedAt = null,
                )
            }
        }
    }

    /** Stage one change (both sides of a rename). */
    suspend fun stage(change: GitChange): GitResult = stagePaths(change.paths)

    suspend fun stagePaths(paths: List<String>): GitResult =
        action("Staged") { git.stage(paths, projectDir()) }

    suspend fun unstage(change: GitChange): GitResult =
        action("Unstaged") { git.unstage(change.paths, projectDir()) }

    suspend fun unstagePaths(paths: List<String>): GitResult =
        action("Unstaged") { git.unstage(paths, projectDir()) }

    /** Destructive: callers must show the diff and a confirmation first. */
    suspend fun discard(change: GitChange): GitResult =
        action(if (change.untracked) "Deleted" else "Discarded") { git.discard(change, projectDir()) }

    suspend fun commit(message: String, stageAll: Boolean): GitResult =
        action("Committed") {
            if (stageAll) git.commitAll(message, projectDir()) else git.commitStaged(message, projectDir())
        }

    suspend fun switchBranch(name: String): GitResult =
        action("Switched to $name") { git.switchBranch(name, projectDir()) }

    suspend fun createBranch(name: String): GitResult =
        action("Created $name") { git.createBranch(name, projectDir()) }

    suspend fun diff(change: GitChange): GitFileDiff {
        val dir = projectDir()
        val key = diffKeyPrefix + change.path
        return try {
            val result = git.diff(change, dir)
            if (!result.ok) {
                throw IllegalStateException(result.output.ifBlank { "git diff failed (exit ${result.exitCode})" })
            }
            val raw = result.output.replace("\r\n", "\n")
            val lines = withContext(Dispatchers.Default) { DiffLines.parsePatch(raw) }
            if (raw.length <= MAX_CACHED_DIFF) runCatching { cache.put(key, raw) }
            GitFileDiff(
                lines = lines.take(DiffModel.MAX_LINES),
                raw = raw,
                truncated = lines.size > DiffModel.MAX_LINES,
            )
        } catch (e: Exception) {
            val saved = cache.getEntry(key)
            val raw = saved?.json.orEmpty()
            val lines = withContext(Dispatchers.Default) { DiffLines.parsePatch(raw) }
            GitFileDiff(
                lines = lines.take(DiffModel.MAX_LINES),
                raw = raw,
                error = if (raw.isBlank()) (e.message ?: "Couldn't load this file's diff.") else null,
                savedAt = saved?.updatedAt,
                truncated = lines.size > DiffModel.MAX_LINES,
            )
        }
    }

    fun dismissNotice() = _ui.update { it.copy(notice = null) }

    fun dismissError() = _ui.update { it.copy(error = null) }

    private suspend fun action(label: String, block: suspend () -> GitResult): GitResult {
        _ui.update { it.copy(busy = true, notice = null, error = null) }
        val result = try {
            block()
        } catch (t: Throwable) {
            GitResult(t.message ?: "$label failed", -1)
        }
        _ui.update {
            it.copy(
                busy = false,
                notice = if (result.ok) label else null,
                error = if (result.ok) null else "$label failed: ${shortError(result)}",
            )
        }
        // Re-read the worktree so rows move between Staged/Changes and counts stay honest.
        runCatching { load() }
        return result
    }

    private fun shortError(result: GitResult): String =
        result.output.lines().lastOrNull { it.isNotBlank() }?.take(240) ?: "exit ${result.exitCode}"

    private companion object {
        const val MAX_CACHED_DIFF = 1_500_000
    }
}
