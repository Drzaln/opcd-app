package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Part

/**
 * One image the chat can show: a user attachment, a tool result, or a session gallery entry.
 * [messageId]/[partId] point back at the source so the gallery can jump to it; they are null for
 * images that are not part of a message (the tool-card strip builds its own pager).
 * [url] is the part's own string (a base64 payload is never copied); [key] is the identity used for
 * dedupe, the pager and the composer-attachment path.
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
    appendSessionImages(messages, 0, seen, images, null)
    return images
}

/**
 * Incremental [sessionImages] for the chat: stream deltas only touch the tail, so the images of the
 * unchanged prefix are reused (the list is rebuilt only from the first changed message on) and the
 * duplicate filter is re-seeded from those images. Prepend loads and replaced lists fall back to a
 * full scan. Not thread-safe; the chat screen owns one instance in composition.
 */
class SessionImagesCache {
    private var messages: List<MessageData> = emptyList()
    private var images: List<MediaImage> = emptyList()
    /** Index of the message each [images] entry came from, ascending; lets a tail change drop its own. */
    private var origins: IntArray = IntArray(0)

    fun images(messages: List<MessageData>): List<MediaImage> {
        if (messages === this.messages) return images
        var prefix = 0
        val max = minOf(this.messages.size, messages.size)
        while (prefix < max && this.messages[prefix] === messages[prefix]) prefix++
        val updated = if (prefix == 0 || this.messages.isEmpty() || messages.isEmpty()) {
            val built = ArrayList<MediaImage>()
            val seen = HashSet<String>()
            val builtOrigins = ArrayList<Int>()
            appendSessionImages(messages, 0, seen, built, builtOrigins)
            Pair(built, builtOrigins.toIntArray())
        } else {
            // Keep the images that belong to messages before the prefix, then scan the changed tail.
            var keep = 0
            while (keep < origins.size && origins[keep] < prefix) keep++
            val kept = ArrayList<MediaImage>(keep + 8)
            kept += images.subList(0, keep)
            val seen = HashSet<String>(keep * 2)
            for (index in 0 until keep) seen += images[index].url
            val keptOrigins = ArrayList<Int>(keep)
            for (index in 0 until keep) keptOrigins += origins[index]
            appendSessionImages(messages, prefix, seen, kept, keptOrigins)
            Pair(kept, keptOrigins.toIntArray())
        }
        this.messages = messages
        this.images = updated.first
        this.origins = updated.second
        return updated.first
    }
}

/**
 * Appends the images of messages from [from] on. [origins] is null for the one-shot path (the
 * returned list is all the caller needs); otherwise it records the source message index per image.
 */
private fun appendSessionImages(
    messages: List<MessageData>,
    from: Int,
    seen: HashSet<String>,
    images: MutableList<MediaImage>,
    origins: MutableList<Int>?,
) {
    for (messageIndex in from until messages.size) {
        val message = messages[messageIndex]
        val messageId = message.info.id.ifBlank { null }
        message.parts.forEachIndexed { partIndex, part ->
            val base = part.id.ifBlank { "${message.info.id}:$messageIndex:$partIndex" }
            if (part.type == "file") {
                imageOf(part, base, messageId)?.let { image ->
                    if (seen.add(image.url)) {
                        images += image
                        origins?.add(messageIndex)
                    }
                }
            }
            part.state?.attachments?.forEachIndexed { attIndex, attachment ->
                if (attachment.type == "file") {
                    imageOf(attachment, "$base:att:$attIndex", messageId)?.let { image ->
                        if (seen.add(image.url)) {
                            images += image
                            origins?.add(messageIndex)
                        }
                    }
                }
            }
        }
    }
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

/** Where "Ask agent about this image" should put the attachment. */
enum class MediaAskTarget { CURRENT_CHAT, OTHER_CHAT }

/**
 * The chat on screen owns every image it can show, so that is the default. The exception is an
 * image whose message is not in this chat's transcript (an image opened somewhere else): then the
 * attachment has to travel to the chat that owns it instead of landing in the wrong composer.
 */
fun mediaAskTarget(image: MediaImage, messages: List<MessageData>): MediaAskTarget {
    val messageId = image.messageId ?: return MediaAskTarget.CURRENT_CHAT
    return if (messages.any { it.info.id == messageId }) MediaAskTarget.CURRENT_CHAT else MediaAskTarget.OTHER_CHAT
}

/**
 * One-shot hand-off for the rare cross-chat "Ask agent": `AppViewModel.Draft` carries text only, so
 * the image waits here for the target chat's composer to take it. A single slot is enough because
 * offering always navigates to that chat immediately; scoped by server + session so it can never
 * land in another chat or on another server.
 */
object MediaAskQueue {
    data class Pending(val serverId: String, val sessionId: String, val image: MediaImage)

    private var pending: Pending? = null

    @Synchronized
    fun offer(serverId: String, sessionId: String, image: MediaImage) {
        pending = Pending(serverId, sessionId, image)
    }

    /** The image waiting for this chat, cleared on read; null when it belongs elsewhere. */
    @Synchronized
    fun take(serverId: String, sessionId: String): MediaImage? {
        val current = pending ?: return null
        if (current.serverId != serverId || current.sessionId != sessionId) return null
        pending = null
        return current.image
    }

    @Synchronized
    fun clear() {
        pending = null
    }
}

/**
 * Pure rules for turning an image that is already in the transcript (a data URL or a
 * policy-allowed http(s) URL) into a composer attachment. The byte/pixel limits are the composer's
 * existing ones, so an image the gallery can paint is not necessarily attachable.
 */
object MediaAttach {
    fun isEligible(image: MediaImage): Boolean = isDisplayableImage(image.url)

    /** Magic bytes win; otherwise the data URL/extension/filename hint; never a bare `image/` wildcard. */
    fun mimeFor(image: MediaImage, bytes: ByteArray?): String =
        MediaBytes.sniffMime(bytes)
            ?: MediaBytes.mimeOf(image).takeIf { it.startsWith("image/") && it != "image/*" }
            ?: "image/png"

    fun nameFor(image: MediaImage, mime: String): String = MediaBytes.suggestedName(image, mime)

    fun problem(mime: String, bytes: Long?, width: Int?, height: Int?): AttachmentProblem? =
        AttachmentRules.problem(mime, bytes, width, height)

    fun message(image: MediaImage, mime: String, problem: AttachmentProblem): String =
        AttachmentRules.message(nameFor(image, mime), mime, problem)
}

private fun imageOf(part: Part, key: String, messageId: String?): MediaImage? {
    if (!part.mime.startsWith("image/") || !isDisplayableImage(part.url)) return null
    return MediaImage(url = part.url, filename = nameOf(part), key = key, messageId = messageId, partId = key)
}

private fun nameOf(part: Part): String =
    part.filename?.takeIf { it.isNotBlank() }
        ?: part.mime.substringAfter('/', "").takeIf { it.isNotBlank() }?.let { "image/$it" }
        ?: "image"
