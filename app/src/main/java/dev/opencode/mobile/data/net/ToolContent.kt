package dev.opencode.mobile.data.net

import dev.opencode.mobile.data.model.Part
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * One tool result's `state.content` split into the text the card already showed and the file parts
 * it carried. opencode 2.x stores MCP image output as `{"type":"file","uri":"data:image/png;…",
 * "mime":"image/png"}` blocks; keeping them as [Part]s lets the card show a thumbnail and the
 * session media gallery list them. 1.x puts the same parts in `state.attachments`.
 */
data class ToolContent(val text: String, val attachments: List<Part>) {

    companion object {
        /** Parses `state.content`. Attachment ids are `<partId>:att:<index>` so they are stable live and on reload. */
        fun parse(
            content: JsonElement?,
            partId: String,
            sessionId: String,
            messageId: String,
        ): ToolContent {
            val text = ArrayList<String>()
            val attachments = ArrayList<Part>()
            (content as? JsonArray).orEmpty().forEachIndexed { index, item ->
                val block = item as? JsonObject ?: return@forEachIndexed
                val uri = block.str("uri")
                val mime = block.str("mime").orEmpty()
                val name = block.str("name")?.takeIf { it.isNotBlank() }
                when (block.str("type")) {
                    "text" -> block.str("text")?.let(text::add)
                    "file" -> {
                        if (uri.isNullOrBlank()) return@forEachIndexed
                        val filename = name ?: fallbackName(mime, uri)
                        attachments += Part(
                            id = "$partId:att:$index",
                            sessionID = sessionId,
                            messageID = messageId,
                            type = "file",
                            mime = mime,
                            filename = filename,
                            url = uri,
                        )
                        // A data URL is megabytes of base64; the card draws the image instead.
                        text += if (uri.startsWith("data:")) filename else (name ?: uri)
                    }
                }
            }
            return ToolContent(text.joinToString("\n"), attachments)
        }

        private fun fallbackName(mime: String, uri: String): String {
            if (mime.startsWith("image/")) return "image/" + mime.substringAfter('/').ifBlank { "image" }
            if (uri.startsWith("data:")) return mime.ifBlank { "attachment" }
            return uri.substringAfterLast('/').substringBefore('?').ifBlank { "attachment" }
        }

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    }
}
