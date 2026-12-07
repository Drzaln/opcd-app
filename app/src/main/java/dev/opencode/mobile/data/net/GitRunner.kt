package dev.opencode.mobile.data.net

import kotlinx.serialization.Serializable

data class GitResult(val output: String, val exitCode: Int) {
    val ok: Boolean get() = exitCode == 0
}

/** A local branch, as listed by `git branch`; [current] is the checked-out one. */
@Serializable
data class GitBranch(val name: String, val current: Boolean = false)

/** Which changes a commit includes: only the index, or everything after an implicit `git add -A`. */
enum class GitCommitMode { STAGED, ALL }

/** One line of `git status --porcelain` (v1): two status letters and a path (the new path for renames). */
@Serializable
data class GitChange(
    val index: Char,
    val worktree: Char,
    val path: String,
    /** The old path for renames (both must be passed to git add/restore/clean). */
    val originalPath: String? = null,
) {
    val untracked: Boolean get() = index == '?' && worktree == '?'
    val staged: Boolean get() = index != ' ' && index != '?'
    val unstaged: Boolean get() = worktree != ' ' || untracked
    val paths: List<String> get() = listOfNotNull(originalPath, path).distinct()
    val label: String get() = when {
        untracked -> "U"
        index == 'A' || worktree == 'A' -> "A"
        index == 'D' || worktree == 'D' -> "D"
        index == 'R' || worktree == 'R' -> "R"
        else -> "M"
    }
}

/**
 * Runs a one-shot shell command on the server through a PTY and captures its output.
 *
 * The server exposes no endpoint to mutate VCS state (`/vcs` is read-only), so branch
 * switching/creation, status, diff and commit run git itself via [PtyOneShot].
 */
