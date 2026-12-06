package dev.opencode.mobile.data.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitChangesTest {
    @Test
    fun parsesGroupsAndRenameOriginalPath() {
        val changes = GitRunner.parseStatus(
            " M src/App.tsx\nM  src/Staged.kt\nMM src/Both.kt\n?? new file.ts\nR  old.kt -> pkg/New.kt\n",
        )
        val byPath = changes.associateBy { it.path }
        assertTrue(byPath.getValue("src/App.tsx").unstaged)
        assertFalse(byPath.getValue("src/App.tsx").staged)
        assertTrue(byPath.getValue("src/Staged.kt").staged)
        assertFalse(byPath.getValue("src/Staged.kt").unstaged)
        assertTrue(byPath.getValue("src/Both.kt").staged)
        assertTrue(byPath.getValue("src/Both.kt").unstaged)
        assertTrue(byPath.getValue("new file.ts").untracked)
        val rename = byPath.getValue("pkg/New.kt")
        assertEquals("old.kt", rename.originalPath)
        assertEquals(listOf("old.kt", "pkg/New.kt"), rename.paths)
    }

    @Test
    fun rejectsUnsafePathsAndQuotesSpaces() {
        assertFalse(GitRunner.isSafePath(""))
        assertFalse(GitRunner.isSafePath("a\nb"))
        assertFalse(GitRunner.isSafePath("a\u0000b"))
        assertTrue(GitRunner.isSafePath("src/a b.kt"))
        assertEquals("'./src/a b.kt'", GitRunner.gitPaths(listOf("src/a b.kt")))
        assertEquals("'./a.ts' './b.ts'", GitRunner.gitPaths(listOf("a.ts", "b.ts")))
    }

    @Test
    fun quoteIsSingleShellWord() {
        assertEquals("'a'\\''b'", GitRunner.quote("a'b"))
    }
}
