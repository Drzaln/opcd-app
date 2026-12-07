package dev.opencode.mobile.ui.theme

import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Design tokens from `docs/ui-ux-prototype.html`. Feature screens use these instead of raw
 * numbers so the whole app keeps a 4 dp rhythm, 48 dp touch targets and the same rhythm as the
 * prototype. Colours live in [OcColors] (`OcTheme.colors`).
 */
object OcSpace {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    /** Single-column screen gutter. */
    val screen = 16.dp
    /** Gutter inside scrollable lists (the prototype's 12 px). */
    val list = 12.dp
}

object OcSize {
    /** Minimum interactive target for every control (WCAG 2.2 / Material). */
    val touch = 48.dp
    /** App bar minimum; it may grow with dynamic type because text is never given a fixed height. */
    val appBar = 56.dp
    val rail = 82.dp
    val railItem = 66.dp
    /** Widest a single column of cards/forms gets on tablets. */
    val readableWidth = 760.dp
    /** Chat measure on tablets (the prototype caps assistant text at 720 px). */
    val chatMeasure = 720.dp
    val statusStrip = 30.dp
    val sheetHandleWidth = 32.dp
    val sheetHandleHeight = 4.dp
    val icon = 20.dp
    val iconSmall = 16.dp
}

object OcRadius {
    val control = 8.dp
    val card = 12.dp
    val sheet = 18.dp
    val composer = 18.dp
    val popup = 12.dp
    val navPill = 15.dp
    val focus = 10.dp
}

/** Window-width breakpoints, in dp. Keep these in one place: the shell and screens branch on them. */
object OcBreakpoints {
    /** ≥ 720 dp: side rail, two-pane Sessions/Files. */
    const val WIDE = 720

    /** ≥ 1200 dp: room for the device-screen column next to the IDE. */
    const val EXPANDED = 1200

    /** ≥ 1000 dp: the Code tab shows the device-screen column. */
    const val DEVICE_COLUMN = 1000

    /** ≥ 480 dp tall: rail items get labels (short landscape phones stay icon-only). */
    const val RAIL_LABELS = 480

    /** ≥ 720 dp tall: the Code bottom panel may start open. */
    const val ROOMY = 720
}

/**
 * Typography roles used by the shell and shared primitives. They all scale with the user's font
 * scale and carry an explicit line height, so nothing clips when dynamic type is 2.0×.
 */
object OcType {
    @Composable
    @ReadOnlyComposable
    fun screenTitle(): TextStyle = MaterialTheme.typography.titleLarge.copy(
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.sp,
        lineHeight = 28.sp,
    )

    @Composable
    @ReadOnlyComposable
    fun appBarTitle(): TextStyle = MaterialTheme.typography.titleMedium.copy(
        fontWeight = FontWeight.SemiBold,
        lineHeight = 22.sp,
    )

    @Composable
    @ReadOnlyComposable
    fun body(): TextStyle = MaterialTheme.typography.bodyMedium.copy(
        fontSize = 13.sp,
        lineHeight = 19.sp,
    )

    @Composable
    @ReadOnlyComposable
    fun meta(): TextStyle = MaterialTheme.typography.labelMedium.copy(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 16.sp,
    )

    @Composable
    @ReadOnlyComposable
    fun section(): TextStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        lineHeight = 16.sp,
    )

    @Composable
    @ReadOnlyComposable
    fun mono(): TextStyle = body().copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp)
}

/**
 * Expands the touch target to at least [OcSize.touch] without moving the visual content (the
 * modifier only raises minimum layout constraints; larger content keeps its size).
 */
fun Modifier.minTouchTarget(): Modifier = this.defaultMinSize(
    minWidth = OcSize.touch,
    minHeight = OcSize.touch,
)
