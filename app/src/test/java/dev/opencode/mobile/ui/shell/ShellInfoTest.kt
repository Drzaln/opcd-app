package dev.opencode.mobile.ui.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellInfoTest {

    @Test
    fun phoneIsCompactWithBottomBar() {
        val info = shellInfoFor(390, 844)
        assertEquals(ShellSize.COMPACT, info.size)
        assertFalse(info.wide)
        assertFalse(info.showDeviceColumn)
        assertTrue(info.railLabels)
        assertEquals(300f, info.listPaneDefault.value, 0.01f)
    }

    @Test
    fun sevenInchTabletUsesRailAndWidePanes() {
        val info = shellInfoFor(960, 600)
        assertEquals(ShellSize.MEDIUM, info.size)
        assertTrue(info.wide)
        assertTrue(info.railLabels)
        assertFalse(info.roomy)
        assertFalse(info.showDeviceColumn)
        assertEquals(351.2f, info.listPaneDefault.value, 0.01f)
    }

    @Test
    fun tenInchTabletIsMediumAndRoomy() {
        val info = shellInfoFor(1280, 800)
        assertEquals(ShellSize.EXPANDED, info.size)
        assertTrue(info.wide)
        assertTrue(info.roomy)
        assertTrue(info.showDeviceColumn)
        assertEquals(420f, info.listPaneDefault.value, 0.01f)
    }

    @Test
    fun eightHundredDpIsMedium() {
        val info = shellInfoFor(800, 600)
        assertEquals(ShellSize.MEDIUM, info.size)
        assertTrue(info.wide)
        assertFalse(info.showDeviceColumn)
        assertEquals(300f, info.listPaneDefault.value, 0.01f)
    }

    @Test
    fun listPaneWidthIsClampedToMinAndMax() {
        assertEquals(300f, shellInfoFor(400, 800).listPaneDefault.value, 0.01f)
        assertEquals(420f, shellInfoFor(1400, 900).listPaneDefault.value, 0.01f)
        // Never below the 300 dp minimum even on a narrow window.
        assertTrue(shellInfoFor(320, 800).listPaneDefault.value >= 300f)
    }

    @Test
    fun breakpointBoundaries() {
        assertFalse(shellInfoFor(719, 800).wide)
        assertTrue(shellInfoFor(720, 800).wide)
        assertEquals(ShellSize.MEDIUM, shellInfoFor(1199, 800).size)
        assertEquals(ShellSize.EXPANDED, shellInfoFor(1200, 800).size)
        // Short landscape phones keep icon-only rails.
        assertFalse(shellInfoFor(900, 479).railLabels)
        assertTrue(shellInfoFor(900, 480).railLabels)
        // The device column starts at 1000 dp, independent of the expanded class.
        assertTrue(shellInfoFor(1000, 700).showDeviceColumn)
        assertFalse(shellInfoFor(999, 700).showDeviceColumn)
    }

    @Test
    fun chatMeasureIsThePrototypeValue() {
        assertEquals(720f, shellInfoFor(1280, 800).chatMeasure.value, 0.01f)
    }

    @Test
    fun defaultShellInfoMatchesAPhone() {
        assertEquals(ShellSize.COMPACT, ShellInfo(390, 844).size)
    }
}
