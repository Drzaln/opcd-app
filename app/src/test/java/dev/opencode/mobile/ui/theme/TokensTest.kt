package dev.opencode.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Verifies the palette against the redesign's accessibility contract: 4.5:1 for text, 3:1 for
 * control boundaries and focus rings. Both palettes are checked so a light-mode tweak cannot
 * silently regress.
 */
class TokensTest {

    private fun channel(c: Float): Double {
        val v = c.toDouble()
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Double =
        0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun assertText(colors: OcColors, name: String, fg: Color, bg: Color) {
        val ratio = contrast(fg, bg)
        assertTrue("$name contrast ${"%.2f".format(ratio)} < 4.5", ratio >= 4.5)
    }

    private fun assertControl(colors: OcColors, name: String, fg: Color, bg: Color) {
        val ratio = contrast(fg, bg)
        assertTrue("$name contrast ${"%.2f".format(ratio)} < 3.0", ratio >= 3.0)
    }

    @Test
    fun textMeetsAaInBothThemes() {
        for ((label, c) in listOf("dark" to DarkOcColors, "light" to LightOcColors)) {
            for (bg in listOf(c.bg, c.surface, c.popup)) {
                assertText(c, "$label textPrimary", c.textPrimary, bg)
                assertText(c, "$label textBody", c.textBody, bg)
                assertText(c, "$label textSecondary", c.textSecondary, bg)
                assertText(c, "$label faint", c.faint, bg)
                assertText(c, "$label link", c.link, bg)
            }
            assertText(c, "$label faint on surfaceVariant", c.faint, c.surfaceVariant)
            assertText(c, "$label textPrimary on accentsoft", c.textPrimary, c.accentSoft)
            assertText(c, "$label textBody on accentsoft", c.textBody, c.accentSoft)
            assertText(c, "$label textSecondary on accentsoft", c.textSecondary, c.accentSoft)
            assertText(c, "$label faint on accentsoft", c.faint, c.accentSoft)
            assertText(c, "$label link on accentsoft", c.link, c.accentSoft)
            assertText(c, "$label warning on accentsoft", c.warning, c.accentSoft)
            assertText(c, "$label lineNumbers", c.lineNumber, c.bg)
            assertText(c, "$label error text", c.errorText, c.errorBg)
            assertText(c, "$label green on greenBg", c.green, c.greenBg)
            assertText(c, "$label red on redBg", c.red, c.redBg)
            assertText(c, "$label warning on surface", c.warning, c.surface)
            assertText(c, "$label warning on surfaceVariant", c.warning, c.surfaceVariant)
            assertText(c, "$label purple", c.purple, c.bg)
            // Filled accent buttons use an explicit label colour, not Material's onPrimary default.
            assertText(c, "$label onAccent", c.onAccent, c.accent)
        }
    }

    @Test
    fun boundariesMeetThreeToOne() {
        for ((label, c) in listOf("dark" to DarkOcColors, "light" to LightOcColors)) {
            assertControl(c, "$label control/bg", c.control, c.bg)
            assertControl(c, "$label control/surface", c.control, c.surface)
            assertControl(c, "$label focus/bg", c.focusRing, c.bg)
            assertControl(c, "$label focus/surface", c.focusRing, c.surface)
        }
    }

    @Test
    fun spacingFollowsFourDpRhythm() {
        val scale = listOf(OcSpace.xs, OcSpace.sm, OcSpace.md, OcSpace.lg, OcSpace.xl, OcSpace.xxl, OcSpace.screen, OcSpace.list)
        for (value in scale) {
            assertTrue("$value is not a multiple of 4 dp", value.value % 4f == 0f)
        }
        assertTrue("touch target must be at least 48 dp", OcSize.touch.value >= 48f)
        assertTrue(OcSize.railItem.value >= OcSize.touch.value)
    }

    @Test
    fun breakpointsAreOrdered() {
        assertTrue(OcBreakpoints.WIDE < OcBreakpoints.DEVICE_COLUMN)
        assertTrue(OcBreakpoints.DEVICE_COLUMN < OcBreakpoints.EXPANDED)
        assertTrue(OcBreakpoints.RAIL_LABELS < OcBreakpoints.ROOMY)
        assertTrue(OcSize.chatMeasure < OcSize.readableWidth)
    }

    @Test
    fun reducedMotionCollapsesDuration() {
        assertTrue(Motion.duration(Motion.MEDIUM, reduced = false) == Motion.MEDIUM)
        assertTrue(Motion.duration(Motion.MEDIUM, reduced = true) == 0)
    }
}
