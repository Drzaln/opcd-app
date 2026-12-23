package dev.opencode.mobile.ui.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorStatusTest {
    private fun tab(
        language: EditorLanguage = EditorLanguage.TYPESCRIPT,
        dirty: Boolean = false,
        status: SaveStatus = SaveStatus.IDLE,
        message: String? = null,
    ) = EditorTab("src/main.ts", language, dirty = dirty, status = status, message = message)

    @Test
    fun cleanTabShowsLanguagePositionAndSaved() {
        assertEquals(
            "TypeScript · LSP ready · Saved · Ln 3, Col 7",
            editorStatusText(tab(), 3 to 7, LspStatus.READY),
        )
    }

    @Test
    fun dirtyTabShowsEdited() {
        assertEquals(
            "TypeScript · Edited",
            editorStatusText(tab(dirty = true), null, LspStatus.OFF),
        )
    }

    @Test
    fun savingAndFailedStatesAreVisible() {
        assertEquals(
            "TypeScript · Saving…",
            editorStatusText(tab(status = SaveStatus.SAVING), null, LspStatus.OFF),
        )
        assertEquals(
            "TypeScript · Failed: disk full",
            editorStatusText(tab(status = SaveStatus.FAILED, message = "disk full"), null, LspStatus.OFF),
        )
    }

    @Test
    fun languageServerPhaseOnlyShownForLspLanguages() {
        assertEquals(
            "TypeScript · LSP starting… · Saved",
            editorStatusText(tab(status = SaveStatus.SAVED), null, LspStatus.STARTING),
        )
        assertEquals(
            "TypeScript · LSP failed · Saved",
            editorStatusText(tab(status = SaveStatus.SAVED), null, LspStatus.FAILED),
        )
        assertEquals(
            "Kotlin · Saved · Ln 1, Col 1",
            editorStatusText(tab(language = EditorLanguage.KOTLIN), 1 to 1, LspStatus.FAILED),
        )
    }

    @Test
    fun imageTabsArePreviewOnly() {
        val tab = EditorTab("assets/01-home.png", EditorLanguage.IMAGE)
        assertTrue(tab.isImage)
        assertEquals("Image · Preview", editorStatusText(tab, 2 to 3, LspStatus.READY))
    }

    @Test
    fun branchLabelCountsChanges() {
        assertEquals("main", gitLabel(EditorUi(branch = "main", changes = null)))
        assertEquals("main · clean", gitLabel(EditorUi(branch = "main", changes = emptyList())))
        assertEquals("main · 3 changed", gitLabel(EditorUi(branch = "main", changes = List(3) { change() })))
    }

    private fun change() = dev.opencode.mobile.data.net.GitChange(
        index = ' ',
        worktree = 'M',
        path = "src/main.ts",
    )
}
