package dev.opencode.mobile.ui.file

import dev.opencode.mobile.data.net.FileTransfer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewPolicyTest {
    @Test
    fun previewKindsCoverTheViewerToggles() {
        assertEquals(PreviewKind.MARKDOWN, PreviewPolicy.kindFor("README.md"))
        assertEquals(PreviewKind.MARKDOWN, PreviewPolicy.kindFor("docs/notes.MDX"))
        assertEquals(PreviewKind.HTML, PreviewPolicy.kindFor("web/index.html"))
        assertEquals(PreviewKind.HTML, PreviewPolicy.kindFor("page.htm"))
        assertEquals(PreviewKind.IMAGE, PreviewPolicy.kindFor("assets/photo.JPG"))
        assertEquals(PreviewKind.IMAGE, PreviewPolicy.kindFor("a/b.webp"))
        assertNull(PreviewPolicy.kindFor("src/App.kt"))
        assertNull(PreviewPolicy.kindFor("icon.svg"))
        assertNull(PreviewPolicy.kindFor("archive.zip"))
    }

    @Test
    fun capsStayWithinTheTransferLimit() {
        assertEquals(8L * 1024 * 1024, PreviewPolicy.MAX_ASSET_BYTES)
        assertEquals(10_000L, PreviewPolicy.ASSET_TIMEOUT_MS)
        assertEquals(FileTransfer.MAX_BYTES, PreviewPolicy.MAX_IMAGE_BYTES)
        assertEquals(24_000_000L, PreviewPolicy.MAX_IMAGE_PIXELS)
    }

    @Test
    fun bigImagesAreDownsampledToThePixelCap() {
        assertEquals(1, PreviewPolicy.decodeSampleSize(4000, 3000))
        assertEquals(2, PreviewPolicy.decodeSampleSize(8000, 6000))
        assertEquals(4, PreviewPolicy.decodeSampleSize(10_000, 10_000))
        assertEquals(1, PreviewPolicy.decodeSampleSize(0, 0))
        assertEquals(1, PreviewPolicy.decodeSampleSize(-1, 10))
    }

    @Test
    fun labelsMatchTheToolbar() {
        assertEquals("Markdown", PreviewPolicy.label(PreviewKind.MARKDOWN))
        assertEquals("HTML", PreviewPolicy.label(PreviewKind.HTML))
        assertEquals("Image", PreviewPolicy.label(PreviewKind.IMAGE))
    }
}
