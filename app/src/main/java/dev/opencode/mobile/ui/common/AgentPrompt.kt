package dev.opencode.mobile.ui.common

/**
 * Builds the draft prompt that "Ask agent" puts in the chat composer. Every source gets a short
 * provenance header plus one fenced block, capped at [MAX_CHARS] so a huge log or diff can't blow up
 * the composer.
 */
object AgentPrompt {
    const val MAX_CHARS = 12_000
    private const val TRUNCATED = "\n… (truncated)"

    fun editor(path: String, startLine: Int, endLine: Int, code: String, language: String): String {
        val lines = if (startLine == endLine) "line $startLine" else "lines $startLine-$endLine"
        return fenced("File: $path ($lines)", language, code)
    }

    fun terminal(text: String): String = fenced("Terminal output:", "console", text)

    fun diff(path: String, patch: String): String = fenced("Changes in: $path", "diff", patch)

    fun logcat(text: String): String = fenced("Android logcat:", "log", text)

    private fun fenced(header: String, language: String, body: String): String {
        val opening = "$header\n```$language\n"
        val closing = "\n```"
        val room = (MAX_CHARS - opening.length - closing.length - TRUNCATED.length).coerceAtLeast(0)
        val truncated = body.length > room
        val kept = if (truncated) body.substring(0, room) else body
        return opening + kept + (if (truncated) TRUNCATED else "") + closing
    }
}
