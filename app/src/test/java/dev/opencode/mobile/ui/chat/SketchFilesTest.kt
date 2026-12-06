package dev.opencode.mobile.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SketchFilesTest {
    @Test
    fun namesAreUniquePerTimestamp() {
        assertTrue(SketchFiles.fileName(1L).endsWith(".png"))
        assertFalse(SketchFiles.fileName(1L) == SketchFiles.fileName(2L))
    }

    @Test
    fun staleAfterADay() {
        val now = 48L * 3600 * 1000
        assertTrue(SketchFiles.isStale(0, now))
        assertFalse(SketchFiles.isStale(now - 3600 * 1000, now))
    }

    @Test
    fun onlyRecognisesOurProviderPaths() {
        assertEquals("sketch-12.png", SketchFiles.nameFromPath("/sketch/sketch-12.png"))
        assertEquals(null, SketchFiles.nameFromPath("/update/app-release.apk"))
        assertEquals(null, SketchFiles.nameFromPath(null))
    }
}
