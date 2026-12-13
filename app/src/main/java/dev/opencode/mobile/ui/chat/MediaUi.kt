@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.opencode.mobile.ui.chat

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.opencode.mobile.ui.common.MutedLabel
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme

/** Tool-card strip height; the one place that visual size lives. */
internal val MediaThumbHeight = 140.dp
private val GridCell = 112.dp

/** A tappable, rounded, cropped image thumbnail. Callers size it; loading goes through the shared LRU. */
@Composable
fun MediaThumb(
    image: MediaImage,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current.applicationContext
    val loaded by produceState<LoadedMedia?>(initialValue = null, image.url) {
        value = LoadedMedia(RemoteImages.load(context, image.url))
    }
    val c = OcTheme.colors
    Box(
        modifier
            .clip(RoundedCornerShape(OcRadius.control))
            .background(c.surfaceVariant.copy(alpha = 0.6f))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = loaded?.bitmap
        when {
            loaded == null -> CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            bitmap == null -> Icon(
                Icons.Filled.Description,
                contentDescription = null,
                tint = c.textSecondary,
                modifier = Modifier.size(20.dp),
            )
            else -> Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = image.filename,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** The chat's Media sheet: every image in the session as an adaptive lazy grid. */
@Composable
fun MediaSheet(
    images: List<MediaImage>,
    onDismiss: () -> Unit,
    onOpen: (Int) -> Unit,
) {
    if (images.isEmpty()) return
    val height = LocalConfiguration.current.screenHeightDp.dp * 0.8f
    OcSheet(title = "Media", onDismissRequest = onDismiss) {
        MutedLabel(if (images.size == 1) "1 image" else "${images.size} images")
        Spacer(Modifier.height(OcSpace.sm))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(GridCell),
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .testTag(OcTags.MEDIA_GRID),
            horizontalArrangement = Arrangement.spacedBy(OcSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OcSpace.sm),
        ) {
            itemsIndexed(images, key = { _, image -> image.key }) { index, image ->
                MediaThumb(
                    image = image,
                    modifier = Modifier.fillMaxWidth().height(GridCell),
                    onClick = { onOpen(index) },
                )
            }
        }
    }
}

/** Full-screen swipe-through viewer for one tool result or the whole session. Pinch/double-tap zooms. */
@Composable
fun ImagePager(images: List<MediaImage>, start: Int, onDismiss: () -> Unit) {
    if (images.isEmpty()) return
    val pager = rememberPagerState(initialPage = start.coerceIn(0, images.lastIndex)) { images.size }
    val zoom = remember { mutableStateMapOf<Int, Float>() }
    // A zoomed page owns horizontal drags; swiping between pages resumes at 1x.
    val pageZoomed = (zoom[pager.currentPage] ?: 1f) > 1.01f
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                key = { page -> images[page].key },
                userScrollEnabled = !pageZoomed,
            ) { page ->
                PagerImage(images[page], onScale = { scale -> zoom[page] = scale })
            }
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(OcSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OcIconButton(
                    Icons.Filled.Close,
                    contentDescription = "Close media",
                    onClick = onDismiss,
                    tint = Color.White,
                )
                Spacer(Modifier.weight(1f))
                if (pageZoomed) {
                    Text(
                        "Pinch to zoom out",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(end = OcSpace.sm),
                    )
                }
                Text(
                    "${pager.currentPage + 1} / ${images.size}",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(OcRadius.control))
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
                )
            }
        }
    }
}

@Composable
private fun PagerImage(image: MediaImage, onScale: (Float) -> Unit) {
    val context = LocalContext.current.applicationContext
    val loaded by produceState<LoadedMedia?>(initialValue = null, image.url) {
        value = LoadedMedia(RemoteImages.load(context, image.url))
    }
    val bitmap = loaded?.bitmap
    var scale by remember(image.key) { mutableFloatStateOf(1f) }
    var offset by remember(image.key) { mutableStateOf(Offset.Zero) }
    var viewport by remember(image.key) { mutableStateOf(IntSize.Zero) }
    val transform = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (scale * zoomChange).coerceIn(1f, 6f)
        scale = next
        offset = if (next <= 1.01f) Offset.Zero else clampPan(offset + panChange, next, viewport)
        onScale(next)
    }
    when {
        loaded == null -> CircularProgressIndicator(
            color = Color.White,
            modifier = Modifier.fillMaxSize().wrapContentSize(Alignment.Center),
        )
        bitmap == null -> Column(
            Modifier.fillMaxSize().wrapContentSize(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Couldn't load image", color = Color.White, fontSize = 13.sp)
            Text(image.filename, color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
        }
        else -> Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = image.filename,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { viewport = it }
                .pointerInput(image.key) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.05f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                                offset = Offset.Zero
                            }
                            onScale(scale)
                        },
                    )
                }
                .transformable(transform, lockRotationOnZoomPan = true, canPan = { scale > 1.01f })
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                ),
        )
    }
}

/** Keeps a zoomed image's pan inside the screen: no blank space beyond its scaled edges. */
private fun clampPan(pan: Offset, scale: Float, viewport: IntSize): Offset {
    if (scale <= 1f || viewport.width == 0 || viewport.height == 0) return Offset.Zero
    val maxX = viewport.width * (scale - 1f) / 2f
    val maxY = viewport.height * (scale - 1f) / 2f
    return Offset(pan.x.coerceIn(-maxX, maxX), pan.y.coerceIn(-maxY, maxY))
}

private data class LoadedMedia(val bitmap: Bitmap?)
