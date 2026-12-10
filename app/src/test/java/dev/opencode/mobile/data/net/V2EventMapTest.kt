package dev.opencode.mobile.data.net

import dev.opencode.mobile.data.model.PermissionRequest
import dev.opencode.mobile.data.model.QuestionRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Payloads captured from an opencode 2.5.1 server. `permission.replied` carries `requestID`, not
 * `id`; reading the wrong field left the permission sheet (and its notification) alive on every
 * other connected device after one device answered.
 */
class V2EventMapTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun map(type: String, data: String): OcEvent? =
        mapV2Event(type, json.parseToJsonElement(data).jsonObject, json)

    private fun OcEvent.text(key: String): String? = (data as JsonObject)[key]?.jsonPrimitive?.contentOrNull

    @Test
    fun permissionAskedKeepsTheRequestId() {
        val event = map(
            "permission.asked",
            """{"id":"per_1","sessionID":"ses_1","action":"bash","resources":["echo hi"]}""",
        )!!
        val request = json.decodeFromJsonElement<PermissionRequest>(event.data!!)
        assertEquals("per_1", request.id)
        assertEquals("ses_1", request.sessionID)
        assertEquals("bash", request.permission)
        assertEquals(listOf("echo hi"), request.patterns)
    }

    @Test
    fun permissionRepliedUsesRequestId() {
        val event = map(
            "permission.replied",
            """{"sessionID":"ses_1","requestID":"per_1","reply":"once"}""",
        )!!
        assertEquals("permission.replied", event.type)
        assertEquals("per_1", event.text("requestID"))
        assertEquals("ses_1", event.text("sessionID"))
    }

    @Test
    fun permissionRepliedAcceptsLegacyId() {
        val event = map("permission.replied", """{"id":"per_2","sessionID":"ses_1"}""")!!
        assertEquals("per_2", event.text("requestID"))
    }

    @Test
    fun formCreatedUnwrapsTheForm() {
        val event = map(
            "form.created",
            """{"form":{"id":"frm_1","sessionID":"ses_1","title":"Questions","fields":[""" +
                """{"key":"q0","title":"Fruit choice","description":"Choose one: Apple or Banana?","type":"string",""" +
                """"options":[{"value":"Apple","label":"Apple"}],"custom":true}]}}""",
        )!!
        assertEquals("question.asked", event.type)
        val question = json.decodeFromJsonElement<QuestionRequest>(event.data!!)
        assertEquals("frm_1", question.id)
        assertEquals("ses_1", question.sessionID)
        assertEquals(1, question.questions.size)
        assertEquals("Fruit choice", question.questions[0].header)
        assertEquals("Choose one: Apple or Banana?", question.questions[0].question)
        assertEquals(listOf("Apple"), question.questions[0].options.map { it.label })
    }

    @Test
    fun formRepliedUsesFormId() {
        val event = map(
            "form.replied",
            """{"id":"frm_1","sessionID":"ses_1","answer":{"q0":"Apple"}}""",
        )!!
        assertEquals("question.replied", event.type)
        assertEquals("frm_1", event.text("requestID"))
    }

    @Test
    fun formCancelledUsesFormId() {
        val event = map("form.cancelled", """{"id":"frm_1","sessionID":"ses_1"}""")!!
        assertEquals("question.replied", event.type)
        assertEquals("frm_1", event.text("requestID"))
        assertTrue(event.text("sessionID") == "ses_1")
    }
}
