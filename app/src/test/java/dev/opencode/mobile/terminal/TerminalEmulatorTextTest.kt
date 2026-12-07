package dev.opencode.mobile.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Scrollback/selection text helpers used by the native renderer's copy + Ask agent actions. */
class TerminalEmulatorTextTest {

    @Test
    fun ansiSequencesDoNotLeakIntoCopiedText() {
        val emulator = TerminalEmulator(cols = 20, rows = 4)
        emulator.write("\u001b[31mred\u001b[0m plain")
        val text = emulator.snapshotText()
        assertTrue(text.contains("red plain"))
        assertFalse(text.contains("[31m"))
        assertFalse(text.contains("\u001b"))
    }

    @Test
    fun snapshotIncludesScrollbackAndTheVisibleWindow() {
        val emulator = TerminalEmulator(cols = 20, rows = 4)
        for (i in 0 until 12) emulator.write("line$i\r\n")
        val all = emulator.snapshotText()
        assertTrue("scrollback keeps the first line", all.contains("line0"))
        assertTrue(all.contains("line11"))
        assertTrue("scrollback grew", emulator.totalLines() > emulator.rows)

        val visible = emulator.linesText(emulator.totalLines() - emulator.rows, emulator.rows)
        assertTrue(visible.contains("line11"))
        assertFalse("visible copy is only the window", visible.contains("line0\n"))
    }

    @Test
    fun linesTextClampsOutOfRangeRequests() {
        val emulator = TerminalEmulator(cols = 10, rows = 3)
        emulator.write("hi")
        assertEquals("hi", emulator.linesText(0, 10).trimEnd())
        assertEquals("", emulator.linesText(999, 5).trimEnd())
    }

    @Test
    fun resizeKeepsTextOnScreen() {
        val emulator = TerminalEmulator(cols = 20, rows = 4)
        emulator.write("prompt$\r\nok")
        emulator.resize(12, 6)
        val text = emulator.snapshotText()
        assertTrue(text.contains("prompt$"))
        assertTrue(text.contains("ok"))
    }
}
