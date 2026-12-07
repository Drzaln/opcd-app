package dev.opencode.mobile.ui.files

import dev.opencode.mobile.data.model.FileNode
import dev.opencode.mobile.data.model.FindMatch
import dev.opencode.mobile.data.model.FindText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileSearchModelTest {
    private fun match(path: String, line: Int, text: String = "needle") = FindMatch(
        path = FindText(path),
        lines = FindText(text),
        lineNumber = line,
    )

    @Test
    fun fileResultsAreTrimmedDedupedAndCapped() {
        val input = listOf("./src/a.kt", "src/a.kt", " ", "b.md", "src/c.kt") + (1..250).map { "f$it.kt" }
        val normalized = FileSearchModel.normalizeFiles(input)
        assertEquals(FileSearchModel.MAX_FILE_RESULTS, normalized.size)
        assertEquals("src/a.kt", normalized.first())
        assertFalse(normalized.contains("./src/a.kt"))
        assertFalse(normalized.contains(" "))
        assertTrue(FileSearchModel.normalizeFiles(listOf("/abs/proj/a.kt")).single().startsWith("/"))
    }

    @Test
    fun fileGroupsPutTheRootFirstAndSortInsideGroups() {
        val groups = FileSearchModel.groupFiles(listOf("src/z.kt", "b.md", "src/a.kt", "docs/readme.md"))
        assertEquals(listOf("", "docs", "src"), groups.map { it.folder })
        assertEquals(listOf("b.md"), groups.first().files)
        assertEquals(listOf("src/a.kt", "src/z.kt"), groups.last().files)
    }

    @Test
    fun hiddenNamesFilterDotEntriesOnlyWhenAsked() {
        val nodes = listOf(
            FileNode(name = ".env", path = ".env", type = "file"),
            FileNode(name = "src", path = "src", type = "directory"),
            FileNode(name = ".git", path = ".git", type = "directory"),
        )
        assertTrue(FileSearchModel.isHiddenName(".env"))
        assertFalse(FileSearchModel.isHiddenName("src"))
        assertEquals(listOf("src"), FileSearchModel.visibleNodes(nodes, showHidden = false).map { it.name })
        assertEquals(3, FileSearchModel.visibleNodes(nodes, showHidden = true).size)
    }

    @Test
    fun contentMatchesDropBlankAndZeroLineAndDuplicateRows() {
        val input = listOf(
            match("src/A.kt", 3, "const needle = 1"),
            match("src/A.kt", 3, "const needle = 1"),
            match("", 1),
            match("src/A.kt", 0),
            match("src/A.kt", 8, "second"),
        )
        val normalized = FileSearchModel.normalizeMatches(input)
        assertEquals(2, normalized.size)
        assertEquals(listOf(3, 8), normalized.map { it.lineNumber })
    }

    @Test
    fun contentMatchesAreGroupedByPathAndCapped() {
        val input = (1..600).map { match(if (it <= 300) "a.kt" else "b.kt", it) }
        val groups = FileSearchModel.groupMatches(input)
        assertEquals(listOf("a.kt", "b.kt"), groups.map { it.path })
        assertEquals(FileSearchModel.MAX_CONTENT_MATCHES, groups.sumOf { it.matches.size })
        assertEquals(300, groups.first().matches.size)
    }

    @Test
    fun fileCountLabelIsSingularForOne() {
        assertEquals("1 file", FileSearchModel.fileCountLabel(1))
        assertEquals("2 files", FileSearchModel.fileCountLabel(2))
        assertEquals("0 files", FileSearchModel.fileCountLabel(0))
    }
}
