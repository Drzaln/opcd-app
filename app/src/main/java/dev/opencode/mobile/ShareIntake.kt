package dev.opencode.mobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import dev.opencode.mobile.ui.chat.MediaBytes
import dev.opencode.mobile.ui.chat.MediaFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

data class SharedAttachment(val uri: String, val name: String, val mime: String)

data class SharedPayload(
    val text: String,
    val attachments: List<SharedAttachment> = emptyList(),
    val notice: String? = null,
)

/**
 * Turns an incoming Android share (ACTION_SEND / ACTION_SEND_MULTIPLE) into composer content.
 * WhatsApp shares a chat as text/plain (often a .txt URI), images as image MIME types, and "export
 * with media" as a .zip holding the transcript plus media. Shared URIs are copied into cache right away
 * because the temporary read grant belongs to the incoming intent.
 */
object ShareIntake {
    private const val TAG = "ShareIntake"
    private const val MAX_TEXT_BYTES = 4 * 1024 * 1024
    private const val MAX_ATTACHMENT_BYTES = 16 * 1024 * 1024
    private const val MAX_TOTAL_IMAGE_BYTES = 40L * 1024 * 1024
    private const val MAX_IMAGES = 20
    private const val MAX_ZIP_ENTRIES = 5000

    private val IMAGE_MIMES = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "webp" to "image/webp",
        "gif" to "image/gif",
        "bmp" to "image/bmp",
        "heic" to "image/heic",
        "heif" to "image/heic",
        "avif" to "image/avif",
        "svg" to "image/svg+xml",
    )

    fun accepts(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return false
        return intent.hasExtra(Intent.EXTRA_TEXT) ||
            intent.hasExtra(Intent.EXTRA_STREAM) ||
            intent.clipData != null
    }

    suspend fun read(context: Context, intent: Intent): SharedPayload? = withContext(Dispatchers.IO) {
        runCatching { readInternal(context, intent) }
            .onFailure { Log.w(TAG, "Could not read shared content", it) }
            .getOrNull()
    }

    private fun readInternal(context: Context, intent: Intent): SharedPayload? {
        val action = intent.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return null
        val collector = Collector()
        collector.extraText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trimEnd().orEmpty()
        val declared = intent.type.orEmpty()
        val now = System.currentTimeMillis()

        for ((index, uri) in streamUris(intent).withIndex()) {
            val mime = resolveMime(context, uri, declared)
            val name = displayName(context, uri) ?: "shared-${index + 1}"
            when {
                isZip(mime, name) -> readZipUri(context, uri, collector, now)
                mime.startsWith("image/") || isImageName(name) -> {
                    val limited = readUriBytes(context, uri, MAX_ATTACHMENT_BYTES)
                    if (limited == null || limited.truncated) {
                        collector.skippedImages++
                    } else {
                        collector.addImageBytes(context, name, mime, limited.bytes, now)
                    }
                }
                mime.startsWith("text/") -> readTextUri(context, uri, collector)
                else -> readOtherUri(context, uri, name, mime, collector, now)
            }
        }

        val text = collector.text
        val attachments = collector.attachments.toList()
        val notice = collector.notice()
        if (text.isBlank() && attachments.isEmpty() && notice == null) return null
        return SharedPayload(text = text, attachments = attachments, notice = notice)
    }

    private fun streamUris(intent: Intent): List<Uri> {
        val out = LinkedHashSet<Uri>()
        @Suppress("DEPRECATION")
        when (intent.action) {
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.forEach { out += it }
            Intent.ACTION_SEND -> intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { out += it }
        }
        intent.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) clip.getItemAt(index).uri?.let { out += it }
        }
        return out.toList()
    }

    private fun readZipUri(context: Context, uri: Uri, collector: Collector, now: Long) {
        val stream = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
        if (stream == null) {
            collector.failedArchive = true
            return
        }
        runCatching { stream.use { extractZip(context, it, collector, now) } }
            .onFailure {
                Log.w(TAG, "Could not read zip share", it)
                collector.failedArchive = true
            }
    }

    private fun extractZip(context: Context, input: InputStream, collector: Collector, now: Long) {
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            var entries = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > MAX_ZIP_ENTRIES) {
                    collector.failedArchive = true
                    break
                }
                if (entry.isDirectory) continue
                val name = baseName(entry.name)
                if (name.isBlank()) continue
                val lower = name.lowercase(Locale.US)
                val ext = lower.substringAfterLast('.', "")
                val isChat = ext == "txt" && (lower.endsWith("_chat.txt") || collector.fileTexts.isEmpty())
                if (isChat) {
                    val limited = readLimited(zip, MAX_TEXT_BYTES)
                    collector.addFileText(decodeText(limited.bytes), limited.truncated)
                    continue
                }
                if (ext in IMAGE_MIMES) {
                    if (collector.images >= MAX_IMAGES) {
                        collector.skippedImages++
                        continue
                    }
                    val remaining = MAX_TOTAL_IMAGE_BYTES - collector.imageBytes
                    if (remaining <= 0) {
                        collector.skippedImages++
                        continue
                    }
                    val cap = minOf(MAX_ATTACHMENT_BYTES.toLong(), remaining).toInt()
                    val limited = readLimited(zip, cap)
                    if (limited.truncated || limited.bytes.isEmpty()) {
                        collector.skippedImages++
                        continue
                    }
                    collector.addImageBytes(context, name, mimeForName(name).orEmpty(), limited.bytes, now + collector.images)
                }
            }
        }
    }

    private fun readTextUri(context: Context, uri: Uri, collector: Collector) {
        val limited = readUriBytes(context, uri, MAX_TEXT_BYTES) ?: return
        collector.addFileText(decodeText(limited.bytes), limited.truncated)
    }

    private fun readOtherUri(
        context: Context,
        uri: Uri,
        name: String,
        mime: String,
        collector: Collector,
        now: Long,
    ) {
        val limited = readUriBytes(context, uri, MAX_ATTACHMENT_BYTES) ?: return
        if (looksLikeZip(limited.bytes)) {
            runCatching { extractZip(context, ByteArrayInputStream(limited.bytes), collector, now) }
                .onFailure {
                    Log.w(TAG, "Could not read zip share", it)
                    collector.failedArchive = true
                }
            return
        }
        if (limited.truncated || limited.bytes.isEmpty()) return
        val safe = safeName(name, "file", mime.ifBlank { "application/octet-stream" })
        val file = MediaFiles.writeAttachment(context, limited.bytes, safe, now + collector.attachments.size) ?: return
        collector.attachments += SharedAttachment(
            Uri.fromFile(file).toString(),
            safe,
            mime.ifBlank { "application/octet-stream" },
        )
    }

    private fun readUriBytes(context: Context, uri: Uri, max: Int): Limited? =
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { readLimited(it, max) }
        }.getOrNull()

    private fun resolveMime(context: Context, uri: Uri, declared: String): String {
        val fromResolver = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val cleaned = normalizeMime(fromResolver)
        if (cleaned.isNotBlank() && cleaned != "*/*" && cleaned != "application/octet-stream") return cleaned
        val declaredMime = normalizeMime(declared)
        if (declaredMime.isNotBlank() && declaredMime != "*/*" && declaredMime != "application/octet-stream") return declaredMime
        val name = displayName(context, uri) ?: uri.lastPathSegment.orEmpty()
        return mimeForName(name) ?: "application/octet-stream"
    }

    private fun normalizeMime(mime: String?): String =
        mime.orEmpty().substringBefore(';').trim().lowercase(Locale.US)

    private fun displayName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        var name: String? = null
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index)?.let { name = it }
                }
            }
        }
        return name ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun isZip(mime: String, name: String): Boolean =
        mime == "application/zip" ||
            mime == "application/x-zip-compressed" ||
            mime == "application/x-zip" ||
            name.lowercase(Locale.US).endsWith(".zip")

    private fun isImageName(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase(Locale.US) in IMAGE_MIMES

    private fun mimeForName(name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isBlank()) return null
        IMAGE_MIMES[ext]?.let { return it }
        return when (ext) {
            "txt" -> "text/plain"
            "zip" -> "application/zip"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        }
    }

    private fun baseName(path: String): String =
        path.substringAfterLast('/').substringAfterLast('\\')

    private fun safeName(raw: String?, fallback: String, mime: String): String {
        var name = baseName(raw.orEmpty()).trim()
        name = name.map { character ->
            if (character.isLetterOrDigit() || character in "._- ()[]") character else '_'
        }.joinToString("").trim().trim('.', ' ')
        if (name.isBlank()) name = fallback
        val ext = name.substringAfterLast('.', "")
        if (ext.isBlank()) extensionForMime(mime)?.let { name = "$name.$it" }
        if (name.length > 96) {
            val suffix = "." + name.substringAfterLast('.')
            name = name.take(96 - suffix.length).trimEnd('.', ' ') + suffix
        }
        return name
    }

    private fun extensionForMime(mime: String): String? {
        MediaBytes.extensionForMime(mime)?.let { return it }
        return when (normalizeMime(mime)) {
            "application/zip", "application/x-zip-compressed" -> "zip"
            "text/plain" -> "txt"
            "application/pdf" -> "pdf"
            else -> null
        }
    }

    private fun decodeText(bytes: ByteArray): String =
        String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")

    private fun looksLikeZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte() || bytes[2] == 0x07.toByte())

    private class Limited(val bytes: ByteArray, val truncated: Boolean)

    private fun readLimited(input: InputStream, max: Int): Limited {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            val room = max - total
            if (room <= 0) return Limited(out.toByteArray(), true)
            val take = minOf(count, room)
            out.write(buffer, 0, take)
            total += take
            if (take < count) return Limited(out.toByteArray(), true)
        }
        return Limited(out.toByteArray(), false)
    }

    private class Collector {
        val attachments = ArrayList<SharedAttachment>()
        val fileTexts = ArrayList<String>()
        var extraText: String = ""
        var images = 0
        var skippedImages = 0
        var imageBytes = 0L
        var truncated = false
        var failedArchive = false

        val text: String
            get() {
                val fileText = fileTexts.filter { it.isNotBlank() }.joinToString("\n\n").ifBlank { null }
                val body = fileText ?: extraText
                if (body.isBlank()) return ""
                return if (truncated) "$body\n\n[Shared chat truncated]" else body
            }

        fun addFileText(text: String, wasTruncated: Boolean) {
            if (text.isBlank()) return
            fileTexts += text
            if (wasTruncated) truncated = true
        }

        fun addImageBytes(
            context: Context,
            rawName: String,
            declaredMime: String,
            bytes: ByteArray,
            stamp: Long,
        ) {
            if (images >= MAX_IMAGES || imageBytes + bytes.size > MAX_TOTAL_IMAGE_BYTES) {
                skippedImages++
                return
            }
            val sniffed = MediaBytes.sniffMime(bytes)
            val candidate = normalizeMime(declaredMime)
                .takeIf { it.startsWith("image/") && !it.endsWith("/*") && it != "image/*" }
            val mime = sniffed
                ?: candidate
                ?: mimeForName(rawName)?.takeIf { it.startsWith("image/") }
                ?: "image/jpeg"
            val safe = safeName(rawName, "image", mime)
            val file = MediaFiles.writeAttachment(context, bytes, safe, stamp) ?: run {
                skippedImages++
                return
            }
            images++
            imageBytes += bytes.size
            attachments += SharedAttachment(Uri.fromFile(file).toString(), safe, mime)
        }

        fun notice(): String? = buildList {
            if (failedArchive) add("Couldn't read the shared archive")
            if (truncated) add("Shared chat was too long and got truncated")
            if (skippedImages > 0) {
                add(
                    "Skipped $skippedImages image${if (skippedImages == 1) "" else "s"} " +
                        "(limit: $MAX_IMAGES images, 16 MB each)",
                )
            }
        }.takeIf { it.isNotEmpty() }?.joinToString(". ")
    }
}
