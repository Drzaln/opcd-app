package dev.opencode.mobile.ui.common

import dev.opencode.mobile.ui.chat.RemoteImagePolicy

/** Where a Markdown `![alt](url)` image can be loaded from. */
sealed interface MarkdownImageSource {
    /** Inline base64 payload (agent screenshots, pasted images). */
    data class Data(val url: String) : MarkdownImageSource

    /** http(s) URL accepted by [RemoteImagePolicy]; never fetched with server credentials. */
    data class Remote(val url: String) : MarkdownImageSource

    /** A project file, already resolved against the Markdown document's folder. */
    data class Project(val path: String) : MarkdownImageSource
}

/**
 * Pure rules for Markdown image syntax: which URLs may render and how relative refs resolve.
 * Bitmap loading lives in the renderer so these stay JVM-testable.
 */
object MarkdownImages {
    /** Images past this count collapse into a single "N more" line. */
    const val MAX_PER_MESSAGE = 8

    private val schemeRegex = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")

    /**
     * Resolves an image URL to a loadable source, or null when it must render as its alt/link text
     * instead: non-image `data:` payloads, non-http schemes (javascript:, file:, content:), URLs
     * carrying credentials, and relative paths without [basePath].
     */
    fun classify(url: String, basePath: String?): MarkdownImageSource? {
        val raw = url.trim()
        if (raw.isEmpty()) return null
        val lower = raw.lowercase()
        if (lower.startsWith("data:")) {
            if (!lower.startsWith("data:image/") || !raw.contains(',')) return null
            // The shared loader only decodes a canonical lowercase prefix.
            return MarkdownImageSource.Data("data:" + raw.substringAfter(':'))
        }
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return if (RemoteImagePolicy.isAllowed(raw)) MarkdownImageSource.Remote(raw) else null
        }
        // Protocol-relative URLs would otherwise be read as a project path.
        if (raw.startsWith("//")) return null
        if (schemeRegex.containsMatchIn(raw)) return null
        val path = resolveAgainst(basePath, raw) ?: return null
        return MarkdownImageSource.Project(path)
    }

    /**
     * Joins a relative image ref with the Markdown document's path. Absolute refs are kept as-is
     * (the file reader still refuses anything outside the project). Returns null when the ref has
     * no document base, is empty, or would climb above the project root.
     */
    internal fun resolveAgainst(basePath: String?, ref: String): String? {
        if (basePath.isNullOrBlank()) return null
        val clean = ref.substringBefore('#').substringBefore('?').trim()
        if (clean.isEmpty()) return null
        val decoded = decodePath(clean) ?: return null
        if (decoded.startsWith("/")) {
            return if (basePath.startsWith("/")) decoded else decoded.trimStart('/').ifEmpty { null }
        }
        val baseDir = basePath.substringBeforeLast('/', missingDelimiterValue = "")
        val absolute = baseDir.startsWith("/")
        val segments = mutableListOf<String>()
        for (segment in baseDir.trim('/').split('/') + decoded.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (segments.isEmpty()) return null else segments.removeAt(segments.lastIndex)
                else -> segments += segment
            }
        }
        if (segments.isEmpty()) return null
        val joined = segments.joinToString("/")
        return if (absolute) "/$joined" else joined
    }

    /** Percent-decodes each segment (`%20`), keeping literal `+`; rejects control characters. */
    private fun decodePath(path: String): String? {
        val decoded = runCatching {
            path.split('/').joinToString("/") { segment ->
                java.net.URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8")
            }
        }.getOrNull() ?: return null
        if (decoded.any { it == '\u0000' || it == '\n' || it == '\r' }) return null
        return decoded
    }
}
