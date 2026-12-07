package dev.opencode.mobile.ui.common

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaneStateTest {

    private fun pane(default: Float = 320f, min: Float = 240f, max: Float = 600f) =
        PaneState(null, "test.pane", default.dp, min.dp, max.dp, defaultVisible = true)

    @Test
    fun dragClampsToMinAndMax() {
        val state = pane()
        state.startDrag()
        state.drag(-40f) // 280 → still inside
        assertEquals(280f, state.size.value, 0.01f)
        state.drag(-60f) // 220 → clamp to 240
        assertEquals(240f, state.size.value, 0.01f)
        state.startDrag()
        state.drag(600f) // clamp to 600
        assertEquals(600f, state.size.value, 0.01f)
        assertTrue(state.visible)
    }

    @Test
    fun draggingWellBelowMinHidesAndKeepsTheOldSize() {
        val state = pane()
        state.startDrag()
        state.drag(-250f) // raw 70 < half of 240
        assertFalse(state.visible)
        assertEquals(320f, state.size.value, 0.01f)
    }

    @Test
    fun draggingOutFromHiddenShowsThePane() {
        val state = pane()
        state.show(false)
        state.startDrag()
        state.drag(200f)
        assertTrue(state.visible)
        assertEquals(240f, state.size.value, 0.01f)
    }

    @Test
    fun resetRestoresDefaultAndVisibility() {
        val state = pane()
        state.show(false)
        state.drag(50f)
        state.reset()
        assertTrue(state.visible)
        assertEquals(320f, state.size.value, 0.01f)
    }

    @Test
    fun nudgeIsTheTalkBackResizePath() {
        val state = pane()
        state.nudge(24.dp)
        assertEquals(344f, state.size.value, 0.01f)
        state.nudge(-1000.dp)
        assertEquals(240f, state.size.value, 0.01f)
        assertTrue(state.visible)
    }

    @Test
    fun limitKeepsTheRestPaneMinimum() {
        val state = pane(max = 600f)
        state.startDrag()
        state.drag(500f, limit = 400.dp)
        assertEquals(400f, state.size.value, 0.01f)
    }

    @Test
    fun toggleFlipsVisibility() {
        val state = pane()
        state.toggle()
        assertFalse(state.visible)
        state.toggle()
        assertTrue(state.visible)
    }
}
