package dev.opencode.mobile.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import dev.opencode.mobile.ui.theme.OcTheme

private sealed class Block {
    data class Code(val language: String?, val code: String) : Block()
    data class Paragraph(val lines: List<String>) : Block()
    data class Table(val header: List<String>, val rows: List<List<String>>) : Block()
    data class ListRow(val level: Int, val marker: String, val text: String) : Block()
    data class Heading(val level: Int, val text: String) : Block()
    data class Quote(val lines: List<String>) : Block()
    data object Rule : Block()
}

private val listRegex = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$")
private val tableSeparatorRegex = Regex("^\\s*\\|?[\\s:|-]+\\|?\\s*$")
private val headingRegex = Regex("^(#{1,6})\\s+(.*\\S)\\s*$")
private val ruleRegex = Regex("^(-{3,}|\\*{3,}|_{3,})$")

private fun splitTableRow(line: String): List<String> =
    line.trim().trim('|').split('|').map { it.trim() }

private fun parseBlocks(markdown: String): List<Block> {
    val blocks = mutableListOf<Block>()
    val para = mutableListOf<String>()
    var inFence = false
    var fenceLang: String? = null
    val fence = mutableListOf<String>()
    val lines = markdown.lines()
    var index = 0

    fun flushPara() {
        if (para.isNotEmpty()) {
            blocks.add(Block.Paragraph(para.toList()))
            para.clear()
        }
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
    return blocks
}

@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    bodySize: TextUnit = 15.sp,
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
                            modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                        )
                    }
                }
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
                    Spacer(Modifier.width(3.dp).fillMaxHeight().background(OcTheme.colors.border))
                    Text(
                        text = renderInline(block.lines.joinToString("\n"), codeColor, linkColor),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = bodySize,
                            fontStyle = FontStyle.Italic,
                            color = OcTheme.colors.textSecondary,
                        ),
                        modifier = Modifier.weight(1f).padding(start = 10.dp),
                    )
                }
                Block.Rule -> Spacer(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp).height(1.dp).background(OcTheme.colors.border),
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
                withLink(
                    LinkAnnotation.Url(
                        imageUrl,
                        TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                    ),
                ) { append(label) }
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

/** Scrollable, selectable read-only preview. Shared by the file viewer and the editor's preview pane. */
@Composable
fun MarkdownPreview(markdown: String, modifier: Modifier = Modifier) {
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
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}
