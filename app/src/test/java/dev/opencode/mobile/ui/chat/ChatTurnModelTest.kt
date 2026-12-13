package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.Cache
import dev.opencode.mobile.data.model.Message
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.MessageTime
import dev.opencode.mobile.data.model.Part
import dev.opencode.mobile.data.model.Tokens
import dev.opencode.mobile.data.model.ToolState
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTurnModelTest {

    private fun message(
        id: String,
        role: String,
        created: Long,
        agent: String? = null,
        provider: String? = null,
        model: String? = null,
        tokens: Tokens? = null,
        cost: Double? = null,
        parts: List<Part> = emptyList(),
    ) = MessageData(
        info = Message(
            id = id,
            role = role,
            time = MessageTime(created = created),
            agent = agent,
            providerID = provider,
            modelID = model,
            tokens = tokens,
            cost = cost,
        ),
        parts = parts,
    )

    private fun text(messageId: String, text: String) =
        Part(id = "$messageId:text", messageID = messageId, type = "text", text = text)

    private fun tool(messageId: String, callId: String, name: String, status: String, path: String? = null) = Part(
        id = callId,
        messageID = messageId,
        type = "tool",
        callID = callId,
        tool = name,
        state = ToolState(
            status = status,
            input = path?.let { buildJsonObject { put("filePath", it) } },
        ),
    )

    @Test
    fun `a user message and every assistant step become one turn`() {
        val messages = listOf(
            message("u1", "user", 1),
            message("a1", "assistant", 2),
            message("a2", "assistant", 3),
            message("a3", "assistant", 4),
            message("u2", "user", 5),
            message("a4", "assistant", 6),
        )

        val entries = groupChatTurns(messages)

        assertEquals(4, entries.size)
        assertEquals("user:u1", entries[0].key)
        assertEquals("turn:a1", entries[1].key)
        assertEquals(3, (entries[1] as ChatEntry.Turn).steps.size)
        assertEquals("user:u2", entries[2].key)
        assertEquals("turn:a4", entries[3].key)
    }

    @Test
    fun `consecutive assistant steps from opencode 2x group under one byline`() {
        val steps = (1..6).map { index ->
            message("step-$index", "assistant", index.toLong(), agent = "build", provider = "p", model = "m")
        }

        val entries = groupChatTurns(steps)

        assertEquals(1, entries.size)
        assertEquals(6, (entries.single() as ChatEntry.Turn).steps.size)
    }

    @Test
    fun `opencode 2x idle turn markers do not become blank bubbles or split a turn`() {
        val messages = listOf(
            message("u1", "user", 1, parts = listOf(text("u1", "hi"))),
            message("a1", "assistant", 2, parts = listOf(text("a1", "one"))),
            message("a2", "assistant", 3, parts = listOf(text("a2", "two"))),
            message("idle-1", "idle", 4),
            message("u2", "user", 5, parts = listOf(text("u2", "again"))),
        )

        val entries = groupChatTurns(messages)

        assertEquals(3, entries.size)
        assertEquals("turn:a1", entries[1].key)
        assertEquals(2, (entries[1] as ChatEntry.Turn).steps.size)
        assertEquals("user:u2", entries[2].key)
    }

    @Test
    fun `a turn with no user message still renders`() {
        val entries = groupChatTurns(listOf(message("a1", "assistant", 1)))
        assertEquals(1, entries.size)
        assertTrue(entries.single() is ChatEntry.Turn)
    }

    @Test
    fun `byline comes from the first step that knows the agent and model`() {
        val turn = ChatEntry.Turn(
            listOf(
                message("a1", "assistant", 1),
                message("a2", "assistant", 2, agent = "build", provider = "opencode-go", model = "deepseek-v4-flash"),
            ),
        )

        assertEquals("build", turnAgent(turn))
        assertEquals("deepseek-v4-flash", turnModel(turn)?.modelID)
    }

    @Test
    fun `usage sums steps but context is the last step's window`() {
        val turn = ChatEntry.Turn(
            listOf(
                message(
                    "a1", "assistant", 1, provider = "p", model = "m",
                    tokens = Tokens(input = 1_000, output = 100, cache = Cache(read = 200)),
                    cost = 0.001,
                ),
                message(
                    "a2", "assistant", 2, provider = "p", model = "m",
                    tokens = Tokens(input = 400, output = 50, reasoning = 10, cache = Cache(read = 9_000)),
                    cost = 0.0021,
                ),
            ),
        )

        val usage = turnUsage(turn) { _, _ -> 40_000 }

        assertEquals(1_400, usage.input)
        assertEquals(150, usage.output)
        assertEquals(10, usage.reasoning)
        assertEquals(9_200, usage.cacheRead)
        assertEquals(9_460, usage.contextTokens)
        assertEquals(24, usage.contextPercent)
        assertEquals("in 1,400 · out 150 · ctx 24% · $0.0031", formatUsage(usage))
    }

    @Test
    fun `usage line is omitted when a turn has no tokens or cost`() {
        val turn = ChatEntry.Turn(listOf(message("a1", "assistant", 1)))
        assertNull(formatUsage(turnUsage(turn)))
    }

    @Test
    fun `stats count tool calls, running and failed states, and distinct edited files`() {
        val turn = ChatEntry.Turn(
            listOf(
                message(
                    "a1", "assistant", 1,
                    parts = listOf(
                        tool("a1", "c1", "read", "completed", "/repo/README.md"),
                        tool("a1", "c2", "edit", "running", "/repo/src/One.kt"),
                        text("a1", "Working on it."),
                    ),
                ),
                message(
                    "a2", "assistant", 2,
                    parts = listOf(
                        tool("a2", "c3", "edit", "completed", "/repo/src/One.kt"),
                        tool("a2", "c4", "write", "error", "/repo/src/Two.kt"),
                        Part(id = "a2:reason", messageID = "a2", type = "reasoning", text = "Let me check."),
                    ),
                ),
            ),
        )

        val stats = turnStats(turn)

        assertEquals(2, stats.steps)
        assertEquals(4, stats.toolCalls)
        assertTrue(stats.running)
        assertTrue(stats.failed)
        assertTrue(stats.hasReasoning)
        assertEquals(2, stats.filesChanged)
    }

    @Test
    fun `a message level error marks the turn failed even without a failed tool`() {
        val info = Message(
            id = "a1",
            role = "assistant",
            time = MessageTime(created = 1),
            error = buildJsonObject { put("message", "boom") },
        )
        val stats = turnStats(ChatEntry.Turn(listOf(MessageData(info = info))))
        assertTrue(stats.failed)
    }

    @Test
    fun `turn blocks keep stream order and collapse each activity run`() {
        val turn = ChatEntry.Turn(
            listOf(
                message(
                    "a1", "assistant", 1,
                    parts = listOf(
                        text("a1", "First"),
                        tool("a1", "c1", "read", "completed"),
                        Part(id = "a1:reason", messageID = "a1", type = "reasoning", text = "hmm"),
                        text("a1", "Second"),
                        tool("a1", "c2", "edit", "error", path = "a.kt"),
                    ),
                ),
            ),
        )

        val blocks = turnBlocks(turn)

        assertEquals(4, blocks.size)
        assertEquals("First", (blocks[0] as TurnBlock.Content).part.text)
        assertEquals(listOf("tool", "reasoning"), (blocks[1] as TurnBlock.Activity).parts.map { it.type })
        assertEquals("Second", (blocks[2] as TurnBlock.Content).part.text)
        assertEquals(listOf("tool"), (blocks[3] as TurnBlock.Activity).parts.map { it.type })
        assertEquals("First\nSecond", turnText(turn))
        val last = activityStats((blocks[3] as TurnBlock.Activity).parts)
        assertEquals(1, last.toolCalls)
        assertEquals(1, last.filesChanged)
        assertTrue(last.failed)
    }

    @Test
    fun `blank text does not split an activity run`() {
        val turn = ChatEntry.Turn(
            listOf(
                message(
                    "a1", "assistant", 1,
                    parts = listOf(
                        tool("a1", "c1", "read", "completed"),
                        text("a1", " "),
                        Part(id = "a1:reason", messageID = "a1", type = "reasoning", text = "hmm"),
                    ),
                ),
            ),
        )

        val blocks = turnBlocks(turn)

        assertEquals(1, blocks.size)
        assertEquals(listOf("tool", "reasoning"), (blocks[0] as TurnBlock.Activity).parts.map { it.type })
    }

    @Test
    fun `events with another session id are rejected`() {
        assertTrue(belongsToSession(null, "ses_1"))
        assertTrue(belongsToSession("", "ses_1"))
        assertTrue(belongsToSession("ses_1", "ses_1"))
        assertFalse(belongsToSession("ses_2", "ses_1"))
    }

    @Test
    fun `tail signature only moves for the newest message and streamed text`() {
        val older = listOf(
            message("u1", "user", 1, parts = listOf(text("u1", "hi"))),
            message("a1", "assistant", 2, parts = listOf(text("a1", "Hello"))),
        )
        val longer = older + message("a2", "assistant", 3, parts = listOf(text("a2", "x".repeat(130))))

        assertEquals(tailSignature(older), tailSignature(older))
        assertEquals("a2", tailSignature(longer).lastId)
        assertTrue(tailSignature(longer).streamedBucket > tailSignature(older).streamedBucket)
        // Loading an older page changes neither the last id nor its length.
        assertEquals(tailSignature(older), tailSignature(listOf(message("u0", "user", 0)) + older))
    }
}
