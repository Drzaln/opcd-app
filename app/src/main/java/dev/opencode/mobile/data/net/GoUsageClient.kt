package dev.opencode.mobile.data.net

import dev.opencode.mobile.data.model.GoUsage
import dev.opencode.mobile.data.model.GoUsageEnvelope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** Why a usage call failed, so Settings can say what to do without echoing the key or the body. */
enum class GoUsageFailure {
    INVALID_KEY,
    OFFLINE,
    RATE_LIMITED,
    SERVER,
    MALFORMED,
}

class GoUsageException(
    val failure: GoUsageFailure,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Pure parsing + HTTP wording for the OpenCode Go usage endpoint (`/zen/go/v1/usage` on
 * opencode.ai). Unit-tested; [GoUsageClient] owns the transport.
 */
object GoUsageParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(body: String): GoUsage {
        if (body.isBlank()) {
            throw GoUsageException(GoUsageFailure.MALFORMED, "opencode.ai returned an empty usage response.")
        }
        return try {
            json.decodeFromString<GoUsageEnvelope>(body).usage
        } catch (e: Exception) {
            throw GoUsageException(
                GoUsageFailure.MALFORMED,
                "Unexpected usage response from opencode.ai. Try again in a moment.",
                e,
            )
        }
    }

    fun httpFailure(code: Int): GoUsageException = when (code) {
        401, 403 -> GoUsageException(
            GoUsageFailure.INVALID_KEY,
            "The OpenCode Go key was rejected. Check the key and save it again.",
        )
        429 -> GoUsageException(
            GoUsageFailure.RATE_LIMITED,
            "opencode.ai is rate limiting usage checks. Try again in a minute.",
        )
        in 500..599 -> GoUsageException(
            GoUsageFailure.SERVER,
            "opencode.ai is having trouble (HTTP $code). Try again later.",
        )
        else -> GoUsageException(
            GoUsageFailure.SERVER,
            "Usage request failed (HTTP $code). Try again later.",
        )
    }

    fun offlineFailure(cause: Throwable? = null): GoUsageException = GoUsageException(
        GoUsageFailure.OFFLINE,
        "Can't reach opencode.ai. Check your connection; usage needs internet access.",
        cause,
    )
}

class GoUsageClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun fetch(apiKey: String): GoUsage = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            throw GoUsageException(GoUsageFailure.INVALID_KEY, "Add an OpenCode Go API key first.")
        }
        val request = Request.Builder()
            .url("https://opencode.ai/zen/go/v1/usage")
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/json")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw GoUsageParser.httpFailure(response.code)
                GoUsageParser.parse(body)
            }
        } catch (e: GoUsageException) {
            throw e
        } catch (e: UnknownHostException) {
            throw GoUsageParser.offlineFailure(e)
        } catch (e: SocketTimeoutException) {
            throw GoUsageParser.offlineFailure(e)
        } catch (e: IOException) {
            throw GoUsageParser.offlineFailure(e)
        }
    }
}
