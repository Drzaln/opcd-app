package dev.opencode.mobile.data.net

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Opt-in: runs against a live server (`make serve`, :4199, password `secret`).
 * `OC_IT=1 ./gradlew :app:testDebugUnitTest --tests '*ServerProbeIntegrationTest*'`
 *
 * Covers the form's two main paths: a scheme-less address (normalised here, as the UI does) and a
 * refused password, with the wording the form shows.
 */
class ServerProbeIntegrationTest {

    @Before fun setUp() {
        assumeTrue("set OC_IT=1 to run against make serve", System.getenv("OC_IT") == "1")
    }

    @Test
    fun schemeLessAddressProbesAVersion() = runBlocking {
        val address = ServerAddress.check("127.0.0.1:4199")
        assertTrue(address is ServerAddressCheck.Valid)
        val server = ServerConfig(
            id = "",
            name = "it",
            baseUrl = (address as ServerAddressCheck.Valid).url,
            password = "secret",
        )
        val health = OpenCodeRepository().probeApi(server).health()
        assertTrue(health.healthy)
        assertTrue("version: ${health.version}", health.version.isNotBlank())
    }

    @Test
    fun refusedPasswordMapsToAnActionableMessage() = runBlocking {
        val failure = runCatching {
            OpenCodeRepository().probeApi(
                ServerConfig(id = "", name = "it", baseUrl = "http://127.0.0.1:4199", password = "wrong"),
            ).health()
        }.exceptionOrNull()
        val problem = ProbeErrors.describe(failure?.message, failure?.javaClass?.simpleName)
        assertEquals("Wrong username or password", problem?.title)
    }
}
