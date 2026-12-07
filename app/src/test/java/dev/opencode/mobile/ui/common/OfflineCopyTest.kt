package dev.opencode.mobile.ui.common

import dev.opencode.mobile.ConnectionState
import dev.opencode.mobile.ConnectionStatus
import dev.opencode.mobile.data.net.Diagnosis
import dev.opencode.mobile.data.net.DiagnosisKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineCopyTest {

    @Test
    fun diagnosisWinsOverTheRawTransportError() {
        val state = ConnectionState(
            status = ConnectionStatus.OFFLINE,
            error = "connect timed out",
            diagnosis = Diagnosis(DiagnosisKind.MAC_UNREACHABLE, "Can't reach Mac", "It's asleep. Plug it in."),
        )
        assertEquals("Can't reach Mac", OfflineCopy.title(state))
        assertEquals("It's asleep. Plug it in.", OfflineCopy.advice(state))
        assertEquals("connect timed out", OfflineCopy.detail(state))
    }

    @Test
    fun withoutADiagnosisTheRawErrorIsTheAdvice() {
        val state = ConnectionState(status = ConnectionStatus.OFFLINE, error = "HTTP 401")
        assertEquals("Can't reach the server", OfflineCopy.title(state))
        assertEquals("HTTP 401", OfflineCopy.advice(state))
        assertEquals("HTTP 401", OfflineCopy.detail(state))
    }

    @Test
    fun blankErrorStillGivesActionableAdvice() {
        val state = ConnectionState(status = ConnectionStatus.OFFLINE, error = "  ")
        assertEquals("Check the server address and that opencode is running, then retry.", OfflineCopy.advice(state))
        assertNull(OfflineCopy.detail(state))
    }

    @Test
    fun queuedPromptLineUsesPluralAndNothingWhenEmpty() {
        assertNull(OfflineCopy.pendingLine(0))
        assertNull(OfflineCopy.pendingLine(-2))
        assertEquals("1 prompt is queued and sends as soon as the server answers.", OfflineCopy.pendingLine(1))
        assertEquals("3 prompts are queued and send in order when the server answers.", OfflineCopy.pendingLine(3))
    }

    @Test
    fun savedCopyNoteCombinesTheReasonAndTheSavedTime() {
        val now = 10_000_000L
        assertEquals("Saved copy", OfflineCopy.savedCopyNote("Saved copy", null, now))
        assertNull(OfflineCopy.savedCopyNote(null, null, now))
        assertEquals("Showing the copy saved 4m ago.", OfflineCopy.savedCopyNote(null, now - 4 * 60_000, now))
        assertEquals(
            "Showing the copy saved 4m ago.",
            OfflineCopy.savedCopyNote(OfflineCopy.DEFAULT_SAVED_NOTE, now - 4 * 60_000, now),
        )
        assertEquals("Saved copy Saved 4m ago.", OfflineCopy.savedCopyNote("Saved copy", now - 4 * 60_000, now))
    }

    @Test
    fun relativeAgeIsCompactAndNeverNegative() {
        val now = 1_000_000L
        assertEquals("just now", OfflineCopy.relative(now - 2_000, now))
        assertEquals("12s ago", OfflineCopy.relative(now - 12_000, now))
        assertEquals("2m ago", OfflineCopy.relative(now - 120_000, now))
        assertEquals("3h ago", OfflineCopy.relative(now - 3 * 3600_000, now))
        assertEquals("2d ago", OfflineCopy.relative(now - 2 * 24 * 3600_000, now))
        assertEquals("just now", OfflineCopy.relative(now + 60_000, now))
    }
}
