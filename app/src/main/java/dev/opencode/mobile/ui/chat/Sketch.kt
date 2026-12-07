package dev.opencode.mobile.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import java.io.File

private data class SketchPoint(val offset: Offset, val pressure: Float)

private data class SketchStroke(val color: Int, val erase: Boolean, val points: List<SketchPoint>)

/** Temp-file rules for sketches; pure so they can be unit-tested. */
object SketchFiles {
    const val MAX_AGE_MS = 24L * 3600 * 1000

    fun fileName(now: Long): String = "sketch-$now.png"

    fun isStale(lastModified: Long, now: Long): Boolean = now - lastModified > MAX_AGE_MS

    /** Extracts our cache file name from a FileProvider URI path (`/sketch/sketch-….png`). */
    fun nameFromPath(path: String?): String? {
        if (path == null || !path.startsWith("/sketch/")) return null
        return path.substringAfterLast('/').takeIf { it.startsWith("sketch-") && it.endsWith(".png") }
    }

    /** Deletes the cache copy when the attachment leaves the composer (removed or sent). */
    fun delete(context: Context, uri: String) {
        val path = runCatching { android.net.Uri.parse(uri).path }.getOrNull()
        val name = nameFromPath(path) ?: return
        runCatching { File(File(context.cacheDir, "sketch"), name).delete() }
    }

    /** Deletes yesterday's sketches (attachments are copied into the message by then). */
    fun cleanup(context: Context, now: Long = System.currentTimeMillis()) {
        val dir = File(context.cacheDir, "sketch")
        dir.listFiles()?.forEach { if (isStale(it.lastModified(), now)) it.delete() }
    }
}

/** Fullscreen pen/finger sketch pad; exports a PNG into cache for the normal attachment flow. */
@Composable
fun SketchDialog(
    onDismiss: () -> Unit,
    onAttach: (Uri) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val density = LocalDensity.current
    val strokePx = with(density) { 3.dp.toPx() }
    val c = OcTheme.colors
    val background = c.bg
    val bgArgb = background.toArgb()
    val strokes = remember { mutableStateListOf<SketchStroke>() }
    val redo = remember { mutableStateListOf<SketchStroke>() }
    var current by remember { mutableStateOf<SketchStroke?>(null) }
    var color by remember { mutableStateOf(c.textBody) }
    var eraser by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var saveError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { SketchFiles.cleanup(context) }

    val palette = listOf(
        "Ink" to c.textBody,
        "Blue" to Color(0xFF3B8EEA),
        "Red" to Color(0xFFF14C4C),
        "Green" to Color(0xFF23D18B),
        "Yellow" to Color(0xFFF5F543),
    )

    fun export(): Uri? {
        if (size.width <= 0 || size.height <= 0 || strokes.isEmpty()) return null
        val scale = minOf(1f, 2400f / maxOf(size.width, size.height))
        val outW = (size.width * scale).toInt().coerceAtLeast(1)
        val outH = (size.height * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(bgArgb)
        canvas.scale(scale, scale)
        val paint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        for (stroke in strokes) {
            val points = stroke.points
            for (i in 1 until points.size) {
                paint.color = if (stroke.erase) bgArgb else stroke.color
                paint.strokeWidth = if (stroke.erase) strokePx * 6f else strokePx * (0.6f + points[i].pressure * 0.8f)
                canvas.drawLine(
                    points[i - 1].offset.x, points[i - 1].offset.y,
                    points[i].offset.x, points[i].offset.y,
                    paint,
                )
            }
        }
        val dir = File(context.cacheDir, "sketch").apply { mkdirs() }
        val file = File(dir, SketchFiles.fileName(System.currentTimeMillis()))
        return runCatching {
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.onFailure { saveError = it.message }.getOrNull()
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(background).statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = OcSpace.sm, vertical = OcSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Sketch",
                    style = OcType.appBarTitle(),
                    color = c.textPrimary,
                    modifier = Modifier.padding(horizontal = OcSpace.sm).semantics { heading() },
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = OcSize.touch)) { Text("Cancel") }
                TextButton(
                    onClick = {
                        val uri = export()
                        if (uri != null) onAttach(uri) else saveError = "Draw something first"
                    },
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Attach") }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = OcSpace.sm),
                horizontalArrangement = Arrangement.spacedBy(OcSpace.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OcIconButton(
                    Icons.AutoMirrored.Outlined.Undo,
                    contentDescription = "Undo",
                    enabled = strokes.isNotEmpty(),
                    onClick = { strokes.removeLastOrNull()?.let { redo.add(it) } },
                )
                OcIconButton(
                    Icons.AutoMirrored.Outlined.Redo,
                    contentDescription = "Redo",
                    enabled = redo.isNotEmpty(),
                    onClick = { redo.removeLastOrNull()?.let { strokes.add(it) } },
                )
                OcIconButton(
                    Icons.Outlined.Delete,
                    contentDescription = "Clear sketch",
                    enabled = strokes.isNotEmpty(),
                    onClick = { strokes.clear(); redo.clear() },
                )
                TextButton(
                    onClick = { eraser = !eraser },
                    modifier = Modifier
                        .heightIn(min = OcSize.touch)
                        .semantics { stateDescription = if (eraser) "On" else "Off" },
                ) {
                    Text(if (eraser) "Eraser on" else "Eraser", color = if (eraser) c.link else c.textSecondary)
                }
                Text(
                    "${strokes.size} strokes",
                    color = c.textSecondary,
                    style = OcType.meta(),
                    maxLines = 1,
                    modifier = Modifier.padding(end = OcSpace.sm),
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = OcSpace.sm, vertical = OcSpace.xs)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(OcSpace.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for ((name, swatch) in palette) {
                    val selected = !eraser && swatch == color
                    Box(
                        Modifier
                            .size(OcSize.touch)
                            .clip(CircleShape)
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { color = swatch; eraser = false },
                            )
                            .semantics { contentDescription = "$name ink" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .then(if (selected) Modifier.border(2.dp, c.textPrimary, CircleShape) else Modifier),
                        )
                    }
                }
            }
            saveError?.let {
                Text(
                    it,
                    color = c.red,
                    modifier = Modifier
                        .padding(horizontal = OcSpace.lg)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding()) {
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .background(background)
                        .onSizeChanged { size = it }
                        .semantics { contentDescription = "Sketch pad. Draw with one finger." }
                        .pointerInput(eraser, color) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    current = SketchStroke(
                                        color = color.toArgb(),
                                        erase = eraser,
                                        points = listOf(SketchPoint(offset, 1f)),
                                    )
                                },
                                onDrag = { change, _ ->
                                    val stroke = current ?: return@detectDragGestures
                                    current = stroke.copy(
                                        points = stroke.points + SketchPoint(
                                            change.position,
                                            change.pressure.coerceIn(0.2f, 1f),
                                        ),
                                    )
                                },
                                onDragEnd = {
                                    current?.let { strokes.add(it); redo.clear() }
                                    current = null
                                },
                                onDragCancel = { current = null },
                            )
                        },
                ) {
                    drawRect(background)
                    val all = buildList { addAll(strokes); current?.let { add(it) } }
                    for (stroke in all) {
                        val points = stroke.points
                        for (i in 1 until points.size) {
                            drawLine(
                                color = if (stroke.erase) background else Color(stroke.color),
                                start = points[i - 1].offset,
                                end = points[i].offset,
                                strokeWidth = if (stroke.erase) 18.dp.toPx() else strokePx * (0.6f + points[i].pressure * 0.8f),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun <T> MutableList<T>.removeLastOrNull(): T? = if (isEmpty()) null else removeAt(lastIndex)
