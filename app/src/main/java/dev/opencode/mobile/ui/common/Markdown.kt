package dev.opencode.mobile.ui.common

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.data.net.FileWriter
import dev.opencode.mobile.ui.chat.RemoteImagePolicy
import dev.opencode.mobile.ui.chat.RemoteImages
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal sealed class Block {
    data class Code(val language: String?, val code: String) : Block()
    data class Paragraph(val lines: List<String>) : Block()
    data class Table(val header: List<String>, val rows: List<List<String>>) : Block()
    data class ListRow(val level: Int, val marker: String, val text: String) : Block()
    data class Heading(val level: Int, val text: String) : Block()
    data class Quote(val lines: List<String>) : Block()
    data class Image(val alt: String, val url: String) : Block()
    /** Images beyond [MarkdownImages.MAX_PER_MESSAGE], collapsed into one line. */
    data class ImageOverflow(val count: Int) : Block()
    data object Rule : Block()
}

private val listRegex = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$")
private val tableSeparatorRegex = Regex("^\\s*\\|?[\\s:|-]+\\|?\\s*$")
private val headingRegex = Regex("^(#{1,6})\\s+(.*\\S)\\s*$")
private val ruleRegex = Regex("^(-{3,}|\\*{3,}|_{3,})$")
private val imageRegex = Regex("!\\[([^\\]]*)\\]\\(([^)\\s]+)\\)")

private fun splitTableRow(line: String): List<String> =
    line.trim().trim('|').split('|').map { it.trim() }

internal fun parseBlocks(markdown: String): List<Block> {
    val blocks = mutableListOf<Block>()
    val para = mutableListOf<String>()
    var inFence = false
    var fenceLang: String? = null
    val fence = mutableListOf<String>()
    val lines = markdown.lines()
    var index = 0

    fun flushPara() {
        if (para.isNotEmpty()) flushParagraphLines(para, blocks)
        para.clear()
    }

    while (index < lines.size) {
        val line = lines[index]
        if (inFence) {
            if (line.trimStart().startsWith("```")) {
                blocks.add(Block.Code(fenceLang, fence.joinToString("\n")))
                fence.clear()
                inFence = false
                fenceLang = null
            } else {
                fence.add(line)
            }
            index++
            continue
        }
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```")) {
            flushPara()
            inFence = true
            fenceLang = trimmed.removePrefix("```").trim().ifEmpty { null }
            index++
            continue
        }
        val heading = headingRegex.find(line.trim())
        if (heading != null) {
            flushPara()
            blocks.add(Block.Heading(heading.groupValues[1].length, heading.groupValues[2]))
            index++
            continue
        }
        if (ruleRegex.matches(line.trim())) {
            flushPara()
            blocks.add(Block.Rule)
            index++
            continue
        }
        if (trimmed.startsWith(">")) {
            flushPara()
            val quoted = mutableListOf<String>()
            while (index < lines.size && lines[index].trimStart().startsWith(">")) {
                quoted.add(lines[index].trimStart().removePrefix(">").removePrefix(" "))
                index++
            }
            blocks.add(Block.Quote(quoted))
            continue
        }
        // Table: a pipe row followed by a separator row.
        if (trimmed.startsWith("|") && index + 1 < lines.size && tableSeparatorRegex.matches(lines[index + 1]) && lines[index + 1].contains('-')) {
            flushPara()
            val header = splitTableRow(line)
            index += 2
            val rows = mutableListOf<List<String>>()
            while (index < lines.size && lines[index].trimStart().startsWith("|")) {
                rows.add(splitTableRow(lines[index]))
                index++
            }
            blocks.add(Block.Table(header, rows))
            continue
        }
        val listMatch = listRegex.find(line)
        if (listMatch != null) {
            flushPara()
            val indent = listMatch.groupValues[1].replace("\t", "  ").length
            val rawMarker = listMatch.groupValues[2]
            val marker = if (rawMarker.first().isDigit()) rawMarker else "•"
            blocks.add(Block.ListRow(indent / 2, marker, listMatch.groupValues[3]))
            index++
            continue
        }
        if (line.isBlank()) {
            flushPara()
        } else {
            para.add(line)
        }
        index++
    }
    flushPara()
    if (inFence) blocks.add(Block.Code(fenceLang, fence.joinToString("\n")))
    return capImages(blocks)
}

