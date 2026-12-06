package dev.opencode.mobile.data.model

import kotlinx.serialization.Serializable

/**
 * A saved terminal launch: command + args + cwd + env. `command == null` uses the server's default
 * shell; `cwd == null` uses the project folder. Stored locally only (env may contain secrets).
 */
@Serializable
data class TerminalProfile(
    val id: String,
    val name: String,
    val command: String? = null,
    val args: List<String> = emptyList(),
    val cwd: String? = null,
    val env: Map<String, String> = emptyMap(),
    val loginShell: Boolean = false,
) {
    val summary: String
        get() = (command ?: "default shell") + args.joinToString("") { " $it" } + (cwd?.let { " · $it" } ?: " · project")
}
