package dev.opencode.mobile.data.net

import dev.opencode.mobile.data.model.McpServerInfo
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Normalizes the two MCP status surfaces: 1.x returns `{name: status}` and 2.x an envelope
 * `{data: [{name, status: {status, error?}}]}`. Both statuses carry the same set of states.
 */
internal fun mcpServersV1(json: JsonElement): List<McpServerInfo> {
    val root = json as? JsonObject ?: return emptyList()
    return normalize(root.mapNotNull { (name, value) ->
        val status = value as? JsonObject ?: return@mapNotNull null
        entry(name, status.str("status"), status.str("error"))
    })
}

internal fun mcpServersV2(json: JsonElement): List<McpServerInfo> {
    val array = when (json) {
        is JsonArray -> json
        is JsonObject -> json["data"] as? JsonArray ?: JsonArray(emptyList())
        else -> JsonArray(emptyList())
    }
    return normalize(array.mapIndexedNotNull { _, element ->
        val server = element as? JsonObject ?: return@mapIndexedNotNull null
        val status = server["status"] as? JsonObject
        entry(
            name = server.str("name"),
            status = status?.str("status") ?: server.str("status"),
            error = status?.str("error") ?: server.str("error"),
        )
    })
}

private fun entry(name: String?, status: String?, error: String?): McpServerInfo? {
    val cleanName = name?.trim().orEmpty()
    if (cleanName.isEmpty()) return null
    return McpServerInfo(
        name = cleanName,
        status = status?.trim().orEmpty().ifEmpty { "unknown" },
        error = error?.takeIf { it.isNotBlank() },
    )
}

private fun normalize(servers: List<McpServerInfo>): List<McpServerInfo> = servers
    .distinctBy { it.name }
    .sortedWith(compareBy<McpServerInfo>({ statusRank(it.status) }, { it.name.lowercase() }))

private fun statusRank(status: String): Int = when (status) {
    "connected" -> 0
    "needs_auth" -> 1
    "needs_client_registration" -> 2
    "failed" -> 3
    "disabled" -> 4
    else -> 5
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