/**
 * Emits a paragraph's lines, splitting `![alt](url)` occurrences into image blocks so an image on
 * its own line (or inline in prose) renders as an image and the text keeps stream order.
 */
private fun flushParagraphLines(lines: List<String>, blocks: MutableList<Block>) {
    val text = mutableListOf<String>()
    fun flushText() {
        if (text.isNotEmpty()) {
            blocks.add(Block.Paragraph(text.toList()))
            text.clear()
        }
    }
    for (line in lines) {
        val matches = imageRegex.findAll(line).toList()
        if (matches.isEmpty()) {
            text.add(line)
            continue
        }
        var cursor = 0
        for (match in matches) {
            val before = line.substring(cursor, match.range.first)
            if (before.isNotBlank()) text.add(before)
            flushText()
            blocks.add(Block.Image(match.groupValues[1], match.groupValues[2]))
            cursor = match.range.last + 1
        }
        val after = line.substring(cursor)
        if (after.isNotBlank()) text.add(after)
    }
    flushText()
}

/** Keeps the first [MarkdownImages.MAX_PER_MESSAGE] images and reports the rest once. */
internal fun capImages(blocks: List<Block>): List<Block> {
    val images = blocks.count { it is Block.Image }
    if (images <= MarkdownImages.MAX_PER_MESSAGE) return blocks
    val extra = images - MarkdownImages.MAX_PER_MESSAGE
    val capped = mutableListOf<Block>()
    var seen = 0
    var overflowAdded = false
    for (block in blocks) {
        if (block is Block.Image) {
            if (seen < MarkdownImages.MAX_PER_MESSAGE) {
                capped.add(block)
                seen++
            } else if (!overflowAdded) {
                capped.add(Block.ImageOverflow(extra))
                overflowAdded = true
            }
        } else {
            capped.add(block)
        }
    }
    return capped
}

@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    bodySize: TextUnit = 15.sp,
    /** Path of the rendered document: relative image URLs resolve against its folder when set. */
    imageBasePath: String? = null,
    /** Reads a project image (path already resolved by [MarkdownImages]); null keeps alt text. */
    loadProjectImage: (suspend (String) -> Bitmap?)? = null,
) {
    val blocks = remember(markdown) { parseBlocks(markdown) }
    val codeColor = MaterialTheme.colorScheme.primary
    val linkColor = MaterialTheme.colorScheme.primary
    // Unstyled Text (list rows, table headers) inherits LocalContentColor, which defaults to black
    // outside a Surface — the editor's preview pane isn't one, so set it explicitly.
    CompositionLocalProvider(LocalContentColor provides OcTheme.colors.textBody) {
    Column(modifier = modifier) {
        for (block in blocks) {
            when (block) {
                is Block.Code -> CodeBlock(
                    language = block.language,
                    code = block.code,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
                is Block.Table -> MarkdownTable(block, bodySize)
                is Block.ListRow -> Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = (12 * block.level).dp, top = 1.dp, bottom = 1.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        block.marker,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = bodySize, color = OcTheme.colors.textSecondary),
                        modifier = Modifier.width(22.dp),
                    )
                    Text(
                        text = renderInline(block.text, codeColor, linkColor),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = bodySize,
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
                is Block.Paragraph -> {
                    for (line in block.lines) {
                        Text(
                            text = renderInline(line, codeColor, linkColor),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = bodySize,
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        )
                    }
                }
                is Block.Image -> MarkdownImage(
                    alt = block.alt,
                    url = block.url,
                    bodySize = bodySize,
                    imageBasePath = imageBasePath,
                    loadProjectImage = loadProjectImage,
                )
                is Block.ImageOverflow -> Text(
                    text = "${block.count} more image${if (block.count == 1) "" else "s"} not shown",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = bodySize, color = OcTheme.colors.textSecondary),
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp),
                )
                is Block.Heading -> Text(
                    text = renderInline(block.text, codeColor, linkColor),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = headingSize(block.level, bodySize),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(top = if (block.level <= 2) 10.dp else 6.dp, bottom = 2.dp),
                )
                is Block.Quote -> Row(
                    Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(vertical = 4.dp),
                ) {
                    Spacer(Modifier.width(4.dp).fillMaxHeight().background(OcTheme.colors.border))
                    Text(
                        text = renderInline(block.lines.joinToString("\n"), codeColor, linkColor),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = bodySize,
                            fontStyle = FontStyle.Italic,
                            color = OcTheme.colors.textSecondary,
                        ),
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                }
                Block.Rule -> Spacer(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp).height(1.dp).background(OcTheme.colors.border),
                )
            }
        }
    }
    }
}

