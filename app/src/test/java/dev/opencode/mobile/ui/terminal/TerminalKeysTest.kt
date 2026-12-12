package dev.opencode.mobile.ui.terminal

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalKeysTest {

    @Test fun printableKeysStayWithTheTextField() {
        assertNull(TerminalKeys.sequence(KeyEvent.KEYCODE_A, false, false, false, inputEmpty = true))
        assertNull(TerminalKeys.sequence(KeyEvent.KEYCODE_SPACE, false, false, false, inputEmpty = true))
    }

    @Test fun editingAndNavigationKeysGetTerminalSequences() {
        assertEquals("\t", TerminalKeys.sequence(KeyEvent.KEYCODE_TAB, false, false, false, true))
        assertEquals("\u001b[Z", TerminalKeys.sequence(KeyEvent.KEYCODE_TAB, false, false, true, true))
        assertEquals("\u001b", TerminalKeys.sequence(KeyEvent.KEYCODE_ESCAPE, false, false, false, true))
        assertEquals("\u001b[A", TerminalKeys.sequence(KeyEvent.KEYCODE_DPAD_UP, false, false, false, true))
        assertEquals("\u001b[3~", TerminalKeys.sequence(KeyEvent.KEYCODE_FORWARD_DEL, false, false, false, true))
        assertEquals("\u001b[5~", TerminalKeys.sequence(KeyEvent.KEYCODE_PAGE_UP, false, false, false, true))
        assertEquals("\r", TerminalKeys.sequence(KeyEvent.KEYCODE_ENTER, false, false, false, true))
    }

    @Test fun backspaceIsOnlySentByTheHandlerWhenTheFieldIsEmpty() {
        assertEquals("\u007f", TerminalKeys.sequence(KeyEvent.KEYCODE_DEL, false, false, false, inputEmpty = true))
        assertNull(TerminalKeys.sequence(KeyEvent.KEYCODE_DEL, false, false, false, inputEmpty = false))
    }

    @Test fun controlAndAltLettersBecomeTerminalBytes() {
        assertEquals("\u0003", TerminalKeys.sequence(KeyEvent.KEYCODE_C, true, false, false, true))
        assertEquals("\u0004", TerminalKeys.sequence(KeyEvent.KEYCODE_D, true, false, false, true))
        assertEquals("\u001a", TerminalKeys.sequence(KeyEvent.KEYCODE_Z, true, false, false, true))
        assertEquals("\u0000", TerminalKeys.sequence(KeyEvent.KEYCODE_SPACE, true, false, false, true))
        assertEquals("\u001bb", TerminalKeys.sequence(KeyEvent.KEYCODE_B, false, true, false, true))
    }

    @Test fun functionKeysUseXtermSequences() {
        assertEquals("\u001bOP", TerminalKeys.sequence(KeyEvent.KEYCODE_F1, false, false, false, true))
        assertEquals("\u001b[15~", TerminalKeys.sequence(KeyEvent.KEYCODE_F5, false, false, false, true))
        assertEquals("\u001b[24~", TerminalKeys.sequence(KeyEvent.KEYCODE_F12, false, false, false, true))
    }
}
