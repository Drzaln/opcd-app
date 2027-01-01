package dev.opencode.mobile.data.net

import dev.opencode.mobile.data.model.BeadComment
import dev.opencode.mobile.data.model.BeadDependency
import dev.opencode.mobile.data.model.BeadDetail
import dev.opencode.mobile.data.model.BeadIssue
import dev.opencode.mobile.data.model.BeadsBoard
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Wire helpers for the `beads.*` helper methods (pure, JVM-tested). */
object BeadsJson {
    private val cacheJson = Json { ignoreUnknownKeys = true }

    fun listParams(root: String): JsonObject = buildJsonObject { put("root", root) }

    fun showParams(root: String, id: String): JsonObject = buildJsonObject {
        put("root", root)
        put("id", id)
    }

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

    fun parseDetail(json: JsonElement): BeadDetail {
        val obj = json as? JsonObject ?: error("Unexpected ticket response")
        val issue = parseIssue(obj["issue"]) ?: error("Ticket not found")
        val comments = (obj["comments"] as? JsonArray)?.mapNotNull { parseComment(it) } ?: emptyList()
        val commentsError = obj.string("commentsError")
        return BeadDetail(issue = issue, comments = comments, commentsError = commentsError)
    }

    private fun parseComment(element: JsonElement): BeadComment? {
        val o = element as? JsonObject ?: return null
        return BeadComment(
            id = o.string("id"),
            author = o.string("author"),
            text = o.string("text"),
            createdAt = o.string("created_at").ifBlank { null },
        )
    }

    private fun parseIssue(element: JsonElement?): BeadIssue? {
        val o = element as? JsonObject ?: return null
        val id = o.string("id").trim()
        if (id.isEmpty()) return null
        return BeadIssue(
            id = id,
            title = o.string("title"),
            description = o.string("description"),
            design = o.string("design"),
            acceptanceCriteria = o.string("acceptance_criteria"),
            notes = o.string("notes"),
            status = o.string("status").ifBlank { "open" },
            priority = o.int("priority"),
            type = o.string("issue_type").ifBlank { "task" },
            assignee = o.string("assignee"),
            owner = o.string("owner"),
            createdBy = o.string("created_by"),
            labels = (o["labels"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList(),
            estimatedMinutes = o.int("estimated_minutes"),
            dueAt = o.string("due_at").ifBlank { null },
            deferUntil = o.string("defer_until").ifBlank { null },
            externalRef = o.string("external_ref"),
            metadata = (o["metadata"] as? JsonObject)?.let { meta ->
                buildMap {
                    meta.forEach { (key, value) ->
                        val text = when (value) {
                            is JsonPrimitive -> value.contentOrNull ?: value.toString()
                            else -> value.toString()
                        }
                        if (key.isNotBlank()) put(key, text)
                    }
                }
            } ?: emptyMap(),
            parent = o.string("parent"),
            dependencies = (o["dependencies"] as? JsonArray)?.mapNotNull { parseDependency(it) } ?: emptyList(),
            pinned = (o["pinned"] as? JsonPrimitive)?.booleanOrNull ?: false,
            createdAt = o.string("created_at").ifBlank { null },
            updatedAt = o.string("updated_at").ifBlank { null },
            startedAt = o.string("started_at").ifBlank { null },
            closedAt = o.string("closed_at").ifBlank { null },
            leaseExpiresAt = o.string("lease_expires_at").ifBlank { null },
            heartbeatAt = o.string("heartbeat_at").ifBlank { null },
            revision = o.string("revision"),
            dependencyCount = o.int("dependency_count") ?: 0,
            dependentCount = o.int("dependent_count") ?: 0,
            commentCount = o.int("comment_count") ?: 0,
        )
    }

    private fun parseDependency(element: JsonElement): BeadDependency? {
        val o = element as? JsonObject ?: return null
        val id = o.string("depends_on_id").ifBlank { o.string("id") }.trim()
        if (id.isEmpty()) return null
        return BeadDependency(
            dependsOnId = id,
            type = o.string("type").ifBlank { o.string("dependency_type") },
            title = o.string("title"),
            status = o.string("status"),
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
