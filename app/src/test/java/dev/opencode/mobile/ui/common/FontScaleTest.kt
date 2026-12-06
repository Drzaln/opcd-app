package dev.opencode.mobile.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class FontScaleTest {
    @Test
    fun clampsToBounds() {
        assertEquals(10f, FontScale.clamp(8f))
        assertEquals(24f, FontScale.clamp(30f))
        assertEquals(16f, FontScale.clamp(16f))
    }

    @Test
    fun defaultsAreInsideBounds() {
        assertEquals(FontScale.DEFAULT_EDITOR, FontScale.clamp(FontScale.DEFAULT_EDITOR))
        assertEquals(FontScale.DEFAULT_TERMINAL, FontScale.clamp(FontScale.DEFAULT_TERMINAL))
    }
}
