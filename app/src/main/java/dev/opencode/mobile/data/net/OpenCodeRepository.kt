package dev.opencode.mobile.data.net

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

data class OcEvent(
    val type: String,
    val data: JsonElement? = null,
)

class OpenCodeRepository {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    private val lock = Any()
    private val apiCache = mutableMapOf<String, OpenCodeApi>()
    private val clientCache = mutableMapOf<String, OkHttpClient>()
    private val streams = mutableMapOf<String, SseStream>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun apiFor(server: ServerConfig, cache: Boolean = true): OpenCodeApi = synchronized(lock) {
        if (cache) {
            apiCache.getOrPut(server.id) { build(server) }
        } else {
            build(server)
        }
    }

    /**
     * A throwaway client for "Test connection": built from exactly what's in the dialog, never cached.
     * (Keyed by id, an unsaved server — id "" — used to reuse whichever URL and password were probed
     * first, and an edited one its old ones.)
     */
    fun probeApi(server: ServerConfig): OpenCodeApi = build(server, apiHttpClient(server))

    /** Drops cached clients for a server whose URL or credentials changed (or that was removed). */
    fun forget(serverId: String) = synchronized(lock) {
        apiCache.remove(serverId)
        clientCache.remove(serverId)
    }

    private fun build(server: ServerConfig, client: OkHttpClient = httpClient(server)): OpenCodeApi {
        val retrofit = Retrofit.Builder()
            .baseUrl(baseUrl(server))
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        val v1 = retrofit.create(OpenCodeV1Api::class.java)
        val v2 = retrofit.create(OpenCodeV2Api::class.java)
        return OpenCodeApi(server, v1, v2, client)
    }

    fun events(server: ServerConfig, projectDir: String? = null): Flow<OcEvent> = flow {
        val key = "${server.id}|${projectDir ?: ""}"
        val stream = synchronized(lock) {
            val existing = streams.getOrPut(key) {
                SseStream(MutableSharedFlow(extraBufferCapacity = 128, onBufferOverflow = BufferOverflow.DROP_OLDEST))
            }
            existing.refs++
            if (existing.job == null) {
                val job = scope.launch {
                    runCatching {
                        rawEvents(server, projectDir).collect { existing.shared.emit(it) }
                    }
                }
                job.invokeOnCompletion {
                    synchronized(lock) {
                        val current = streams[key]
                        if (current != null && current.job === job) current.job = null
                    }
                }
                existing.job = job
            }
            existing
        }
        try {
            stream.shared.collect { emit(it) }
        } finally {
            synchronized(lock) {
                val current = streams[key]
                if (current != null) {
                    current.refs--
                    if (current.refs <= 0) {
                        current.job?.cancel()
                        streams.remove(key)
                    }
                }
            }
        }
    }

    private class SseStream(
        val shared: MutableSharedFlow<OcEvent>,
        var refs: Int = 0,
        var job: Job? = null,
    )

    private fun rawEvents(server: ServerConfig, projectDir: String?): Flow<OcEvent> = callbackFlow {
        // A saved address we can't parse would otherwise make the SSE client retry a loopback
        // fallback forever. End the stream quietly; the connection chip/diagnosis explains the address.
        if (ServerAddress.normalized(server.baseUrl) == null) {
            close()
            return@callbackFlow
        }
        // Dedicated client so cancelling the stream cannot break the shared API client.
        val client = newHttpClient(server)
        val protocol = apiFor(server).protocol()
        val url = buildString {
            append(baseUrl(server))
            when (protocol) {
                Protocol.V1 -> append("event")
                Protocol.V2 -> append("api/event")
            }
            if (projectDir != null) {
                if (protocol == Protocol.V1) {
                    append("?directory=")
                    append(java.net.URLEncoder.encode(projectDir, "UTF-8"))
                } else {
                    append("?location[directory]=")
                    append(java.net.URLEncoder.encode(projectDir, "UTF-8"))
                }
            }
        }
        val request = Request.Builder()
            .url(url)
            .header("Authorization", Credentials.basic(server.username, server.password))
            .header("Accept", "text/event-stream")
            .build()
        val factory = EventSources.createFactory(client)
        var closed = false

        val listener = ReconnectingListener(
            client = client,
            request = request,
            factory = factory,
            isClosed = { closed },
            protocol = protocol,
            onEvent = { trySend(it) },
        )
        factory.newEventSource(request, listener)

        awaitClose {
            closed = true
            client.dispatcher.cancelAll()
            client.connectionPool.evictAll()
        }
    }

