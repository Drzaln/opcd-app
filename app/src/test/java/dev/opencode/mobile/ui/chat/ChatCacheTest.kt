package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.cache.CachePolicy
import dev.opencode.mobile.data.model.Message
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Part
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The saved-copy payload must always fit one readable cache row, keeping the newest messages. */
class ChatCacheTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun message(index: Int, text: String = "message $index") = MessageData(
        info = Message(id = "msg_$index", role = "assistant"),
        parts = listOf(Part(id = "msg_${index}_text", messageID = "msg_$index", type = "text", text = text)),
    )

    private fun decode(payload: String): List<MessageData> = json.decodeFromString(payload)

    @Test
    fun aSmallTailRoundTripsUnchanged() {
        val messages = (1..5).map { message(it) }
        val payload = chatCachePayload(json, messages)
        assertEquals(messages, decode(payload!!))
        assertTrue(CachePolicy.fitsReadableRow(payload))
    }

    @Test
    fun anOversizedTailKeepsTheNewestMessagesAndFitsTheBudget() {
        val messages = (1..40).map { message(it, "x".repeat(400) + " $it") }
        val payload = chatCachePayload(json, messages, maxBytes = 4_000)!!
        val decoded = decode(payload)
        assertTrue(CachePolicy.payloadBytes(payload) <= 4_000)
        assertTrue(decoded.isNotEmpty())
        assertTrue(decoded.size < messages.size)
        // The newest message is always in the copy, and the copy is a suffix of the transcript.
        assertEquals(messages.last().info.id, decoded.last().info.id)
        assertEquals(messages.takeLast(decoded.size), decoded)
    }

    @Test
    fun aSingleTooBigMessageLeavesThePreviousCopyAlone() {
        assertNull(chatCachePayload(json, listOf(message(1, "x".repeat(500))), maxBytes = 200))
    }

    @Test
    fun theBudgetCountsUtf8BytesNotCharacters() {
        // 100 CJK characters are 300 UTF-8 bytes; a 200-byte budget cannot hold them.
        val wide = message(1, "\u4f60".repeat(100))
        assertNull(chatCachePayload(json, listOf(wide), maxBytes = 200))
        val payload = chatCachePayload(json, listOf(wide), maxBytes = 800)!!
        assertTrue(CachePolicy.payloadBytes(payload) <= 800)
    }

    @Test
    fun anEmptyTailIsAnEmptyArray() {
        assertEquals("[]", chatCachePayload(json, emptyList()))
    }
}
