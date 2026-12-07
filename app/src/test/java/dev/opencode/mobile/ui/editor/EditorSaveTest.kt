package dev.opencode.mobile.ui.editor

import dev.opencode.mobile.data.net.EditorFiles
import dev.opencode.mobile.data.net.LoadedFile
import dev.opencode.mobile.ui.common.DiffKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The editor's save contract: hashes are SHA-256 of the UTF-8 bytes, and a refused save still shows
 * a usable Mac → local diff (including when the Mac-side copy is gone). */
class EditorSaveTest {
    @Test
    fun sha256MatchesTheKnownVector() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", EditorFiles.sha256("abc"))
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", EditorFiles.sha256(""))
    }

    @Test
    fun sha256HashesUtf8BytesNotCharacters() {
        val text = "héllo → 世界"
        val expected = java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, EditorFiles.sha256(text))
    }

    @Test
    fun conflictDiffWithoutRemoteStillShowsLocalLines() {
        val conflict = SaveConflict(path = "src/main.ts", local = "const a = 1\nconst b = 2\n", remote = null)
        val added = conflict.diff.filter { it.kind == DiffKind.ADD }.map { it.text }
        assertTrue(added.contains("const a = 1"))
        assertTrue(added.contains("const b = 2"))
    }

    @Test
    fun conflictDiffComparesTheMacCopyWithTheLocalCopy() {
        val remote = LoadedFile("src/main.ts", "const a = 1\n", "remote-hash")
        val conflict = SaveConflict("src/main.ts", "const a = 1\nconst b = 2\n", remote)
        val added = conflict.diff.filter { it.kind == DiffKind.ADD }.map { it.text }
        val removed = conflict.diff.filter { it.kind == DiffKind.DEL }.map { it.text }
        assertEquals(listOf("const b = 2"), added)
        assertTrue(removed.isEmpty())
    }

    @Test
    fun conflictDiffHandlesIdenticalCopies() {
        val remote = LoadedFile("a.txt", "same\n", "hash")
        val conflict = SaveConflict("a.txt", "same\n", remote)
        assertTrue(conflict.diff.none { it.kind != DiffKind.CONTEXT })
    }
}
