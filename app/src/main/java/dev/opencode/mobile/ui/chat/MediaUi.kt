@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.opencode.mobile.ui.chat

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import dev.opencode.mobile.ui.common.LocalToaster
import dev.opencode.mobile.ui.common.MutedLabel
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.shareUri
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tool-card strip height; the one place that visual size lives. */
internal val MediaThumbHeight = 140.dp
private val GridCell = 112.dp
private val StripThumb = 56.dp

/** Drag distance that commits a swipe-down dismissal of the full-screen pager. */
private val DismissThreshold = 120.dp

/**
 * "Ask agent about this image" for image viewers outside ChatScreen's own dialogs (the tool-card
 * pager). ChatScreen provides it around the message list; null hides the action.
 */
val LocalMediaAsk = staticCompositionLocalOf<((MediaImage) -> Unit)?> { null }

/** A tappable, rounded, cropped image thumbnail. Callers size it; loading goes through the shared LRU. */
@Composable
fun MediaThumb(
    image: MediaImage,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current.applicationContext
    val loaded by produceState<LoadedMedia?>(initialValue = null, image.url) {
        value = LoadedMedia(RemoteImages.load(context, image.url))
    }
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control)
    val interaction = when {
        onClick != null && onLongClick != null -> Modifier.combinedClickable(
            role = Role.Button,
            onClick = onClick,
            onLongClick = onLongClick,
        )
        onClick != null -> Modifier.clickable(role = Role.Button, onClick = onClick)
        else -> Modifier
    }
    Box(
        modifier
            .clip(shape)
            .background(c.surfaceVariant.copy(alpha = 0.6f))
            .then(interaction),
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
        // Drawn after the image: a border on the same node would sit underneath the crop.
        if (selected) Box(Modifier.matchParentSize().border(2.dp, c.accent, shape))
    }
}

/** The chat's Media sheet: every image in the session as an adaptive lazy grid. */
@Composable
fun MediaSheet(
    images: List<MediaImage>,
    onDismiss: () -> Unit,
    onOpen: (Int) -> Unit,
    onOpenMessage: ((String) -> Unit)? = null,
    onAsk: ((MediaImage) -> Unit)? = null,
) {
    if (images.isEmpty()) return
    val ask = onAsk ?: LocalMediaAsk.current
    val context = LocalContext.current.applicationContext
    val height = LocalConfiguration.current.screenHeightDp.dp * 0.8f
    val save = rememberMediaSave()
    val share = rememberMediaShare()
    var menuFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { MediaFiles.sweep(context) } }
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
                Box {
                    MediaThumb(
                        image = image,
                        modifier = Modifier.fillMaxWidth().height(GridCell),
                        onClick = { onOpen(index) },
                        onLongClick = { menuFor = image.key },
                    )
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(OcSpace.xxs)
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                            .clickable(role = Role.Button) { menuFor = image.key }
                            .testTag(OcTags.MEDIA_ACTION_MENU),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = "Image actions",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    MediaActionMenu(
                        expanded = menuFor == image.key,
                        image = image,
                        onDismiss = { menuFor = null },
                        onSave = save,
                        onShare = share,
                        onOpenMessage = onOpenMessage,
                        onAsk = ask,
                    )
                }
            }
        }
    }
}

