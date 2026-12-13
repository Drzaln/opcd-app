package dev.opencode.mobile.data.net

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolContentTest {
    private val png = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAQ"

    private fun parse(json: String) = ToolContent.parse(
        Json.parseToJsonElement(json),
        partId = "call_1",
        sessionId = "ses_1",
        messageId = "msg_1",
    )

    @Test
    fun textOnlyContentKeepsTheOldOutput() {
        val content = parse("""[{"type":"text","text":"line one"},{"type":"text","text":"line two"}]""")
        assertEquals("line one\nline two", content.text)
        assertTrue(content.attachments.isEmpty())
    }

    @Test
    fun imageFileBlockBecomesAFileAttachment() {
        val content = parse("""[{"type":"text","text":"captured"},{"type":"file","uri":"$png","mime":"image/png","name":"screen.png"}]""")
        assertEquals("captured\nscreen.png", content.text)
        assertEquals(1, content.attachments.size)
        with(content.attachments.single()) {
            assertEquals("call_1:att:1", id)
            assertEquals("ses_1", sessionID)
            assertEquals("msg_1", messageID)
            assertEquals("file", type)
            assertEquals("image/png", mime)
            assertEquals("screen.png", filename)
            assertEquals(png, url)
        }
    }

    @Test
    fun unnamedImageFallsBackToItsMimeAndNeverDumpsBase64IntoTheOutput() {
        val content = parse("""[{"type":"file","uri":"$png","mime":"image/png"}]""")
        assertEquals("image/png", content.text)
        assertEquals("image/png", content.attachments.single().filename)
        assertFalse(content.text.contains("base64"))
    }

    @Test
    fun nonImageFileKeepsItsUriInTheOutputText() {
        val content = parse("""[{"type":"file","uri":"file:///tmp/report.pdf","mime":"application/pdf"}]""")
        assertEquals("file:///tmp/report.pdf", content.text)
        assertEquals("report.pdf", content.attachments.single().filename)
    }

    @Test
    fun blankContentIsEmpty() {
        assertEquals("", ToolContent.parse(null, "p", "s", "m").text)
        assertEquals("", parse("[]").text)
        assertTrue(parse("[]").attachments.isEmpty())
    }
}
