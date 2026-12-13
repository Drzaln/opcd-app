package dev.opencode.mobile.ui.chat

import java.util.Base64
import java.util.Locale

/**
 * Pure rules for turning a chat image URL into bytes to save or share. Kept free of Android
 * types so the parser, size guard, MIME sniffing and file-name rules are JVM-tested.
 */
object MediaBytes {
    data class DataUrl(val mime: String, val payload: String)

    private val KNOWN_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "heic", "heif", "avif")

    /** `data:<mime>;base64,<payload>`, or null when it is not a base64 data URL. */
    fun parseDataUrl(url: String): DataUrl? {
        if (!url.startsWith("data:", ignoreCase = true)) return null
        val comma = url.indexOf(',')
        if (comma <= 5) return null
        val header = url.substring(5, comma)
        val tokens = header.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.none { it.equals("base64", ignoreCase = true) }) return null
        val mime = tokens.firstOrNull { it.contains('/') }?.lowercase(Locale.US) ?: "image/*"
        return DataUrl(mime, url.substring(comma + 1))
    }

    /** Decoded bytes, or null for a malformed/oversized data URL. */
    fun decodeDataUrl(url: String, maxBytes: Long = RemoteImagePolicy.MAX_BYTES): ByteArray? {
        val parsed = parseDataUrl(url) ?: return null
        val payload = parsed.payload.filterNot { it.isWhitespace() }
        if (payload.isEmpty()) return null
        if (payload.length.toLong() * 3 / 4 > maxBytes + 2) return null
        val bytes = runCatching { Base64.getDecoder().decode(payload) }
            .recoverCatching { Base64.getMimeDecoder().decode(payload) }
            .getOrNull() ?: return null
        if (bytes.isEmpty() || bytes.size > maxBytes) return null
        return bytes
    }

    /** Magic-byte type, so a saved/shared file gets the extension its contents actually have. */
    fun sniffMime(bytes: ByteArray?): String? {
        val b = bytes ?: return null
        fun at(index: Int): Int = b[index].toInt() and 0xFF
        fun ascii(offset: Int, length: Int): String =
            if (b.size >= offset + length) String(b, offset, length, Charsets.US_ASCII) else ""
        return when {
            b.size >= 8 && at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47 &&
                at(4) == 0x0D && at(5) == 0x0A && at(6) == 0x1A && at(7) == 0x0A -> "image/png"
            b.size >= 3 && at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF -> "image/jpeg"
            ascii(0, 6) == "GIF87a" || ascii(0, 6) == "GIF89a" -> "image/gif"
            ascii(0, 4) == "RIFF" && ascii(8, 4) == "WEBP" -> "image/webp"
            ascii(0, 2) == "BM" -> "image/bmp"
            ascii(4, 4) == "ftyp" && ascii(8, 4) in setOf("heic", "heix", "hevc", "mif1", "msf1") -> "image/heic"
            ascii(4, 4) == "ftyp" && ascii(8, 4) in setOf("avif", "avis") -> "image/avif"
            ascii(0, 5).lowercase(Locale.US).contains("<svg") -> "image/svg+xml"
            else -> null
        }
    }

    /** Best-effort MIME before the bytes are fetched (the data URL header, a known extension, URL tail). */
    fun mimeOf(image: MediaImage): String = mimeOf(image.url, image.filename)

    fun mimeOf(url: String, filename: String?): String {
        parseDataUrl(url)?.mime?.takeIf { it.startsWith("image/") }?.let { return it }
        for (candidate in listOfNotNull(filename, url)) {
            val extension = extensionOf(candidate) ?: continue
            mimeForExtension(extension)?.let { return it }
        }
        return "image/*"
    }

    /** A provider-safe file name with the extension matching [mime] (or the URL). */
    fun suggestedName(image: MediaImage, mime: String? = null): String {
        val type = (mime ?: mimeOf(image)).lowercase(Locale.US)
        val fallbackExtension = extensionForMime(type) ?: "png"
        val raw = image.filename.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = raw.map { character ->
            if (character.isLetterOrDigit() || character in "._- ()[]") character else '_'
        }.joinToString("").trim().trim('.', ' ')
        var name = cleaned.ifBlank { "image" }
        val extension = name.substringAfterLast('.', "").lowercase(Locale.US)
        name = when {
            extension in KNOWN_EXTENSIONS -> name
            name.lowercase(Locale.US) in KNOWN_EXTENSIONS -> "image.${name.lowercase(Locale.US)}"
            else -> "$name.$fallbackExtension"
        }
        if (name.length > 96) {
            val suffix = "." + name.substringAfterLast('.')
            name = name.take(96 - suffix.length).trimEnd('.', ' ') + suffix
        }
        return name
    }

    fun extensionForMime(mime: String): String? = when (mime.substringBefore(';').trim().lowercase(Locale.US)) {
        "image/png" -> "png"
        "image/jpeg", "image/jpg" -> "jpg"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        "image/bmp", "image/x-ms-bmp" -> "bmp"
        "image/svg+xml" -> "svg"
        "image/heic", "image/heif" -> "heic"
        "image/avif" -> "avif"
        else -> null
    }

    private fun mimeForExtension(extension: String): String? = when (extension) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "svg" -> "image/svg+xml"
        "heic", "heif" -> "image/heic"
        "avif" -> "image/avif"
        else -> null
    }

    private fun extensionOf(value: String): String? {
        val tail = value.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val extension = tail.substringAfterLast('.', "").lowercase(Locale.US)
        return extension.takeIf { it in KNOWN_EXTENSIONS }
    }
}