    private class ReconnectingListener(
        private val client: OkHttpClient,
        private val request: Request,
        private val factory: EventSource.Factory,
        private val isClosed: () -> Boolean,
        private val protocol: Protocol,
        private val onEvent: (OcEvent) -> Unit,
    ) : EventSourceListener() {

        private var backoff = 1000L

        /** opencode 2.x streaming events → live message patches (stateful: tool names, step info). */
        private val liveEvents = V2LiveEvents()

        private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

        override fun onOpen(eventSource: EventSource, response: Response) {
            backoff = 1000L
        }

        override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
            val payload = runCatching { Json.parseToJsonElement(data) }.getOrNull()
            if (protocol == Protocol.V2) {
                if (payload is JsonObject) {
                    val v2Type = payload["type"]?.jsonPrimitive?.contentOrNull ?: type ?: "event"
                    val props = payload["data"] as? JsonObject
                    val created = (payload["created"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                    val live = runCatching { liveEvents.map(v2Type, created, props) }.getOrNull()
                    if (live != null) live.forEach(onEvent) else mapV2Event(v2Type, props, json)?.let(onEvent)
                }
                return
            }
            val eventType = if (payload is JsonObject) {
                payload["type"]?.jsonPrimitive?.contentOrNull
            } else {
                type
            }
            val props = if (payload is JsonObject) payload["properties"] else payload
            onEvent(OcEvent(eventType ?: type ?: "event", props))
        }

        override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
            if (isClosed()) return
            client.dispatcher.executorService.execute {
                try {
                    Thread.sleep(backoff)
                } catch (_: InterruptedException) {
                    return@execute
                }
                if (isClosed()) return@execute
                runCatching { factory.newEventSource(request, this) }
            }
            backoff = (backoff * 2).coerceAtMost(10_000L)
        }
    }

    /**
     * The one place a saved address becomes a Retrofit base URL. An unreadable saved value (for
     * example a scheme-less row from an old build) uses a harmless loopback fallback instead of
     * letting `Retrofit.baseUrl` throw and take the whole screen down.
     */
    private fun baseUrl(server: ServerConfig): String = ServerAddress.requestBase(server.baseUrl)

    private fun newHttpClient(server: ServerConfig): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header("Authorization", Credentials.basic(server.username, server.password))
                .build()
            chain.proceed(req)
        }
        .build()

    /**
     * API client (shared, cached). Adds a one-shot retry for idempotent GETs: Tailscale/keep-alive
     * blips surface as `unexpected end of stream`, which would otherwise bubble up as a UI error.
     * SSE streams (`Accept: text/event-stream`) are excluded — they have their own reconnect logic.
     */
    private fun apiHttpClient(server: ServerConfig): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header("Authorization", Credentials.basic(server.username, server.password))
                .build()
            chain.proceed(req)
        }
        .addInterceptor { chain ->
            val req = chain.request()
            val isStream = req.header("Accept")?.contains("text/event-stream") == true
            val isFileRead = req.url.encodedPath.contains("/fs/read/")
            if (isStream || isFileRead || req.method != "GET") return@addInterceptor chain.proceed(req)
            // Buffer the body so a mid-stream cut ("unexpected end of stream") is caught and retried
            // once on a fresh connection, instead of surfacing as a UI error.
            var attempt = 0
            while (true) {
                try {
                    val resp = chain.proceed(req)
                    val body = resp.body ?: return@addInterceptor resp
                    val bytes = body.bytes()
                    return@addInterceptor resp.newBuilder()
                        .body(bytes.toResponseBody(body.contentType()))
                        .build()
                } catch (e: java.io.IOException) {
                    if (attempt++ >= 1) throw e
                }
            }
            throw java.io.IOException("GET retry exhausted")
        }
        .build()

    private fun httpClient(server: ServerConfig): OkHttpClient {
        val cached = synchronized(lock) { clientCache[server.id] }
        if (cached != null) return cached
        val client = apiHttpClient(server)
        synchronized(lock) { clientCache[server.id] = client }
        return client
    }
}