private fun headingSize(level: Int, body: TextUnit): TextUnit = when (level) {
    1 -> body.value + 5f
    2 -> body.value + 3f
    3 -> body.value + 2f
    4 -> body.value + 1f
    5 -> body.value + 0.5f
    else -> body.value
}.sp

@Composable
private fun MarkdownTable(table: Block.Table, bodySize: TextUnit) {
    val columns = maxOf(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)
    if (columns == 0) return
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().background(OcTheme.colors.surfaceVariant)) {
            for (c in 0 until columns) {
                Text(
                    table.header.getOrElse(c) { "" },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = bodySize,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
        for (row in table.rows) {
            Row(Modifier.fillMaxWidth()) {
                for (c in 0 until columns) {
                    Text(
                        row.getOrElse(c) { "" },
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = bodySize),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(OcTheme.colors.border))
        }
    }
}

private val inlineRegex = Regex(
    "!\\[([^\\]]*)\\]\\(([^)\\s]+)\\)" + // image (rendered as a link to its alt/url)
        "|\\[([^\\]]+)\\]\\(([^)\\s]+)\\)" + // markdown link
        "|\\*\\*(.+?)\\*\\*" +            // bold
        "|(?<!\\*)\\*([^*\\s][^*]*?)\\*(?!\\*)" + // italic
        "|`([^`]+)`" +               // inline code
        "|(https?://[^\\s<>()\\[\\]\"']+)", // bare URL
)

private fun renderInline(line: String, codeColor: Color, linkColor: Color): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    for (match in inlineRegex.findAll(line)) {
        if (match.range.first > cursor) {
            append(line.substring(cursor, match.range.first))
        }
        val imageUrl = match.groupValues[2]
        val linkText = match.groupValues[3]
        val linkUrl = match.groupValues[4]
        val bold = match.groupValues[5]
        val italic = match.groupValues[6]
        val code = match.groupValues[7]
        val url = match.groupValues[8]
        when {
            imageUrl.isNotEmpty() -> {
                val label = match.groupValues[1].ifBlank { imageUrl }
                // Lists/tables/headings can't hold a block image; link only sources the app may
                // actually open (no javascript:/file:, no remote URL with credentials).
                if (MarkdownImages.classify(imageUrl, basePath = null) != null) {
                    withLink(
                        LinkAnnotation.Url(
                            imageUrl,
                            TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                        ),
                    ) { append(label) }
                } else {
                    append(label)
                }
            }
            linkUrl.isNotEmpty() -> withLink(
                LinkAnnotation.Url(
                    linkUrl,
                    TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                ),
            ) { append(linkText) }
            code.isNotEmpty() -> {
                pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = codeColor))
                append(code)
                pop()
            }
            bold.isNotEmpty() -> {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                append(bold)
                pop()
            }
            italic.isNotEmpty() -> {
                pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                append(italic)
                pop()
            }
            url.isNotEmpty() -> {
                val clean = url.trimEnd('.', ',', ';', ':', '!', '?')
                val trailing = url.removePrefix(clean)
                withLink(
                    LinkAnnotation.Url(
                        clean,
                        TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                    ),
                ) { append(clean) }
                if (trailing.isNotEmpty()) append(trailing)
            }
        }
        cursor = match.range.last + 1
    }
    if (cursor < line.length) {
        append(line.substring(cursor))
    }
}

