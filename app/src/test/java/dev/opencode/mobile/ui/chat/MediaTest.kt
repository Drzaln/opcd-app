package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.Message
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Part
import dev.opencode.mobile.data.model.ToolState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTest {
    private val png = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAQ"
    private val jpg = "data:image/jpeg;base64,/9j/4AAQSkZJRg=="

    private fun image(id: String, url: String, name: String? = null) =
        Part(id = id, type = "file", mime = "image/png", url = url, filename = name)

    private fun tool(id: String, vararg attachments: Part) =
        Part(id = id, type = "tool", state = ToolState(attachments = attachments.toList()))

    private fun message(id: String, vararg parts: Part) =
        MessageData(info = Message(id = id, sessionID = "ses_1"), parts = parts.toList())

    @Test
    fun sessionImagesWalksUserPartsAndToolAttachmentsInMessageOrder() {
        val messages = listOf(
            message("msg_1", image("prt_u", png, "user.png")),
            message("msg_2", tool("prt_tool", image("prt_att_0", jpg, "tool.jpg"))),
        )
        val images = sessionImages(messages)
        assertEquals(listOf(png, jpg), images.map { it.url })
        assertEquals(listOf("user.png", "tool.jpg"), images.map { it.filename })
        assertEquals(listOf("prt_u", "prt_tool:att:0"), images.map { it.key })
        assertEquals(images.size, images.map { it.key }.toSet().size)
    }

    @Test
    fun duplicateUrlsAppearOnce() {
        val messages = listOf(
            message("msg_1", image("prt_u", png)),
            message("msg_2", tool("prt_tool", image("prt_att_0", png), image("prt_att_1", jpg))),
        )
        assertEquals(listOf(png, jpg), sessionImages(messages).map { it.url })
    }

    @Test
    fun nonImagesAndUnsafeUrlsAreFiltered() {
        val messages = listOf(
            message(
                "msg_1",
                Part(id = "prt_pdf", type = "file", mime = "application/pdf", url = "https://example.com/a.pdf"),
                Part(id = "prt_js", type = "file", mime = "image/png", url = "javascript:alert(1)"),
                Part(id = "prt_auth", type = "file", mime = "image/png", url = "https://user:pass@example.com/a.png"),
                tool(
                    "prt_tool",
                    Part(id = "prt_no_mime", type = "file", url = png),
                ),
            ),
        )
        assertTrue(sessionImages(messages).isEmpty())
    }

    @Test
    fun mediaImagesOnlyReturnsDisplayableImages() {
        val parts = listOf(
            image("prt_a", png),
            Part(id = "prt_b", type = "file", mime = "text/plain", url = "file:///tmp/a.txt"),
            tool("prt_tool", image("prt_att_0", jpg)),
        )
        assertEquals(listOf(png), mediaImages(parts).map { it.url })
    }

    @Test
    fun unnamedImageGetsAMimeFallback() {
        val messages = listOf(message("msg_1", image("prt_u", png)))
        assertEquals("image/png", sessionImages(messages).single().filename)
    }
}
