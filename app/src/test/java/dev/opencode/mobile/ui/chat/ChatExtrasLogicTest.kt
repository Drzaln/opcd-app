package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.cache.OutboxItem
import dev.opencode.mobile.data.model.Message
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.SendMessageBody
import dev.opencode.mobile.data.model.Session
import dev.opencode.mobile.data.model.SessionRevert
import dev.opencode.mobile.data.model.SessionShare
import dev.opencode.mobile.data.model.SessionStatus
import dev.opencode.mobile.data.model.Todo
import dev.opencode.mobile.data.net.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test

class ChatExtrasLogicTest {
    @Test
    fun sessionBadgesCoverBusyRetrySharedAndReverted() {
        assertEquals(listOf("Working"), sessionBadges(null, SessionStatus(type = "busy")).map { it.label })
        assertEquals(listOf("Retrying"), sessionBadges(null, SessionStatus(type = "retry", attempt = 2)).map { it.label })
        assertTrue(sessionBadges(null, SessionStatus(type = "idle")).isEmpty())
        assertTrue(sessionBadges(null, null).isEmpty())

        val shared = Session(share = SessionShare(url = "https://opncd.ai/s/abc"))
        assertEquals(listOf("Shared"), sessionBadges(shared, SessionStatus(type = "idle")).map { it.label })

        val reverted = Session(revert = SessionRevert(messageID = "m1"))
        assertEquals(listOf("Reverted"), sessionBadges(reverted, null).map { it.label })

        assertEquals(
            listOf("Working", "Shared", "Reverted"),
            sessionBadges(
                Session(share = SessionShare("https://opncd.ai/s/abc"), revert = SessionRevert("m1")),
                SessionStatus(type = "busy"),
            ).map { it.label },
        )
        // A blank share URL is not a Shared session.
        assertEquals(listOf("Working"), sessionBadges(Session(share = SessionShare("")), SessionStatus(type = "busy")).map { it.label })
        // 1.18.31 reports a stale share after unshare; the local mask hides the chip.
        assertEquals(
            emptyList<String>(),
            sessionBadges(shared, SessionStatus(type = "idle"), sharedMasked = true).map { it.label },
        )
    }

    @Test
    fun shareLinksAreUnavailableOnOpencodeV2() {
        assertTrue(sharingSupported(Protocol.V1))
        assertFalse(sharingSupported(Protocol.V2))
    }

    @Test
    fun variantsAreOrderedByReasoningStrength() {
        assertEquals(listOf("low", "high", "max"), ReasoningVariants.ordered(listOf("max", "high", "low")))
        assertEquals(listOf("minimal", "medium", "xhigh"), ReasoningVariants.ordered(listOf("xhigh", "minimal", "medium", "medium")))
        assertEquals(listOf("low", "high", "max", "turbo"), ReasoningVariants.ordered(listOf("turbo", "max", "low", "high")))
    }

    @Test
    fun variantLabelsAndEffectiveSelection() {
        assertEquals("Low", ReasoningVariants.label("low"))
        assertEquals("Extra high", ReasoningVariants.label("xhigh"))
        assertEquals("Max", ReasoningVariants.label("max"))
        assertEquals("Turbo", ReasoningVariants.label("turbo"))
        assertEquals("high", ReasoningVariants.effective("high", listOf("low", "high")))
        assertNull(ReasoningVariants.effective("max", listOf("low", "high")))
        assertNull(ReasoningVariants.effective(null, listOf("low")))
    }

    @Test
    fun effectiveReasoningFollowsLastAssistantModel() {
        val model = ModelOption("p", "m", "P · M", variants = listOf("low", "high"))
        val messages = listOf(
            MessageData(Message(id = "u", role = "user", providerID = "p", modelID = "m", variant = "low")),
            MessageData(Message(id = "a", role = "assistant", providerID = "p", modelID = "m", variant = "high")),
        )
        assertEquals(model, effectiveModelOption(messages, listOf(model)))
        assertEquals("high", effectiveReasoningVariant(messages, model))
        assertNull(effectiveReasoningVariant(messages, model.copy(variants = listOf("low"))))
        assertNull(effectiveReasoningVariant(messages, null))
        assertNull(effectiveModelOption(messages, listOf(model.copy(modelId = "other"))))
    }

    @Test
    fun todoProgressUsesTheActiveItemThenTheNextPending() {
        val todos = listOf(
            Todo(id = "1", content = "Read", status = "completed"),
            Todo(id = "2", content = "Write", status = "in_progress"),
            Todo(id = "3", content = "Test", status = "pending"),
        )
        val progress = todoProgress(todos)
        assertEquals(1, progress.done)
        assertEquals(3, progress.total)
        assertEquals("Write", progress.next?.content)
        assertEquals(1f / 3f, progress.fraction, 0.0001f)

        val pending = todoProgress(todos.filterNot { it.status == "in_progress" })
        assertEquals("Test", pending.next?.content)
        assertEquals("In progress", todoStatusLabel("in_progress"))
        assertEquals("Pending", todoStatusLabel(""))
    }

    @Test
    fun outboxItemsSurviveTheOnDiskFormat() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val item = OutboxItem(
            id = "id",
            serverId = "server",
            sessionId = "session",
            directory = "/projects/app",
            body = SendMessageBody(parts = emptyList()),
            text = "hello",
            createdAt = 42,
            error = "HTTP 500",
        )
        val restored = json.decodeFromString<OutboxItem>(json.encodeToString(item))
        assertEquals(item.id, restored.id)
        assertEquals(item.text, restored.text)
        assertEquals(item.directory, restored.directory)
        assertEquals(item.error, restored.error)
        assertEquals(item.createdAt, restored.createdAt)
    }

    @Test
    fun outboxKeepsOldestFirstAndCountsFailures() {
        fun item(id: String, at: Long, error: String? = null) = OutboxItem(
            id = id,
            serverId = "s",
            sessionId = "session",
            body = SendMessageBody(),
            text = id,
            createdAt = at,
            error = error,
        )
        val items = listOf(item("third", 30), item("first", 10, "HTTP 500"), item("second", 20))
        assertEquals(listOf("first", "second", "third"), orderedOutbox(items).map { it.id })
        val summary = outboxSummary(items)
        assertEquals(2, summary.waiting)
        assertEquals(1, summary.failed)
        assertEquals(3, summary.total)
    }
}
