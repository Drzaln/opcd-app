package dev.opencode.mobile.ui.chat

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class MediaBytesTest {
    private val bytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7)
    private val pngUrl = "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes)

    private fun image(url: String, name: String) = MediaImage(url = url, filename = name, key = "k")

    @Test
    fun dataUrlDecodesToTheOriginalBytes() {
        assertArrayEquals(bytes, MediaBytes.decodeDataUrl(pngUrl))
    }

    @Test
    fun dataUrlNeedsBase64AndRespectsTheSizeCap() {
        assertNull(MediaBytes.decodeDataUrl("data:image/png,notbase64"))
        assertNull(MediaBytes.decodeDataUrl("https://example.com/a.png"))
        assertNull(MediaBytes.decodeDataUrl(pngUrl, maxBytes = 3))
    }

    @Test
    fun magicBytesIdentifyTheCommonFormats() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x00)
        val webp = "RIFF".toByteArray() + byteArrayOf(0, 0, 0, 0) + "WEBP".toByteArray()
        assertEquals("image/png", MediaBytes.sniffMime(png))
        assertEquals("image/jpeg", MediaBytes.sniffMime(jpeg))
        assertEquals("image/webp", MediaBytes.sniffMime(webp))
        assertNull(MediaBytes.sniffMime(byteArrayOf(1, 2, 3)))
        assertNull(MediaBytes.sniffMime(null))
    }

    @Test
    fun mimeComesFromTheDataUrlThenTheExtension() {
        assertEquals("image/png", MediaBytes.mimeOf(image(pngUrl, "shot")))
        assertEquals("image/jpeg", MediaBytes.mimeOf(image("https://example.com/a.jpg?x=1", "a")))
        assertEquals("image/webp", MediaBytes.mimeOf(image("https://example.com/a", "a.webp")))
        assertEquals("image/*", MediaBytes.mimeOf(image("https://example.com/a", "a")))
    }

    @Test
    fun suggestedNameKeepsAGoodNameAndFixesTheRest() {
        assertEquals("shot.png", MediaBytes.suggestedName(image(pngUrl, "shot.png")))
        assertEquals("image.png", MediaBytes.suggestedName(image(pngUrl, "image/png")))
        assertEquals("passwd.jpg", MediaBytes.suggestedName(image("https://example.com/a", "../../etc/passwd"), "image/jpeg"))
        assertEquals("my screenshot_.png", MediaBytes.suggestedName(image(pngUrl, "my screenshot?.png")))
    }
}
