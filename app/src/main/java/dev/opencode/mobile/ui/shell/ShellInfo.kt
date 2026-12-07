package dev.opencode.mobile.ui.shell

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import dev.opencode.mobile.ui.theme.OcBreakpoints
import dev.opencode.mobile.ui.theme.OcSize

/** Width class of the app shell. */
enum class ShellSize {
    /** Phones (< 720 dp): bottom navigation, one screen at a time. */
    COMPACT,

    /** Tablets and landscape phones (720–1199 dp): side rail, wide two-pane screens. */
    MEDIUM,

    /** Large tablets / desktop-window mode (≥ 1200 dp): adds the device-screen column. */
    EXPANDED,
}

/**
 * Everything the shell derives from the window size. Pure and cheap so it can be unit-tested and
 * read from any composable through [LocalShellInfo]. Keep the thresholds in [OcBreakpoints].
 */
@Immutable
data class ShellInfo(val widthDp: Int, val heightDp: Int) {
    val size: ShellSize = when {
        widthDp >= OcBreakpoints.EXPANDED -> ShellSize.EXPANDED
        widthDp >= OcBreakpoints.WIDE -> ShellSize.MEDIUM
        else -> ShellSize.COMPACT
    }

    /** True when the tabs are a side rail and detail screens open beside lists. */
    val wide: Boolean get() = size != ShellSize.COMPACT

    /** Rail items get labels on tall-enough windows; short landscape phones stay icon-only. */
    val railLabels: Boolean get() = heightDp >= OcBreakpoints.RAIL_LABELS

    /** Code shows the live device-screen column at this width. */
    val showDeviceColumn: Boolean get() = widthDp >= OcBreakpoints.DEVICE_COLUMN

    /** The Code bottom panel may start open on roomy windows. */
    val roomy: Boolean get() = heightDp >= OcBreakpoints.ROOMY

    /** Default width of a wide list pane (Sessions, Files): 40 % of the width minus the rail. */
    val listPaneDefault: Dp
        get() = ((widthDp.dp - OcSize.rail) * 0.4f).coerceIn(300.dp, 420.dp)

    /** The assistant's reading measure on wide screens. */
    val chatMeasure: Dp get() = OcSize.chatMeasure
}

fun shellInfoFor(widthDp: Int, heightDp: Int): ShellInfo = ShellInfo(widthDp, heightDp)

/** The current shell configuration; provided by [ShellProvider] (and re-provided by [AppShell]). */
val LocalShellInfo = staticCompositionLocalOf { ShellInfo(390, 844) }

/**
 * Measures the real window content and provides its [ShellInfo]. Uses the layout constraints
 * rather than [android.content.res.Configuration] so split-screen/multi-window resizes and
 * `DeviceConfigurationOverride.ForcedSize` in tests are reflected immediately.
 */
@Composable
fun ShellProvider(modifier: Modifier = Modifier, content: @Composable (ShellInfo) -> Unit) {
    BoxWithConstraints(modifier) {
        val info = remember(maxWidth, maxHeight) {
            shellInfoFor(maxWidth.value.roundToInt(), maxHeight.value.roundToInt())
        }
        CompositionLocalProvider(LocalShellInfo provides info) { content(info) }
    }
}
