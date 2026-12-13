package dev.opencode.mobile.ui.editor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Code chat dock's default visibility rule: the editor keeps 360 dp beside it. */
class CodeChatDockTest {

    private fun fits(width: Float, rail: Float = 83f) =
        chatDockFits(widthDp = width, railDp = rail, treeDp = 240f, dockDp = 380f, editorMinDp = 360f)

    @Test
    fun testStartsHiddenWhenTheEditorWouldDropBelowTheMinimum() {
        // 1000 dp is the narrowest side-column window (rail + tree + dock leave only 297 dp).
        assertFalse(fits(1000f))
        assertFalse(fits(1042f))
    }

    @Test
    fun testStartsOpenOneDpAfterTheEditorKeepsItsMinimum() {
        // 1063 - 83 - 240 - 380 = 360 exactly.
        assertTrue(fits(1063f))
        assertTrue(fits(1280f))
    }

    @Test
    fun testPushedEditorRouteHasNoRail() {
        // The wide editor route draws Code full-width on a tablet, so 1000 dp just fits there.
        assertTrue(fits(1000f, rail = 0f))
        assertFalse(fits(900f, rail = 0f))
    }

    @Test
    fun testPhoneWidthsNeverShowTheDock() {
        assertFalse(fits(390f, rail = 0f))
        assertFalse(fits(719f, rail = 0f))
    }
}
