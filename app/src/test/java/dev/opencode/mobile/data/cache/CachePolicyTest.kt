package dev.opencode.mobile.data.cache

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CachePolicyTest {

    @Test
    fun agePruneKeepsTheLastThirtyDays() {
        val now = 1_000_000_000_000L
        assertEquals(now - 30L * 24 * 60 * 60 * 1000, CachePolicy.expiredBefore(now))
    }

    @Test
    fun outboxIsTheOnlyExemptKey() {
        assertTrue(CachePolicy.isExempt("outbox"))
        assertTrue(CachePolicy.isExempt(CachePolicy.OUTBOX_KEY))
        assertFalse(CachePolicy.isExempt("messages:server:session"))
        assertFalse(CachePolicy.isExempt("outbox-copy"))
    }

    @Test
    fun trimRunsEveryHundredWrites() {
        assertFalse(CachePolicy.shouldTrim(0))
        assertFalse(CachePolicy.shouldTrim(1))
        assertFalse(CachePolicy.shouldTrim(99))
        assertTrue(CachePolicy.shouldTrim(100))
        assertTrue(CachePolicy.shouldTrim(200))
        assertFalse(CachePolicy.shouldTrim(201))
        assertFalse(CachePolicy.shouldTrim(100, every = 0))
    }

    @Test
    fun payloadBytesUsesUtf8() {
        assertEquals(0, CachePolicy.payloadBytes(""))
        assertEquals(1, CachePolicy.payloadBytes("a"))
        assertEquals(2, CachePolicy.payloadBytes("\u00e9")) // é is 2 bytes UTF-8
        assertEquals(4, CachePolicy.payloadBytes("\uD83D\uDE00")) // emoji is 4 bytes
    }

    @Test
    fun trimDeletesOldestFirstUntilUnderTheCap() {
        val entries = listOf(
            meta("newest", bytes = 40, at = 300),
            meta("oldest", bytes = 40, at = 100),
            meta("middle", bytes = 40, at = 200),
        )
        // 120 bytes against an 80-byte cap: dropping the oldest 40 is enough.
        assertEquals(listOf("oldest"), CachePolicy.trimKeys(entries, maxBytes = 80))
    }

    @Test
    fun trimKeepsTheOutboxAndItsBytes() {
        val entries = listOf(
            meta("outbox", bytes = 900, at = 0),
            meta("old", bytes = 20, at = 100),
            meta("new", bytes = 20, at = 200),
        )
        // 40 non-exempt bytes fit, the 900-byte outbox is never counted for eviction.
        assertEquals(emptyList<String>(), CachePolicy.trimKeys(entries, maxBytes = 80))
        // Only the saved screen payloads are evicted, oldest first.
        assertEquals(listOf("old", "new"), CachePolicy.trimKeys(entries, maxBytes = 10))
    }

    @Test
    fun trimIsANoOpWhenTheCapFits() {
        assertEquals(emptyList<String>(), CachePolicy.trimKeys(emptyList(), maxBytes = 100))
        assertEquals(
            emptyList<String>(),
            CachePolicy.trimKeys(listOf(meta("a", 100, 1)), maxBytes = 100),
        )
    }

    @Test
    fun capIsTwentyFourMegabytes() {
        assertEquals(24L * 1024 * 1024, CachePolicy.MAX_BYTES)
    }

    @Test
    fun oneRowMustStayReadable() {
        // Room can never read a row bigger than one CursorWindow, so such a write is refused.
        assertTrue(CachePolicy.fitsReadableRow("[]"))
        assertTrue(CachePolicy.fitsReadableRow("x".repeat(CachePolicy.MAX_PAYLOAD_BYTES)))
        assertTrue(!CachePolicy.fitsReadableRow("x".repeat(CachePolicy.MAX_PAYLOAD_BYTES + 1)))
        // Characters are not bytes: a CJK payload under the character limit can still be too big.
        val cjk = "\u4f60".repeat(CachePolicy.MAX_PAYLOAD_BYTES / 2)
        assertTrue(cjk.length <= CachePolicy.MAX_PAYLOAD_BYTES)
        assertTrue(!CachePolicy.fitsReadableRow(cjk))
    }

    private fun meta(key: String, bytes: Long, at: Long) = CacheEntryMeta(key, bytes, at)
}
