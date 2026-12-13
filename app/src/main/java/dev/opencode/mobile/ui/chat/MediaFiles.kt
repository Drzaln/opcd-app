package dev.opencode.mobile.ui.chat

import android.content.Context
import java.io.File

/**
 * Temp files behind a shared image. They live in `cacheDir/media` (declared in `file_paths.xml`),
 * because the receiving app reads the FileProvider URI after the chooser opens; a sweep on the next
 * gallery open/share removes anything older than a day.
 */
object MediaFiles {
    private const val DIR = "media"
    private const val MAX_AGE_MS = 24L * 60 * 60 * 1000

    fun sweep(context: Context, now: Long = System.currentTimeMillis()) {
        cacheDir(context).listFiles()?.forEach { file ->
            if (now - file.lastModified() > MAX_AGE_MS) runCatching { file.delete() }
        }
    }

    /** Writes [bytes] under [name] and returns the file, or null when the cache is unavailable. */
    fun writeShare(
        context: Context,
        bytes: ByteArray,
        name: String,
        now: Long = System.currentTimeMillis(),
    ): File? = runCatching {
        sweep(context, now)
        val file = File(cacheDir(context), "$now-$name")
        file.writeBytes(bytes)
        file
    }.getOrNull()

    /**
     * Copies an image the user asked about into the cache so the composer can attach it like a
     * picked file. No sweep here: a fresh attachment must not race the file it just wrote.
     */
    fun writeAttachment(
        context: Context,
        bytes: ByteArray,
        name: String,
        now: Long = System.currentTimeMillis(),
    ): File? = runCatching {
        val file = File(cacheDir(context), "$now-attach-$name")
        file.writeBytes(bytes)
        file
    }.getOrNull()

    private fun cacheDir(context: Context): File = File(context.cacheDir, DIR).apply { mkdirs() }
}
