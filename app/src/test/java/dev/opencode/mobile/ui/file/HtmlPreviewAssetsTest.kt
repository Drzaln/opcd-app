package dev.opencode.mobile.ui.file

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HtmlPreviewAssetsTest {

    @Test
    fun baseUrlPointsAtTheFilesFolder() {
        assertEquals("https://preview.local/", baseUrlFor("README.html"))
        assertEquals("https://preview.local/docs/", baseUrlFor("docs/page.html"))
        assertEquals("https://preview.local/my%20docs/", baseUrlFor("my docs/page.html"))
    }

    @Test
    fun relativePathsStayInsideTheProject() {
        assertEquals("docs/site.css", relativePreviewPath("/docs/site.css"))
        assertEquals("img/logo.png", relativePreviewPath("/img/logo.png"))
        assertEquals("space name/x.js", relativePreviewPath("/space%20name/x.js"))
        assertNull(relativePreviewPath("/"))
        assertNull(relativePreviewPath("/docs/../secret.txt"))
        assertNull(relativePreviewPath("/%2e%2e/secret.txt"))
        assertNull(relativePreviewPath("/./x"))
        assertNull(relativePreviewPath("/bad\u0000name"))
    }

    @Test
    fun mimeTypesCoverTheUsualAssets() {
        assertEquals("text/html", previewMimeType("index.html"))
        assertEquals("text/css", previewMimeType("a/b.css"))
        assertEquals("text/javascript", previewMimeType("app.js"))
        assertEquals("image/svg+xml", previewMimeType("logo.svg"))
        assertEquals("font/woff2", previewMimeType("font.woff2"))
        assertEquals("application/octet-stream", previewMimeType("blob.bin"))
    }

    @Test
    fun absoluteViewerPathsResolveAgainstTheProjectRoot() {
        assertEquals("docs/site.css", previewAssetPath("/docs/site.css", "/Users/me/proj"))
        assertEquals("img/logo.png", previewAssetPath("/img/logo.png", "/Users/me/proj"))
        assertEquals(
            "/Users/me/proj/docs/site.css",
            previewAssetPath("/Users/me/proj/docs/site.css", "/Users/me/proj"),
        )
        assertNull(previewAssetPath("/Users/me/proj/../secret.txt", "/Users/me/proj"))
        assertNull(previewAssetPath("/", "/Users/me/proj"))
    }

    @Test
    fun onlyTextAssetsGetAnEncoding() {
        assertEquals("UTF-8", previewEncoding("index.html"))
        assertEquals("UTF-8", previewEncoding("app.js"))
        assertNull(previewEncoding("photo.png"))
    }
}
