package dev.opencode.mobile.data.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileOpsScriptsTest {
    @Test
    fun namesCannotCarryPathSeparatorsOrControlCharacters() {
        assertTrue(FileOpsScripts.checkName("") is FileOpsScripts.NameCheck.Rejected)
        assertTrue(FileOpsScripts.checkName("   ") is FileOpsScripts.NameCheck.Rejected)
        assertTrue(FileOpsScripts.checkName(".") is FileOpsScripts.NameCheck.Rejected)
        assertTrue(FileOpsScripts.checkName("..") is FileOpsScripts.NameCheck.Rejected)
        assertTrue(FileOpsScripts.checkName("a/b.txt") is FileOpsScripts.NameCheck.Rejected)
        assertTrue(FileOpsScripts.checkName("a\\b.txt") is FileOpsScripts.NameCheck.Rejected)
        assertTrue(FileOpsScripts.checkName("a\nb") is FileOpsScripts.NameCheck.Rejected)
        assertTrue(FileOpsScripts.checkName("a\u0000b") is FileOpsScripts.NameCheck.Rejected)
        assertTrue(FileOpsScripts.checkName("x".repeat(256)) is FileOpsScripts.NameCheck.Rejected)
        assertEquals("it's a file.txt", (FileOpsScripts.checkName("it's a file.txt") as FileOpsScripts.NameCheck.Ok).name)
    }

    @Test
    fun childPathStaysUnderTheParent() {
        assertEquals("a.txt", FileOpsScripts.childPath("", "a.txt"))
        assertEquals("src/a.txt", FileOpsScripts.childPath("src", "a.txt"))
        assertEquals("src/a.txt", FileOpsScripts.childPath("src/", "a.txt"))
        assertEquals("/Users/me/proj/src/a.txt", FileOpsScripts.childPath("/Users/me/proj/src", "a.txt"))
        assertNull(FileOpsScripts.childPath("../outside", "a.txt"))
        assertNull(FileOpsScripts.childPath("src/../..", "a.txt"))
        assertNull(FileOpsScripts.childPath("/proj/../etc", "a.txt"))
        assertNull(FileOpsScripts.childPath("src", "../a.txt"))
        assertNull(FileOpsScripts.childPath("src", "a/b.txt"))
        assertNull(FileOpsScripts.childPath("src\u0000", "a.txt"))
    }

    @Test
    fun renamePathKeepsTheFolderAndRejectsTraversal() {
        assertEquals("b.txt", FileOpsScripts.renamePath("a.txt", "b.txt"))
        assertEquals("src/b.txt", FileOpsScripts.renamePath("src/a.txt", "b.txt"))
        assertEquals("/Users/me/proj/src/b.txt", FileOpsScripts.renamePath("/Users/me/proj/src/a.txt", "b.txt"))
        assertNull(FileOpsScripts.renamePath("src/../a.txt", "b.txt"))
        assertNull(FileOpsScripts.renamePath("src/a.txt", "b/c.txt"))
        assertNull(FileOpsScripts.renamePath("", "b.txt"))
    }

    @Test
    fun parentDirectoryWorksForRelativeAndAbsolutePaths() {
        assertEquals("", FileOpsScripts.parentDirectory("a.txt"))
        assertEquals("src", FileOpsScripts.parentDirectory("src/a.txt"))
        assertEquals("/Users/me/proj/src", FileOpsScripts.parentDirectory("/Users/me/proj/src/a.txt"))
        assertNull(FileOpsScripts.parentDirectory("../a.txt"))
    }

    @Test
    fun scriptsUseMarkersQuotedPathsAndRefuseExistingTargets() {
        val create = FileOpsScripts.createFileScript("src/it's a file.txt")
        assertTrue(create.contains("__OC_OK__"))
        assertTrue(create.contains("__OC_ERR__exists"))
        assertTrue(create.contains("'./src/it'\\''s a file.txt'"))
        assertTrue(create.contains("mkdir -p"))

        val rename = FileOpsScripts.renameScript("a.txt", "b.txt")
        assertTrue(rename.contains("mv"))
        assertTrue(rename.contains("__OC_ERR__missing"))
        assertTrue(rename.contains("__OC_ERR__exists"))

        val delete = FileOpsScripts.deleteScript("src/a.txt")
        assertTrue(delete.contains("rm -rf"))
        assertTrue(delete.contains("'./src/a.txt'"))
        assertTrue(delete.contains("__OC_ERR__missing"))

        val directory = FileOpsScripts.createDirectoryScript("docs/new")
        assertTrue(directory.contains("mkdir -p"))
        assertTrue(directory.contains("'./docs/new'"))
    }

    @Test
    fun everyScriptEndsWithTheExitMarkerAndAReapGrace() {
        for (script in listOf(
            FileOpsScripts.createFileScript("a.txt"),
            FileOpsScripts.createDirectoryScript("a"),
            FileOpsScripts.renameScript("a", "b"),
            FileOpsScripts.deleteScript("a"),
        )) {
            assertTrue(script.contains("__OC_EXIT__"))
            assertTrue(script.trimEnd().endsWith("sleep 60"))
        }
    }

    @Test
    fun errorMessagesAreHumanReadable() {
        assertEquals("An entry with that name already exists", FileOpsScripts.errorMessage("exists"))
        assertEquals("That entry no longer exists on the Mac", FileOpsScripts.errorMessage("missing"))
    }
}
