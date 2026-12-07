package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.Command
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatComposerLogicTest {

    private val commands = listOf(
        Command(name = "help", description = "Show help"),
        Command(name = "test", description = "Run tests"),
        Command(name = "init", description = "Create AGENTS.md"),
    )

    @Test
    fun `blank composer does nothing`() {
        assertEquals(ComposerSend.Empty, planSend("", attachmentCount = 0, commands = commands))
        assertEquals(ComposerSend.Empty, planSend("   \n ", attachmentCount = 0, commands = commands))
    }

    @Test
    fun `a known slash command keeps its arguments`() {
        val plan = planSend("/test --watch src", attachmentCount = 0, commands = commands)
        assertEquals(ComposerSend.Command("test", "--watch src"), plan)
    }

    @Test
    fun `an unknown slash command is sent as a prompt`() {
        val plan = planSend("/unknown thing", attachmentCount = 0, commands = commands)
        assertEquals(ComposerSend.Prompt("/unknown thing", canQueueOffline = true), plan)
    }

    @Test
    fun `a slash command with attachments is a normal prompt`() {
        val plan = planSend("/test", attachmentCount = 1, commands = commands)
        assertEquals(ComposerSend.Prompt("/test", canQueueOffline = false), plan)
    }

    @Test
    fun `attachment only send is a prompt that needs the server`() {
        val plan = planSend("", attachmentCount = 2, commands = commands)
        assertEquals(ComposerSend.Prompt("", canQueueOffline = false), plan)
    }

    @Test
    fun `the busy queue counter moves with the optimistic send and its rollback`() {
        assertEquals(1, queuedAfterSend(busy = true, queued = 0))
        assertEquals(3, queuedAfterSend(busy = true, queued = 2))
        assertEquals(4, queuedAfterSend(busy = false, queued = 4))
        assertEquals(1, queuedAfterFailedSend(busy = true, queued = 2))
        assertEquals(0, queuedAfterFailedSend(busy = true, queued = 0))
        assertEquals(4, queuedAfterFailedSend(busy = false, queued = 4))
    }

    @Test
    fun `an authoritative idle status clears a stale optimistic queue`() {
        assertEquals(0, queuedAfterStatus("idle", 2))
        assertEquals(2, queuedAfterStatus("busy", 2))
        assertEquals(2, queuedAfterStatus(null, 2))
    }

    @Test
    fun `command suggestions appear only while the command name is being typed`() {
        assertEquals("te", commandQuery("/te"))
        assertEquals("", commandQuery("/"))
        assertNull(commandQuery("/test now"))
        assertNull(commandQuery("hello"))
        assertNull(commandQuery("  /test"))

        assertEquals(listOf("test"), matchingCommands(commands, "te").map { it.name })
        assertEquals(listOf("help", "test", "init"), matchingCommands(commands, "").map { it.name })
        assertTrue(matchingCommands(commands, "zzz").isEmpty())
    }

    @Test
    fun `suggestions are capped at six`() {
        val many = (1..10).map { Command(name = "cmd$it") }
        assertEquals(6, matchingCommands(many, "cmd").size)
    }
}