/**
 * One Markdown image block: bounded height/width, rounded, tappable for the shared zoom viewer.
 * Loading goes through the shared [RemoteImages] LRU for data:/http(s); project files come from
 * [loadProjectImage]. No source, or a failed decode, falls back to the alt/link text.
 */
@Composable
private fun MarkdownImage(
    alt: String,
    url: String,
    bodySize: TextUnit,
    imageBasePath: String?,
    loadProjectImage: (suspend (String) -> Bitmap?)?,
) {
    val source = remember(url, imageBasePath) { MarkdownImages.classify(url, imageBasePath) }
    val label = alt.ifBlank { url }
    val linkColor = MaterialTheme.colorScheme.primary
    val context = LocalContext.current.applicationContext
    val loaded by produceState<ImageLoad?>(initialValue = null, source) {
        val bitmap = when (val src = source) {
            null -> null
            is MarkdownImageSource.Data -> RemoteImages.load(context, src.url)
            is MarkdownImageSource.Remote -> RemoteImages.load(context, src.url)
            is MarkdownImageSource.Project -> loadProjectImage?.invoke(src.path)
        }
        value = ImageLoad(bitmap)
    }
    val bitmap = loaded?.bitmap
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.CenterStart) {
        when {
            loaded == null && source != null -> Box(
                Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .clip(RoundedCornerShape(OcRadius.card))
                    .background(OcTheme.colors.surfaceVariant.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = OcTheme.colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            }
            bitmap == null -> Text(
                text = imageFallback(label, url, linkColor),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = bodySize, color = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.fillMaxWidth(),
            )
            else -> {
                var viewer by rememberSaveable(url) { mutableStateOf(false) }
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .clip(RoundedCornerShape(OcRadius.card))
                        .background(OcTheme.colors.surfaceVariant.copy(alpha = 0.3f))
                        .clickable { viewer = true },
                )
                if (viewer) ImageViewerDialog(bitmap = bitmap, filename = label, onDismiss = { viewer = false })
            }
        }
    }
}

private class ImageLoad(val bitmap: Bitmap?)

/** Alt text, linkable only for sources the app may open; unsafe schemes stay plain text. */
private fun imageFallback(label: String, url: String, linkColor: Color): AnnotatedString = buildAnnotatedString {
    if (RemoteImagePolicy.isAllowed(url)) {
        withLink(
            LinkAnnotation.Url(
                url,
                TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
            ),
        ) { append(label) }
    } else {
        append(label)
    }
}

/** Reads and downsamples a project image for the preview; same 1600 px target as chat images. */
suspend fun loadProjectImage(writer: FileWriter, path: String, projectDir: String?): Bitmap? =
    withContext(Dispatchers.IO) {
        val bytes = (writer.readBytes(path, projectDir, RemoteImagePolicy.MAX_BYTES) as? FileWriter.BytesResult.Ok)
            ?.bytes ?: return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
        if (RemoteImagePolicy.tooManyPixels(bounds.outWidth, bounds.outHeight)) return@withContext null
        val options = BitmapFactory.Options().apply {
            inSampleSize = RemoteImagePolicy.sampleSize(bounds.outWidth, bounds.outHeight)
        }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }.getOrNull()
    }

/** Scrollable, selectable read-only preview. Shared by the file viewer and the editor's preview pane. */
@Composable
fun MarkdownPreview(
    markdown: String,
    modifier: Modifier = Modifier,
    imageBasePath: String? = null,
    loadProjectImage: (suspend (String) -> Bitmap?)? = null,
) {
    Box(
        modifier
            .fillMaxSize()
            .background(OcTheme.colors.bg)
            .verticalScroll(rememberScrollState()),
    ) {
        SelectionContainer(Modifier.align(Alignment.TopCenter).widthIn(max = 760.dp)) {
            MarkdownText(
                markdown = markdown,
                bodySize = 15.sp,
                imageBasePath = imageBasePath,
                loadProjectImage = loadProjectImage,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}
