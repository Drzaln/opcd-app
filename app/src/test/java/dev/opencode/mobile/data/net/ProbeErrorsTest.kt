package dev.opencode.mobile.data.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeErrorsTest {

    @Test
    fun loginRefusalsAreBlamedOnThePassword() {
        assertEquals("Wrong username or password", ProbeErrors.describe("HTTP 401 Unauthorized")?.title)
        assertEquals("Wrong username or password", ProbeErrors.describe("HTTP 403 Forbidden")?.title)
    }

    @Test
    fun unresolvedHostsAskForASpellingCheck() {
        val problem = ProbeErrors.describe("Unable to resolve host \"mac.tail1234.ts.net\": No address associated with hostname")
        assertEquals("Can't find that address", problem?.title)
        assertTrue(problem!!.advice.contains("MagicDNS"))
        assertEquals("Can't find that address", ProbeErrors.describe("", "UnknownHostException")?.title)
    }

    @Test
    fun refusedConnectionsSayOpencodeIsNotRunning() {
        assertEquals("Nothing is listening there", ProbeErrors.describe("Connection refused")?.title)
        assertEquals("Nothing is listening there", ProbeErrors.describe("connect failed: ECONNREFUSED")?.title)
    }

    @Test
    fun timeoutsMentionSleepOrTailscale() {
        val problem = ProbeErrors.describe("", "SocketTimeoutException")
        assertEquals("The Mac didn't answer", problem?.title)
        assertTrue(problem!!.advice.contains("asleep"))
    }

    @Test
    fun cleartextAndTlsErrorsExplainTheScheme() {
        assertEquals("Use http:// or https://", ProbeErrors.describe("CLEARTEXT communication to 100.1.2.3 not permitted")?.title)
        assertEquals("The HTTPS certificate didn't verify", ProbeErrors.describe("SSLHandshakeException: trust anchor not found")?.title)
    }

    @Test
    fun serverErrorsAreNotMistakenForANetworkFailure() {
        assertEquals("opencode returned an error", ProbeErrors.describe("HTTP 500 Internal Server Error")?.title)
        assertEquals("That doesn't look like opencode", ProbeErrors.describe("HTTP 404 Not Found")?.title)
    }

    @Test
    fun genericFailuresStillCarryAdvice() {
        val problem = ProbeErrors.describe("Failed to connect to /100.101.102.103:4096")
        assertEquals("Can't reach that server", problem?.title)
        assertTrue(problem!!.advice.isNotBlank())
        assertEquals("Couldn't connect", ProbeErrors.describe("something odd")?.title)
        assertNull(ProbeErrors.describe(null))
        assertNull(ProbeErrors.describe(""))
    }
}
