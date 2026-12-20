package dev.opencode.mobile.download

import org.junit.Assert.assertEquals
import org.junit.Test

class FileDownloadLogicTest {
    @Test
    fun percentHandlesKnownAndUnknownTotals() {
        assertEquals(0, FileDownloadLogic.percent(0, -1))
        assertEquals(0, FileDownloadLogic.percent(100, 0))
        assertEquals(50, FileDownloadLogic.percent(5, 10))
        assertEquals(100, FileDownloadLogic.percent(20, 10))
        assertEquals(0, FileDownloadLogic.percent(-5, 10))
    }

    @Test
    fun fractionIsClamped() {
        assertEquals(0f, FileDownloadLogic.fraction(5, -1), 0f)
        assertEquals(0.25f, FileDownloadLogic.fraction(5, 20), 0f)
        assertEquals(1f, FileDownloadLogic.fraction(50, 20), 0f)
    }

    @Test
    fun progressTextShowsPercentAndBytesOrJustBytes() {
        assertEquals("50% · 1.0 MB of 2.0 MB", FileDownloadLogic.progressText(1024L * 1024, 2L * 1024 * 1024))
        assertEquals("2 KB", FileDownloadLogic.progressText(2048, -1))
        assertEquals("Starting…", FileDownloadLogic.progressText(0, -1))
    }

    @Test
    fun fileNameAndKeyAreStable() {
        assertEquals("NihongoLoop-debug.apk", FileDownloadLogic.fileName("app/build/NihongoLoop-debug.apk"))
        assertEquals("file", FileDownloadLogic.fileName("/"))
        assertEquals("s|/tmp/app|a.apk", FileDownloadLogic.key("s", "/tmp/app", "a.apk"))
    }
}
