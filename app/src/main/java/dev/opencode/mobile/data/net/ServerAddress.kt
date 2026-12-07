package dev.opencode.mobile.data.net

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What the user typed into a server-address field, checked and normalised for Retrofit. */
sealed interface ServerAddressCheck {
    /** [url] has a supported scheme, a host and no trailing slash (Retrofit appends it). */
    data class Valid(val url: String) : ServerAddressCheck

    /** [message] is the actionable sentence shown under the field. */
    data class Invalid(val message: String) : ServerAddressCheck
}

/**
 * One place that turns whatever is in the URL field into a Retrofit base URL, so a saved server can
 * never make `Retrofit.baseUrl` throw (the old form started at "http://" and a cleared field then
 * crashed the app when prompts refreshed).
 *
 * Accepted input: `host`, `host:port`, `host/path`, or a full `http(s)://` URL. A bare `*.ts.net`
 * name gets `https://` because that is what Tailscale Serve exposes; everything else defaults to
 * plain `http://`, which is what opencode listens on.
 */
object ServerAddress {

    /** The URL the HTTP clients fall back to for a saved server we can no longer parse. */
    const val FALLBACK_BASE = "http://127.0.0.1:9/"

    private val schemePattern = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
    private val httpScheme = Regex("^https?$", RegexOption.IGNORE_CASE)

    fun check(raw: String): ServerAddressCheck {
        val input = raw.trim()
        if (input.isEmpty()) {
            return ServerAddressCheck.Invalid("Enter the address of your Mac, for example http://100.x.y.z:4096")
        }
        if (input.length > 2048) {
            return ServerAddressCheck.Invalid("That address is too long.")
        }
        if (input.any { it.isWhitespace() }) {
            return ServerAddressCheck.Invalid("The address can't contain spaces.")
        }

        val hasScheme = schemePattern.containsMatchIn(input)
        if (hasScheme) {
            val scheme = input.substringBefore("://")
            if (!httpScheme.matches(scheme)) {
                return ServerAddressCheck.Invalid(
                    "Use http:// or https://. opencode serves plain HTTP unless it sits behind HTTPS (for example Tailscale Serve).",
                )
            }
        }

        explicitPort(input)?.let { port ->
            if (port.isEmpty()) {
                return ServerAddressCheck.Invalid("Add a port number after the colon, or remove the colon.")
            }
            val number = port.toIntOrNull()
            if (number == null || number !in 1..65535) {
                return ServerAddressCheck.Invalid("The port must be a number between 1 and 65535.")
            }
        }

        val candidate = if (hasScheme) input else "${if (isTailscaleName(input)) "https" else "http"}://$input"
        val url = candidate.toHttpUrlOrNull()
            ?: return ServerAddressCheck.Invalid(
                "That doesn't look like a web address. Use host:port (for example 100.x.y.z:4096) or a full http:// URL.",
            )
        if (url.host.isBlank() || url.host == "\u0000") {
            return ServerAddressCheck.Invalid("Enter the Mac's hostname or IP address.")
        }
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            return ServerAddressCheck.Invalid("Remove the username and password from the address — sign-in is set below.")
        }
        if (url.query != null || url.fragment != null) {
            return ServerAddressCheck.Invalid("Remove the ?query or #fragment from the address; use the host and port only.")
        }
        if (url.port == 0) {
            return ServerAddressCheck.Invalid("The port must be a number between 1 and 65535.")
        }
        return ServerAddressCheck.Valid(url.toString().trimEnd('/'))
    }

    /** The normalised URL, or null when [raw] is not a usable address. */
    fun normalized(raw: String): String? = (check(raw) as? ServerAddressCheck.Valid)?.url

    /** A URL that is always safe to hand to Retrofit/OkHttp, even for an unreadable saved value. */
    fun requestBase(raw: String): String = normalized(raw)?.plus("/") ?: FALLBACK_BASE

    /** The host of an address, or null when it can't be parsed. */
    fun host(raw: String): String? {
        val input = raw.trim()
        if (input.isEmpty()) return null
        val candidate = if (schemePattern.containsMatchIn(input)) input else "http://$input"
        return candidate.toHttpUrlOrNull()?.host
    }

    /** The effective port (80/443 when omitted), or null when the address can't be parsed. */
    fun port(raw: String): Int? {
        val input = raw.trim()
        if (input.isEmpty()) return null
        val candidate = if (schemePattern.containsMatchIn(input)) input else "http://$input"
        return candidate.toHttpUrlOrNull()?.port
    }

    /** Address without the `http://` prefix, for cards. `https://` is kept as a security signal. */
    fun display(raw: String): String {
        val normalized = normalized(raw) ?: raw.trim()
        return normalized.removePrefix("http://")
    }

    /** A short, human name for a server whose Name field was left empty. */
    fun suggestName(raw: String): String {
        val host = host(raw) ?: raw.trim()
        if (host.isBlank()) return "Mac"
        val clean = host.removeSuffix(".").removeSuffix(".local")
        return if (clean.endsWith(".ts.net", ignoreCase = true)) clean.substringBefore('.') else clean
    }

    /**
     * Builds an address from the Tailscale/host form. [host] may carry a scheme (it wins); [port]
     * may be empty, in which case the scheme's default port is used.
     */
    fun fromHost(host: String, port: String, https: Boolean): ServerAddressCheck {
        val rawHost = host.trim()
        if (rawHost.isEmpty()) return ServerAddressCheck.Invalid("Enter the Mac's hostname or Tailscale address.")
        val rawPort = port.trim()
        if (rawPort.isNotEmpty() && rawPort.any { !it.isDigit() }) {
            return ServerAddressCheck.Invalid("The port must be a number between 1 and 65535.")
        }
        val target = if (schemePattern.containsMatchIn(rawHost)) rawHost else "${if (https) "https" else "http"}://$rawHost"
        return check(if (rawPort.isEmpty()) target else "$target:$rawPort")
    }

    private fun isTailscaleName(input: String): Boolean {
        val authority = input.substringAfter("://", input)
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        val host = if (authority.startsWith("[")) {
            authority.substringBefore(']')
        } else {
            authority.substringBefore(':')
        }
        return host.lowercase().removeSuffix("]").endsWith(".ts.net")
    }

    /** The text after the authority's colon, `""` for a trailing colon, or null when there is no port. */
    private fun explicitPort(input: String): String? {
        val authority = input.substringAfter("://", input)
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        if (authority.startsWith("[")) {
            val after = authority.substringAfter(']', "")
            return if (after.startsWith(":")) after.drop(1) else null
        }
        if (authority.count { it == ':' } != 1) return null
        return authority.substringAfter(':')
    }
}
