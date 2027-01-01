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
    fun parsesFullTicketFieldsAndDependencyShapes() {
        val raw = """
            {
              "issues": [
                {"id":"tsp-e6c","title":"QA","description":"desc","design":"design","acceptance_criteria":"accept",
                 "notes":"long notes","status":"in_progress","priority":1,"issue_type":"task",
                 "assignee":"Doddy","owner":"me@example.com","created_by":"Creator",
                 "labels":["android","auth","ios","qa"],"estimated_minutes":90,
                 "due_at":"2027-01-03T07:39:07Z","defer_until":"2027-01-02T07:39:07Z",
                 "external_ref":"gh-42","metadata":{"team":"core","count":2},
                 "parent":"tsp-0","pinned":true,
                 "dependencies":[
                   {"depends_on_id":"tsp-1","type":"blocks","created_at":"2026-12-30T10:00:00Z"},
                   {"id":"tsp-2","title":"Resolved","status":"closed","dependency_type":"parent-child"}
                 ],
                 "created_at":"2026-12-30T10:02:06Z","updated_at":"2027-01-01T07:36:52Z",
                 "started_at":"2026-12-30T10:03:07Z","closed_at":"2027-01-01T08:00:00Z",
                 "lease_expires_at":"2026-12-30T10:08:07Z","heartbeat_at":"2026-12-30T10:03:07Z",
                 "revision":"-183621286751238881",
                 "dependency_count":2,"dependent_count":3,"comment_count":4}
              ],
              "blockedBy": {"tsp-e6c": ["tsp-1"]},
              "fetchedAt": 1767250000000
            }
        """.trimIndent()
        val board = BeadsJson.parseList(Json.parseToJsonElement(raw))
        val issue = board.issues.single()
        assertEquals("design", issue.design)
        assertEquals("accept", issue.acceptanceCriteria)
        assertEquals("long notes", issue.notes)
        assertEquals(90, issue.estimatedMinutes)
        assertEquals("2027-01-03T07:39:07Z", issue.dueAt)
        assertEquals("2027-01-02T07:39:07Z", issue.deferUntil)
        assertEquals("gh-42", issue.externalRef)
        assertEquals(mapOf("team" to "core", "count" to "2"), issue.metadata)
        assertEquals("tsp-0", issue.parent)
        assertEquals("Creator", issue.createdBy)
        assertEquals(true, issue.pinned)
        assertEquals("2026-12-30T10:03:07Z", issue.startedAt)
        assertEquals("2027-01-01T08:00:00Z", issue.closedAt)
        assertEquals("2026-12-30T10:08:07Z", issue.leaseExpiresAt)
        assertEquals("2026-12-30T10:03:07Z", issue.heartbeatAt)
        assertEquals("-183621286751238881", issue.revision)
        assertEquals(2, issue.dependencies.size)
        assertEquals("tsp-1", issue.dependencies[0].dependsOnId)
        assertEquals("blocks", issue.dependencies[0].type)
        assertEquals("", issue.dependencies[0].title)
        assertEquals("tsp-2", issue.dependencies[1].dependsOnId)
        assertEquals("parent-child", issue.dependencies[1].type)
        assertEquals("Resolved", issue.dependencies[1].title)
        assertEquals("closed", issue.dependencies[1].status)
        assertEquals(4, issue.commentCount)
    }

    @Test
    fun parsesShowDetailAndComments() {
        val raw = """
            {
              "issue": {"id":"bd-1","title":"One","notes":"n","dependencies":[]},
              "comments": [
                {"id":"c1","issue_id":"bd-1","author":"rizal","text":"hello","created_at":"2027-01-01T00:00:00Z"},
                {"author":"blank"},
                "junk"
              ],
              "commentsError":"comments directory unreadable"
            }
        """.trimIndent()
        val detail = BeadsJson.parseDetail(Json.parseToJsonElement(raw))
        assertEquals("bd-1", detail.issue.id)
        assertEquals("n", detail.issue.notes)
        assertEquals(2, detail.comments.size)
        assertEquals("rizal", detail.comments[0].author)
        assertEquals("hello", detail.comments[0].text)
        assertEquals("2027-01-01T00:00:00Z", detail.comments[0].createdAt)
        assertEquals("blank", detail.comments[1].author)
        assertEquals("comments directory unreadable", detail.commentsError)
        assertTrue(runCatching { BeadsJson.parseDetail(Json.parseToJsonElement("""{"comments":[]}""")) }.isFailure)
        assertEquals("bd-1", BeadsJson.showParams("/repo", "bd-1")["id"].toString().trim('"'))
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
