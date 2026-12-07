package dev.opencode.mobile.ui.diff

import dev.opencode.mobile.data.model.FileDiff
import dev.opencode.mobile.ui.common.DiffKind
import dev.opencode.mobile.ui.common.DiffLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffModelTest {

    private fun context(text: String, n: Int) = DiffLine(DiffKind.CONTEXT, n, n, text)
    private fun add(text: String, n: Int) = DiffLine(DiffKind.ADD, null, n, text)
    private fun del(text: String, n: Int) = DiffLine(DiffKind.DEL, n, null, text)

    @Test
    fun foldsOnlyLongUnchangedRuns() {
        val lines = listOf(add("start", 1)) +
            (1..8).map { context("short-$it", it + 1) } +
            listOf(add("end", 10))
        // 8 context lines is the threshold: shown whole, not folded.
        assertEquals(lines.size, DiffModel.collapse(lines).size)
        assertTrue(DiffModel.collapse(lines).all { it is DiffRow.Line })

        val long = listOf(add("start", 1)) +
            (1..20).map { context("line-$it", it + 1) } +
            listOf(add("end", 22))
        val folded = DiffModel.collapse(long)
        assertEquals(9, folded.size)
        val gap = folded.filterIsInstance<DiffRow.Gap>().single()
        assertEquals(14, gap.hidden)
        assertEquals(4, gap.gapKey)
        assertEquals(6, folded.filterIsInstance<DiffRow.Line>().count { it.line.kind == DiffKind.CONTEXT })
    }

    @Test
    fun expandsAFoldBackToEveryLine() {
        val long = listOf(add("start", 1)) +
            (1..20).map { context("line-$it", it + 1) } +
            listOf(add("end", 22))
        val expanded = DiffModel.collapse(long, expanded = setOf(4))
        assertEquals(22, expanded.size)
        assertTrue(expanded.none { it is DiffRow.Gap })
    }

    @Test
    fun foldsLeadingAndTrailingRunsToo() {
        val leading = (1..20).map { context("l$it", it) } + add("new", 21)
        val leadingRows = DiffModel.collapse(leading)
        assertEquals(5, leadingRows.size)
        assertTrue(leadingRows.first() is DiffRow.Gap)
        assertEquals(17, (leadingRows.first() as DiffRow.Gap).hidden)

        val trailing = listOf(add("new", 1)) + (1..20).map { context("t$it", it + 1) }
        val trailingRows = DiffModel.collapse(trailing)
        assertEquals(5, trailingRows.size)
        assertTrue(trailingRows.last() is DiffRow.Gap)
        assertEquals(17, (trailingRows.last() as DiffRow.Gap).hidden)
    }

    @Test
    fun detectsAddedDeletedRenamedAndBinaryFromPatches() {
        assertEquals(
            DiffFileStatus.RENAMED,
            DiffModel.meta(FileDiff(file = "new.kt", patch = "diff --git a/old.kt b/new.kt\nrename from old.kt\nrename to new.kt")).status,
        )
        assertEquals(
            "old.kt",
            DiffModel.meta(FileDiff(file = "new.kt", patch = "rename from old.kt\nrename to new.kt")).oldPath,
        )
        assertEquals(DiffFileStatus.ADDED, DiffModel.meta(FileDiff(file = "new.kt", patch = "new file mode 100644\n--- /dev/null\n+++ b/new.kt")).status)
        assertEquals(DiffFileStatus.DELETED, DiffModel.meta(FileDiff(file = "old.kt", patch = "deleted file mode 100644\n--- a/old.kt\n+++ /dev/null")).status)
        assertEquals(DiffFileStatus.BINARY, DiffModel.meta(FileDiff(file = "logo.png", patch = "Binary files a/logo.png and b/logo.png differ")).status)
        assertEquals(DiffFileStatus.MODIFIED, DiffModel.meta(FileDiff(file = "a.kt", patch = "@@ -1 +1 @@\n-a\n+b")).status)
    }

    @Test
    fun detectsAddedAndDeletedFromV1Contents() {
        assertEquals(DiffFileStatus.ADDED, DiffModel.meta(FileDiff(file = "new.kt", before = "", after = "x\n")).status)
        assertEquals(DiffFileStatus.DELETED, DiffModel.meta(FileDiff(file = "old.kt", before = "x\n", after = "")).status)
        assertEquals(DiffFileStatus.MODIFIED, DiffModel.meta(FileDiff(file = "a.kt", before = "a", after = "b")).status)
    }

    @Test
    fun parsesV2PatchAndNormalizesCrlf() {
        val diff = FileDiff(
            file = "a.kt",
            patch = "@@ -1,2 +1,2 @@\r\n keep\r\n-old\r\n+new\r\n\\ No newline at end of file\r\n",
        )
        val lines = DiffModel.lines(diff).lines
        assertEquals(listOf(DiffKind.CONTEXT, DiffKind.DEL, DiffKind.ADD), lines.map { it.kind })
        assertEquals("keep", lines[0].text)
        assertEquals("old", lines[1].text)
        assertEquals("new", lines[2].text)
    }

    @Test
    fun computesV1DiffsAndLeavesUnchangedFilesEmpty() {
        val changed = DiffModel.lines(FileDiff(file = "a.kt", before = "a\nb", after = "a\nc"))
        assertEquals(1, changed.additions)
        assertEquals(1, changed.deletions)

        val same = DiffModel.lines(FileDiff(file = "a.kt", before = "a\nb", after = "a\nb"))
        assertTrue(same.lines.isEmpty())
    }

    @Test
    fun buildsUnifiedPatchForV1Contents() {
        val patch = DiffModel.unifiedPatch(
            FileDiff(file = "src/a.kt", before = "a\nb", after = "a\nc"),
            DiffModel.lines(FileDiff(file = "src/a.kt", before = "a\nb", after = "a\nc")).lines,
        )
        assertTrue(patch.startsWith("--- a/src/a.kt\n+++ b/src/a.kt\n@@ -1,2 +1,2 @@"))
        assertTrue(patch.contains("-b"))
        assertTrue(patch.contains("+c"))
        assertFalse(patch.endsWith("\n"))
    }

    @Test
    fun capsVeryLargeV1FilesBeforeDiffing() {
        val big = (1..DiffModel.MAX_LINES + 1).joinToString("\n") { "line $it" }
        val result = DiffModel.lines(FileDiff(file = "big.kt", before = big, after = "$big\nchanged"))
        assertTrue(result.tooLarge)
        assertTrue(result.truncated)
        assertTrue(result.lines.isEmpty())
    }

    @Test
    fun summaryCountsFilesAndLines() {
        val counts = DiffModel.summary(
            listOf(
                FileDiff(file = "a", additions = 3, deletions = 1),
                FileDiff(file = "b", additions = 0, deletions = 4),
            ),
        )
        assertEquals(2, counts.files)
        assertEquals(3, counts.additions)
        assertEquals(5, counts.deletions)
        assertTrue(counts.hasStats)
    }
}
