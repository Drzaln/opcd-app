package dev.opencode.mobile.ui.sessions

import dev.opencode.mobile.data.model.Session
import dev.opencode.mobile.data.net.GitRunner

/**
 * Filtering, sorting and project-list rules for the Sessions screen. Kept pure so folder
 * switching, search and sheet contents can be unit-tested without a device or a server.
 */
internal object SessionFilters {

    fun inDirectory(session: Session, directory: String?): Boolean {
        if (directory.isNullOrBlank()) return true
        val sessionDir = normalize(session.directory)
        if (sessionDir.isEmpty()) return true
        val current = normalize(directory)
        // The server scopes sessions to the project instance; a session may live in a subfolder of
        // the selected folder (or the folder itself may be a subfolder of the project). Keep the
        // same tree and drop unrelated folders.
        return sessionDir == current ||
            sessionDir.startsWith("$current/") ||
            current.startsWith("$sessionDir/")
    }

    fun matches(session: Session, query: String): Boolean {
        if (query.isBlank()) return true
        return session.title.contains(query, ignoreCase = true) ||
            session.directory.contains(query, ignoreCase = true) ||
            session.id.contains(query, ignoreCase = true)
    }

    /** Newest first; sessions without a timestamp go last, keeping the server order stable. */
    fun sort(sessions: List<Session>): List<Session> =
        sessions.sortedByDescending { session ->
            session.time?.updated?.takeIf { it > 0 } ?: session.time?.created ?: 0L
        }

    fun apply(sessions: List<Session>, directory: String?, query: String): List<Session> =
        sort(sessions.filter { inDirectory(it, directory) && matches(it, query.trim()) })

    private fun normalize(path: String): String = path.trim().trimEnd('/')
}

/** The two groups of the project selector: folders picked this session, then everything else. */
internal data class ProjectChoices(
    val recent: List<String> = emptyList(),
    val all: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = recent.isEmpty() && all.isEmpty()
}

/**
 * Builds the selector's rows for [query]. Recent folders come first in visit order and never
 * repeat in "All projects"; the current folder is always present, even when the server has not
 * listed it yet (a custom path, or a project the server forgot).
 */
internal fun projectChoices(
    projects: List<String>,
    recent: List<String>,
    current: String?,
    query: String,
): ProjectChoices {
    val recents = LinkedHashSet<String>()
    recent.forEach { path -> if (path.isNotBlank()) recents.add(path) }
    val every = LinkedHashSet<String>(recents)
    projects.forEach { path -> if (path.isNotBlank()) every.add(path) }
    current?.takeIf { it.isNotBlank() }?.let(every::add)

    val needle = query.trim()
    fun matches(path: String) =
        needle.isEmpty() || path.contains(needle, ignoreCase = true) ||
            folderName(path).contains(needle, ignoreCase = true)

    val matched = every.filter(::matches)
    return ProjectChoices(
        recent = recents.filter { it in matched },
        all = matched.filterNot { it in recents }.sortedBy { folderName(it).lowercase() },
    )
}

/** `null` when [name] can be created; otherwise the reason to show next to the field. */
internal fun branchNameError(name: String, branches: List<String>): String? {
    val trimmed = name.trim()
    return when {
        trimmed.isEmpty() -> "Enter a branch name"
        !GitRunner.isValidBranch(trimmed) -> "Use letters, numbers, / _ . - only (no spaces or ..)"
        branches.any { it == trimmed } -> "Branch \"$trimmed\" already exists"
        else -> null
    }
}

/** `null` when [path] can be opened; the server resolves it, so only obvious mistakes are blocked. */
internal fun customPathError(path: String): String? {
    val trimmed = path.trim()
    return when {
        trimmed.isEmpty() -> "Enter a folder path"
        trimmed.any { it == '\n' || it == '\r' || it == '\u0000' } -> "A path can't contain line breaks"
        else -> null
    }
}

internal fun folderName(path: String?): String {
    if (path.isNullOrBlank()) return "Server default"
    val trimmed = path.trim().trimEnd('/')
    if (trimmed.isEmpty()) return "/"
    return trimmed.substringAfterLast('/').ifEmpty { trimmed }
}

internal fun sessionTimestamp(session: Session): Long? =
    session.time?.updated?.takeIf { it > 0 } ?: session.time?.created?.takeIf { it > 0 }

/** 11,563 → "11.6k", 2,400,000 → "2.4M" (a session card has no room for exact counts). */
internal fun compactCount(n: Long): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0)
    n >= 10_000 -> "%.0fk".format(n / 1_000.0)
    n >= 1_000 -> "%.1fk".format(n / 1_000.0)
    else -> n.toString()
}

internal fun relativeTime(epochMillis: Long?, now: Long = System.currentTimeMillis()): String {
    if (epochMillis == null || epochMillis <= 0) return ""
    val diff = (now - epochMillis).coerceAtLeast(0)
    return when {
        diff < 60_000 -> "just now"
        diff < 3_600_000 -> "${diff / 60_000}m ago"
        diff < 86_400_000 -> "${diff / 3_600_000}h ago"
        diff < 2_592_000_000 -> "${diff / 86_400_000}d ago"
        else -> java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(epochMillis))
    }
}

