package dev.opencode.mobile.data.net

import dev.opencode.mobile.data.model.BeadIssue
import dev.opencode.mobile.data.model.BeadsBoard
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Wire helpers for the `beads.*` helper methods (pure, JVM-tested). */
object BeadsJson {
    private val cacheJson = Json { ignoreUnknownKeys = true }

    fun listParams(root: String): JsonObject = buildJsonObject { put("root", root) }

    fun setStatusParams(root: String, id: String, status: String, from: String?): JsonObject = buildJsonObject {
        put("root", root)
        put("id", id)
        put("status", status)
        if (!from.isNullOrBlank()) put("from", from)
    }

    fun createParams(
        root: String,
        title: String,
        description: String,
        priority: Int,
        type: String,
    ): JsonObject = buildJsonObject {
        put("root", root)
        put("title", title)
        if (description.isNotBlank()) put("description", description)
        put("priority", priority)
        put("type", type)
    }

    fun parseList(json: JsonElement): BeadsBoard {
        val obj = json as? JsonObject ?: error("Unexpected board response")
        val issues = (obj["issues"] as? JsonArray)?.mapNotNull { parseIssue(it) }
            ?: error("Unexpected board response")
        val blockedBy = buildMap {
            (obj["blockedBy"] as? JsonObject)?.forEach { (id, value) ->
                val blockers = (value as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                if (!id.isBlank() && !blockers.isNullOrEmpty()) put(id, blockers)
            }
        }
        val fetchedAt = (obj["fetchedAt"] as? JsonPrimitive)?.longOrNull ?: 0L
        return BeadsBoard(issues = issues, blockedBy = blockedBy, fetchedAt = fetchedAt)
    }

    private fun parseIssue(element: JsonElement): BeadIssue? {
        val o = element as? JsonObject ?: return null
        val id = o.string("id").trim()
        if (id.isEmpty()) return null
        return BeadIssue(
            id = id,
            title = o.string("title"),
            description = o.string("description"),
            status = o.string("status").ifBlank { "open" },
            priority = o.int("priority"),
            type = o.string("issue_type").ifBlank { "task" },
            assignee = o.string("assignee"),
            owner = o.string("owner"),
            labels = (o["labels"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList(),
            createdAt = o.string("created_at").ifBlank { null },
            updatedAt = o.string("updated_at").ifBlank { null },
            closedAt = o.string("closed_at").ifBlank { null },
            dependencyCount = o.int("dependency_count") ?: 0,
            dependentCount = o.int("dependent_count") ?: 0,
            commentCount = o.int("comment_count") ?: 0,
        )
    }

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            ?: (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.int(key: String): Int? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.intOrNull ?: p.contentOrNull?.trim()?.toIntOrNull()
    }

    /** Stores the normalized board in [dev.opencode.mobile.data.cache.CacheStore]. */
    fun encodeBoard(board: BeadsBoard): String = cacheJson.encodeToString(BeadsBoard.serializer(), board)

    fun decodeBoard(text: String): BeadsBoard? =
        runCatching { cacheJson.decodeFromString(BeadsBoard.serializer(), text) }.getOrNull()

    /** The issue id in a `beads.create` result (`{id}` or `{ok}`), or an empty string. */
    fun parseCreatedId(json: JsonElement): String =
        ((json as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull.orEmpty()
}
