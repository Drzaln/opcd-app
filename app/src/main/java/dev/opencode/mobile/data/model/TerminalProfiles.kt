package dev.opencode.mobile.data.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Pure helpers for the terminal-profile editor; unit-tested. */
object TerminalProfiles {
    private val ENV_KEY = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
    private val SHELLS = setOf("sh", "bash", "zsh", "fish", "ksh", "tcsh", "dash")
    private val json = Json { ignoreUnknownKeys = true }

    /** One argument per line (keeps spaces inside an argument; no shell parsing). */
    fun parseArgs(text: String): List<String> =
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

    fun formatArgs(args: List<String>): String = args.joinToString("\n")

    /** KEY=VALUE per line; blank lines and # comments ignored. Values may contain spaces. */
    fun parseEnv(text: String): Result<Map<String, String>> {
        val result = LinkedHashMap<String, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val split = line.indexOf('=')
            if (split <= 0) return Result.failure(IllegalArgumentException("Use KEY=VALUE, one per line"))
            val key = line.substring(0, split).trim()
            if (!ENV_KEY.matches(key)) return Result.failure(IllegalArgumentException("Invalid variable name: $key"))
            result[key] = line.substring(split + 1)
        }
        return Result.success(result)
    }

    fun formatEnv(env: Map<String, String>): String = env.entries.joinToString("\n") { "${it.key}=${it.value}" }

    /** Adds `-l` for shell (or default-shell) profiles; never logs values. */
    fun argsFor(profile: TerminalProfile): List<String> {
        val args = profile.args.toMutableList()
        if (profile.loginShell) {
            val binary = profile.command?.trim()?.substringAfterLast('/')?.lowercase()
            val isShell = binary == null || binary in SHELLS
            if (isShell && "-l" !in args) args.add(0, "-l")
        }
        return args
    }

    /** Project-relative default is null; an absolute path must not contain traversal segments. */
    fun isAcceptableCwd(cwd: String?): Boolean =
        cwd == null || (cwd.startsWith("/") && cwd.split('/').none { it == ".." })

    fun sanitize(profile: TerminalProfile): TerminalProfile = profile.copy(
        name = profile.name.trim().ifBlank { "Profile" },
        command = profile.command?.trim()?.takeIf { it.isNotEmpty() },
        args = profile.args.map { it.trim() }.filter { it.isNotEmpty() },
        cwd = profile.cwd?.trim()?.takeIf { it.isNotEmpty() },
        env = profile.env.filterKeys { ENV_KEY.matches(it) },
    )

    // ---- Persistence (ServerStore keeps the JSON blob; these keep it one format + unit-tested).

    fun decodeProfiles(raw: String?): List<TerminalProfile> =
        runCatching { json.decodeFromString<List<TerminalProfile>>(raw ?: "[]") }.getOrDefault(emptyList())

    fun encodeProfiles(profiles: List<TerminalProfile>): String = json.encodeToString(profiles)

    /** Replaces a profile in place (an edit keeps its list position), or appends a new one. */
    fun upsert(profiles: List<TerminalProfile>, profile: TerminalProfile): List<TerminalProfile> =
        if (profiles.any { it.id == profile.id }) {
            profiles.map { if (it.id == profile.id) profile else it }
        } else {
            profiles + profile
        }

    fun without(profiles: List<TerminalProfile>, id: String): List<TerminalProfile> =
        profiles.filterNot { it.id == id }
}
