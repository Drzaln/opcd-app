package dev.opencode.mobile.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Bounded image loader for chat file parts, tool output and the session gallery: one memory LRU
 * (24 MB, keyed by a URL digest) plus a capped disk cache for remote URLs, both off the main thread.
 * It deliberately owns a bare OkHttp client with no interceptor, no Authorization header and no
 * cookies reference: an arbitrary URL from a message must never see the opencode server's
 * credentials. `data:` URLs (agent screenshots, pasted images) are decoded here too and never
 * written to disk; both paths keep the 1600 px sampling so a 4K screenshot does not sit in RAM at
 * full size.
 */
object RemoteImages {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val memory = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun load(context: Context, url: String): Bitmap? = withContext(Dispatchers.IO) {
        val key = key(url)
        memory.get(key)?.let { return@withContext it }
        val bytes = bytesBlocking(context, url) ?: return@withContext null
        val bitmap = decode(bytes) ?: return@withContext null
        memory.put(key, bitmap)
        bitmap
    }

    /**
     * The original image bytes, for save/share. Data URLs are decoded in memory (never written to
     * disk); http(s) URLs reuse the same unauthenticated download and disk cache as [load].
     */
    suspend fun readBytes(context: Context, url: String): ByteArray? = withContext(Dispatchers.IO) {
        bytesBlocking(context, url)
    }

    private fun bytesBlocking(context: Context, url: String): ByteArray? {
        if (url.startsWith("data:")) return MediaBytes.decodeDataUrl(url)
        if (!RemoteImagePolicy.isAllowed(url)) return null
        val file = cacheFile(context, key(url))
        val cached = file.isFile && file.length() in 1..RemoteImagePolicy.MAX_BYTES &&
            !RemoteImagePolicy.isExpired(file.lastModified(), System.currentTimeMillis())
        return runCatching {
            if (cached) {
                file.readBytes()
            } else {
                if (file.exists()) file.delete()
                download(url)?.also { writeCache(file, it) }
            }
        }.getOrNull()
    }

    private fun download(url: String): ByteArray? {
        // No auth headers here on purpose (see the class comment).
        val request = Request.Builder().url(url).header("Accept", "image/*").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val finalUrl = response.request.url.toString()
            if (!RemoteImagePolicy.isAllowed(finalUrl)) return null
            val body = response.body ?: return null
            val length = body.contentLength()
            if (length > 0 && RemoteImagePolicy.exceedsSize(length)) return null
            val input = body.byteStream()
            val buffer = ByteArray(64 * 1024)
            val output = java.io.ByteArrayOutputStream()
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (RemoteImagePolicy.exceedsSize(total)) return null
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        if (RemoteImagePolicy.tooManyPixels(bounds.outWidth, bounds.outHeight)) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = RemoteImagePolicy.sampleSize(bounds.outWidth, bounds.outHeight)
        }
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }.getOrNull()
    }

    /**
     * Drops temp files, expired downloads and keeps the disk cache under its cap. Called when a
     * chat opens (see `AttachmentCache`) so a long-lived install doesn't accumulate screenshots.
     */
    fun sweep(context: Context, now: Long = System.currentTimeMillis()) {
        val dir = cacheDir(context)
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".tmp") || RemoteImagePolicy.isExpired(file.lastModified(), now)) {
                runCatching { file.delete() }
            }
        }
        prune(dir)
    }

    private fun cacheDir(context: Context): File = File(context.cacheDir, "remote-images").apply { mkdirs() }

    private fun cacheFile(context: Context, key: String): File = File(cacheDir(context), key)

    /** URL digest: the LRU and the disk cache must not key megabytes of base64 by the raw string. */
    private fun key(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun writeCache(target: File, bytes: ByteArray) {
        runCatching {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) tmp.delete()
            prune(target.parentFile)
        }
    }

    /** Keeps the disk cache under its cap, oldest first. Cheap: only runs on a fresh download/sweep. */
    private fun prune(dir: File?) {
        val files = dir?.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= RemoteImagePolicy.MAX_DISK_BYTES) return
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= RemoteImagePolicy.MAX_DISK_BYTES) break
            total -= file.length()
            file.delete()
        }
    }
}
