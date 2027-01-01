package dev.opencode.mobile.ui.shell

import dev.opencode.mobile.data.model.Session
import dev.opencode.mobile.data.model.SessionTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandPaletteTest {

    private val entries = CommandPaletteModel.staticEntries(
        hasProject = true,
        currentSessionId = "ses_123",
    )

    @Test
    fun staticEntriesCoverTabsSettingsAndCommands() {
        val ids = entries.map { it.id }
        assertTrue(ids.contains("tab.code"))
        assertTrue(ids.contains("tab.sessions"))
        assertTrue(ids.contains("tab.beads"))
        assertTrue(ids.contains("tab.terminal"))
        assertTrue(ids.contains("tab.settings"))
        assertTrue(ids.contains("settings.mcp"))
        assertTrue(ids.contains("cmd.new-session"))
        assertTrue(ids.contains("cmd.refresh"))
        assertTrue(ids.contains("cmd.toggle-theme"))
        assertTrue(ids.contains("cmd.copy-session-id"))
    }

    @Test
    fun projectActionsDisappearWithoutAProject() {
        val ids = CommandPaletteModel.staticEntries(
            hasProject = false,
            currentSessionId = null,
        ).map { it.id }
        assertTrue(ids.none { it.startsWith("tab.") })
        assertTrue(ids.none { it == "cmd.new-session" })
        assertTrue(ids.none { it == "cmd.copy-session-id" })
        assertTrue(ids.contains("settings.open"))
        assertTrue(ids.contains("cmd.toggle-theme"))
    }

    @Test
    fun blankQueryKeepsGroupsAndPutsRecentsFirst() {
        val sections = CommandPaletteModel.sections(
            entries,
            query = "",
            recents = listOf("cmd.toggle-theme", "tab.code"),
        )
        assertEquals(PaletteGroup.RECENT, sections.first().group)
        assertEquals(listOf("cmd.toggle-theme", "tab.code"), sections.first().entries.map { it.id })
        assertEquals(
            listOf(
                PaletteGroup.RECENT,
                PaletteGroup.TABS,
                PaletteGroup.SETTINGS,
                PaletteGroup.COMMANDS,
            ),
            sections.map { it.group },
        )
        // Recents are copies at the top, not removed from their own groups.
        assertTrue(sections.first { it.group == PaletteGroup.TABS }.entries.any { it.id == "tab.code" })
    }

    @Test
    fun recentsSkipUnknownAndNonRecentableIds() {
        val sessionEntries = CommandPaletteModel.sessionEntries(
            listOf(Session(id = "s1", title = "One", directory = "/repo")),
            directory = "/repo",
        )
        val sections = CommandPaletteModel.sections(
            entries + sessionEntries,
            query = "",
            recents = listOf("session:s1", "missing", "tab.settings"),
        )
        assertEquals(listOf("tab.settings"), sections.first().entries.map { it.id })
        assertTrue(sections.none { it.group == PaletteGroup.RECENT && it.entries.any { e -> e.id == "session:s1" } })
    }

    @Test
    fun queryFindsTabsSettingsAndCommands() {
        fun firstId(query: String): String? =
            CommandPaletteModel.sections(entries, query).firstOrNull()?.entries?.firstOrNull()?.id

        assertEquals("tab.terminal", firstId("terminal"))
        assertEquals("tab.code", firstId("code"))
        assertEquals("settings.mcp", firstId("mcp"))
        assertEquals("cmd.new-session", firstId("new session"))
        assertEquals("cmd.copy-session-id", firstId("copy"))
        assertEquals("cmd.toggle-theme", firstId("theme"))
        assertNull(firstId("zzzzzz"))
    }

    @Test
    fun queryIsCaseInsensitiveAndGrouped() {
        val sections = CommandPaletteModel.sections(entries, "SETT")
        assertTrue(sections.isNotEmpty())
        assertEquals(PaletteGroup.SETTINGS, sections.first().group)
        assertTrue(sections.first().entries.all { it.group == PaletteGroup.SETTINGS })
    }

    @Test
    fun typingFiltersOutUnrelatedRows() {
        val ids = CommandPaletteModel.sections(entries, "mcp").flatMap { s -> s.entries.map { it.id } }
        assertTrue(ids.contains("settings.mcp"))
        assertTrue(ids.none { it == "cmd.copy-session-id" })
    }

    @Test
    fun fuzzyScoreRewardsPrefixAndConsecutiveMatches() {
        val strong = CommandPaletteModel.fuzzyScore("cod", "Go to Code")
        val scattered = CommandPaletteModel.fuzzyScore("cod", "Close opened document")
        assertNotNull(strong)
        assertNotNull(scattered)
        assertTrue(strong!! > scattered!!)
        assertNull(CommandPaletteModel.fuzzyScore("xyz", "Go to Code"))
        assertEquals(0, CommandPaletteModel.fuzzyScore("", "anything"))
    }

    @Test
    fun sessionEntriesAreFilteredByFolderAndNewestFirst() {
        val sessions = listOf(
            Session(id = "a", title = "Parser refactor", directory = "/work/app", time = SessionTime(updated = 300)),
            Session(id = "b", title = "Other project", directory = "/other/app", time = SessionTime(updated = 400)),
            Session(id = "c", title = "Untitled", directory = "/work/app/sub", time = SessionTime(updated = 100)),
        )
        val sessionEntries = CommandPaletteModel.sessionEntries(sessions, directory = "/work/app")
        assertEquals(listOf("session:a", "session:c"), sessionEntries.map { it.id })
        assertEquals("Parser refactor", sessionEntries.first().title)

        val sections = CommandPaletteModel.sections(sessionEntries, "untitled")
        assertEquals(PaletteGroup.SESSIONS, sections.first().group)
        assertEquals("session:c", sections.first().entries.first().id)
    }

    @Test
    fun fileEntriesUseTheBasenameAndDedupe() {
        val fileEntries = CommandPaletteModel.fileEntries(
            listOf("src/main/App.kt", "README.md", "./src/main/App.kt", "  "),
        )
        assertEquals(listOf("file:src/main/App.kt", "file:README.md"), fileEntries.map { it.id })
        assertEquals("App.kt", fileEntries.first().title)
        assertEquals("src/main", fileEntries.first().subtitle)

        val sections = CommandPaletteModel.sections(fileEntries, "app")
        assertEquals(PaletteGroup.FILES, sections.first().group)
        assertEquals("file:src/main/App.kt", sections.first().entries.first().id)
    }

    @Test
    fun sectionsCapLongGroups() {
        val many = (1..30).map { "file/Result$it.kt" }
        val fileEntries = CommandPaletteModel.fileEntries(many)
        val sections = CommandPaletteModel.sections(fileEntries, "result")
        assertEquals(1, sections.size)
        assertTrue(sections.first().entries.size <= CommandPaletteModel.MAX_PER_GROUP)
    }

    @Test
    fun recentsBoostTypedMatches() {
        val sections = CommandPaletteModel.sections(
            entries,
            query = "re",
            recents = listOf("cmd.refresh"),
        )
        val firstIds = sections.first().entries.map { it.id }
        assertTrue(firstIds.contains("cmd.refresh"))
        assertTrue(sections.first().group == PaletteGroup.COMMANDS)
    }

    @Test
    fun selectionWrapsAndToleratesEmptyLists() {
        assertEquals(1, CommandPaletteModel.moveSelection(0, 1, 3))
        assertEquals(0, CommandPaletteModel.moveSelection(2, 1, 3))
        assertEquals(2, CommandPaletteModel.moveSelection(0, -1, 3))
        assertEquals(0, CommandPaletteModel.moveSelection(4, 1, 0))
    }
}
