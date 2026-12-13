package dev.opencode.mobile.data.net

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class McpServersTest {

    private fun json(text: String) = Json.parseToJsonElement(text)

    @Test
    fun v2EnvelopeNormalizesAndSortsByActionability() {
        val servers = mcpServersV2(
            json(
                """
                {"location":{"directory":"/p"},"data":[
                  {"name":"off","status":{"status":"disabled"}},
                  {"name":"broken","status":{"status":"failed","error":"boom"}},
                  {"name":"device","status":{"status":"connected"}},
                  {"name":"oauth","status":{"status":"needs_auth"}},
                  {"name":"register","status":{"status":"needs_client_registration","error":"no client"}}
                ]}
                """,
            ),
        )
        assertEquals(listOf("device", "oauth", "register", "broken", "off"), servers.map { it.name })
        assertEquals("failed", servers[3].status)
        assertEquals("boom", servers[3].error)
        assertEquals("no client", servers[2].error)
        assertNull(servers[0].error)
    }

    @Test
    fun v1MapShapeIsAccepted() {
        val servers = mcpServersV1(
            json(
                """
                {"device":{"status":"connected"},
                 "chord":{"status":"failed","error":"Open Chord first"},
                 "old":{"status":"disabled"}}
                """,
            ),
        )
        assertEquals(listOf("device", "chord", "old"), servers.map { it.name })
        assertEquals("connected", servers[0].status)
        assertEquals("Open Chord first", servers[1].error)
        assertEquals("disabled", servers[2].status)
    }

    @Test
    fun missingNamesUnknownStatusAndPlainStringStatusFallBack() {
        val servers = mcpServersV2(
            json(
                """
                {"data":[
                  {"name":"  spaced  ","status":"connected"},
                  {"status":{"status":"connected"}},
                  {"name":"weird","status":{"status":""}},
                  {"name":"weird","status":{"status":"disabled"}}
                ]}
                """,
            ),
        )
        assertEquals(listOf("spaced", "weird"), servers.map { it.name })
        assertEquals("connected", servers[0].status)
        assertEquals("unknown", servers[1].status)
    }

    @Test
    fun emptyAndMalformedPayloadsAreSafe() {
        assertEquals(emptyList<String>(), mcpServersV1(json("[]")).map { it.name })
        assertEquals(emptyList<String>(), mcpServersV2(json("{}")).map { it.name })
        assertEquals(emptyList<String>(), mcpServersV2(json("null")).map { it.name })
    }
}
