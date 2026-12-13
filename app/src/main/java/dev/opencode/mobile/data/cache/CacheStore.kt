package dev.opencode.mobile.data.cache

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

/** One saved screen payload, keyed by what it shows (`messages:<server>:<session>`, `diff:…`, …). */
@Entity(tableName = "cache")
data class CacheEntry(
    @PrimaryKey val key: String,
    val json: String,
    val updatedAt: Long,
)

/** Key/size/age of a saved entry, for the size cap. Never carries the payload. */
data class CacheEntryMeta(
    val key: String,
    val bytes: Long,
    val updatedAt: Long,
)

/**
 * The cache's rules, kept pure so they can be unit-tested without Room or a Context: 30-day age
 * prune, a 24 MB payload cap with oldest-first eviction, and the outbox as the one exempt key (a
 * queued prompt is user data, not a screen snapshot).
 */
object CachePolicy {
    const val OUTBOX_KEY = "outbox"
    const val MAX_BYTES = 24L * 1024 * 1024
    const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000

    /**
     * One row must stay readable: SQLite hands it back through a CursorWindow, and a payload above
     * it fails with "Row too big to fit into CursorWindow" — `get` then returns nothing and the
     * saved copy is lost while still taking cache space. Keep a margin under the platform's window.
     */
    const val MAX_PAYLOAD_BYTES = 1_500_000

    /** Check the payload size once per this many writes (not on every stream-driven refresh). */
    const val TRIM_EVERY = 100

    fun isExempt(key: String): Boolean = key == OUTBOX_KEY

    /** False when one row would be too big for Room to read back; such a write is pointless. */
    fun fitsReadableRow(json: String): Boolean =
        json.length <= MAX_PAYLOAD_BYTES && payloadBytes(json) <= MAX_PAYLOAD_BYTES

    fun expiredBefore(now: Long, maxAgeMs: Long = MAX_AGE_MS): Long = now - maxAgeMs

    fun shouldTrim(writeCount: Int, every: Int = TRIM_EVERY): Boolean =
        every > 0 && writeCount > 0 && writeCount % every == 0

    /** Payload bytes (UTF-8), matching SQLite's `LENGTH(CAST(json AS BLOB))`. */
    fun payloadBytes(json: String): Long = json.toByteArray(Charsets.UTF_8).size.toLong()

    /**
     * Keys to delete, oldest first, until the non-exempt payload fits [maxBytes]. Entries are
     * removed whole, so a big screen payload does not leave a half copy behind.
     */
    fun trimKeys(
        entries: List<CacheEntryMeta>,
        maxBytes: Long = MAX_BYTES,
    ): List<String> {
        var total = entries.filterNot { isExempt(it.key) }.sumOf { it.bytes }
        if (total <= maxBytes) return emptyList()
        val drop = mutableListOf<String>()
        for (entry in entries.sortedWith(compareBy({ it.updatedAt }, { it.key }))) {
            if (total <= maxBytes) break
            if (isExempt(entry.key)) continue
            drop += entry.key
            total -= entry.bytes
        }
        return drop
    }

    /** Deletes applied in one transaction; kept as batches so a hostile cache cannot stall SQLite. */
    const val TRIM_BATCH = 16
}

@Dao
interface CacheDao {
    @Query("SELECT * FROM cache WHERE key = :key LIMIT 1")
    suspend fun get(key: String): CacheEntry?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: CacheEntry)

    @Query("DELETE FROM cache")
    suspend fun clear()

    /** Drops entries not refreshed since [before], always keeping the outbox. */
    @Query("DELETE FROM cache WHERE updatedAt < :before AND key != :exempt")
    suspend fun prune(before: Long, exempt: String = CachePolicy.OUTBOX_KEY)

    @Query("SELECT key, LENGTH(CAST(json AS BLOB)) AS bytes, updatedAt FROM cache WHERE key != :exempt")
    suspend fun meta(exempt: String = CachePolicy.OUTBOX_KEY): List<CacheEntryMeta>

    @Query("DELETE FROM cache WHERE key IN (:keys) AND key != :exempt")
    suspend fun delete(keys: List<String>, exempt: String = CachePolicy.OUTBOX_KEY)

    @Query("SELECT COALESCE(SUM(LENGTH(CAST(json AS BLOB))), 0) FROM cache")
    suspend fun sizeBytes(): Long
}

@Database(entities = [CacheEntry::class], version = 1, exportSchema = false)
abstract class CacheDatabase : RoomDatabase() {
    abstract fun cacheDao(): CacheDao
}

class CacheStore(context: Context) {

    private val dao = Room.databaseBuilder(context.applicationContext, CacheDatabase::class.java, "opencode-cache")
        .fallbackToDestructiveMigration()
        .build()
        .cacheDao()

    suspend fun get(key: String): String? = runCatching { dao.get(key)?.json }.getOrNull()

    /** The saved JSON and when it was saved — for "showing the copy saved 2h ago". */
    suspend fun getEntry(key: String): CacheEntry? = runCatching { dao.get(key) }.getOrNull()

    private val pruned = java.util.concurrent.atomic.AtomicBoolean(false)
    private val writes = java.util.concurrent.atomic.AtomicInteger(0)

    suspend fun put(key: String, json: String) {
        // Never replace a readable copy with a row Room can no longer load. The outbox is persisted
        // user data and stays exempt (it only holds prompt text, never a screen payload).
        if (!CachePolicy.isExempt(key) && !CachePolicy.fitsReadableRow(json)) return
        runCatching { dao.put(CacheEntry(key, json, System.currentTimeMillis())) }
        if (CachePolicy.isExempt(key)) return
        if (pruned.compareAndSet(false, true)) runCatching { pruneNow() }
        if (CachePolicy.shouldTrim(writes.incrementAndGet())) {
            // The once-per-process prune is not enough on a long-lived install; re-run it with the
            // occasional size check instead of only at the first write.
            runCatching { pruneNow() }
            runCatching { trimToSize() }
        }
    }

    /** Age prune (30 days by default); the outbox key is never removed. */
    suspend fun pruneNow(now: Long = System.currentTimeMillis()) {
        runCatching { dao.prune(CachePolicy.expiredBefore(now)) }
    }

    /** Enforces the payload cap right now (also used by tests/diagnostics). */
    suspend fun trimToSize() {
        val meta = runCatching { dao.meta() }.getOrDefault(emptyList())
        val keys = CachePolicy.trimKeys(meta)
        if (keys.isEmpty()) return
        for (batch in keys.chunked(CachePolicy.TRIM_BATCH)) {
            runCatching { dao.delete(batch) }
        }
    }

    suspend fun sizeBytes(): Long = runCatching { dao.sizeBytes() }.getOrDefault(0L)

    suspend fun clear() {
        runCatching { dao.clear() }
    }
}
