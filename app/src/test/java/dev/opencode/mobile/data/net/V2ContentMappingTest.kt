package dev.opencode.mobile.data.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit

/** The fetched V2 message must keep the same image parts the live event stream produces. */
class V2ContentMappingTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun api(): OpenCodeApi {
        val retrofit = Retrofit.Builder().baseUrl("http://localhost/").build()
        return OpenCodeApi(
            ServerConfig(),
            retrofit.create(OpenCodeV1Api::class.java),
            retrofit.create(OpenCodeV2Api::class.java),
            OkHttpClient(),
        )
    }

    private fun content(raw: String) = json.parseToJsonElement(raw).jsonObject

    @Test
    fun toolImageContentIsMappedToAttachments() {
        val part = api().mapContent(
            content(
                """{"id":"prt_1","type":"tool","name":"device_snapshot","state":{"status":"completed","content":[
                    {"type":"text","text":"captured"},
                    {"type":"file","uri":"data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAQ","mime":"image/png","name":"screen.png"}
                ]}}""",
            ),
            messageId = "msg_1",
            sessionId = "ses_1",
            index = 2,
        )!!
        assertEquals("prt_1", part.id)
        assertEquals("captured\nscreen.png", part.state?.output)
        assertEquals(1, part.state?.attachments?.size)
        with(part.state!!.attachments!!.single()) {
            assertEquals("prt_1:att:1", id)
            assertEquals("image/png", mime)
            assertEquals("screen.png", filename)
            assertTrue(url.startsWith("data:image/png;base64,"))
        }
    }

    @Test
    fun textOnlyToolKeepsItsOutputAndHasNoAttachments() {
        val part = api().mapContent(
            content("""{"id":"prt_2","type":"tool","name":"read","state":{"status":"completed","content":[{"type":"text","text":"1: hello"}]}}"""),
            messageId = "msg_1",
            sessionId = "ses_1",
            index = 3,
        )!!
        assertEquals("1: hello", part.state?.output)
        assertEquals(null, part.state?.attachments)
    }
}
