package dev.opencode.mobile.data.net

import dev.opencode.mobile.data.model.PermissionRequest
import dev.opencode.mobile.data.model.QuestionRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

/**
 * opencode 2.x event names/payloads → the 1.x-shaped events the screens and notification watcher
 * apply. Shapes follow the 2.x OpenAPI schema: `permission.replied` carries `requestID` (not `id`)
 * and `form.created` wraps the form in `data.form`, so a reply must be read from the right field
 * or the other clients keep showing a prompt that was already answered.
 */
internal fun mapV2Event(type: String, props: JsonObject?, json: Json): OcEvent? = when {
    type == "server.connected" -> OcEvent("server.connected", props)
    type == "permission.asked" -> props?.let {
        OcEvent("permission.asked", json.encodeToJsonElement(PermissionRequest.serializer(), mapPermissionRequest(it)))
    }
    type == "permission.replied" || type == "permission.rejected" ->
        OcEvent("permission.replied", replyIds(props, "requestID", "id", "permissionID"))
    type == "form.created" -> {
        val form = props?.get("form") as? JsonObject ?: props
        form?.let { OcEvent("question.asked", json.encodeToJsonElement(QuestionRequest.serializer(), mapFormToQuestionRequest(it))) }
    }
    type == "form.replied" || type == "form.cancelled" ->
        OcEvent("question.replied", replyIds(props, "id", "requestID"))
    type == "session.execution.started" -> OcEvent("session.status", buildJsonObject {
        put("sessionID", props?.get("sessionID").textOrNull() ?: "")
        put("status", buildJsonObject { put("type", "busy") })
    })
    type == "session.execution.succeeded" || type == "session.execution.failed" || type == "session.execution.interrupted" ->
        OcEvent("session.idle", buildJsonObject { put("sessionID", props?.get("sessionID").textOrNull() ?: "") })
    type.startsWith("session.") -> OcEvent("session.updated", buildJsonObject {
        put("sessionID", props?.get("sessionID").textOrNull() ?: "")
    })
    else -> null
}

private fun replyIds(props: JsonObject?, vararg keys: String): JsonObject = buildJsonObject {
    val requestId = keys.firstNotNullOfOrNull { key -> props?.get(key).textOrNull() }
    put("requestID", requestId ?: "")
    props?.get("sessionID").textOrNull()?.let { put("sessionID", it) }
}

private fun kotlinx.serialization.json.JsonElement?.textOrNull(): String? =
    (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
