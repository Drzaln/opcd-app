package dev.opencode.mobile.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPromptTest {

    @Test
    fun editorSingleLineHeader() {
        val prompt = AgentPrompt.editor("src/Main.kt", 12, 12, "val x = 1", "kotlin")
        assertEquals("File: src/Main.kt (line 12)\n```kotlin\nval x = 1\n```", prompt)
    }

    @Test
    fun editorRangeHeader() {
        val prompt = AgentPrompt.editor("src/Main.kt", 3, 9, "a\nb", "kotlin")
        assertTrue(prompt.startsWith("File: src/Main.kt (lines 3-9)\n```kotlin\n"))
        assertTrue(prompt.endsWith("\n```"))
    }

    @Test
    fun terminalAndDiffAndLogcatHeaders() {
        assertTrue(AgentPrompt.terminal("$ ls").startsWith("Terminal output:\n```console\n"))
        assertTrue(AgentPrompt.diff("a.ts", "-x\n+y").startsWith("Changes in: a.ts\n```diff\n"))
        assertTrue(AgentPrompt.logcat("E/foo: bar").startsWith("Android logcat:\n```log\n"))
    }

    @Test
    fun capsLargeBodies() {
        val body = "x".repeat(AgentPrompt.MAX_CHARS * 2)
        val prompt = AgentPrompt.terminal(body)
        assertTrue(prompt.length <= AgentPrompt.MAX_CHARS)
        assertTrue(prompt.contains("(truncated)"))
        assertTrue(prompt.endsWith("\n```"))
    }

    @Test
    fun leavesSmallBodiesIntact() {
        val prompt = AgentPrompt.logcat("one\ntwo")
        assertTrue(prompt.contains("one\ntwo"))
        assertTrue(!prompt.contains("truncated"))
    }
}
