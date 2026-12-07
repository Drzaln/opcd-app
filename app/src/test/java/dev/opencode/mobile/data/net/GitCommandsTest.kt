package dev.opencode.mobile.data.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitCommandsTest {

    @Test
    fun parsesBranchListAndMarksCurrent() {
        val branches = GitRunner.parseBranches(
            "* main\n  feature/ui-4\n+ worktree-branch\n  release/1.0\n* (HEAD detached at abc123)\n",
        )
        assertEquals(listOf("main", "feature/ui-4", "worktree-branch", "release/1.0"), branches.map { it.name })
        assertEquals(listOf("main"), branches.filter { it.current }.map { it.name })
    }

    @Test
    fun commitCommandStagesOnlyForAll() {
        val staged = GitRunner.commitCommand(GitCommitMode.STAGED, "fix: diff pane")
        assertFalse("staged-only commit must not add -A", staged.contains("add -A"))
        assertTrue(staged.contains("commit -q -m 'fix: diff pane'"))

        val all = GitRunner.commitCommand(GitCommitMode.ALL, "fix: diff pane")
        assertTrue(all.startsWith("${GitRunner.GIT} add -A && "))
        assertTrue(all.contains("commit -q -m 'fix: diff pane'"))
    }

    @Test
    fun commitCommandRejectsBlankMessages() {
        assertFalse(GitRunner.isValidCommitMessage("  \n"))
        assertFalse(GitRunner.isValidCommitMessage("a\u0000b"))
        assertTrue(GitRunner.isValidCommitMessage("fix: ok"))
        assertThrows { GitRunner.commitCommand(GitCommitMode.STAGED, "") }
    }

    @Test
    fun discardUsesCleanForUntrackedAndRestoreForTracked() {
        val tracked = GitRunner.discardPaths(listOf("src/a.kt"), untracked = false)
        assertTrue(tracked.contains("restore --worktree -- './src/a.kt'"))
        assertFalse(tracked.contains("clean -f"))

        val untracked = GitRunner.discardPaths(listOf("notes.md"), untracked = true)
        assertTrue(untracked.contains("clean -f -- './notes.md'"))
        assertFalse(untracked.contains("restore"))
    }

    @Test
    fun discardOfARenameCarriesBothPaths() {
        val change = GitRunner.parseStatus("R  old.kt -> pkg/New.kt\n").single()
        val command = GitRunner.discardPaths(change.paths, change.untracked)
        assertTrue(command.contains("'./old.kt'"))
        assertTrue(command.contains("'./pkg/New.kt'"))
    }

    @Test
    fun branchCommandsValidateNames() {
        assertTrue(GitRunner.switchBranchCommand("feature/x").contains("checkout 'feature/x'"))
        assertTrue(GitRunner.createBranchCommand("feature/x").contains("checkout -b 'feature/x'"))
        assertFalse(GitRunner.isValidBranch("-evil"))
        assertFalse(GitRunner.isValidBranch("a..b"))
        assertThrows { GitRunner.switchBranchCommand("../evil") }
        assertThrows { GitRunner.createBranchCommand("") }
    }

    private fun assertThrows(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected an exception")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