class GitRunner(
    server: ServerConfig,
    api: OpenCodeApi,
) {
    private val pty = PtyOneShot(server, api)
    private val exitMarker = PtyOneShot.EXIT

    suspend fun run(command: String, dir: String?, timeoutMs: Long = 15_000): GitResult {
        val script = "$command\n${PtyOneShot.EXIT_PRINTF} \$?\nsleep 60"
        val result = pty.run(script, dir, title = "git", timeoutMs = timeoutMs)
        if (result.failure != null && result.output.isEmpty()) return GitResult(result.failure, -1)
        return parse(result.output)
    }

    /** `git status --porcelain` for the project, or null when it isn't a repository / git failed. */
    suspend fun status(dir: String?): List<GitChange>? {
        val result = run("$GIT -c core.quotePath=false status --porcelain", dir)
        if (!result.ok) return null
        return parseStatus(result.output)
    }

    /** Unified diff of one file against HEAD (untracked files diff against /dev/null). */
    suspend fun diff(change: GitChange, dir: String?): GitResult {
        val path = quote("./" + change.path)
        val command = if (change.untracked) {
            // --no-index exits 1 when the files differ, which is the normal case here.
            "$GIT diff --no-index -- /dev/null $path; true"
        } else {
            "$GIT diff HEAD -- $path 2>/dev/null || $GIT diff --cached -- $path"
        }
        return run(command, dir, timeoutMs = 30_000)
    }

    /** Local branches, newest commit first, or null when git failed / this isn't a repository. */
    suspend fun branches(dir: String?): List<GitBranch>? {
        val result = run("$GIT branch --no-color --sort=-committerdate", dir)
        if (!result.ok) return null
        return parseBranches(result.output)
    }

    suspend fun switchBranch(name: String, dir: String?): GitResult =
        run(switchBranchCommand(name), dir, timeoutMs = 30_000)

    suspend fun createBranch(name: String, dir: String?): GitResult =
        run(createBranchCommand(name), dir, timeoutMs = 30_000)

    suspend fun commitAll(message: String, dir: String?): GitResult =
        run(commitCommand(GitCommitMode.ALL, message), dir, timeoutMs = 30_000)

    /** Commits only what is already in the index (no implicit add -A). */
    suspend fun commitStaged(message: String, dir: String?): GitResult =
        run(commitCommand(GitCommitMode.STAGED, message), dir, timeoutMs = 30_000)

    suspend fun stage(paths: List<String>, dir: String?): GitResult =
        run("$GIT add -A -- ${gitPaths(paths)}", dir, timeoutMs = 30_000)

    suspend fun unstage(paths: List<String>, dir: String?): GitResult =
        run("$GIT restore --staged -- ${gitPaths(paths)} 2>/dev/null || $GIT reset -q HEAD -- ${gitPaths(paths)}", dir, timeoutMs = 30_000)

    suspend fun discardTracked(paths: List<String>, dir: String?): GitResult =
        run(discardPaths(paths, untracked = false), dir, timeoutMs = 30_000)

    /** Untracked files are removed with git clean; callers must confirm first. */
    suspend fun discardUntracked(paths: List<String>, dir: String?): GitResult =
        run(discardPaths(paths, untracked = true), dir, timeoutMs = 30_000)

    /** Discards [change]'s working-tree edits (or deletes it when untracked). Callers must confirm. */
    suspend fun discard(change: GitChange, dir: String?): GitResult =
        run(discardPaths(change.paths, change.untracked), dir, timeoutMs = 30_000)

    fun parse(raw: String): GitResult {
        val clean = PtyOneShot.stripAnsi(raw).replace("\r\n", "\n").replace('\r', '\n')
        val lines = clean.split('\n')
        var exit = -1
        val output = ArrayList<String>(lines.size)
        for (line in lines) {
            val marker = line.indexOf(exitMarker)
            if (marker >= 0) {
                exit = line.substring(marker + exitMarker.length).trim().toIntOrNull() ?: -1
                break
            }
            output.add(line)
        }
        // Trim blank lines only: `status --porcelain` lines start with a significant space (" M file").
        return GitResult(output.joinToString("\n").trimStart('\n').trimEnd(), exit)
    }

    companion object {
        /** No pager (a TTY would start one) and no colour codes. */
        const val GIT = "git --no-pager -c color.ui=false"

        val BRANCH_NAME = Regex("^[A-Za-z0-9/_.-]+$")

        fun isValidBranch(name: String): Boolean =
            BRANCH_NAME.matches(name) && !name.startsWith("-") && !name.contains("..")

        fun isValidCommitMessage(message: String): Boolean =
            message.isNotBlank() && message.none { it == '\u0000' }

        fun quote(value: String): String = EditorFiles.shellQuote(value)

        fun isSafePath(path: String): Boolean =
            path.isNotBlank() && path.none { it == '\u0000' || it == '\n' || it == '\r' }

        fun gitPaths(paths: List<String>): String {
            require(paths.isNotEmpty()) { "No paths" }
            for (p in paths) require(isSafePath(p)) { "Unsafe path" }
            return paths.joinToString(" ") { quote("./" + it.trimStart('/')) }
        }

        /** A commit that either includes the index only, or stages everything first. */
        fun commitCommand(mode: GitCommitMode, message: String): String {
            require(isValidCommitMessage(message)) { "Commit message is empty or has invalid characters" }
            val commit = "$GIT commit -q -m ${quote(message.trim())}"
            return when (mode) {
                GitCommitMode.STAGED -> commit
                GitCommitMode.ALL -> "$GIT add -A && $commit"
            }
        }

        /** Restores tracked files; deletes untracked ones. Callers must show a diff + confirm first. */
        fun discardPaths(paths: List<String>, untracked: Boolean): String {
            val quoted = gitPaths(paths)
            return if (untracked) "$GIT clean -f -- $quoted"
            else "$GIT restore --worktree -- $quoted 2>/dev/null || $GIT checkout -- $quoted"
        }

        fun switchBranchCommand(name: String): String {
            require(isValidBranch(name)) { "Invalid branch name" }
            return "$GIT checkout ${quote(name)}"
        }

        fun createBranchCommand(name: String): String {
            require(isValidBranch(name)) { "Invalid branch name" }
            return "$GIT checkout -b ${quote(name)}"
        }

        /** `git branch` output: `* main` for the checked-out branch, `+` for another worktree. */
        fun parseBranches(output: String): List<GitBranch> = output.lines().mapNotNull { raw ->
            val line = raw.trimEnd()
            if (line.isBlank()) return@mapNotNull null
            val marker = line.firstOrNull()
            if (marker != '*' && marker != '+' && marker != ' ') return@mapNotNull null
            val name = line.substring(1).trim()
            // `* (HEAD detached at abc123)` is a state, not a branch.
            if (name.isEmpty() || name.startsWith('(')) return@mapNotNull null
            GitBranch(name = name, current = marker == '*')
        }

        fun parseStatus(output: String): List<GitChange> = output.lines().mapNotNull { line ->
            if (line.length < 4 || line[2] != ' ') return@mapNotNull null
            val raw = line.substring(3)
            val arrow = raw.indexOf(" -> ")
            val old = if (arrow >= 0) unquote(raw.substring(0, arrow)) else null
            val path = unquote(if (arrow >= 0) raw.substring(arrow + 4) else raw)
            GitChange(line[0], line[1], path.trimEnd('/'), old?.trimEnd('/'))
        }

    private fun unquote(value: String): String {
            val trimmed = value.trim()
            if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
                return trimmed.substring(1, trimmed.length - 1)
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\")
                    .replace("\\t", "\t")
                    .replace("\\n", "\n")
            }
            return trimmed
        }
    }
}
