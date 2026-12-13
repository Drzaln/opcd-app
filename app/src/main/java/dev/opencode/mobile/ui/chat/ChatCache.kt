package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.cache.CachePolicy
import dev.opencode.mobile.data.model.MessageData
import kotlinx.serialization.json.Json

/**
 * JSON for the on-device saved copy of a chat tail.
 *
 * A cache row has to fit in one CursorWindow (Room throws "Row too big to fit into CursorWindow" for
 * anything bigger, so the copy could never be read back). A tool-heavy or image-heavy page of 50
 * messages easily exceeds that, so the oldest messages of the tail are dropped until it fits: an
 * offline reader wants the newest turn far more than an old one. The newest message is always kept;
 * only when it alone is too big does this return null and leave any previous copy in place.
 */
fun chatCachePayload(
    json: Json,
    messages: List<MessageData>,
    maxBytes: Int = CachePolicy.MAX_PAYLOAD_BYTES,
): String? {
    if (messages.isEmpty()) return "[]"
    val whole = json.encodeToString(cachedMessagesSerializer, messages)
    if (whole.length <= maxBytes && CachePolicy.payloadBytes(whole) <= maxBytes) return whole
    val encoded = messages.map { json.encodeToString(MessageData.serializer(), it) }
    var bytes = 2L // "[" + "]"
    var start = encoded.size
    while (start > 0) {
        val item = encoded[start - 1]
        val size = CachePolicy.payloadBytes(item) + if (start < encoded.size) 1 else 0
        if (bytes + size > maxBytes) break
        bytes += size
        start--
    }
    if (start == encoded.size) return null
    return encoded.subList(start, encoded.size).joinToString(",", prefix = "[", postfix = "]")
}

private val cachedMessagesSerializer = kotlinx.serialization.builtins.ListSerializer(MessageData.serializer())
