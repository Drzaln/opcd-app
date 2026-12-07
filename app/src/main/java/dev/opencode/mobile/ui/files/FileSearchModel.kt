package dev.opencode.mobile.ui.files

import dev.opencode.mobile.data.model.FileNode
import dev.opencode.mobile.data.model.FindMatch

/** A path plus every match found in it, in first-seen order. */
data class ContentSearchGroup(val path: String, val matches: List<FindMatch>)

/** Files under one folder, sorted by name. */
data class FileSearchGroup(val folder: String, val files: List<String>)

/**
 * Client-side shaping for the file browser's search. The Mac helper already caps a content search
 * (200 files / 500 matches / 8 MB / 15 s); these limits keep a 1.x server's grep response and the
 * file-finder response bounded too, and make the grouping deterministic for tests.
 */
object FileSearchModel {
    const val MAX_FILE_RESULTS = 200
    const val MAX_CONTENT_MATCHES = 500

    fun isHiddenName(name: String): Boolean = name.startsWith(".")

    fun visibleNodes(nodes: List<FileNode>, showHidden: Boolean): List<FileNode> =
        if (showHidden) nodes else nodes.filterNot { isHiddenName(it.name) }

    /** Dedupes (server results can repeat), drops blanks and caps before grouping. */
    fun normalizeFiles(paths: List<String>): List<String> =
        paths.asSequence()
            .map { it.trim().removePrefix("./") }
            .filter { it.isNotBlank() }
            .distinct()
            .take(MAX_FILE_RESULTS)
            .toList()

    fun groupFiles(paths: List<String>): List<FileSearchGroup> =
        normalizeFiles(paths)
            .groupBy { it.substringBeforeLast('/', "") }
            .toSortedMap(compareBy<String> { if (it.isEmpty()) 0 else 1 }.thenBy { it.lowercase() })
            .map { (folder, files) -> FileSearchGroup(folder, files.sortedBy { it.lowercase() }) }

    fun normalizeMatches(matches: List<FindMatch>): List<FindMatch> =
        matches.asSequence()
            .filter { it.path.text.isNotBlank() && it.lineNumber > 0 }
            .distinctBy { "${it.path.text}\u0000${it.lineNumber}\u0000${it.lines.text}" }
            .take(MAX_CONTENT_MATCHES)
            .toList()

    fun groupMatches(matches: List<FindMatch>): List<ContentSearchGroup> =
        normalizeMatches(matches)
            .groupBy { it.path.text }
            .map { (path, hits) -> ContentSearchGroup(path, hits) }

    fun fileCountLabel(count: Int): String = if (count == 1) "1 file" else "$count files"
}
