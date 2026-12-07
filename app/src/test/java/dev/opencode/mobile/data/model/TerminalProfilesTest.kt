package dev.opencode.mobile.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalProfilesTest {
    private fun profile(
        command: String? = null,
        args: List<String> = emptyList(),
        cwd: String? = null,
        env: Map<String, String> = emptyMap(),
        login: Boolean = false,
        name: String = "p",
    ) = TerminalProfile("id", name, command, args, cwd, env, login)

    @Test
    fun parsesArgsOnePerLine() {
        assertEquals(listOf("new", "-A", "-s", "my session"), TerminalProfiles.parseArgs(" new \n\n-A\n-s\nmy session\n"))
    }

    @Test
    fun parsesEnvAndRejectsBadNames() {
        val ok = TerminalProfiles.parseEnv("FOO=bar\n# comment\nPATH_2=/a b:/c\nEMPTY=").getOrThrow()
        assertEquals(mapOf("FOO" to "bar", "PATH_2" to "/a b:/c", "EMPTY" to ""), ok)
        assertTrue(TerminalProfiles.parseEnv("9BAD=x").isFailure)
        assertTrue(TerminalProfiles.parseEnv("NO_EQUALS").isFailure)
    }

    @Test
    fun loginFlagOnlyForShells() {
        assertTrue("-l" in TerminalProfiles.argsFor(profile(command = "/bin/zsh", login = true)))
        assertTrue("-l" in TerminalProfiles.argsFor(profile(command = null, login = true)))
        assertFalse("-l" in TerminalProfiles.argsFor(profile(command = "git", args = listOf("status"), login = true)))
        assertEquals(listOf("-l", "-c"), TerminalProfiles.argsFor(profile(command = "bash", args = listOf("-c"), login = true)))
    }

    @Test
    fun loginFlagIsNotDuplicated() {
        assertEquals(listOf("-l"), TerminalProfiles.argsFor(profile(command = "zsh", args = listOf("-l"), login = true)))
        assertEquals(listOf("-l"), TerminalProfiles.argsFor(profile(command = null, args = listOf("-l"), login = true)))
    }

    @Test
    fun envValuesMayContainEqualsAndSpaces() {
        val env = TerminalProfiles.parseEnv("TOKEN=a=b c\n# comment\nEMPTY=").getOrThrow()
        assertEquals("a=b c", env["TOKEN"])
        assertEquals("", env["EMPTY"])
    }

    @Test
    fun rootIsAnAcceptableCwd() {
        assertTrue(TerminalProfiles.isAcceptableCwd("/"))
        assertFalse(TerminalProfiles.isAcceptableCwd("/a/../b"))
    }

    @Test
    fun rejectsTraversalCwd() {
        assertTrue(TerminalProfiles.isAcceptableCwd(null))
        assertTrue(TerminalProfiles.isAcceptableCwd("/Users/rizal/project"))
        assertFalse(TerminalProfiles.isAcceptableCwd("relative/path"))
        assertFalse(TerminalProfiles.isAcceptableCwd("/Users/rizal/../etc"))
    }

    @Test
    fun sanitizesBlankValues() {
        val clean = TerminalProfiles.sanitize(
            profile(command = "  ", args = listOf(" ", "status"), cwd = " ", name = " "),
        )
        assertEquals(null, clean.command)
        assertEquals(listOf("status"), clean.args)
        assertEquals(null, clean.cwd)
        assertEquals("Profile", clean.name)
    }

    @Test
    fun profilePersistenceRoundTripsEverySetting() {
        val saved = TerminalProfile(
            id = "p1",
            name = "tmux",
            command = "tmux",
            args = listOf("new", "-A", "-s", "opencode mobile"),
            cwd = "/Users/me/project",
            env = mapOf("TOKEN" to "a=b c", "EMPTY" to ""),
            loginShell = true,
        )
        val decoded = TerminalProfiles.decodeProfiles(TerminalProfiles.encodeProfiles(listOf(saved)))
        assertEquals(listOf(saved), decoded)
        assertTrue(TerminalProfiles.decodeProfiles(null).isEmpty())
        assertTrue(TerminalProfiles.decodeProfiles("{not json").isEmpty())
    }

    @Test
    fun editingAProfileKeepsItsListPosition() {
        val first = TerminalProfile("a", "First")
        val second = TerminalProfile("b", "Second")
        val edited = second.copy(name = "Renamed")
        val updated = TerminalProfiles.upsert(listOf(first, second), edited)
        assertEquals(listOf("a", "b"), updated.map { it.id })
        assertEquals("Renamed", updated[1].name)
    }

    @Test
    fun addingAProfileAppendsAndDeletingRemovesOnlyThatOne() {
        val first = TerminalProfile("a", "First")
        val added = TerminalProfile("b", "Second")
        val list = TerminalProfiles.upsert(listOf(first), added)
        assertEquals(listOf("a", "b"), list.map { it.id })
        assertEquals(listOf("b"), TerminalProfiles.without(list, "a").map { it.id })
        assertTrue(TerminalProfiles.without(list, "missing").size == 2)
    }
}
