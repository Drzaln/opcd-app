package dev.opencode.mobile.data.cache

import dev.opencode.mobile.data.model.PartInput
import dev.opencode.mobile.data.model.SendMessageBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxLogicTest {

    @Test
    fun mergeKeepsOneCopyPerIdAndOrdersOldestFirst() {
        val saved = listOf(item("b", at = 200), item("a", at = 100))
        val current = listOf(item("c", at = 50), item("a", at = 100, text = "new text"))
        val merged = OutboxLogic.merge(saved, current)
        assertEquals(listOf("c", "a", "b"), merged.map { it.id })
        // A queued-while-loading copy wins over the disk copy of the same id.
        assertEquals("new text", merged.first { it.id == "a" }.text)
    }

    @Test
    fun pendingSkipsFailedItemsAndOtherServers() {
        val items = listOf(
            item("a", at = 100, server = "s1"),
            item("b", at = 200, server = "s1", error = "HTTP 400"),
            item("c", at = 50, server = "s2"),
            item("d", at = 300, server = "s1"),
        )
        assertEquals(listOf("a", "d"), OutboxLogic.pending(items, "s1").map { it.id })
        assertTrue(OutboxLogic.hasPending(items, "s1"))
        assertFalse(OutboxLogic.hasPending(items, "s3"))
        assertEquals(listOf("b"), OutboxLogic.failed(items).map { it.id })
    }

    @Test
    fun stateEditsKeepTheRestOfTheQueue() {
        val items = listOf(item("a", at = 1), item("b", at = 2))
        assertEquals("HTTP 500", OutboxLogic.withError(items, "a", "HTTP 500").first().error)
        assertEquals(listOf("b"), OutboxLogic.without(items, "a").map { it.id })
        assertNull(OutboxLogic.cleared(OutboxLogic.withError(items, "a", "no"), "a").first().error)
    }

    @Test
    fun refusedPromptHoldsBackOnlyItsOwnSession() {
        val items = listOf(
            item("a0", at = 50, server = "s1").copy(sessionId = "chat-a"),
            item("a1", at = 100, server = "s1").copy(sessionId = "chat-a"),
            item("a2", at = 200, server = "s1", error = "HTTP 400").copy(sessionId = "chat-a"),
            item("a3", at = 300, server = "s1").copy(sessionId = "chat-a"),
            item("b1", at = 150, server = "s1").copy(sessionId = "chat-b"),
            item("other", at = 10, server = "s2"),
        )
        assertEquals(listOf("a0", "a1", "b1"), OutboxLogic.sendable(items, "s1").map { it.id })
        assertEquals(
            listOf("a0", "a1", "b1", "a2", "a3"),
            OutboxLogic.ordered(items, "s1").map { it.id },
        )
    }

    @Test
    fun persistedQueueRoundTripsThroughDiskJson() {
        val queue = listOf(
            item("a", at = 100, text = "first", server = "server-1"),
            item("b", at = 200, text = "second", server = "server-1", error = "HTTP 400"),
        )
        val restored = OutboxLogic.decode(OutboxLogic.encode(queue))
        assertEquals(queue, restored)
        assertEquals("second", restored[1].text)
        assertEquals("HTTP 400", restored[1].error)
    }

    @Test
    fun brokenOrMissingDiskStateIsAnEmptyQueue() {
        assertEquals(emptyList<OutboxItem>(), OutboxLogic.decode(null))
        assertEquals(emptyList<OutboxItem>(), OutboxLogic.decode(""))
        assertEquals(emptyList<OutboxItem>(), OutboxLogic.decode("{not json"))
    }

    @Test
    fun unknownFieldsInAnOlderOrNewerItemAreIgnored() {
        val raw = """[{"id":"a","serverId":"s","sessionId":"x","text":"hi","createdAt":1,"future":true,
            "body":{"parts":[{"type":"text","text":"hi"}]}}]"""
        val restored = OutboxLogic.decode(raw)
        assertEquals(1, restored.size)
        assertEquals("hi", restored.first().text)
    }

    @Test
    fun summaryCountsWaitingAndFailedPrompts() {
        val now = 10_000_000L
        val items = listOf(
            item("a", at = now - 30_000, text = "queued"),
            item("b", at = now - 5 * 60_000, server = "s1", error = "HTTP 400", text = "refused"),
        )
        val summary = OutboxView.summarize(items, now)
        assertEquals(2, summary.rows.size)
        assertEquals(1, summary.waiting)
        assertEquals(1, summary.failed)
        assertEquals("1 waiting · 1 couldn't send", summary.title)
        assertEquals("5m ago", summary.rows.first().age)
        assertEquals("just now", summary.rows.last().age)
        assertEquals(OutboxRowStatus.FAILED, summary.rows.first().status)
    }

    @Test
    fun summaryEmptyStateAndTruncation() {
        assertTrue(OutboxView.summarize(emptyList()).isEmpty)
        assertNull(OutboxView.summarize(emptyList()).title)
        val long = OutboxView.summarize(listOf(item("a", at = 1, text = "x".repeat(200))), maxText = 10)
        assertEquals("xxxxxxxxxx…", long.rows.first().text)
    }

    @Test
    fun relativeNeverGoesNegative() {
        val now = 1_000_000L
        assertEquals("just now", OutboxView.relative(now - 1_000, now))
        assertEquals("2m ago", OutboxView.relative(now - 120_000, now))
        assertEquals("3h ago", OutboxView.relative(now - 3 * 3600_000, now))
        assertEquals("2d ago", OutboxView.relative(now - 2 * 24 * 3600_000, now))
        assertEquals("just now", OutboxView.relative(now + 60_000, now))
    }

    private fun item(
        id: String,
        at: Long,
        text: String = "prompt $id",
        server: String = "s1",
        error: String? = null,
    ) = OutboxItem(
        id = id,
        serverId = server,
        sessionId = "session",
        directory = "/tmp/project",
        body = SendMessageBody(parts = listOf(PartInput(type = "text", text = text))),
        text = text,
        createdAt = at,
        error = error,
    )
}
