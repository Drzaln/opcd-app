package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.Message
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Part
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaAskTest {
    private val pngUrl = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAQ"

    private fun image(url: String = pngUrl, messageId: String? = null, name: String = "shot") =
        MediaImage(url = url, filename = name, key = "prt_1", messageId = messageId)

    private fun message(id: String) =
        MessageData(info = Message(id = id, sessionID = "ses_1"), parts = emptyList<Part>())

    @After
    fun clearHandoff() {
        MediaAskQueue.clear()
    }

    @Test
    fun imageInThisChatTargetsTheOpenComposer() {
        assertEquals(MediaAskTarget.CURRENT_CHAT, mediaAskTarget(image(), listOf(message("msg_1"))))
        assertEquals(
            MediaAskTarget.CURRENT_CHAT,
            mediaAskTarget(image(messageId = "msg_1"), listOf(message("msg_1"), message("msg_2"))),
        )
    }

    @Test
    fun imageFromAnotherTranscriptNeedsTheHandoff() {
        assertEquals(
            MediaAskTarget.OTHER_CHAT,
            mediaAskTarget(image(messageId = "msg_elsewhere"), listOf(message("msg_1"))),
        )
    }

    @Test
    fun handoffDeliversOnlyToTheNamedChatAndClears() {
        val pending = image(messageId = "msg_1")
        MediaAskQueue.offer("srv_1", "ses_b", pending)
        assertNull(MediaAskQueue.take("srv_1", "ses_a"))
        assertNull(MediaAskQueue.take("srv_2", "ses_b"))
        assertSame(pending, MediaAskQueue.take("srv_1", "ses_b"))
        assertNull("taken once, never twice", MediaAskQueue.take("srv_1", "ses_b"))
    }

    @Test
    fun newestOfferReplacesTheWaitingImage() {
        val first = image(messageId = "msg_1")
        val second = image(messageId = "msg_2")
        MediaAskQueue.offer("srv_1", "ses_a", first)
        MediaAskQueue.offer("srv_1", "ses_a", second)
        assertSame(second, MediaAskQueue.take("srv_1", "ses_a"))
    }

    @Test
    fun onlyDisplayableTranscriptImagesAreEligible() {
        assertTrue(MediaAttach.isEligible(image()))
        assertTrue(MediaAttach.isEligible(image(url = "https://example.com/a.png")))
        assertFalse(MediaAttach.isEligible(image(url = "file:///tmp/a.png")))
        assertFalse(MediaAttach.isEligible(image(url = "javascript:alert(1)")))
        assertFalse(MediaAttach.isEligible(image(url = "https://user:pass@example.com/a.png")))
    }

    @Test
    fun mimeComesFromTheBytesBeforeTheNameHint() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x00)
        assertEquals("image/jpeg", MediaAttach.mimeFor(image(name = "shot.png"), jpeg))
        assertEquals("image/png", MediaAttach.mimeFor(image(name = "shot.jpg"), null))
        assertEquals("image/gif", MediaAttach.mimeFor(image(url = "https://example.com/a.gif"), null))
        // No usable hint at all still gives the server a concrete image type.
        assertEquals("image/png", MediaAttach.mimeFor(image(url = "https://example.com/download"), null))
    }

    @Test
    fun nameGetsTheExtensionItsMimeNeeds() {
        val image = image(url = "https://example.com/download", name = "screenshot")
        assertEquals("screenshot.png", MediaAttach.nameFor(image, "image/png"))
        assertEquals("screenshot.jpg", MediaAttach.nameFor(image, "image/jpeg"))
        assertEquals("screenshot.png", MediaAttach.nameFor(image(name = "screenshot.png"), "image/png"))
    }

    @Test
    fun composerLimitsApplyToAttachAndTheFailureNamesTheImage() {
        assertEquals(AttachmentProblem.TooLarge, MediaAttach.problem("image/png", 10L * 1024 * 1024 + 1, 100, 100))
        assertEquals(AttachmentProblem.TooManyPixels, MediaAttach.problem("image/png", 1000, 6000, 5000))
        assertNull(MediaAttach.problem("image/png", 1024, 100, 100))
        val message = MediaAttach.message(image(name = "huge.png"), "image/png", AttachmentProblem.TooLarge)
        assertTrue(message.contains("huge.png"))
        assertTrue(message.contains("10 MB"))
    }
}
