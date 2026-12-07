package dev.opencode.mobile.ui.terminal

import androidx.compose.ui.graphics.Color
import dev.opencode.mobile.terminal.COLOR_DEFAULT
import dev.opencode.mobile.terminal.packRgb
import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalStyleTest {
    private val fg = Color(0xFFE6EDF3)

    @Test
    fun defaultColourFollowsTheThemeForeground() {
        assertEquals(fg, ansiColor(COLOR_DEFAULT, fg))
    }

    @Test
    fun mapsTheSixteenBaseColours() {
        for (index in 0..15) {
            assertEquals(Ansi16[index], ansiColor(index, fg))
        }
    }

    @Test
    fun mapsThe256ColourCube() {
        // 16 = cube (0,0,0); 196 = cube (5,0,0) -> pure red; 232 = the first grey.
        assertEquals(Color(0xFF000000.toInt()), ansiColor(16, fg))
        assertEquals(Color(0xFFFF0000.toInt()), ansiColor(196, fg))
        assertEquals(Color(0xFF080808.toInt()), ansiColor(232, fg))
    }

    @Test
    fun mapsTruecolor() {
        assertEquals(Color(0xFF123456.toInt()), ansiColor(packRgb(0x12, 0x34, 0x56), fg))
    }

    @Test
    fun ctrlLettersBecomeControlCodes() {
        assertEquals("\u0001", toCtrl("a"))
        assertEquals("\u001A", toCtrl("Z"))
        assertEquals("1-|", toCtrl("1-|"))
    }
}
