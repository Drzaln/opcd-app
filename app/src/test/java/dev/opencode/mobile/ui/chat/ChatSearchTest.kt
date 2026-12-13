package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.Message
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Part
import dev.opencode.mobile.data.model.ToolState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ChatSearchTest {
    private fun message(id: String, role: String, vararg parts: Part) =
        MessageData(
            info = Message(id = id, sessionID = "ses_1", role = role),
            parts = parts.toList(),
        )

    private fun text(id: String, value: String) = Part(id = id, type = "text", text = value)

    private fun reasoning(id: String, value: String) = Part(id = id, type = "reasoning", text = value)

    private fun tool(id: String, name: String, title: String = "", output: String = "", error: String = "") =
        Part(
            id = id,
            type = "tool",
            tool = name,
            state = ToolState(title = title, output = output, error = error, status = "completed"),
        )

    private fun file(id: String, name: String) = Part(id = id, type = "file", mime = "text/plain", filename = name)

    private fun assertMatch(hit: ChatSearchHit, expected: String) {
        val highlighted = hit.snippet.substring(hit.matchStart, hit.matchEnd)
        assertEquals(expected, highlighted.lowercase(Locale.ROOT))
        assertTrue(hit.matchStart >= 0 && hit.matchEnd <= hit.snippet.length)
    }

    @Test
    fun findsTextReasoningToolAndFileNameCaseInsensitively() {
        val messages = listOf(
            message("m1", "user", text("p1", "Please FIX the parser")),
            message(
                "m2", "assistant",
                text("p2", "Done"),
                reasoning("p3", "Checking the parser"),
                tool("p4", "bash", title = "Run parser tests", output = "error: parser exploded"),
                file("p5", "ParserNotes.md"),
            ),
        )
        val hits = searchChat(messages, "PARSER")
        assertEquals(
            listOf(
                ChatSearchKind.TEXT,
                ChatSearchKind.REASONING,
                ChatSearchKind.TOOL_TITLE,
                ChatSearchKind.TOOL_OUTPUT,
                ChatSearchKind.FILE,
            ),
            hits.map { it.kind },
        )
        assertEquals(listOf("m1", "m2", "m2", "m2", "m2"), hits.map { it.messageId })
        hits.forEach { assertMatch(it, "parser") }
    }

    @Test
    fun snippetCollapsesWhitespaceAndKeepsTheHighlightOffsets() {
        val output = "first line\n\nsecond   line\n\nneedle here\tand more"
        val messages = listOf(message("m1", "assistant", tool("p1", "bash", output = output)))
        val hit = searchChat(messages, "NEEDLE").single()
        assertEquals("first line second line needle here and more", hit.snippet)
        assertEquals("needle", hit.snippet.substring(hit.matchStart, hit.matchEnd))
        assertTrue(!hit.snippet.contains('\n'))
        assertTrue(!hit.snippet.contains("  "))
    }

    @Test
    fun longSourcesGetEllipsesOnBothCutEdges() {
        val output = "x".repeat(120) + " needle " + "y".repeat(120)
        val messages = listOf(message("m1", "assistant", tool("p1", "bash", output = output)))
        val hit = searchChat(messages, "needle").single()
        assertTrue(hit.snippet.startsWith("…"))
        assertTrue(hit.snippet.endsWith("…"))
        assertTrue(hit.matchStart >= 1)
        assertEquals("needle", hit.snippet.substring(hit.matchStart, hit.matchEnd))
    }

    @Test
    fun orderingFollowsMessagesThenParts() {
        val messages = listOf(
            message("m1", "user", text("p1", "match a")),
            message(
                "m2", "assistant",
                text("p2", "match b"),
                tool("p3", "bash", title = "match c", output = "match d"),
            ),
            message("m3", "user", text("p4", "match e")),
        )
        val hits = searchChat(messages, "match")
        assertEquals(listOf("m1", "m2", "m2", "m2", "m3"), hits.map { it.messageId })
        assertEquals(
            listOf(
                ChatSearchKind.TEXT,
                ChatSearchKind.TEXT,
                ChatSearchKind.TOOL_TITLE,
                ChatSearchKind.TOOL_OUTPUT,
                ChatSearchKind.TEXT,
            ),
            hits.map { it.kind },
        )
    }

    @Test
    fun capsHitsPerMessage() {
        val many = (1..12).joinToString(" ") { "hit" }
        val messages = listOf(message("m1", "assistant", text("p1", many)))
        val hits = searchChat(messages, "hit")
        assertEquals(CHAT_SEARCH_MAX_HITS_PER_MESSAGE, hits.size)
    }

    @Test
    fun capsTheTotalNumberOfHits() {
        val many = (1..8).joinToString(" ") { "hit" }
        val messages = listOf(
            message("m1", "user", text("p1", many)),
            message("m2", "user", text("p2", many)),
        )
        val hits = searchChat(messages, "hit", maxHits = 10)
        assertEquals(10, hits.size)
        assertEquals(8, hits.count { it.messageId == "m1" })
        assertEquals(2, hits.count { it.messageId == "m2" })
    }

    @Test
    fun blankQueriesAndMessagesWithoutAnIdAreIgnored() {
        val messages = listOf(
            message("", "user", text("p1", "needle")),
            message("m2", "user", text("p2", "no match here")),
        )
        assertTrue(searchChat(messages, "  ").isEmpty())
        assertTrue(searchChat(messages, "needle").isEmpty())
    }

    @Test
    fun hitsMapBackToTheirTurn() {
        val messages = listOf(
            message("m1", "user", text("p1", "needle in the question")),
            message("m2", "assistant", text("p2", "first step")),
            message("m3", "assistant", tool("p3", "bash", output = "needle in the output")),
        )
        val entries = groupChatTurns(messages)
        val hits = searchChat(messages, "needle")
        assertEquals(listOf(0, 1), hits.map { chatEntryIndexOfHit(entries, it) })
        val vanished = hits.first().copy(messageId = "m_missing")
        assertNull(chatEntryIndexOfHit(entries, vanished))
    }

    @Test
    fun labelsNameTheSourceKind() {
        val messages = listOf(
            message("m1", "user", text("p1", "needle")),
            message("m2", "assistant", reasoning("p2", "needle")),
            message("m3", "assistant", tool("p3", "bash", title = "needle", output = "needle")),
            message("m4", "user", file("p4", "needle.txt")),
        )
        val labels = searchChat(messages, "needle").map(::chatSearchLabel)
        assertEquals(listOf("You", "Thinking", "bash", "bash output", "File"), labels)
    }

    @Test
    fun toolErrorsAreSearchableAsOutput() {
        val messages = listOf(
            message("m1", "assistant", tool("p1", "bash", error = "ENOENT: missing file")),
        )
        val hit = searchChat(messages, "enoent").single()
        assertEquals(ChatSearchKind.TOOL_OUTPUT, hit.kind)
        assertMatch(hit, "enoent")
    }
}
