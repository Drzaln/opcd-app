package dev.opencode.mobile.data.net

/** A failure the user can act on: what happened, and what to do next. */
data class ProbeProblem(val title: String, val advice: String)

/**
 * Turns transport/HTTP errors into the two lines the server form and the connection chip show.
 * Pure on purpose: the same wording is unit-tested and reused by [AppViewModel.probe] and the
 * connection watch. The raw error stays available separately for a details line.
 */
object ProbeErrors {

    fun describe(error: String?, type: String? = null): ProbeProblem? {
        val detail = error?.trim().orEmpty()
        val kind = type.orEmpty()
        if (detail.isEmpty() && kind.isEmpty()) return null
        val lower = detail.lowercase()
        return when {
            Regex("""\b40[13]\b""").containsMatchIn(detail) ||
                lower.contains("unauthorized") || lower.contains("forbidden") ->
                ProbeProblem(
                    "Wrong username or password",
                    "opencode answered but refused the login. Check the password set on the Mac.",
                )

            lower.contains("unable to resolve host") ||
                lower.contains("no address associated") ||
                lower.contains("nodename nor servname") ||
                lower.contains("name or service not known") ||
                kind.endsWith("UnknownHostException") ->
                ProbeProblem(
                    "Can't find that address",
                    "Check the spelling, or use the Mac's Tailscale 100.x address. MagicDNS names only resolve while Tailscale is on.",
                )

            lower.contains("cleartext") ->
                ProbeProblem(
                    "Use http:// or https://",
                    "Android blocked this request. Use http:// for a LAN address, or https:// for Tailscale Serve.",
                )

            lower.contains("certificate") || lower.contains("ssl") || lower.contains("trust anchor") ||
                lower.contains("certpath") ->
                ProbeProblem(
                    "The HTTPS certificate didn't verify",
                    "For Tailscale Serve use the full https://<mac>.ts.net address; for a direct opencode port use http://.",
                )

            lower.contains("timeout") || lower.contains("timed out") || kind.contains("Timeout") ->
                ProbeProblem(
                    "The Mac didn't answer",
                    "It may be asleep or off Tailscale. Wake it, check it's online, then test again.",
                )

            lower.contains("refused") || lower.contains("econnrefused") ->
                ProbeProblem(
                    "Nothing is listening there",
                    "The Mac answered but opencode isn't running on that port. Start it on the Mac and test again.",
                )

            Regex("""\bHTTP 5\d\d\b""").containsMatchIn(detail) ->
                ProbeProblem(
                    "opencode returned an error",
                    "The server is running but the health check failed. Check the opencode log on the Mac.",
                )

            Regex("""\bHTTP 404\b""").containsMatchIn(detail) ->
                ProbeProblem(
                    "That doesn't look like opencode",
                    "The address answered but has no opencode health endpoint. Check the port and path.",
                )

            lower.contains("failed to connect") || kind.endsWith("ConnectException") ->
                ProbeProblem(
                    "Can't reach that server",
                    "Check the Mac is awake and on the same network or Tailscale, and that opencode is running on that port.",
                )

            else ->
                ProbeProblem(
                    "Couldn't connect",
                    "Check the address and password, and that opencode is running on the Mac.",
                )
        }
    }
}
