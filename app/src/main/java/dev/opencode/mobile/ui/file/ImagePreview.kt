package dev.opencode.mobile.ui.file

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.net.FileTransfer
import dev.opencode.mobile.data.net.FileWriter
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface ImageState {
    data object Loading : ImageState
    data class Ready(val bytes: ByteArray, val width: Int, val height: Int, val bitmap: android.graphics.Bitmap) : ImageState
    data class Failed(val reason: String) : ImageState
}

/**
 * Raster image preview for the read-only viewer. Bytes come from [FileWriter] (exact, path-checked,
 * capped at [PreviewPolicy.MAX_IMAGE_BYTES]); decoding is downsampled to [PreviewPolicy.MAX_IMAGE_PIXELS]
 * so a large phone photo can't exhaust the heap. SVG stays source-only.
 */
@Composable
fun ImagePreview(
    path: String,
    server: ServerConfig,
    projectDir: () -> String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    val writer = remember(server) { FileWriter(server, app.repository.apiFor(server)) }
    val state by produceState<ImageState>(ImageState.Loading, path, server.id) {
        value = withContext(Dispatchers.IO) {
            when (val result = writer.readBytes(path, projectDir(), PreviewPolicy.MAX_IMAGE_BYTES)) {
                is FileWriter.BytesResult.Failed -> ImageState.Failed(result.reason)
                is FileWriter.BytesResult.Ok -> {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(result.bytes, 0, result.bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        ImageState.Failed("Couldn't read this image")
                    } else {
                        val sample = PreviewPolicy.decodeSampleSize(bounds.outWidth, bounds.outHeight)
                        val options = BitmapFactory.Options().apply { inSampleSize = sample }
                        val bitmap = runCatching {
                            BitmapFactory.decodeByteArray(result.bytes, 0, result.bytes.size, options)
                        }.getOrNull()
                        if (bitmap == null) ImageState.Failed("Couldn't decode this image")
                        else ImageState.Ready(result.bytes, bounds.outWidth, bounds.outHeight, bitmap)
                    }
                }
            }
        }
    }
    Box(modifier.fillMaxSize().background(OcTheme.colors.bg), contentAlignment = Alignment.Center) {
        when (val current = state) {
            ImageState.Loading -> CircularProgressIndicator(
                color = OcTheme.colors.accent,
                strokeWidth = 2.dp,
                modifier = Modifier.size(28.dp),
            )
            is ImageState.Failed -> EmptyState(
                Icons.Filled.BrokenImage,
                "Couldn't preview this image",
                body = current.reason,
                tint = OcTheme.colors.textSecondary,
            )
            is ImageState.Ready -> Column(
                Modifier.fillMaxSize().padding(OcSpace.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Image(
                    bitmap = current.bitmap.asImageBitmap(),
                    contentDescription = path.substringAfterLast('/'),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.height(OcSpace.sm))
                Text(
                    "${current.width} × ${current.height} · ${FileTransfer.sizeLabel(current.bytes.size.toLong())}",
                    color = OcTheme.colors.textSecondary,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
