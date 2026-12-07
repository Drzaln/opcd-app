package dev.opencode.mobile.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteImagePolicyTest {
    @Test
    fun onlyHttpAndHttps() {
        assertTrue(RemoteImagePolicy.isAllowed("https://example.com/a.png"))
        assertTrue(RemoteImagePolicy.isAllowed("http://example.com/a.png"))
        assertFalse(RemoteImagePolicy.isAllowed("file:///etc/passwd"))
        assertFalse(RemoteImagePolicy.isAllowed("data:image/png;base64,abc"))
        assertFalse(RemoteImagePolicy.isAllowed("ftp://example.com/a.png"))
        assertFalse(RemoteImagePolicy.isAllowed("https:///nohost"))
        assertFalse(RemoteImagePolicy.isAllowed(null))
        assertTrue(RemoteImagePolicy.isAllowed("HTTPS://EXAMPLE.COM/a.png"))
        // Never send credentials embedded in a message URL.
        assertFalse(RemoteImagePolicy.isAllowed("https://user:pass@example.com/a.png"))
    }

    @Test
    fun downloadedImagesExpire() {
        val now = 10L * 24 * 3600 * 1000
        assertTrue(RemoteImagePolicy.isExpired(0, now))
        assertFalse(RemoteImagePolicy.isExpired(now - 3600 * 1000, now))
        assertTrue(RemoteImagePolicy.isExpired(now - 2 * 3600 * 1000, now, maxAge = 3600 * 1000))
    }

    @Test
    fun sampleSizeTargetsLongestSide() {
        assertEquals(1, RemoteImagePolicy.sampleSize(1600, 900))
        assertEquals(2, RemoteImagePolicy.sampleSize(3200, 900))
        assertEquals(4, RemoteImagePolicy.sampleSize(6400, 3200))
        assertEquals(1, RemoteImagePolicy.sampleSize(0, 10))
    }

    @Test
    fun sizeCaps() {
        assertFalse(RemoteImagePolicy.exceedsSize(RemoteImagePolicy.MAX_BYTES))
        assertTrue(RemoteImagePolicy.exceedsSize(RemoteImagePolicy.MAX_BYTES + 1))
        assertTrue(RemoteImagePolicy.tooManyPixels(6000, 6000))
        assertFalse(RemoteImagePolicy.tooManyPixels(4000, 3000))
    }
}
