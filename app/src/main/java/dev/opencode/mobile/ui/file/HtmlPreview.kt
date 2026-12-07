package dev.opencode.mobile.ui.file

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.net.FileWriter
import dev.opencode.mobile.data.net.ServerConfig
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayInputStream

private const val PREVIEW_HOST = "preview.local"
private const val MAX_ASSET_BYTES = PreviewPolicy.MAX_ASSET_BYTES
private const val ASSET_TIMEOUT_MS = PreviewPolicy.ASSET_TIMEOUT_MS

/**
 * Read-only HTML preview in a sandboxed WebView.
 *
 * There is deliberately no `addJavascriptInterface` (unlike the editor page): the file is project
 * content, not app code. Only `https://preview.local/...` is served, from the opencode server through
 * [FileWriter]; every other request is refused, so a page cannot phone home. Relative CSS/JS/images
 * resolve against [basePath]'s folder. Links to other project pages load in place; external links go
 * to the system browser.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlPreview(
    html: String,
    basePath: String,
    server: ServerConfig,
    projectDir: () -> String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    val writer = remember(server) { FileWriter(server, app.repository.apiFor(server)) }
    val openExternally: (Uri) -> Unit = remember(context) {
        { url ->
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.WHITE)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportMultipleWindows(false)
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                webChromeClient = WebChromeClient()
                webViewClient = PreviewClient(writer, projectDir, openExternally)
                loadDataWithBaseURL(
                    baseUrlFor(basePath),
                    html,
                    "text/html",
                    "UTF-8",
                    null,
                )
            }
        },
        onRelease = { it.destroy() },
    )
}

/** `https://preview.local/<folder of the html file>/` so relative URLs point into the project. */
internal fun baseUrlFor(basePath: String): String {
    val dir = basePath.substringBeforeLast('/', "")
    if (dir.isBlank()) return "https://$PREVIEW_HOST/"
    val encoded = dir.split('/').filter { it.isNotEmpty() }.joinToString("/") { encodeSegment(it) }
    return "https://$PREVIEW_HOST/$encoded/"
}

private fun encodeSegment(segment: String): String =
    java.net.URLEncoder.encode(segment, "UTF-8").replace("+", "%20").replace("%7E", "~")

/** URL path under the fake host → project-relative file path, or null when it could escape. */
internal fun relativePreviewPath(urlPath: String): String? {
    val decoded = runCatching { java.net.URLDecoder.decode(urlPath.replace("+", "%2B"), "UTF-8") }.getOrNull() ?: return null
    val rel = decoded.trimStart('/')
    if (rel.isBlank()) return null
    val segments = rel.split('/').filter { it.isNotEmpty() }
    if (segments.isEmpty() || segments.any { it == "." || it == ".." }) return null
    if (segments.any { segment -> segment.any { it == '\u0000' || it == '\n' || it == '\r' } }) return null
    return segments.joinToString("/")
}

/**
 * Resolves a fake-host URL path against the project. The preview base URL mirrors the HTML file's
 * folder; when the viewer was opened with an absolute path (V2 listings), the URL carries the
 * absolute prefix too, so hand [FileWriter] an absolute path it can accept.
 */
internal fun previewAssetPath(urlPath: String, projectRoot: String?): String? {
    val relative = relativePreviewPath(urlPath) ?: return null
    val root = projectRoot?.trimEnd('/')?.trimStart('/')?.takeIf { it.isNotBlank() } ?: return relative
    return if (relative == root || relative.startsWith("$root/")) "/$relative" else relative
}

internal fun previewMimeType(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
    "html", "htm" -> "text/html"
    "css" -> "text/css"
    "js", "mjs", "cjs" -> "text/javascript"
    "json", "map" -> "application/json"
    "svg" -> "image/svg+xml"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "avif" -> "image/avif"
    "bmp" -> "image/bmp"
    "ico" -> "image/x-icon"
    "woff" -> "font/woff"
    "woff2" -> "font/woff2"
    "ttf" -> "font/ttf"
    "otf" -> "font/otf"
    "eot" -> "application/vnd.ms-fontobject"
    "mp4" -> "video/mp4"
    "webm" -> "video/webm"
    "mp3" -> "audio/mpeg"
    "wav" -> "audio/wav"
    "ogg" -> "audio/ogg"
    "txt", "md", "markdown", "xml" -> "text/plain"
    else -> "application/octet-stream"
}

internal fun previewEncoding(path: String): String? = when (previewMimeType(path)) {
    "text/html", "text/css", "text/javascript", "application/json", "image/svg+xml", "text/plain" -> "UTF-8"
    else -> null
}

private class PreviewClient(
    private val writer: FileWriter,
    private val projectDir: () -> String?,
    private val openExternally: (Uri) -> Unit,
) : WebViewClient() {

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        // Only fake-origin fetches are ours; leave data:/blob:/about: to the WebView (the main
        // document is a data: URL built from the buffer). External http(s) is refused.
        if (url.host != PREVIEW_HOST) {
            return if (url.scheme == "https" || url.scheme == "http") blocked() else null
        }
        if (url.scheme != "https") return null
        if (request.method != "GET") return blocked()
        val path = previewAssetPath(url.path ?: "", projectDir()) ?: return blocked()
        if (path == "favicon.ico") return empty(204, "No Content")
        val result = runCatching {
            runBlocking {
                withTimeout(ASSET_TIMEOUT_MS) { writer.readBytes(path, projectDir(), MAX_ASSET_BYTES) }
            }
        }.getOrNull()
        return when (result) {
            is FileWriter.BytesResult.Ok -> WebResourceResponse(
                previewMimeType(path),
                previewEncoding(path),
                200,
                "OK",
                mapOf("Cache-Control" to "no-store"),
                ByteArrayInputStream(result.bytes),
            )
            else -> blocked()
        }
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url
        return when {
            url.host == PREVIEW_HOST -> false
            url.scheme == "about" || url.scheme == "data" -> false
            else -> {
                openExternally(url)
                true
            }
        }
    }

    private fun blocked() = empty(404, "Not Found")

    private fun empty(code: Int, reason: String) = WebResourceResponse(
        "text/plain", "UTF-8", code, reason, emptyMap(), ByteArrayInputStream(ByteArray(0)),
    )
}
