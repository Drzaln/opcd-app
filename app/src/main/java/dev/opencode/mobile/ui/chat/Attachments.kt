package dev.opencode.mobile.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.opencode.mobile.ui.common.LocalToaster
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** What is wrong with a picked attachment; the tray removes it and says why. */
enum class AttachmentProblem(val shortLabel: String) {
    TooLarge("Too large"),
    TooManyPixels("Too many pixels"),
}

/**
 * Attachment limits, kept pure for tests. Images are capped at 10 MB / 24 MP because they are
 * decoded on the phone; arbitrary files keep the 16 MB transfer cap.
 */
object AttachmentRules {
    const val IMAGE_MAX_BYTES = 10L * 1024 * 1024
    const val FILE_MAX_BYTES = 16L * 1024 * 1024
    const val MAX_PIXELS = 24_000_000L
    const val THUMBNAIL_DIM = 128

    fun isImage(mime: String): Boolean = mime.startsWith("image/", ignoreCase = true)

    fun maxBytes(mime: String): Long = if (isImage(mime)) IMAGE_MAX_BYTES else FILE_MAX_BYTES

    fun limitLabel(mime: String): String = if (isImage(mime)) "10 MB" else "16 MB"

    fun problem(mime: String, bytes: Long?, width: Int?, height: Int?): AttachmentProblem? {
        if (bytes != null && bytes > maxBytes(mime)) return AttachmentProblem.TooLarge
        if (isImage(mime) && width != null && height != null && width > 0 && height > 0) {
            if (width.toLong() * height.toLong() > MAX_PIXELS) return AttachmentProblem.TooManyPixels
        }
        return null
    }

    fun message(name: String, mime: String, problem: AttachmentProblem): String = when (problem) {
        AttachmentProblem.TooLarge ->
            "\"$name\" is larger than ${limitLabel(mime)} and wasn't attached."
        AttachmentProblem.TooManyPixels ->
            "\"$name\" is over ${MAX_PIXELS / 1_000_000} megapixels and wasn't attached."
    }

    /** Short "1.4 MB" label for the composer chip; null when the provider doesn't report a size. */
    fun sizeLabel(bytes: Long?): String? {
        if (bytes == null || bytes < 0) return null
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        }
    }
}

/** Size + image bounds read from a content URI, off the main thread. */
data class LocalAttachmentInfo(
    val bytes: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val problem: AttachmentProblem? = null,
)

/**
 * The composer's attachment chips, replacing the plain filename rows: image thumbnails, size,
 * an inline "too large / too many megapixels" state and a 48 dp remove target. Invalid images are
 * removed automatically (with a toast) so the send path never uploads something it can't render.
 */
@Composable
fun AttachmentTray(
    attachments: List<Attachment>,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (attachments.isEmpty()) return
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val info = remember { mutableStateMapOf<String, LocalAttachmentInfo>() }
    val c = OcTheme.colors

    LaunchedEffect(attachments) {
        val present = attachments.mapTo(HashSet()) { it.uri }
        info.keys.toList().filterNot { it in present }.forEach { info.remove(it) }
        for (attachment in attachments) {
            if (info.containsKey(attachment.uri)) continue
            val read = inspect(context, attachment)
            info[attachment.uri] = read
            read.problem?.let { problem ->
                toaster.show(AttachmentRules.message(attachment.name, attachment.mime, problem))
                onRemove(attachment.uri)
            }
        }
    }

    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = OcSpace.sm, end = OcSpace.sm, top = OcSpace.sm),
        horizontalArrangement = Arrangement.spacedBy(OcSpace.xs),
    ) {
        for (attachment in attachments) {
            val details = info[attachment.uri]
            var preview by remember(attachment.uri) { mutableStateOf(false) }
            Row(
                Modifier
                    .heightIn(min = OcSize.touch)
                    .clip(RoundedCornerShape(OcRadius.control))
                    .background(c.surfaceVariant)
                    .padding(start = OcSpace.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val isImage = AttachmentRules.isImage(attachment.mime)
                AttachmentThumbnail(
                    uri = attachment.uri,
                    name = attachment.name,
                    image = isImage,
                    onOpen = if (isImage) ({ preview = true }) else null,
                )
                Column(Modifier.widthIn(max = 150.dp).padding(horizontal = OcSpace.xs)) {
                    Text(
                        attachment.name,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.textBody,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = details?.problem?.shortLabel ?: AttachmentRules.sizeLabel(details?.bytes)
                    if (meta != null) {
                        Text(
                            meta,
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            color = if (details?.problem != null) c.errorText else c.textSecondary,
                            maxLines = 1,
                        )
                    }
                }
                OcIconButton(
                    Icons.Filled.Close,
                    contentDescription = "Remove ${attachment.name}",
                    onClick = { onRemove(attachment.uri) },
                )
            }
            if (preview) {
                AttachmentPreviewDialog(uri = attachment.uri, name = attachment.name, onDismiss = { preview = false })
            }
        }
    }
}

@Composable
private fun AttachmentThumbnail(
    uri: String,
    name: String,
    image: Boolean,
    onOpen: (() -> Unit)?,
) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, uri) {
        value = if (image) withContext(Dispatchers.IO) {
            loadSampledBitmap(context, Uri.parse(uri), AttachmentRules.THUMBNAIL_DIM)
        } else null
    }
    val c = OcTheme.colors
    Box(
        Modifier
            .size(OcSize.touch)
            .then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier)
            .semantics { if (onOpen != null) contentDescription = "Preview $name" },
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        if (image && loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(OcRadius.control))
                    .border(1.dp, c.borderSoft, RoundedCornerShape(OcRadius.control)),
            )
        } else {
            Icon(
                Icons.Filled.Description,
                contentDescription = null,
                tint = c.textSecondary,
                modifier = Modifier.size(OcSize.icon),
            )
        }
    }
}

