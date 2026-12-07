package dev.opencode.mobile.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateLogicTest {

    @Test
    fun comparesNumericVersions() {
        assertTrue(UpdateLogic.isNewer("0.1.66", "0.1.65"))
        assertTrue(UpdateLogic.isNewer("v0.1.66", "0.1.65"))
        assertTrue(UpdateLogic.isNewer("0.2", "0.1.9"))
        assertTrue(UpdateLogic.isNewer("1.10.0", "1.9.9"))
        assertTrue(UpdateLogic.isNewer("1.0.0.1", "1.0.0"))
        assertFalse(UpdateLogic.isNewer("1.0", "1.0.0"))
        assertFalse(UpdateLogic.isNewer("v1.0.0", "1.0.0"))
        assertFalse(UpdateLogic.isNewer("0.1.65", "0.1.66"))
        assertFalse(UpdateLogic.isNewer("", "1.0"))
        assertFalse(UpdateLogic.isNewer("not-a-version", "1.0"))
    }

    @Test
    fun skipsAnAlreadyDismissedRelease() {
        assertEquals("0.2.0", UpdateLogic.availableVersion("v0.2.0", current = "0.1.9"))
        assertNull(UpdateLogic.availableVersion("0.2.0", current = "0.2.0"))
        assertNull(UpdateLogic.availableVersion("0.2.0", current = "0.3.0"))
        assertNull(UpdateLogic.availableVersion("0.2.0", current = "0.1.9", skipped = "v0.2.0"))
        assertNull(UpdateLogic.availableVersion(null, current = "0.1.9"))
        assertNull(UpdateLogic.availableVersion("  ", current = "0.1.9"))
    }

    @Test
    fun progressIsBoundedAndNeverDividesByZero() {
        assertEquals(0, UpdateLogic.progress(0, 0))
        assertEquals(0, UpdateLogic.progress(0, -1))
        assertEquals(50, UpdateLogic.progress(50, 100))
        assertEquals(100, UpdateLogic.progress(100, 100))
        assertEquals(100, UpdateLogic.progress(200, 100))
        assertEquals(0, UpdateLogic.progress(-5, 100))
    }

    @Test
    fun downloadMustLookLikeAnApk() {
        assertFalse(UpdateLogic.isPlausibleApkSize(0))
        assertFalse(UpdateLogic.isPlausibleApkSize(UpdateLogic.MIN_APK_BYTES - 1))
        assertTrue(UpdateLogic.isPlausibleApkSize(UpdateLogic.MIN_APK_BYTES))
        assertTrue(UpdateLogic.looksLikeApk("PK\u0003\u0004".toByteArray()))
        assertFalse(UpdateLogic.looksLikeApk("<!DOCTYPE html>".toByteArray()))
        assertFalse(UpdateLogic.looksLikeApk(ByteArray(0)))
    }

    @Test
    fun versionLabelsAndManualCheckCopy() {
        assertEquals("v0.2.0", UpdateLogic.versionLabel("v0.2.0"))
        assertEquals("v0.2.0", UpdateLogic.versionLabel("0.2.0"))
        assertEquals("v0.2.0 is available", UpdateLogic.manualCheckMessage(UpdateLogic.Check.Newer("0.2.0"), "0.1.9"))
        assertEquals(
            "You're on the latest version (v0.1.9)",
            UpdateLogic.manualCheckMessage(UpdateLogic.Check.Latest, "0.1.9"),
        )
        assertEquals(
            "Could not reach GitHub — check your connection",
            UpdateLogic.manualCheckMessage(UpdateLogic.Check.Failed("Could not reach GitHub — check your connection"), "0.1.9"),
        )
    }
}
