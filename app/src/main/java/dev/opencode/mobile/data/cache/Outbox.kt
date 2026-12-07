package dev.opencode.mobile.data.cache

import dev.opencode.mobile.data.model.SendMessageBody
import dev.opencode.mobile.data.net.OpenCodeRepository
import dev.opencode.mobile.data.net.ServerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.IOException
import java.util.UUID

/** A prompt typed while the server was unreachable, waiting to be sent. */
@Serializable
data class OutboxItem(
    val id: String = UUID.randomUUID().toString(),
    val serverId: String,
    val sessionId: String,
    val directory: String? = null,
    val body: SendMessageBody,
    val text: String,
    val createdAt: Long = System.currentTimeMillis(),
    /** Set when the server answered but refused it (shown in the chat, never retried automatically). */
    val error: String? = null,
)

/**
 * Ordering/merging rules for the outbox, kept pure so they can be unit-tested without Android.
 *
 * The queue is always sent oldest-first. A refusal from the server stops the flush there: later
 * prompts may depend on the refused one (same conversation), so they stay queued instead of
 * arriving out of order.
 */
object OutboxLogic {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(items: List<OutboxItem>): String = json.encodeToString(items)

    fun decode(raw: String?): List<OutboxItem> =
        raw?.let { runCatching { json.decodeFromString<List<OutboxItem>>(it) }.getOrNull() }.orEmpty()

    /** Disk copy + anything queued while it loaded, one per id (the in-memory copy wins), oldest first. */
    fun merge(saved: List<OutboxItem>, current: List<OutboxItem>): List<OutboxItem> =
        (current + saved).distinctBy { it.id }.sortedWith(order)

    /** Items the next flush may send for [serverId], oldest first; failed items are skipped. */
    fun pending(items: List<OutboxItem>, serverId: String): List<OutboxItem> =
        items.filter { it.serverId == serverId && it.error == null }.sortedWith(order)

    /** Everything queued for [serverId] (including refused items), oldest first, for ordered flush. */
    fun ordered(items: List<OutboxItem>, serverId: String): List<OutboxItem> =
        items.filter { it.serverId == serverId }.sortedWith(order)

    /**
     * Waiting items that may be sent now: anything behind a refused prompt in the same session is
     * held back (it was typed as a follow-up), while other sessions/projects keep going.
     */
    fun sendable(items: List<OutboxItem>, serverId: String): List<OutboxItem> {
        val blocked = mutableSetOf<String>()
        val result = mutableListOf<OutboxItem>()
        for (item in ordered(items, serverId)) {
            if (item.error != null) {
                blocked += item.sessionId
                continue
            }
            if (item.sessionId !in blocked) result += item
        }
        return result
    }

    fun hasPending(items: List<OutboxItem>, serverId: String): Boolean =
        items.any { it.serverId == serverId && it.error == null }

    fun failed(items: List<OutboxItem>): List<OutboxItem> = items.filter { it.error != null }

    fun withError(items: List<OutboxItem>, id: String, error: String): List<OutboxItem> =
        items.map { if (it.id == id) it.copy(error = error) else it }

    fun without(items: List<OutboxItem>, id: String): List<OutboxItem> = items.filterNot { it.id == id }

    fun cleared(items: List<OutboxItem>, id: String): List<OutboxItem> =
        items.map { if (it.id == id) it.copy(error = null) else it }

    private val order = compareBy<OutboxItem>({ it.createdAt }, { it.id })
}

/**
 * Prompts queued while offline. Kept on disk (survives the app being killed) and sent in order the
 * next time the server answers — the connection watch and the chat's stream reconnect both call
 * [flush]. A network failure stops the flush and leaves the rest queued; an HTTP error marks that
 * item failed (and stops the flush, so the rest keep their order) until the user retries/deletes it.
 */
class Outbox(private val cache: CacheStore, private val repository: OpenCodeRepository) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val saveLock = Mutex()
    private val _items = MutableStateFlow<List<OutboxItem>>(emptyList())
    val items: StateFlow<List<OutboxItem>> = _items

    init {
        scope.launch {
            val saved = OutboxLogic.decode(cache.get(OUTBOX_KEY))
            _items.update { current -> OutboxLogic.merge(saved, current) }
        }
    }

    fun add(item: OutboxItem) {
        _items.update { OutboxLogic.merge(it, listOf(item)) }
        save()
    }

    fun remove(id: String) {
        _items.update { OutboxLogic.without(it, id) }
        save()
    }

    /** Clears an item's error so the next flush tries it again. */
    fun retry(id: String, server: ServerConfig) {
        _items.update { OutboxLogic.cleared(it, id) }
        save()
        flush(server)
    }

    fun countFor(serverId: String): Int = OutboxLogic.pending(_items.value, serverId).size

    fun flush(server: ServerConfig) {
        if (!OutboxLogic.hasPending(_items.value, server.id)) return
        scope.launch {
            lock.withLock {
                val api = repository.apiFor(server)
                // Per conversation, a refused prompt blocks the prompts behind it: they were typed
                // as a follow-up, so sending them out of order would be wrong. Other sessions and
                // projects are independent and still go out.
                val blockedSessions = mutableSetOf<String>()
                for (item in OutboxLogic.sendable(_items.value, server.id)) {
                    if (item.sessionId in blockedSessions) continue
                    try {
                        val response = api.sendMessageAsync(item.sessionId, item.body, item.directory)
                        if (response.isSuccessful) {
                            // Persist the removal before the next send: after a crash, an answered
                            // prompt must not be sent twice just because the save was still queued.
                            removeNow(item.id)
                        } else {
                            val body = runCatching { response.errorBody()?.string() }.getOrNull().orEmpty().take(200)
                            markFailedNow(item.id, "HTTP ${response.code()} $body".trim())
                            blockedSessions += item.sessionId
                        }
                    } catch (e: HttpException) {
                        markFailedNow(item.id, "HTTP ${e.code()}")
                        blockedSessions += item.sessionId
                    } catch (e: IOException) {
                        return@withLock // still unreachable: keep the rest for next time
                    } catch (e: Exception) {
                        markFailedNow(item.id, e.message ?: e.javaClass.simpleName)
                        blockedSessions += item.sessionId
                    }
                }
            }
        }
    }

    private suspend fun markFailedNow(id: String, error: String) {
        _items.update { OutboxLogic.withError(it, id, error) }
        saveNow()
    }

    private suspend fun removeNow(id: String) {
        _items.update { OutboxLogic.without(it, id) }
        saveNow()
    }

    /**
     * Serialized, and reads the current snapshot when it finally writes: an older save can never
     * land after a newer one and resurrect a removed prompt.
     */
    private fun save() {
        scope.launch { saveNow() }
    }

    private suspend fun saveNow() {
        saveLock.withLock {
            cache.put(OUTBOX_KEY, OutboxLogic.encode(_items.value))
        }
    }

    private companion object {
        const val OUTBOX_KEY = CachePolicy.OUTBOX_KEY
    }
}
