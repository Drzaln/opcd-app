package dev.opencode.mobile.ui.terminal

import android.view.KeyEvent

/**
 * Hardware keys for the native renderer. The renderer sends printable characters through the hidden
 * text field; everything that does not change text (arrows, Esc, Tab, Ctrl+C, function keys) needs an
 * explicit terminal sequence or a tablet keyboard would appear dead in `vim`/`tmux`/`htop`.
 */
internal object TerminalKeys {

    /**
     * The bytes to send for [keyCode], or null to let the hidden field handle the key as text.
     * [inputEmpty] only matters for Backspace: with text in the field the field's own deletion runs
     * and reports the removed character, so the sequence would be sent twice.
     */
    fun sequence(
        keyCode: Int,
        ctrl: Boolean,
        alt: Boolean,
        shift: Boolean,
        inputEmpty: Boolean,
    ): String? = when (keyCode) {
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "\r"
        KeyEvent.KEYCODE_TAB -> if (shift) "\u001b[Z" else "\t"
        KeyEvent.KEYCODE_ESCAPE -> "\u001b"
        KeyEvent.KEYCODE_DEL -> if (inputEmpty) "\u007f" else null
        KeyEvent.KEYCODE_FORWARD_DEL -> "\u001b[3~"
        KeyEvent.KEYCODE_DPAD_UP -> "\u001b[A"
        KeyEvent.KEYCODE_DPAD_DOWN -> "\u001b[B"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "\u001b[C"
        KeyEvent.KEYCODE_DPAD_LEFT -> "\u001b[D"
        KeyEvent.KEYCODE_MOVE_HOME -> "\u001b[H"
        KeyEvent.KEYCODE_MOVE_END -> "\u001b[F"
        KeyEvent.KEYCODE_PAGE_UP -> "\u001b[5~"
        KeyEvent.KEYCODE_PAGE_DOWN -> "\u001b[6~"
        KeyEvent.KEYCODE_INSERT -> "\u001b[2~"
        KeyEvent.KEYCODE_F1 -> "\u001bOP"
        KeyEvent.KEYCODE_F2 -> "\u001bOQ"
        KeyEvent.KEYCODE_F3 -> "\u001bOR"
        KeyEvent.KEYCODE_F4 -> "\u001bOS"
        KeyEvent.KEYCODE_F5 -> "\u001b[15~"
        KeyEvent.KEYCODE_F6 -> "\u001b[17~"
        KeyEvent.KEYCODE_F7 -> "\u001b[18~"
        KeyEvent.KEYCODE_F8 -> "\u001b[19~"
        KeyEvent.KEYCODE_F9 -> "\u001b[20~"
        KeyEvent.KEYCODE_F10 -> "\u001b[21~"
        KeyEvent.KEYCODE_F11 -> "\u001b[23~"
        KeyEvent.KEYCODE_F12 -> "\u001b[24~"
        KeyEvent.KEYCODE_SPACE -> if (ctrl) "\u0000" else null
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> when {
            ctrl && !alt -> (keyCode - KeyEvent.KEYCODE_A + 1).toChar().toString()
            alt && !ctrl -> "\u001b" + ('a' + (keyCode - KeyEvent.KEYCODE_A))
            else -> null
        }
        else -> null
    }
}