/** Full-screen swipe-through viewer for one tool result or the whole session. Pinch/double-tap zooms. */
@Composable
fun ImagePager(
    images: List<MediaImage>,
    start: Int,
    onDismiss: () -> Unit,
    onOpenMessage: ((String) -> Unit)? = null,
    onAsk: ((MediaImage) -> Unit)? = null,
) {
    // The caller's list is live — a running turn keeps adding tool images and the reconciling
    // refresh replaces messages — while a remembered pager keeps the page count captured at its
    // first composition. Freeze the pages for the life of the viewer so the pager's range, keys,
    // content and counter always agree; a shrinking list otherwise indexed past the end.
    val pages = remember { images }
    if (pages.isEmpty()) return
    val ask = onAsk ?: LocalMediaAsk.current
    val context = LocalContext.current.applicationContext
    val pager = rememberPagerState(initialPage = start.coerceIn(0, pages.lastIndex)) { pages.size }
    val zoom = remember { mutableStateMapOf<Int, Float>() }
    // A zoomed page owns horizontal drags; swiping between pages resumes at 1x.
    val pageZoomed = (zoom[pager.currentPage] ?: 1f) > 1.01f
    val save = rememberMediaSave()
    val share = rememberMediaShare()
    val scope = rememberCoroutineScope()
    val strip = rememberLazyListState()
    val dismissAt = with(LocalDensity.current) { DismissThreshold.toPx() }
    // Swipe-down-to-close only at 1x: a zoomed page uses vertical drags to pan its image.
    val drag = remember { Animatable(0f) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { MediaFiles.sweep(context) } }
    LaunchedEffect(pager.currentPage) {
        if (pages.size > 1) strip.animateScrollToItem((pager.currentPage - 1).coerceAtLeast(0))
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val fade = (drag.value / dismissAt).coerceIn(0f, 1f)
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 1f - fade))
                .onSizeChanged { viewportHeight = it.height }
                .testTag(OcTags.MEDIA_DISMISS)
                .pointerInput(pageZoomed, dismissAt) {
                    if (pageZoomed) return@pointerInput
                    detectVerticalDragGestures(
                        onVerticalDrag = { change, amount ->
                            change.consume()
                            scope.launch { drag.snapTo((drag.value + amount).coerceAtLeast(0f)) }
                        },
                        onDragEnd = {
                            scope.launch {
                                val dismiss = drag.value > dismissAt
                                drag.animateTo(
                                    targetValue = if (dismiss) viewportHeight.toFloat().coerceAtLeast(dismissAt) else 0f,
                                    animationSpec = tween(if (dismiss) 160 else 220),
                                )
                                if (dismiss) onDismiss()
                            }
                        },
                        onDragCancel = {
                            scope.launch { drag.animateTo(0f, tween(220)) }
                        },
                    )
                },
        ) {
            Column(Modifier.fillMaxSize().graphicsLayer { translationY = drag.value }) {
                val current = pages[pager.currentPage.coerceIn(0, pages.lastIndex)]
                val messageId = current.messageId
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
                    if (ask != null) {
                        OcIconButton(
                            Icons.AutoMirrored.Outlined.Chat,
                            contentDescription = "Ask agent about this image",
                            onClick = { ask(current) },
                            tint = Color.White,
                            modifier = Modifier.testTag(OcTags.MEDIA_ASK),
                        )
                    }
                    OcIconButton(
                        Icons.Filled.Download,
                        contentDescription = "Save image",
                        onClick = { save(current) },
                        tint = Color.White,
                        modifier = Modifier.testTag(OcTags.MEDIA_ACTION_SAVE),
                    )
                    OcIconButton(
                        Icons.Filled.Share,
                        contentDescription = "Share image",
                        onClick = { share(current) },
                        tint = Color.White,
                        modifier = Modifier.testTag(OcTags.MEDIA_ACTION_SHARE),
                    )
                    if (messageId != null && onOpenMessage != null) {
                        OcIconButton(
                            Icons.Outlined.ChatBubbleOutline,
                            contentDescription = "Open message",
                            onClick = { onOpenMessage(messageId) },
                            tint = Color.White,
                            modifier = Modifier.testTag(OcTags.MEDIA_ACTION_OPEN),
                        )
                    }
                    Text(
                        "${pager.currentPage + 1} / ${pages.size}",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(OcRadius.control))
                            .background(Color.Black.copy(alpha = 0.5f))
                            .padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
                    )
                }
                // The image gets its own band between the bar and the strip, so neither covers it.
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxSize(),
                        // A defensive miss only quiets the pager for one frame; it can no longer throw.
                        key = { page -> pages.getOrNull(page)?.key ?: "page:$page" },
                        userScrollEnabled = !pageZoomed,
                    ) { page ->
                        pages.getOrNull(page)?.let { image ->
                            PagerImage(image, onScale = { scale -> zoom[page] = scale })
                        }
                    }
                    if (pageZoomed) {
                        Text(
                            "Pinch to zoom out",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 11.sp,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = OcSpace.sm)
                                .clip(RoundedCornerShape(OcRadius.control))
                                .background(Color.Black.copy(alpha = 0.55f))
                                .padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
                        )
                    }
                }
                if (pages.size > 1) {
                    LazyRow(
                        state = strip,
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(vertical = OcSpace.sm)
                            .testTag(OcTags.MEDIA_STRIP),
                        contentPadding = PaddingValues(horizontal = OcSpace.md),
                        horizontalArrangement = Arrangement.spacedBy(OcSpace.sm),
                    ) {
                        items(count = pages.size, key = { index -> pages[index].key }) { index ->
                            MediaThumb(
                                image = pages[index],
                                selected = index == pager.currentPage,
                                modifier = Modifier
                                    .size(StripThumb)
                                    .testTag("${OcTags.MEDIA_STRIP_ITEM}.$index"),
                                onClick = { scope.launch { pager.animateScrollToPage(index) } },
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.navigationBarsPadding())
                }
            }
        }
    }
}

