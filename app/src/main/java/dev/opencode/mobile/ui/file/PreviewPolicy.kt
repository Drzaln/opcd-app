package dev.opencode.mobile.ui.file

import dev.opencode.mobile.data.net.FileTransfer

/** What the read-only viewer can render for a path. */
enum class PreviewKind { MARKDOWN, HTML, IMAGE }

/**
 * One policy for the viewer's preview toggles. HTML previews stay sandboxed (see [HtmlPreview]);
 * Markdown is rendered by the shared Compose renderer; raster images are decoded with a pixel cap.
 * SVG is deliberately source-only: it would need the WebView sandbox and is not worth the extra
 * surface here.
 */
object PreviewPolicy {
    const val MAX_ASSET_BYTES = 8L * 1024 * 1024
    const val ASSET_TIMEOUT_MS = 10_000L
    const val MAX_IMAGE_BYTES = FileTransfer.MAX_BYTES
    const val MAX_IMAGE_PIXELS = 24_000_000L

    private val imageExtensions = setOf("png", "jpg", "jpeg", "gif", "webp", "avif", "bmp", "ico", "heic", "heif")

    fun extension(path: String): String = path.substringAfterLast('.', "").lowercase()

    fun kindFor(path: String): PreviewKind? = when (extension(path)) {
        "md", "markdown", "mdx" -> PreviewKind.MARKDOWN
        "html", "htm" -> PreviewKind.HTML
        in imageExtensions -> PreviewKind.IMAGE
        else -> null
    }

    fun isMarkdown(path: String): Boolean = kindFor(path) == PreviewKind.MARKDOWN

    fun isHtml(path: String): Boolean = kindFor(path) == PreviewKind.HTML

    fun isImage(path: String): Boolean = kindFor(path) == PreviewKind.IMAGE

    fun label(kind: PreviewKind): String = when (kind) {
        PreviewKind.MARKDOWN -> "Markdown"
        PreviewKind.HTML -> "HTML"
        PreviewKind.IMAGE -> "Image"
    }

    /** Largest bitmap decoded from [bytes], keeping memory bounded for big camera images. */
    fun decodeSampleSize(width: Int, height: Int, maxPixels: Long = MAX_IMAGE_PIXELS): Int {
        if (width <= 0 || height <= 0) return 1
        var sample = 1
        while (width.toLong() / sample * (height.toLong() / sample) > maxPixels) sample *= 2
        return sample
    }
}
