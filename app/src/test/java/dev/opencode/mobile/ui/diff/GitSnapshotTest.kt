package dev.opencode.mobile.ui.diff

import dev.opencode.mobile.data.net.GitBranch
import dev.opencode.mobile.data.net.GitChange
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class GitSnapshotTest {
    @Test
    fun roundTripsTheOfflineSnapshot() {
        val snapshot = GitSnapshot(
            branch = "feature/ui-4",
            branches = listOf(GitBranch("feature/ui-4", true), GitBranch("main")),
            changes = listOf(
                GitChange(' ', 'M', "src/App.kt"),
                GitChange('R', ' ', "pkg/New.kt", originalPath = "old.kt"),
                GitChange('?', '?', "notes with space.md"),
            ),
        )
        val encoded = Json.encodeToString(GitSnapshot.serializer(), snapshot)
        val decoded = Json.decodeFromString(GitSnapshot.serializer(), encoded)
        assertEquals(snapshot, decoded)
        assertEquals(listOf("old.kt", "pkg/New.kt"), decoded.changes[1].paths)
    }
}