@Composable
private fun MediaActionMenu(
    expanded: Boolean,
    image: MediaImage,
    onDismiss: () -> Unit,
    onSave: (MediaImage) -> Unit,
    onShare: (MediaImage) -> Unit,
    onOpenMessage: ((String) -> Unit)?,
    onAsk: ((MediaImage) -> Unit)? = null,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Save to Downloads") },
            modifier = Modifier.testTag(OcTags.MEDIA_ACTION_SAVE),
            onClick = {
                onDismiss()
                onSave(image)
            },
        )
        DropdownMenuItem(
            text = { Text("Share") },
            modifier = Modifier.testTag(OcTags.MEDIA_ACTION_SHARE),
            onClick = {
                onDismiss()
                onShare(image)
            },
        )
        if (onAsk != null) {
            DropdownMenuItem(
                text = { Text("Ask agent about this image") },
                modifier = Modifier.testTag(OcTags.MEDIA_ASK),
                onClick = {
                    onDismiss()
                    onAsk(image)
                },
            )
        }
        val messageId = image.messageId
        if (messageId != null && onOpenMessage != null) {
            DropdownMenuItem(
                text = { Text("Open message") },
                modifier = Modifier.testTag(OcTags.MEDIA_ACTION_OPEN),
                onClick = {
                    onDismiss()
                    onOpenMessage(messageId)
                },
            )
        }
    }
}

/** SAF CreateDocument whose MIME and suggested name follow the tapped image. */
private class MediaSaveContract : ActivityResultContract<MediaImage, Uri?>() {
    override fun createIntent(context: Context, input: MediaImage): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(MediaBytes.mimeOf(input))
            .putExtra(Intent.EXTRA_TITLE, MediaBytes.suggestedName(input))

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}

@Composable
private fun rememberMediaSave(): (MediaImage) -> Unit {
    val context = LocalContext.current.applicationContext
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<MediaImage?>(null) }
    val launcher = rememberLauncherForActivityResult(MediaSaveContract()) { target ->
        val image = pending
        pending = null
        if (target == null || image == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = RemoteImages.readBytes(context, image.url)
            if (bytes == null) {
                toaster.show("Couldn't load image")
                return@launch
            }
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(target)?.use { output ->
                        output.write(bytes)
                        output.flush()
                    } ?: error("Could not open the destination")
                }.isSuccess
            }
            toaster.show(if (saved) "Saved ${MediaBytes.suggestedName(image)}" else "Couldn't save image")
        }
    }
    return remember(launcher) {
        { image: MediaImage ->
            pending = image
            launcher.launch(image)
        }
    }
}

@Composable
private fun rememberMediaShare(): (MediaImage) -> Unit {
    val context = LocalContext.current.applicationContext
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    return remember(context) {
        { image: MediaImage ->
            scope.launch {
                val bytes = RemoteImages.readBytes(context, image.url)
                if (bytes == null) {
                    toaster.show("Couldn't load image")
                    return@launch
                }
                val mime = MediaBytes.sniffMime(bytes) ?: MediaBytes.mimeOf(image)
                val name = MediaBytes.suggestedName(image, mime)
                val file = withContext(Dispatchers.IO) { MediaFiles.writeShare(context, bytes, name) }
                val uri = file?.let {
                    runCatching {
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it)
                    }.getOrNull()
                }
                if (uri == null) {
                    toaster.show("Couldn't share image")
                    return@launch
                }
                runCatching {
                    shareUri(context, uri, mime, image.filename.takeIf { it.isNotBlank() })
                }.onFailure { toaster.show("No app can share this image") }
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
