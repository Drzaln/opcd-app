package dev.opencode.mobile.data.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAddressTest {

    @Test
    fun bareHostAndPortGetHttp() {
        assertEquals("http://100.101.102.103:4096", ServerAddress.normalized("100.101.102.103:4096"))
        assertEquals("http://localhost:4199", ServerAddress.normalized("localhost:4199"))
        assertEquals("http://my-mac.local:4096", ServerAddress.normalized("  my-mac.local:4096  "))
    }

    @Test
    fun tailscaleNamesDefaultToHttps() {
        assertEquals("https://mac.tail1234.ts.net", ServerAddress.normalized("mac.tail1234.ts.net"))
        assertEquals("https://mac.tail1234.ts.net:4096", ServerAddress.normalized("mac.tail1234.ts.net:4096"))
    }

    @Test
    fun explicitSchemeWins() {
        assertEquals("https://example.com:8443", ServerAddress.normalized("HTTPS://Example.COM:8443"))
        assertEquals("http://mac.tail1234.ts.net:4096", ServerAddress.normalized("http://mac.tail1234.ts.net:4096"))
        assertEquals("https://example.com", ServerAddress.normalized("https://example.com:443/"))
    }

    @Test
    fun pathsAndTrailingSlashesAreNormalised() {
        assertEquals("http://example.com", ServerAddress.normalized("http://example.com/"))
        assertEquals("http://example.com/proxy", ServerAddress.normalized("http://example.com/proxy/"))
        assertEquals("http://example.com", ServerAddress.normalized("http://example.com///"))
    }

    @Test
    fun ipv6LiteralsSurvive() {
        val normalised = ServerAddress.normalized("[fd7a:115c:a1e0::1]:4096")
        assertEquals("http://[fd7a:115c:a1e0::1]:4096", normalised)
        assertEquals("fd7a:115c:a1e0::1", ServerAddress.host("[fd7a:115c:a1e0::1]:4096"))
        assertEquals(4096, ServerAddress.port("[fd7a:115c:a1e0::1]:4096"))
    }

    @Test
    fun emptyAndWhitespaceAreRejected() {
        assertTrue(ServerAddress.check("") is ServerAddressCheck.Invalid)
        assertTrue(ServerAddress.check("   ") is ServerAddressCheck.Invalid)
        assertTrue(ServerAddress.check("100.101.102.103 4096") is ServerAddressCheck.Invalid)
    }

    @Test
    fun unsupportedSchemesAreRejectedWithAnAction() {
        val check = ServerAddress.check("ftp://example.com:4096")
        assertTrue(check is ServerAddressCheck.Invalid)
        assertTrue((check as ServerAddressCheck.Invalid).message.contains("http"))
    }

    @Test
    fun badHostsAndPortsAreRejected() {
        assertTrue(ServerAddress.check("http://") is ServerAddressCheck.Invalid)
        assertTrue(ServerAddress.check("http://host:") is ServerAddressCheck.Invalid)
        assertTrue(ServerAddress.check("http://host:0") is ServerAddressCheck.Invalid)
        assertTrue(ServerAddress.check("http://host:99999") is ServerAddressCheck.Invalid)
        assertTrue(ServerAddress.check("http://host:abc") is ServerAddressCheck.Invalid)
    }

    @Test
    fun credentialsAndQueriesAreRejected() {
        assertTrue(ServerAddress.check("http://user:pass@host:4096") is ServerAddressCheck.Invalid)
        assertTrue(ServerAddress.check("http://host:4096?directory=/tmp") is ServerAddressCheck.Invalid)
        assertTrue(ServerAddress.check("http://host:4096#frag") is ServerAddressCheck.Invalid)
    }

    @Test
    fun requestBaseAlwaysReturnsSomethingRetrofitAccepts() {
        assertEquals("http://100.101.102.103:4096/", ServerAddress.requestBase("100.101.102.103:4096"))
        assertEquals("http://example.com/proxy/", ServerAddress.requestBase("http://example.com/proxy"))
        assertEquals(ServerAddress.FALLBACK_BASE, ServerAddress.requestBase(""))
        assertEquals(ServerAddress.FALLBACK_BASE, ServerAddress.requestBase("not a url"))
        assertEquals(ServerAddress.FALLBACK_BASE, ServerAddress.requestBase("http://"))
    }

    @Test
    fun displayHidesPlainHttpButKeepsHttps() {
        assertEquals("100.101.102.103:4096", ServerAddress.display("http://100.101.102.103:4096"))
        assertEquals("https://mac.tail1234.ts.net", ServerAddress.display("https://mac.tail1234.ts.net/"))
        assertEquals("", ServerAddress.display(""))
    }

    @Test
    fun suggestedNamesAreShort() {
        assertEquals("mac-studio", ServerAddress.suggestName("http://mac-studio.local:4096"))
        assertEquals("mac", ServerAddress.suggestName("https://mac.tail1234.ts.net"))
        assertEquals("100.101.102.103", ServerAddress.suggestName("100.101.102.103:4096"))
        assertEquals("Mac", ServerAddress.suggestName(""))
    }

    @Test
    fun remoteFormBuildsAValidAddress() {
        assertEquals(
            "http://100.101.102.103:4096",
            (ServerAddress.fromHost("100.101.102.103", "4096", https = false) as ServerAddressCheck.Valid).url,
        )
        assertEquals(
            "https://mac.tail1234.ts.net",
            (ServerAddress.fromHost("mac.tail1234.ts.net", "", https = true) as ServerAddressCheck.Valid).url,
        )
        assertTrue(ServerAddress.fromHost("", "4096", https = false) is ServerAddressCheck.Invalid)
        assertTrue(ServerAddress.fromHost("host", "abc", https = false) is ServerAddressCheck.Invalid)
    }
}
