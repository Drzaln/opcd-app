package dev.opencode.mobile.data.net

import dev.opencode.mobile.data.model.BeadIssue
import dev.opencode.mobile.data.model.BeadsBoard
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BeadsJsonTest {

    @Test
    fun parsesListAndBlockers() {
        val raw = """
            {
              "issues": [
                {"id":"bd-1","title":"Wire board","description":"hello","status":"open","priority":1,
                 "issue_type":"feature","assignee":"rizal","owner":"me@example.com","labels":["app","ui"],
                 "dependency_count":0,"dependent_count":2,"comment_count":3,
                 "created_at":"2026-01-01T10:00:00Z","updated_at":"2026-01-02T11:30:00Z"},
                {"id":"bd-2","title":"Blocked one","status":"open","priority":2,"issue_type":"task",
                 "dependency_count":1},
                {"id":"","title":"dropped"},
                {"title":"no id"}
              ],
              "blockedBy": {"bd-2": ["bd-1"], "bd-x": []},
              "fetchedAt": 1767260000000
            }
        """.trimIndent()
        val board = BeadsJson.parseList(Json.parseToJsonElement(raw))
        assertEquals(2, board.issues.size)
        val first = board.issues[0]
        assertEquals("bd-1", first.id)
        assertEquals("Wire board", first.title)
        assertEquals("hello", first.description)
        assertEquals("open", first.status)
        assertEquals(1, first.priority)
        assertEquals("feature", first.type)
        assertEquals("rizal", first.assignee)
        assertEquals("me@example.com", first.owner)
        assertEquals(listOf("app", "ui"), first.labels)
        assertEquals(2, first.dependentCount)
        assertEquals(3, first.commentCount)
        assertEquals("2026-01-02T11:30:00Z", first.updatedAt)
        assertEquals("bd-2", board.issues[1].id)
        assertEquals(1, board.issues[1].dependencyCount)
        assertEquals(mapOf("bd-2" to listOf("bd-1")), board.blockedBy)
        assertEquals(1767260000000L, board.fetchedAt)
    }

    @Test
    fun rejectsUnexpectedShapes() {
        val missing = runCatching { BeadsJson.parseList(Json.parseToJsonElement("""{"ok":true}""")) }
        assertTrue(missing.isFailure)
        val notObject = runCatching { BeadsJson.parseList(Json.parseToJsonElement("[]")) }
        assertTrue(notObject.isFailure)
    }

    @Test
    fun paramsCarryValidatedFieldsAndOmitEmptyOnes() {
        val list = BeadsJson.listParams("/repo")
        assertEquals("/repo", list["root"].toString().trim('"'))

        val move = BeadsJson.setStatusParams("/repo", "bd-1", "in_progress", "open")
        assertEquals("bd-1", move["id"].toString().trim('"'))
        assertEquals("in_progress", move["status"].toString().trim('"'))
        assertEquals("open", move["from"].toString().trim('"'))
        assertNull(BeadsJson.setStatusParams("/repo", "bd-1", "open", null)["from"])
        assertNull(BeadsJson.setStatusParams("/repo", "bd-1", "open", "")["from"])

        val create = BeadsJson.createParams("/repo", "Title", "Details", 1, "bug")
        assertEquals("Details", create["description"].toString().trim('"'))
        assertEquals("1", create["priority"].toString())
        assertNull(BeadsJson.createParams("/repo", "Title", "  ", 2, "task")["description"])
    }

    @Test
    fun createdIdHandlesIdAndOkShapes() {
        assertEquals("bd-new", BeadsJson.parseCreatedId(Json.parseToJsonElement("""{"id":"bd-new"}""")))
        assertEquals("", BeadsJson.parseCreatedId(Json.parseToJsonElement("""{"ok":true}""")))
    }

    @Test
    fun boardCacheRoundTrips() {
        val board = BeadsBoard(
            issues = listOf(BeadIssue(id = "bd-1", title = "One", status = "in_progress", priority = 0, labels = listOf("a"))),
            blockedBy = mapOf("bd-2" to listOf("bd-1")),
            fetchedAt = 42L,
        )
        val encoded = BeadsJson.encodeBoard(board)
        val decoded = BeadsJson.decodeBoard(encoded)
        assertNotNull(decoded)
        assertEquals(board, decoded)
        assertNull(BeadsJson.decodeBoard("not json"))
        assertFalse(board.isEmpty)
        assertTrue(BeadsBoard().isEmpty)
    }
}
