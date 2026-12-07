package dev.opencode.mobile.ui.diff

import dev.opencode.mobile.data.model.FileDiff
import dev.opencode.mobile.ui.common.DiffKind
import dev.opencode.mobile.ui.common.DiffLine
import dev.opencode.mobile.ui.common.DiffLines

/** What kind of change a file had, inferred from the patch (V2) or the full contents (V1). */
enum class DiffFileStatus(val label: String) {
    MODIFIED("Modified"),
    ADDED("Added"),
    DELETED("Deleted"),
    RENAMED("Renamed"),
    BINARY("Binary"),
}

data class DiffFileMeta(
    val status: DiffFileStatus,
    /** The pre-rename path, when the patch carries `rename from`. */
    val oldPath: String? = null,
)

/** Totals for a session / message diff. */
data class DiffCounts(val files: Int, val additions: Int, val deletions: Int) {
    val hasStats: Boolean get() = additions > 0 || deletions > 0
}

/** A rendered row: a real diff line, or a collapsed run of unchanged lines. */
sealed interface DiffRow {
    val key: String

    data class Line(val line: DiffLine, override val key: String) : DiffRow

    /**
     * [hidden] unchanged lines omitted between the visible context lines. [gapKey] identifies the
     * run so the UI can expand it; it is stable for the same computed line list.
     */
    data class Gap(val hidden: Int, val gapKey: Int, override val key: String) : DiffRow
}

/** Computed content for one file, off the main thread. */
data class DiffComputation(
    val lines: List<DiffLine>,
    /** [DiffModel.MAX_LINES] was hit: only the first rows are shown. */
    val truncated: Boolean = false,
    /** The V1 full-file contents were too large to diff at all. */
    val tooLarge: Boolean = false,
) {
    val additions: Int get() = lines.count { it.kind == DiffKind.ADD }
    val deletions: Int get() = lines.count { it.kind == DiffKind.DEL }
}

/**
 * Client-side diff rendering rules. opencode 1.x sends full `before`/`after` file contents and 2.x
 * sends a unified `patch`; both end up as [DiffLine]s here, then unchanged runs are folded so a
 * one-line edit in a 2,000-line file does not mean 2,000 rows.
 */
object DiffModel {
    /** Context kept above/below a fold. */
    const val CONTEXT_EDGE = 3

    /** Runs at or below this are shown as-is; folding tiny runs is more noise than help. */
    const val MIN_GAP = 8

    /** Hard cap before layout; [LazyColumn] virtualizes the visible rows. */
    const val MAX_LINES = 20_000

    fun summary(diffs: List<FileDiff>): DiffCounts = DiffCounts(
        files = diffs.size,
        additions = diffs.sumOf { it.additions.coerceAtLeast(0) },
        deletions = diffs.sumOf { it.deletions.coerceAtLeast(0) },
    )

    /** Parses the patch (2.x) or computes from full contents (1.x), capped at [MAX_LINES]. */
    fun lines(diff: FileDiff): DiffComputation {
        if (diff.patch.isBlank() && diff.before == diff.after) return DiffComputation(emptyList())
        if (diff.patch.isBlank() && (lineCount(diff.before) > MAX_LINES || lineCount(diff.after) > MAX_LINES)) {
            return DiffComputation(emptyList(), truncated = true, tooLarge = true)
        }
        val computed = if (diff.patch.isNotBlank()) {
            DiffLines.parsePatch(diff.patch.replace("\r\n", "\n").replace('\r', '\n'))
        } else {
            DiffLines.compute(diff.before, diff.after)
        }
        return if (computed.size > MAX_LINES) {
            DiffComputation(computed.subList(0, MAX_LINES), truncated = true)
        } else {
            DiffComputation(computed)
        }
    }

    private fun lineCount(text: String): Int = if (text.isEmpty()) 0 else text.count { it == '\n' } + 1

