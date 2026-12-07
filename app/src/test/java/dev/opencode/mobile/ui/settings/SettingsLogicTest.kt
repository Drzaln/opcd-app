package dev.opencode.mobile.ui.settings

import dev.opencode.mobile.data.model.UsageWindow
import dev.opencode.mobile.ui.theme.ThemeMode
import dev.opencode.mobile.ui.theme.themeModeFrom
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLogicTest {

    private val now = Instant.parse("2026-12-07T10:00:00Z")

    @Test
    fun versionLineShowsVersionCodeAndBuildType() {
        assertEquals("v0.1.65 (66) · release", SettingsLogic.versionLine("0.1.65", 66, debuggable = false))
        assertEquals("v0.1.65 (67) · debug", SettingsLogic.versionLine(" 0.1.65 ", 67, debuggable = true))
        assertEquals("unknown (0) · release", SettingsLogic.versionLine(null, 0, debuggable = false))
        assertEquals("unknown (3) · debug", SettingsLogic.versionLine("   ", 3, debuggable = true))
    }

    @Test
    fun storedThemeValuesMapToModes() {
        assertEquals(ThemeMode.SYSTEM, themeModeFrom(null))
        assertEquals(ThemeMode.SYSTEM, themeModeFrom("system"))
        assertEquals(ThemeMode.DARK, themeModeFrom("DARK"))
        assertEquals(ThemeMode.LIGHT, themeModeFrom("light"))
        assertEquals(ThemeMode.SYSTEM, themeModeFrom("garbage"))
    }

    @Test
    fun fontLabelRoundsToWholeSp() {
        assertEquals("13 sp", SettingsLogic.fontLabel(13.0f))
        assertEquals("14 sp", SettingsLogic.fontLabel(13.6f))
        assertEquals("10 sp", SettingsLogic.fontLabel(9.6f))
    }

    @Test
    fun usagePercentIsClampedForDrawing() {
        assertEquals(42, SettingsLogic.usagePercent(UsageWindow(percent = 42)))
        assertEquals(0, SettingsLogic.usagePercent(UsageWindow(percent = -10)))
        assertEquals(100, SettingsLogic.usagePercent(UsageWindow(percent = 140)))
    }

    @Test
    fun onlyUnusualWindowStatusesGetALabel() {
        assertNull(SettingsLogic.statusLabel(null))
        assertNull(SettingsLogic.statusLabel(""))
        assertNull(SettingsLogic.statusLabel("ok"))
        assertNull(SettingsLogic.statusLabel("ACTIVE"))
        assertNull(SettingsLogic.statusLabel("normal"))
        assertEquals("Warning", SettingsLogic.statusLabel("warning"))
        assertEquals("Exceeded", SettingsLogic.statusLabel("exceeded"))
        assertEquals("On Hold", SettingsLogic.statusLabel("on_hold"))
    }

    @Test
    fun resetLabelCountsDownAndRejectsBadTimestamps() {
        assertEquals("resets in 2h 5m", SettingsLogic.resetLabel("2026-12-07T12:05:00Z", now))
        assertEquals("resets in 30m", SettingsLogic.resetLabel("2026-12-07T10:30:00Z", now))
        assertEquals("resets in 1d 2h", SettingsLogic.resetLabel("2026-12-08T12:00:00Z", now))
        assertEquals("resets now", SettingsLogic.resetLabel("2026-12-07T09:00:00Z", now))
        assertNull(SettingsLogic.resetLabel(null, now))
        assertNull(SettingsLogic.resetLabel(" ", now))
        assertNull(SettingsLogic.resetLabel("not-a-time", now))
    }

    @Test
    fun updatedLabelIsShortAndNeverNegative() {
        assertEquals("just now", SettingsLogic.updatedLabel(now.toEpochMilli() - 20_000, now.toEpochMilli()))
        assertEquals("5m ago", SettingsLogic.updatedLabel(now.toEpochMilli() - 5 * 60_000, now.toEpochMilli()))
        assertEquals("3h ago", SettingsLogic.updatedLabel(now.toEpochMilli() - 3 * 3_600_000, now.toEpochMilli()))
        assertEquals("just now", SettingsLogic.updatedLabel(now.toEpochMilli() + 60_000, now.toEpochMilli()))
        assertNull(SettingsLogic.updatedLabel(null, now.toEpochMilli()))
    }

    @Test
    fun transportNeverIncludesCredentialsOrPath() {
        val https = SettingsLogic.transport("https://100.x.y.z:4096/")
        assertTrue(https!!.secure)
        assertEquals("100.x.y.z:4096", https.endpoint)

        val http = SettingsLogic.transport("http://mac.local:4096/sub/path")
        assertFalse(http!!.secure)
        assertEquals("mac.local:4096", http.endpoint)

        // A legacy address that somehow carries credentials must never show them.
        assertEquals("mac.local:4096", SettingsLogic.transport("http://me:secret@mac.local:4096")!!.endpoint)
        assertTrue(SettingsLogic.transport("HTTPS://mac.local:4096")!!.secure)

        assertNull(SettingsLogic.transport(null))
        assertNull(SettingsLogic.transport("  "))
    }
}
