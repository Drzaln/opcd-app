package dev.opencode.mobile.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Available(val version: String) : UpdateState
    data class Downloading(val version: String, val progress: Int) : UpdateState
    data class Ready(val version: String, val file: File) : UpdateState
    /** [version] is set when a retry makes sense (a failed download/install of a known release). */
    data class Failed(val message: String, val version: String? = null) : UpdateState
}

/**
 * Checks GitHub Releases without the REST API (no rate limit, no polling): the
 * /releases/latest web URL 302-redirects to /releases/tag/v<version>, and the
 * fixed /releases/latest/download/<asset> URL always resolves to the newest asset.
 */
class Updater(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    init {
        // A downloaded APK only matters until the install succeeds. Once we are running (a new
        // process after an update), the cached copy is dead weight (~25 MB).
        runCatching { File(context.cacheDir, "update").listFiles()?.forEach { it.deleteRecursively() } }
    }

    val currentVersion: String
        get() = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()

    suspend fun latestVersion(): String? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url("$BASE_URL/releases/latest").header("User-Agent", USER_AGENT).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val finalUrl = response.request.url.toString()
                Regex("/releases/tag/v?(.+)$").find(finalUrl)?.groupValues?.get(1)?.trim()
            }
        }.getOrNull()
    }

    /** The launch/manual check: newest release, whether it is newer, or a message for Settings. */
    suspend fun check(): UpdateLogic.Check {
        val latest = latestVersion()
            ?: return UpdateLogic.Check.Failed("Could not reach GitHub — check your connection")
        return if (UpdateLogic.isNewer(latest, currentVersion)) {
            UpdateLogic.Check.Newer(latest.trim().removePrefix("v"))
        } else {
            UpdateLogic.Check.Latest
        }
    }

    fun isNewer(remote: String, current: String): Boolean = UpdateLogic.isNewer(remote, current)

    /**
     * Streams the newest release APK into `cacheDir/update`, atomically: a partial download never
     * becomes the install candidate, and an HTML error page (missing asset, captive portal) is
     * rejected by its header/size instead of being offered to the installer.
     */
    suspend fun download(onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$BASE_URL/releases/latest/download/$APK_NAME")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/vnd.android.package-archive")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Download failed: HTTP ${response.code}")
            val body = response.body ?: error("Download failed: empty body")
            val total = body.contentLength()
            val dir = File(context.cacheDir, "update").apply { mkdirs() }
            val target = File(dir, APK_NAME)
            val partial = File(dir, "$APK_NAME.part")
            partial.delete()
            var read = 0L
            try {
                body.byteStream().use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var lastPercent = -1
                        while (true) {
                            val count = input.read(buffer)
                            if (count <= 0) break
                            output.write(buffer, 0, count)
                            read += count
                            if (total > 0) {
                                val percent = UpdateLogic.progress(read, total)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                    }
                }
                if (!UpdateLogic.isPlausibleApkSize(read)) {
                    error("Download failed: the file is too small to be an APK")
                }
                val header = ByteArray(2)
                partial.inputStream().use { it.read(header) }
                if (!UpdateLogic.looksLikeApk(header)) {
                    error("Download failed: the server did not return an APK")
                }
                if (!partial.renameTo(target)) {
                    target.delete()
                    if (!partial.renameTo(target)) error("Download failed: could not save the file")
                }
                onProgress(100)
                target
            } catch (e: Exception) {
                partial.delete()
                throw e
            }
        }
    }

    fun canRequestInstalls(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallSettings() {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun install(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    companion object {
        private const val BASE_URL = "https://github.com/Drzaln/opcd-app"
        private const val APK_NAME = "app-release.apk"
        private const val USER_AGENT = "opencode-mobile-updater"
    }
}
