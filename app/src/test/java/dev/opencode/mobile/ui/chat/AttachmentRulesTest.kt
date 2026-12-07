package dev.opencode.mobile.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentRulesTest {
    @Test
    fun imagesAreCappedAtTenMegabytesAndFilesAtSixteen() {
        assertNull(AttachmentRules.problem("image/jpeg", 10L * 1024 * 1024, 100, 100))
        assertEquals(
            AttachmentProblem.TooLarge,
            AttachmentRules.problem("image/png", 10L * 1024 * 1024 + 1, 100, 100),
        )
        assertNull(AttachmentRules.problem("application/pdf", 12L * 1024 * 1024, null, null))
        assertEquals(
            AttachmentProblem.TooLarge,
            AttachmentRules.problem("application/zip", 16L * 1024 * 1024 + 1, null, null),
        )
        assertNull(AttachmentRules.problem("image/png", null, null, null))
    }

    @Test
    fun imagesOverTwentyFourMegapixelsAreRejected() {
        assertNull(AttachmentRules.problem("image/png", 1000, 6000, 4000))
        assertEquals(
            AttachmentProblem.TooManyPixels,
            AttachmentRules.problem("image/png", 1000, 6000, 5000),
        )
        // Non-images have no pixel cap.
        assertNull(AttachmentRules.problem("application/octet-stream", 1000, 6000, 5000))
    }

    @Test
    fun messageNamesTheLimitAndTheFile() {
        assertTrue(AttachmentRules.message("photo.jpg", "image/jpeg", AttachmentProblem.TooLarge).contains("10 MB"))
        assertTrue(AttachmentRules.message("archive.zip", "application/zip", AttachmentProblem.TooLarge).contains("16 MB"))
        assertTrue(AttachmentRules.message("huge.png", "image/png", AttachmentProblem.TooManyPixels).contains("24"))
    }

    @Test
    fun sizeLabelsAreCompact() {
        assertEquals("900 B", AttachmentRules.sizeLabel(900))
        assertEquals("1.5 KB", AttachmentRules.sizeLabel(1536))
        assertEquals("2.0 MB", AttachmentRules.sizeLabel(2L * 1024 * 1024))
        assertNull(AttachmentRules.sizeLabel(null))
        assertNull(AttachmentRules.sizeLabel(-1))
    }
}
