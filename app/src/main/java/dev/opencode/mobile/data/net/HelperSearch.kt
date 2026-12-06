package dev.opencode.mobile.data.net

import dev.opencode.mobile.data.model.FindMatch
import dev.opencode.mobile.data.model.FindSubmatch
import dev.opencode.mobile.data.model.FindText
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Wire helpers for `search.content` on the Mac helper (pure, JVM-tested). */
object HelperSearch {
    data class Page(val matches: List<FindMatch>, val truncated: Boolean, val engine: String)

    fun params(
        root: String,
        query: String,
        glob: String?,
        caseSensitive: Boolean,
        maxResults: Int,
        token: String,
    ): JsonObject = buildJsonObject {
        put("root", root)
        put("query", query)
        if (!glob.isNullOrBlank()) put("glob", glob)
        put("caseSensitive", caseSensitive)
        put("maxResults", maxResults)
        put("token", token)
    }

    fun parse(json: JsonElement): Page {
        val obj = json as? JsonObject ?: return Page(emptyList(), false, "")
        val matches = (obj["matches"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { element ->
            val match = element as? JsonObject ?: return@mapNotNull null
            val file = match["file"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val line = match["line"]?.jsonPrimitive?.intOrNull ?: 0
            val column = match["column"]?.jsonPrimitive?.intOrNull
            val text = match["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
            FindMatch(
                path = FindText(file),
                lines = FindText(text),
                lineNumber = line,
                submatches = if (column != null && column > 0) {
                    listOf(FindSubmatch(start = column - 1, end = column - 1 + text.length))
                } else emptyList(),
            )
        }
        return Page(
            matches = matches,
            truncated = (obj["truncated"] as? JsonPrimitive)?.booleanOrNull ?: false,
            engine = (obj["engine"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
        )
    }
}
