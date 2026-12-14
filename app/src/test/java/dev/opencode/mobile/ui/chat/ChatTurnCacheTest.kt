package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.Message
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Part
import dev.opencode.mobile.data.model.ToolState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The incremental caches must return exactly what a full rebuild returns, including for the list
 * shapes a chat actually produces: appended steps, streamed tail text, prepended older pages,
 * deleted messages, invisible marker messages and truncated lists.
 */
class ChatTurnCacheTest {

    private fun message(id: String, role: String, text: String = "text $id", parts: List<Part>? = null) =
        MessageData(
            info = Message(id = id, role = role),
            parts = parts ?: listOf(Part(id = "$id:p", messageID = id, type = "text", text = text)),
        )

    private val conversation = listOf(
        message("u1", "user"),
        message("a1", "assistant"),
        message("a2", "assistant"),
        message("u2", "user"),
        message("a3", "assistant"),
        message("u3", "user"),
        message("a4", "assistant"),
    )

    private fun assertSameEntries(messages: List<MessageData>) {
        assertEquals(groupChatTurns(messages), ChatTurnCache().entries(messages))
    }

    private fun assertIncremental(
        cache: ChatTurnCache,
        previous: List<MessageData>,
        next: List<MessageData>,
    ) {
        assertEquals(groupChatTurns(previous), cache.entries(previous))
        val grouped = cache.entries(next)
        assertEquals("incremental grouping differs for ${next.map { it.info.id }}", groupChatTurns(next), grouped)
        assertEquals("duplicate lazy keys for ${next.map { it.info.id }}", grouped.size, grouped.map { it.key }.toSet().size)
    }

    @Test
    fun `duplicateMessageIdsNeverProduceDuplicateLazyKeys`() {
        val messages = listOf(message("u1", "user"), message("u1", "user"), message("a1", "assistant"))
        val grouped = ChatTurnCache().entries(messages)
        assertEquals(grouped.size, grouped.map { it.key }.toSet().size)
    }

    /**
     * Regression: a new 2.x session starts with invisible `model-switched` / `agent-switched` rows.
     * Counting messages per entry drifted by those two rows, reused the first user entry and then
     * regrouped a tail that started at the same message — Compose crashed on the duplicate key.
     */
    @Test
    fun streamingAFirstTurnAfterInvisibleMarkersKeepsKeysUnique() {
        val markers = listOf(
            message("ms1", "model-switched", parts = emptyList()),
            message("as1", "agent-switched", parts = emptyList()),
        )
        val cache = ChatTurnCache()
        var current: List<MessageData> = markers
        for (step in listOf(message("u1", "user")) + (1..5).map { message("a$it", "assistant") }) {
            val next = current + step
            assertIncremental(cache, current, next)
            current = next
        }
    }

    @Test
    fun appendingAStreamedPartRegroupsOnlyTheOpenTurn() {
        val cache = ChatTurnCache()
        val streamed = conversation.toMutableList().also { list ->
            val last = list.last()
            list[list.lastIndex] = last.copy(parts = listOf(last.parts.first().copy(text = "streamed more")))
        }
        assertIncremental(cache, conversation, streamed)
    }

    @Test
    fun appendingAStepAfterAnInvisibleMarkerIgnoresTheMarker() {
        val withMarker = conversation + MessageData(info = Message(id = "idle1", role = "idle"))
        val withStep = withMarker + message("a5", "assistant")
        val cache = ChatTurnCache()
        assertIncremental(cache, conversation, withMarker)
        assertIncremental(cache, withMarker, withStep)
    }

    @Test
    fun prependingAnOlderPageFallsBackAndStillMatches() {
        val older = listOf(message("u0", "user"), message("a0", "assistant"), message("a00", "assistant"))
        val cache = ChatTurnCache()
        assertIncremental(cache, conversation, older + conversation)
    }

    @Test
    fun prependedAssistantStepsJoinTheFirstLoadedTurn() {
        val older = listOf(message("a0", "assistant"))
        val cache = ChatTurnCache()
        assertIncremental(cache, conversation.drop(1), older + conversation.drop(1))
    }

    @Test
    fun deletingAMessageInTheMiddleMatchesAFullRebuild() {
        val cache = ChatTurnCache()
        assertIncremental(cache, conversation, conversation.filterNot { it.info.id == "a2" })
    }

    @Test
    fun truncatingTheListMatchesAFullRebuild() {
        val cache = ChatTurnCache()
        assertIncremental(cache, conversation, conversation.take(3))
        assertIncremental(cache, conversation, conversation.take(2))
    }

    @Test
    fun userAndInvisibleRowsStartANewEntry() {
        val visibleOther = MessageData(
            info = Message(id = "system1", role = "system"),
            parts = listOf(Part(id = "system1:p", messageID = "system1", type = "text", text = "system note")),
        )
        assertSameEntries(listOf(message("u1", "user"), message("a1", "assistant"), visibleOther, message("a2", "assistant")))
    }

    @Test
    fun repeatedCallsWithTheSameListReuseTheCachedEntries() {
        val cache = ChatTurnCache()
        val first = cache.entries(conversation)
        assertSame(first, cache.entries(conversation))
    }

    @Test
    fun sessionImagesIncrementalMatchesFullScanForEveryListShape() {
        val image = Part(id = "img", type = "file", mime = "image/png", url = "data:image/png;base64,AAAA")
        val toolWithImage = Part(
            id = "tool",
            type = "tool",
            state = ToolState(attachments = listOf(image.copy(id = "attached"))),
        )
        val withImages = conversation.mapIndexed { index, message ->
            when (index) {
                0 -> message.copy(parts = message.parts + image)
                4 -> message.copy(parts = message.parts + toolWithImage)
                else -> message
            }
        }
        val streamed = withImages.toMutableList().also { list ->
            val last = list.last()
            list[list.lastIndex] = last.copy(parts = listOf(last.parts.first().copy(text = "tail")))
        }
        val older = listOf(message("u0", "user", parts = listOf(image.copy(id = "older_image", url = "data:image/png;base64,BBBB"))))
        val cache = SessionImagesCache()
        assertEquals(sessionImages(withImages), cache.images(withImages))
        assertEquals(sessionImages(streamed), cache.images(streamed))
        assertEquals(sessionImages(streamed.filterNot { it.info.id == "a3" }), cache.images(streamed.filterNot { it.info.id == "a3" }))
        assertEquals(sessionImages(older + withImages), cache.images(older + withImages))
        assertEquals(sessionImages(withImages.drop(3)), cache.images(withImages.drop(3)))
    }

    @Test
    fun sessionImagesKeepDedupingAcrossTheIncrementalBoundary() {
        val same = Part(id = "img", type = "file", mime = "image/png", url = "data:image/png;base64,SAME")
        val first = listOf(message("u1", "user", parts = listOf(same)))
        val next = first + message("u2", "user", parts = listOf(same.copy(id = "img2")))
        val cache = SessionImagesCache()
        assertEquals(1, cache.images(first).size)
        assertEquals(sessionImages(next), cache.images(next))
        assertEquals(1, cache.images(next).size)
    }
}
