package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Part

/** One image the chat can show: a user attachment, a tool result, or a session gallery entry. */
data class MediaImage(val url: String, val filename: String, val key: String)

/** Images a tool result carried, in server order. `key` stays unique even when a part id is empty. */
fun mediaImages(parts: List<Part>): List<MediaImage> = parts.mapIndexedNotNull { index, part ->
    imageOf(part, part.id.ifBlank { "media:$index" })
}

/**
 * Every image in the session in message order: direct file parts (user attachments) plus tool
 * `state.attachments` (1.x parts and the 2.x content mapping), deduped by URL. Shares the inline
 * renderer's allow-list, so a URL the chat cannot paint never reaches the gallery.
 */
fun sessionImages(messages: List<MessageData>): List<MediaImage> {
    val images = ArrayList<MediaImage>()
    val seen = HashSet<String>()
    messages.forEachIndexed { messageIndex, message ->
        message.parts.forEachIndexed { partIndex, part ->
            val base = part.id.ifBlank { "${message.info.id}:$messageIndex:$partIndex" }
            if (part.type == "file") {
                imageOf(part, base)?.let { image -> if (seen.add(image.url)) images += image }
            }
            part.state?.attachments?.forEachIndexed { attIndex, attachment ->
                if (attachment.type == "file") {
                    imageOf(attachment, "$base:att:$attIndex")?.let { image ->
                        if (seen.add(image.url)) images += image
                    }
                }
            }
        }
    }
    return images
}

fun isDisplayableImage(url: String): Boolean =
    url.startsWith("data:") || RemoteImagePolicy.isAllowed(url)

private fun imageOf(part: Part, key: String): MediaImage? {
    if (!part.mime.startsWith("image/") || !isDisplayableImage(part.url)) return null
    return MediaImage(url = part.url, filename = nameOf(part), key = key)
}

private fun nameOf(part: Part): String =
    part.filename?.takeIf { it.isNotBlank() }
        ?: part.mime.substringAfter('/', "").takeIf { it.isNotBlank() }?.let { "image/$it" }
        ?: "image"
