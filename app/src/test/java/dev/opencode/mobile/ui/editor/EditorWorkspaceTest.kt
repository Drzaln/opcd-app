package dev.opencode.mobile.ui.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EditorWorkspaceTest {

    @Test
    fun roundTripKeepsTabsActiveAndLine() {
        val workspace = EditorWorkspace(
            tabs = listOf(WorkspaceTab("app/Main.kt", 12), WorkspaceTab("README.md")),
            active = "app/Main.kt",
            activeLine = 12,
        )
        val decoded = decodeWorkspace(encodeWorkspace(workspace))
        assertEquals(workspace, decoded)
    }

    @Test
    fun malformedOrEmptyWorkspaceIsIgnored() {
        assertNull(decodeWorkspace("not json"))
        assertNull(decodeWorkspace("{}"))
        assertNull(decodeWorkspace("""{"tabs":[]}"""))
    }

    @Test
    fun unknownFieldsAndMissingLineUseDefaults() {
        val decoded = decodeWorkspace("""{"tabs":[{"path":"a.kt"}],"active":"a.kt","future":true}""")
        assertEquals(listOf(WorkspaceTab("a.kt", 0)), decoded?.tabs)
        assertEquals("a.kt", decoded?.active)
        assertEquals(0, decoded?.activeLine)
    }

    @Test
    fun keySeparatesServerAndFolder() {
        assertEquals("server|/a", workspaceKey("server", "/a"))
        assertEquals("server|", workspaceKey("server", null))
        assertEquals("s1|/a", workspaceKey("s1", "/a"))
    }
}
