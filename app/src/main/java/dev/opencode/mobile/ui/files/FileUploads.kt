package dev.opencode.mobile.ui.files

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.net.FileTransfer
import dev.opencode.mobile.data.net.FileWriter
import dev.opencode.mobile.data.net.SaveResult
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class UploadPick(val uri: Uri, val name: String, val size: Long)

internal data class UploadRequest(val picks: List<UploadPick>, val overwrite: Set<String>)

internal fun describeUpload(context: android.content.Context, uri: Uri): UploadPick? {
    val resolver = context.contentResolver
    var name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: return null
    var size = -1L
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = cursor.getString(it) ?: name }
                cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }?.let { size = cursor.getLong(it) }
            }
        }
    }
    return UploadPick(uri, name, size)
}

/**
 * Multi-file upload for the folder browser and the Code tree: 16 MB per-file cap, overwrite confirm
 * only when a target name already exists, progress with cancel, and exact-byte writes through
 * [FileWriter]. Errors go back to the host so it can show its own banner.
 */
@Composable
internal fun FileUploadAction(
    server: ServerConfig,
    dir: String,
    projectDir: () -> String?,
    existingNames: () -> Set<String>,
    onUploaded: () -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    val writer = remember(server) { FileWriter(server, app.repository.apiFor(server)) }
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<UploadRequest?>(null) }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun start(request: UploadRequest) {
        if (request.picks.isEmpty()) return
        job = scope.launch {
            var failure: String? = null
            try {
                for ((index, pick) in request.picks.withIndex()) {
                    progress = (index + 1) to request.picks.size
                    val bytes = withContext(Dispatchers.IO) {
                        runCatching { context.contentResolver.openInputStream(pick.uri)?.use { it.readBytes() } }.getOrNull()
                    }
                    if (bytes == null) {
                        failure = "Couldn't read ${pick.name}"
                        break
                    }
                    if (bytes.size > FileTransfer.MAX_BYTES) {
                        failure = "${pick.name} is larger than ${FileTransfer.sizeLabel(FileTransfer.MAX_BYTES)}"
                        break
                    }
                    val target = FileTransfer.targetPath(dir, pick.name) ?: continue
                    when (val result = writer.writeBytes(
                        target,
                        bytes,
                        baseHash = null,
                        dir = projectDir(),
                        force = pick.name in request.overwrite,
                    )) {
                        is SaveResult.Saved -> Unit
                        is SaveResult.Failed -> { failure = "${pick.name}: ${result.reason}"; break }
                        is SaveResult.Conflict -> { failure = "${pick.name} changed on the Mac"; break }
                    }
                }
            } finally {
                progress = null
                job = null
            }
            if (failure != null) {
                onUploaded()
                onError(failure)
            } else {
                onUploaded()
            }
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val picks = withContext(Dispatchers.IO) { uris.mapNotNull { describeUpload(context, it) } }
            val tooBig = picks.firstOrNull { it.size > FileTransfer.MAX_BYTES }
            if (tooBig != null) {
                onError("${tooBig.name} is larger than ${FileTransfer.sizeLabel(FileTransfer.MAX_BYTES)}")
                return@launch
            }
            if (picks.isEmpty()) return@launch
            val conflicts = picks.map { it.name }.filter { it in existingNames() }.toSet()
            if (conflicts.isEmpty()) start(UploadRequest(picks, emptySet()))
            else pending = UploadRequest(picks, conflicts)
        }
    }

    OcIconButton(
        Icons.Filled.Upload,
        contentDescription = "Upload files",
        onClick = { launcher.launch(arrayOf("*/*")) },
        modifier = modifier,
    )
    pending?.let { request ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (request.overwrite.size == 1) "Overwrite this file?" else "Overwrite ${request.overwrite.size} files?") },
            text = {
                Column {
                    Text("These files already exist in /${dir.ifEmpty { "project root" }}:")
                    Spacer(Modifier.height(6.dp))
                    for (pick in request.picks.filter { it.name in request.overwrite }.take(5)) {
                        Text(
                            "${pick.name} · ${if (pick.size > 0) FileTransfer.sizeLabel(pick.size) else "?"}",
                            fontSize = 11.sp,
                            color = OcTheme.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (request.overwrite.size > 5) Text("…and ${request.overwrite.size - 5} more", fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    start(request)
                }) { Text("Overwrite and upload") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
    progress?.let { (done, total) ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Uploading") },
            text = {
                Column {
                    Text("$done of $total")
                    LinearProgressIndicator(
                        progress = { done.toFloat() / total.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { job?.cancel() }) { Text("Cancel") } },
        )
    }
}
