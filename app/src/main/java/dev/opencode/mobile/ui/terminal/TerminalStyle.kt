package dev.opencode.mobile.ui.terminal

import androidx.compose.ui.graphics.Color
import dev.opencode.mobile.terminal.COLOR_DEFAULT
import dev.opencode.mobile.terminal.TRUE_RGB_BASE

/**
 * The terminal pane stays dark in both app themes (the prototype's `.term-screen` does the same):
 * the 16 ANSI colours and the Nerd Font prompt glyphs were designed for a dark background, and a
 * light terminal would make every shell's default palette unreadable.
 */
internal object TerminalPalette {
    val background = Color(0xFF05070A)
    val foreground = Color(0xFFC9D1D9)
    val muted = Color(0xFF8B949E)
    val cursor = Color(0xFF58A6FF)
    val selection = Color(0x664A9EFF)
    val green = Color(0xFF3FB950)
    val orange = Color(0xFFD29922)
    val red = Color(0xFFF85149)
}

/** The 16 base ANSI colours, matching the xterm.js theme and the native canvas. */
internal val Ansi16 = arrayOf(
    Color(0xFF000000), Color(0xFFCD3131), Color(0xFF0DBC79), Color(0xFFE5E510),
    Color(0xFF2472C8), Color(0xFFBC3FBC), Color(0xFF11A8CD), Color(0xFFE5E5E5),
    Color(0xFF666666), Color(0xFFF14C4C), Color(0xFF23D18B), Color(0xFFF5F543),
    Color(0xFF3B8EEA), Color(0xFFD670D6), Color(0xFF29B8DB), Color(0xFFFFFFFF),
)

/** Maps an emulator colour index (default, ANSI 0–15, 256-colour cube, truecolor) to a [Color]. */
internal fun ansiColor(value: Int, default: Color): Color = when {
    value == COLOR_DEFAULT -> default
    value >= TRUE_RGB_BASE -> {
        val rgb = value - TRUE_RGB_BASE
        Color(0xFF000000L.toInt() or rgb)
    }
    value in 0..15 -> Ansi16[value]
    value in 16..231 -> {
        val i = value - 16
        val r = i / 36
        val g = (i % 36) / 6
        val b = i % 6
        fun c(v: Int) = if (v == 0) 0 else 55 + v * 40
        Color(0xFF000000L.toInt() or (c(r) shl 16) or (c(g) shl 8) or c(b))
    }
    value in 232..255 -> {
        val v = 8 + (value - 232) * 10
        Color(0xFF000000L.toInt() or (v shl 16) or (v shl 8) or v)
    }
    else -> default
}

/** Ctrl+letter for the "CTRL" key on the accessory row; non-letters pass through unchanged. */
internal fun toCtrl(text: String): String = buildString {
    for (c in text) {
        append(
            when (c) {
                in 'a'..'z' -> '\u0001' + (c - 'a')
                in 'A'..'Z' -> '\u0001' + (c - 'A')
                else -> c
            }
        )
    }
}