/** Fullscreen attachment preview: pinch (and pan once zoomed), black backdrop, 48 dp close. */
@Composable
fun AttachmentPreviewDialog(uri: String, name: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val loaded by produceState<ImageLoad>(ImageLoad.Loading, uri) {
        val bitmap = withContext(Dispatchers.IO) { loadSampledBitmap(context, Uri.parse(uri), 1600) }
        value = if (bitmap != null) ImageLoad.Ready(bitmap) else ImageLoad.Failed
    }
    var scale by remember(uri) { mutableStateOf(1f) }
    var offset by remember(uri) { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 6f)
        offset = if (scale <= 1f) Offset.Zero else offset + panChange
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            when (val state = loaded) {
                ImageLoad.Loading -> CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center).size(28.dp),
                )
                ImageLoad.Failed -> Text(
                    "Couldn't load image",
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                )
                is ImageLoad.Ready -> Image(
                    bitmap = state.bitmap.asImageBitmap(),
                    contentDescription = "Image attachment: $name. Pinch to zoom.",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        )
                        .transformable(transform),
                )
            }
            OcIconButton(
                Icons.Filled.Close,
                contentDescription = "Close image",
                onClick = onDismiss,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(OcSpace.md),
            )
        }
    }
}

private sealed interface ImageLoad {
    data object Loading : ImageLoad
    data object Failed : ImageLoad
    data class Ready(val bitmap: Bitmap) : ImageLoad
}

/** Decodes a content/file URI at a bounded size; never keeps the full camera bitmap in memory. */
private fun loadSampledBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }.getOrNull()
}

private suspend fun inspect(context: Context, attachment: Attachment): LocalAttachmentInfo = withContext(Dispatchers.IO) {
    val uri = runCatching { Uri.parse(attachment.uri) }.getOrNull()
    if (uri == null) return@withContext LocalAttachmentInfo()
    val resolver = context.contentResolver
    val bytes = readSize(context, uri)
    var width: Int? = null
    var height: Int? = null
    if (AttachmentRules.isImage(attachment.mime)) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } }
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            width = bounds.outWidth
            height = bounds.outHeight
        }
    }
    LocalAttachmentInfo(
        bytes = bytes,
        width = width,
        height = height,
        problem = AttachmentRules.problem(attachment.mime, bytes, width, height),
    )
}

private fun readSize(context: Context, uri: Uri): Long? {
    val resolver = context.contentResolver
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && !cursor.isNull(index)) return cursor.getLong(index)
            }
        }
    }
    return runCatching {
        resolver.openAssetFileDescriptor(uri, "r")?.use { it.length.takeIf { length -> length >= 0 } }
    }.getOrNull()
}

/** Cache housekeeping shared by the chat surfaces (sketches + downloaded remote images). */
object AttachmentCache {
    /** Deletes stale sketch exports and expired/oversized remote images. Cheap enough for chat open. */
    fun sweep(context: Context, now: Long = System.currentTimeMillis()) {
        SketchFiles.cleanup(context, now)
        RemoteImages.sweep(context, now)
    }
}
