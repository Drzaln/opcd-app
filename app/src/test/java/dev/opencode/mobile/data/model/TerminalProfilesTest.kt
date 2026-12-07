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
}