    fun meta(diff: FileDiff): DiffFileMeta {
        val patch = diff.patch
        val renamedFrom = RENAME_FROM.find(patch)?.groupValues?.getOrNull(1)?.trim()
        val binary = BINARY.containsMatchIn(patch)
        val status = when {
            renamedFrom != null -> DiffFileStatus.RENAMED
            NEW_FILE.containsMatchIn(patch) -> DiffFileStatus.ADDED
            DELETED_FILE.containsMatchIn(patch) -> DiffFileStatus.DELETED
            binary -> DiffFileStatus.BINARY
            patch.isNotBlank() -> DiffFileStatus.MODIFIED
            diff.before.isEmpty() && diff.after.isNotEmpty() -> DiffFileStatus.ADDED
            diff.after.isEmpty() && diff.before.isNotEmpty() -> DiffFileStatus.DELETED
            else -> DiffFileStatus.MODIFIED
        }
        return DiffFileMeta(status, if (status == DiffFileStatus.RENAMED) renamedFrom else null)
    }

    /**
     * Folds long unchanged runs, keeping [CONTEXT_EDGE] lines at every edge. [expanded] holds the
     * [DiffRow.Gap.gapKey]s the user opened; those runs render in full again.
     */
    fun collapse(lines: List<DiffLine>, expanded: Set<Int> = emptySet()): List<DiffRow> {
        val out = ArrayList<DiffRow>(lines.size)
        var i = 0
        while (i < lines.size) {
            if (lines[i].kind != DiffKind.CONTEXT) {
                out.add(DiffRow.Line(lines[i], "l:$i"))
                i++
                continue
            }
            val start = i
            while (i < lines.size && lines[i].kind == DiffKind.CONTEXT) i++
            val before = if (start == 0) 0 else CONTEXT_EDGE
            val after = if (i == lines.size) 0 else CONTEXT_EDGE
            val gapKey = start + before
            if (i - start <= MIN_GAP || gapKey in expanded) {
                for (j in start until i) out.add(DiffRow.Line(lines[j], "l:$j"))
                continue
            }
            for (j in start until start + before) out.add(DiffRow.Line(lines[j], "l:$j"))
            val hiddenEnd = i - after
            out.add(DiffRow.Gap(hidden = hiddenEnd - gapKey, gapKey = gapKey, key = "g:$gapKey"))
            for (j in hiddenEnd until i) out.add(DiffRow.Line(lines[j], "l:$j"))
        }
        return out
    }

    /**
     * A unified patch for "Ask agent" / copying when the server sent full contents (1.x). The
     * trailing newline is trimmed so it embeds cleanly in a fenced composer block.
     */
    fun unifiedPatch(diff: FileDiff, computed: List<DiffLine>? = null): String {
        if (diff.patch.isNotBlank()) return diff.patch.trimEnd('\n')
        val lines = computed ?: lines(diff).lines
        if (lines.isEmpty()) return ""
        val oldCount = if (diff.before.isEmpty()) 0 else diff.before.split("\n").size
        val newCount = if (diff.after.isEmpty()) 0 else diff.after.split("\n").size
        return buildString {
            appendLine("--- a/${diff.file}")
            appendLine("+++ b/${diff.file}")
            appendLine("@@ -1,$oldCount +1,$newCount @@")
            lines.forEach { line ->
                append(
                    when (line.kind) {
                        DiffKind.ADD -> "+"
                        DiffKind.DEL -> "-"
                        DiffKind.CONTEXT -> " "
                    },
                )
                appendLine(line.text)
            }
        }.trimEnd('\n')
    }

    private val RENAME_FROM = Regex("(?m)^rename from (.+)$")
    private val NEW_FILE = Regex("(?m)^new file mode ")
    private val DELETED_FILE = Regex("(?m)^deleted file mode ")
    private val BINARY = Regex("(?m)^(Binary files .* differ|GIT binary patch)")
}
