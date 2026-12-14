package dev.opencode.mobile.ui.file

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileViewerLayoutTest {

    @Test
    fun `a normal file sizes the column to its longest line`() {
        assertEquals(860f, codeContentWidthPx(charWidthPx = 8f, maxChars = 100, chromePx = 60f), 0.01f)
    }

    @Test
    fun `a minified file is capped below the Compose dimension limit`() {
        val width = codeContentWidthPx(charWidthPx = 21f, maxChars = 100_000, chromePx = 120f)

        assertTrue("width must stay representable in Constraints", width <= MAX_CODE_COLUMN_PX + 120f)
        assertTrue("width must still be usable", width > MAX_CODE_COLUMN_PX)
        assertTrue("a line that wide must wrap", codeColumnNeedsWrap(charWidthPx = 21f, maxChars = 100_000))
    }

    @Test
    fun `a normal file scrolls instead of wrapping`() {
        assertEquals(false, codeColumnNeedsWrap(charWidthPx = 8f, maxChars = 100))
    }

    @Test
    fun `a broken measurement cannot produce a NaN or negative width`() {
        assertEquals(60f, codeContentWidthPx(Float.NaN, maxChars = 10, chromePx = 60f), 0.01f)
        assertEquals(60f, codeContentWidthPx(charWidthPx = 8f, maxChars = -5, chromePx = 60f), 0.01f)
    }
}
