package dev.opencode.mobile.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/** Shared motion tokens so animations feel consistent across screens. */
object Motion {
    const val FAST = 140
    const val MEDIUM = 240
    const val SLOW = 400

    fun medium() = tween<Float>(durationMillis = MEDIUM, easing = FastOutSlowInEasing)
    fun fast() = tween<Float>(durationMillis = FAST)

    /** Respects the accessibility "remove animations" setting: duration becomes 0. */
    fun duration(base: Int, reduced: Boolean): Int = if (reduced) 0 else base
}

/**
 * True when the system asks apps to reduce motion (Developer options / accessibility "Remove
 * animations" → `Settings.Global.ANIMATOR_DURATION_SCALE == 0`). The shell provides this; a
 * Settings toggle in .5.3 can override it later through [OpenCodeTheme].
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

@Composable
fun rememberSystemReducedMotion(): Boolean {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val key = Settings.Global.ANIMATOR_DURATION_SCALE
    fun scale(): Float = runCatching { Settings.Global.getFloat(resolver, key, 1f) }.getOrDefault(1f)
    var reduced by remember { mutableStateOf(readReduced(scale())) }
    DisposableEffect(resolver) {
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduced = readReduced(scale())
            }
        }
        runCatching { resolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer) }
        onDispose { runCatching { resolver.unregisterContentObserver(observer) } }
    }
    return reduced
}

private fun readReduced(scale: Float): Boolean = scale == 0f

/** A tween that follows [LocalReducedMotion]. Use in place of raw `tween(Motion.X)`. */
@Composable
fun motionSpec(baseMillis: Int): FiniteAnimationSpec<Float> =
    tween(durationMillis = Motion.duration(baseMillis, LocalReducedMotion.current), easing = FastOutSlowInEasing)
