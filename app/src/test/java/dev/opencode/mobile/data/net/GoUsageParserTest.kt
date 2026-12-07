package dev.opencode.mobile.data.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoUsageParserTest {

    private val body = """
        {
          "usage": {
            "rolling": { "status": "ok", "percent": 42, "resetsAt": "2026-12-07T12:00:00Z" },
            "weekly": { "status": "warning", "percent": 71 },
            "monthly": { "status": "exceeded", "percent": 103 }
          }
        }
    """.trimIndent()

    @Test
    fun parsesAllThreeWindows() {
        val usage = GoUsageParser.parse(body)
        assertEquals("ok", usage.rolling?.status)
        assertEquals(42, usage.rolling?.percent)
        assertEquals("2026-12-07T12:00:00Z", usage.rolling?.resetsAt)
        assertEquals(71, usage.weekly?.percent)
        assertNull(usage.weekly?.resetsAt)
        assertEquals("exceeded", usage.monthly?.status)
    }

    @Test
    fun keepsServerPercentAndIgnoresUnknownFields() {
        val usage = GoUsageParser.parse(
            """{"usage":{"weekly":{"percent":-4,"status":"ok"},"monthly":{"percent":140,"name":"extra"}}}""",
        )
        assertEquals(-4, usage.weekly?.percent)
        assertEquals(140, usage.monthly?.percent)
        assertNull(usage.rolling)
    }

    @Test
    fun emptyEnvelopeIsNotMalformed() {
        val usage = GoUsageParser.parse("""{"usage":{}}""")
        assertNull(usage.rolling)
        assertNull(usage.weekly)
        assertNull(usage.monthly)
    }

    @Test
    fun rejectsBlankOrMalformedBodies() {
        for (raw in listOf("", "  ", "<html>nope</html>", "{\"usage\":\"nope\"}")) {
            val error = runCatching { GoUsageParser.parse(raw) }.exceptionOrNull()
            assertNotNull("expected a parse failure for '$raw'", error)
            assertTrue(error is GoUsageException)
            assertEquals(GoUsageFailure.MALFORMED, (error as GoUsageException).failure)
        }
    }

    @Test
    fun mapsHttpFailuresToActionableKinds() {
        assertEquals(GoUsageFailure.INVALID_KEY, GoUsageParser.httpFailure(401).failure)
        assertEquals(GoUsageFailure.INVALID_KEY, GoUsageParser.httpFailure(403).failure)
        assertEquals(GoUsageFailure.RATE_LIMITED, GoUsageParser.httpFailure(429).failure)
        assertEquals(GoUsageFailure.SERVER, GoUsageParser.httpFailure(503).failure)
        assertEquals(GoUsageFailure.SERVER, GoUsageParser.httpFailure(418).failure)
        assertTrue(GoUsageParser.httpFailure(401).message!!.contains("key", ignoreCase = true))
        assertTrue(GoUsageParser.httpFailure(429).message!!.contains("Try again", ignoreCase = true))
    }

    @Test
    fun offlineFailureSaysItNeedsInternet() {
        val message = GoUsageParser.offlineFailure().message.orEmpty()
        assertTrue(message.contains("opencode.ai"))
        assertTrue(message.contains("connection", ignoreCase = true))
        assertEquals(GoUsageFailure.OFFLINE, GoUsageParser.offlineFailure().failure)
    }
}
