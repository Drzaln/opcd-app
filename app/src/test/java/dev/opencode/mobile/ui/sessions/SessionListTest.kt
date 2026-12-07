package dev.opencode.mobile.ui.sessions

import dev.opencode.mobile.data.model.Session
import dev.opencode.mobile.data.model.SessionTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionListTest {

    private fun session(
        id: String,
        title: String = "Session $id",
        directory: String = "/projects/app",
        created: Long = 1_000L,
        updated: Long = created,
    ) = Session(
        id = id,
        title = title,
        directory = directory,
        time = SessionTime(created = created, updated = updated),
    )

    @Test
    fun searchMatchesTitleDirectoryAndId() {
        val sessions = listOf(
            session("abc", title = "Fix parser"),
            session("def", title = "Deploy", directory = "/projects/website"),
            session("ghi", title = "Other"),
        )

        assertEquals(listOf("abc"), SessionFilters.apply(sessions, null, "PARSER").map { it.id })
        assertEquals(listOf("def"), SessionFilters.apply(sessions, null, "website").map { it.id })
        assertEquals(listOf("ghi"), SessionFilters.apply(sessions, null, "gh").map { it.id })
        assertTrue(SessionFilters.apply(sessions, null, "nothing").isEmpty())
        assertEquals(3, SessionFilters.apply(sessions, null, "  ").size)
    }

    @Test
    fun folderFilterKeepsTheSameTreeAndDropsUnrelatedFolders() {
        val sessions = listOf(
            session("a", directory = "/projects/app"),
            session("b", directory = "/projects/other"),
            session("c", directory = ""),
            session("d", directory = "/projects/app/sub"),
        )

        assertEquals(
            listOf("a", "c", "d"),
            SessionFilters.apply(sessions, "/projects/app", "").map { it.id },
        )
        assertEquals(
            listOf("a", "c", "d"),
            SessionFilters.apply(sessions, "/projects/app/", "").map { it.id },
        )
        assertEquals(
            listOf("a", "c", "d"),
            SessionFilters.apply(sessions, "/projects/app/sub", "").map { it.id },
        )
        assertEquals(4, SessionFilters.apply(sessions, null, "").size)
    }

    @Test
    fun sortsNewestFirstAndFallsBackToCreated() {
        val sessions = listOf(
            session("old", created = 100, updated = 100),
            session("new", created = 700, updated = 700),
            session("createdOnly", created = 500, updated = 0),
            session("none").copy(time = null),
        )

        assertEquals(
            listOf("new", "createdOnly", "old", "none"),
            SessionFilters.sort(sessions).map { it.id },
        )
    }

    @Test
    fun applyCombinesFolderSearchAndSort() {
        val sessions = listOf(
            session("a1", title = "Alpha", directory = "/p", updated = 10),
            session("a2", title = "Alpha two", directory = "/p", updated = 20),
            session("b1", title = "Alpha elsewhere", directory = "/q", updated = 30),
        )

        assertEquals(listOf("a2", "a1"), SessionFilters.apply(sessions, "/p", "alpha").map { it.id })
    }

    @Test
    fun projectChoicesSplitRecentFromAllAndKeepVisitOrder() {
        val choices = projectChoices(
            projects = listOf("/p/beta", "/p/alpha", "/p/gamma"),
            recent = listOf("/p/gamma", "/p/beta", "/p/gamma"),
            current = "/p/beta",
            query = "",
        )

        assertEquals(listOf("/p/gamma", "/p/beta"), choices.recent)
        assertEquals(listOf("/p/alpha"), choices.all)
        assertFalse(choices.isEmpty)
    }

    @Test
    fun projectChoicesFilterByNameOrPath() {
        val byName = projectChoices(
            projects = listOf("/work/alpha", "/work/beta"),
            recent = emptyList(),
            current = null,
            query = "ALP",
        )
        assertEquals(listOf("/work/alpha"), byName.all)

        val byPath = projectChoices(
            projects = listOf("/work/alpha", "/other/beta"),
            recent = emptyList(),
            current = null,
            query = "other",
        )
        assertEquals(listOf("/other/beta"), byPath.all)
    }

    @Test
    fun projectChoicesAddCurrentEvenWhenTheServerOmitsIt() {
        val choices = projectChoices(
            projects = listOf("/work/alpha"),
            recent = emptyList(),
            current = "/custom/path",
            query = "",
        )

        assertTrue(choices.all.contains("/custom/path"))
        assertEquals(listOf("/work/alpha", "/custom/path"), choices.all)
    }

    @Test
    fun projectChoicesAreEmptyWhenNothingMatches() {
        val choices = projectChoices(
            projects = listOf("/work/alpha"),
            recent = emptyList(),
            current = "/work/alpha",
            query = "zzz",
        )

        assertTrue(choices.isEmpty)
    }

    @Test
    fun branchNamesAreValidatedAgainstGitRulesAndTheExistingList() {
        assertNull(branchNameError("feat/new-bar", emptyList()))
        assertEquals("Enter a branch name", branchNameError("   ", emptyList()))
        assertEquals(
            "Use letters, numbers, / _ . - only (no spaces or ..)",
            branchNameError("bad branch", emptyList()),
        )
        assertEquals(
            "Use letters, numbers, / _ . - only (no spaces or ..)",
            branchNameError("feat..oops", emptyList()),
        )
        assertEquals(
            "Branch \"main\" already exists",
            branchNameError("main", listOf("main", "dev")),
        )
    }

    @Test
    fun customPathOnlyRejectsBlankOrMultilinePaths() {
        assertNull(customPathError("/Users/me/project"))
        assertNull(customPathError("~/project"))
        assertEquals("Enter a folder path", customPathError("  "))
        assertEquals("A path can't contain line breaks", customPathError("/tmp/a\nb"))
    }

    @Test
    fun folderNamesHandleDefaultTrailingSlashesAndRoot() {
        assertEquals("Server default", folderName(null))
        assertEquals("Server default", folderName(" "))
        assertEquals("app", folderName("/projects/app/"))
        assertEquals("/", folderName("/"))
    }

    @Test
    fun timestampsPreferUpdatedAndFallBackToCreated() {
        val both = session("both", created = 10, updated = 20)
        assertEquals(20L, sessionTimestamp(both))
        val createdOnly = session("created", created = 30, updated = 0)
        assertEquals(30L, sessionTimestamp(createdOnly))
        assertNull(sessionTimestamp(session("none").copy(time = null)))
    }

    @Test
    fun countersStayShort() {
        assertEquals("999", compactCount(999))
        assertEquals("1.5k", compactCount(1_500))
        assertEquals("12k", compactCount(12_000))
        assertEquals("2.4M", compactCount(2_400_000))
    }
}
