package dev.opencode.mobile.ui.common

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Editor/terminal text size bounds (sp). Kept in one place for settings and pinch gestures. */
object FontScale {
    const val MIN = 10f
    const val MAX = 24f
    const val DEFAULT_EDITOR = 13f
    const val DEFAULT_TERMINAL = 12f

    fun clamp(value: Float): Float = value.coerceIn(MIN, MAX)
}

/**
 * Two-finger pinch on a surface that also owns single-finger gestures (WebView scroll, terminal
 * scroll/selection). Observes in the Initial pass and consumes only while a second pointer is down,
 * so taps/drags still reach the child. [onChange] receives an already-clamped font size.
 */
fun Modifier.pinchToZoom(
    value: () -> Float,
    onChange: (Float) -> Unit,
): Modifier = composed {
    val currentValue = rememberUpdatedState(value)
    val currentOnChange = rememberUpdatedState(onChange)
    pointerInput(Unit) {
        awaitEachGesture {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.size >= 2) {
                    val zoom = event.calculateZoom()
                    if (zoom != 1f) {
                        val current = currentValue.value()
                        val next = FontScale.clamp(current * zoom)
                        if (next != current) currentOnChange.value(next)
                        event.changes.forEach { it.consume() }
                    }
                }
                if (event.changes.none { it.pressed }) return@awaitEachGesture
            }
        }
    }
}
