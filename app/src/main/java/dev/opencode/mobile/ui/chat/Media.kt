package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Part

/**
 * One image the chat can show: a user attachment, a tool result, or a session gallery entry.
 * [messageId]/[partId] point back at the source so the gallery can jump to it; they are null for
 * images that are not part of a message (the tool-card strip builds its own pager).
 */
data class MediaImage(
    val url: String,
    val filename: String,
    val key: String,
    val messageId: String? = null,
    val partId: String? = null,
)

/** A request to reveal a message in the chat list. [nonce] makes tapping the same image twice retrigger. */
data class MediaOpenRequest(val messageId: String, val nonce: Int)

/** Images a tool result carried, in server order. `key` stays unique even when a part id is empty. */
fun mediaImages(parts: List<Part>): List<MediaImage> = parts.mapIndexedNotNull { index, part ->
    val key = part.id.ifBlank { "media:$index" }
    imageOf(part, key, messageId = null)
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
        val messageId = message.info.id.ifBlank { null }
        message.parts.forEachIndexed { partIndex, part ->
            val base = part.id.ifBlank { "${message.info.id}:$messageIndex:$partIndex" }
            if (part.type == "file") {
                imageOf(part, base, messageId)?.let { image -> if (seen.add(image.url)) images += image }
            }
            part.state?.attachments?.forEachIndexed { attIndex, attachment ->
                if (attachment.type == "file") {
                    imageOf(attachment, "$base:att:$attIndex", messageId)?.let { image ->
                        if (seen.add(image.url)) images += image
                    }
                }
            }
        }
    }
    return images
}

/** Index of the chat entry (user row or assistant turn) that contains [messageId], or null. */
fun chatEntryIndexOfMessage(entries: List<ChatEntry>, messageId: String): Int? {
    val index = entries.indexOfFirst { entry ->
        when (entry) {
            is ChatEntry.User -> entry.message.info.id == messageId
            is ChatEntry.Turn -> entry.steps.any { it.info.id == messageId }
        }
    }
    return index.takeIf { it >= 0 }
}

fun isDisplayableImage(url: String): Boolean =
    url.startsWith("data:") || RemoteImagePolicy.isAllowed(url)

private fun imageOf(part: Part, key: String, messageId: String?): MediaImage? {
    if (!part.mime.startsWith("image/") || !isDisplayableImage(part.url)) return null
    return MediaImage(url = part.url, filename = nameOf(part), key = key, messageId = messageId, partId = key)
}

private fun nameOf(part: Part): String =
    part.filename?.takeIf { it.isNotBlank() }
        ?: part.mime.substringAfter('/', "").takeIf { it.isNotBlank() }?.let { "image/$it" }
        ?: "image"
