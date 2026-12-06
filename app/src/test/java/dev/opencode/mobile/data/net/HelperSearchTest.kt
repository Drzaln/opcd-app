package dev.opencode.mobile.data.net

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HelperSearchTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesMatchesAndTruncation() {
        val page = HelperSearch.parse(
            json.parseToJsonElement(
                """{"engine":"rg","truncated":true,"files":2,"matches":[
                    {"file":"src/a.ts","line":12,"column":3,"text":"const needle = 1"},
                    {"file":"b.md","line":2,"column":1,"text":"needle"}
                ]}""",
            ),
        )
        assertEquals(2, page.matches.size)
        assertEquals("src/a.ts", page.matches[0].path.text)
        assertEquals(12, page.matches[0].lineNumber)
        assertEquals(2, page.matches[0].submatches.single().start)
        assertTrue(page.truncated)
        assertEquals("rg", page.engine)
    }

    @Test
    fun toleratesMissingFields() {
        val page = HelperSearch.parse(json.parseToJsonElement("""{"matches":[{"file":"a"}]}"""))
        assertEquals(1, page.matches.size)
        assertEquals(0, page.matches[0].lineNumber)
        assertFalse(page.truncated)
    }

    @Test
    fun paramsCarryOptions() {
        val params = HelperSearch.params("/p", "q", "*.ts", true, 500, "t")
        assertEquals("/p", params["root"]?.jsonValue())
        assertEquals("*.ts", params["glob"]?.jsonValue())
        assertEquals("true", params["caseSensitive"]?.jsonValue())
        assertEquals("500", params["maxResults"]?.jsonValue())
        assertEquals("t", params["token"]?.jsonValue())
    }

    private fun kotlinx.serialization.json.JsonElement.jsonValue(): String =
        (this as kotlinx.serialization.json.JsonPrimitive).content
}
