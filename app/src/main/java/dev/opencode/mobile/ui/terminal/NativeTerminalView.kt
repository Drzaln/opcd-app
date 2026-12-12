package dev.opencode.mobile.ui.terminal

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.R
import dev.opencode.mobile.terminal.Attr
import dev.opencode.mobile.terminal.Cell
import dev.opencode.mobile.ui.common.AgentPrompt
import dev.opencode.mobile.ui.common.rememberPhysicalKeyboard
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.minTouchTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The native renderer: a Compose canvas over [dev.opencode.mobile.terminal.TerminalEmulator].
 * The pane is always dark (see [TerminalPalette]) so ANSI colours and Nerd Font glyphs stay legible
 * in light mode too. The action bar and key row live behind it, shared with the xterm renderer.
 */
@Composable
internal fun NativeTerminalView(
    vm: TerminalViewModel,
    onAskAgent: ((String) -> Unit)?,
    fontSizeSp: Float,
    renderer: String,
    xtermSupported: Boolean,
    webViewLabel: String,
    onRenderer: (String) -> Unit,
    keysVisible: Boolean,
    onToggleKeys: () -> Unit,
) {
    val frameState = vm.frame.collectAsState()
    val ui by vm.ui.collectAsState()
    val emulator = vm.emulator
    val defaultFg = TerminalPalette.foreground
    val defaultBg = TerminalPalette.background
    val terminalFont = remember {
        FontFamily(
            androidx.compose.ui.text.font.Font(R.font.jetbrains_mono_nerd_regular, androidx.compose.ui.text.font.FontWeight.Normal),
            androidx.compose.ui.text.font.Font(R.font.jetbrains_mono_nerd_bold, androidx.compose.ui.text.font.FontWeight.Bold),
        )
    }
    val mono = remember(terminalFont, fontSizeSp) {
        TextStyle(fontFamily = terminalFont, fontSize = fontSizeSp.sp, lineHeight = (fontSizeSp * 1.34f).sp, color = defaultFg)
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val cellWidth = remember(measurer) { measurer.measure(AnnotatedString("M"), mono, softWrap = false).size.width }
    val rowHeight = remember(measurer) { measurer.measure(AnnotatedString("M"), mono, softWrap = false).size.height }

    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val physicalKeyboard = rememberPhysicalKeyboard()
    // Tablet keyboard: give the shell focus on open without pulling up the soft keyboard.
    LaunchedEffect(ui.active?.id, physicalKeyboard) {
        if (physicalKeyboard && ui.active != null) {
            focusRequester.requestFocus()
            delay(120)
            keyboard?.hide()
        }
    }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var ctrl by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()
    // Follow the newest output only while parked at the bottom. A programmatic scrollTo runs at a
    // lower scroll priority than a drag, so it can't yank the viewport away while the user reads.
    val following by remember { derivedStateOf { scrollState.value >= scrollState.maxValue - 8 } }
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.maxValue }.collect { max -> if (following) scrollState.scrollTo(max) }
    }
    // A freshly attached PTY starts pinned to the bottom.
    LaunchedEffect(ui.active?.id) { scrollState.scrollTo(Int.MAX_VALUE) }

    val terminalPad = 10.dp
    val lineHPx = rowHeight.toFloat().coerceAtLeast(1f)
    var visibleRows by remember { mutableIntStateOf(24) }

    fun visibleText(): String {
        val first = (scrollState.value / lineHPx).toInt().coerceAtLeast(0)
        return emulator.readLocked { emulator.linesText(first, visibleRows) }.trimEnd()
    }

    fun allText(): String = emulator.readLocked { emulator.snapshotText() }.trimEnd()

    fun copyVisible() {
        val text = visibleText()
        if (text.isNotBlank()) copyToClipboard(context, clipboard, text)
    }

    fun copyAll() {
        val text = allText()
        if (text.isNotBlank()) copyToClipboard(context, clipboard, text)
    }

    val askVisible: (() -> Unit)? = onAskAgent?.let { agent ->
        {
            val text = visibleText()
            if (text.isNotBlank()) agent(AgentPrompt.terminal(text))
        }
    }
    val askAll: (() -> Unit)? = onAskAgent?.let { agent ->
        {
            val text = allText()
            if (text.isNotBlank()) agent(AgentPrompt.terminal(text))
        }
    }

    Column(Modifier.fillMaxSize().background(defaultBg)) {
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = terminalPad)
                .padding(top = terminalPad, bottom = 4.dp),
        ) {
            // Measure the canvas viewport HERE (not the whole column) so the PTY grid matches what is
            // actually visible — counting the key/status rows below over-reported `rows` and pushed
            // the prompt off the bottom of the screen.
            val widthPx = with(density) { maxWidth.toPx() }
            val viewportPx = with(density) { maxHeight.toPx() }
            val cell = cellWidth.toFloat().coerceAtLeast(1f)
            val lineH = lineHPx
            val cols = (widthPx / cell).toInt().coerceIn(10, 500)
            val rows = (viewportPx / lineH).toInt().coerceIn(4, 400)
            LaunchedEffect(cols, rows, ui.active?.id) {
                if (ui.active != null) vm.resize(cols, rows)
            }
            LaunchedEffect(rows) { if (visibleRows != rows) visibleRows = rows }

            // Reading the frame State in composition keeps totalLines in sync with the emulator.
            val totalLines = remember(frameState.value, cols, rows) { emulator.readLocked { emulator.totalLines() } }
            val canvasHeight = (totalLines * lineH).coerceAtLeast(viewportPx)
            val rowCache = remember(mono, widthPx, defaultFg, defaultBg) {
                RowLayoutCache { annotated, maxW, maxH ->
                    // Explicit positive Constraints — Size.Unspecified produced NaN and crashed the draw.
                    measurer.measure(
                        text = annotated,
                        style = mono,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
                        softWrap = false,
                        maxLines = 1,
                        constraints = Constraints(maxWidth = maxW, maxHeight = maxH),
                    )
                }
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .combinedClickable(
                        onClick = {
                            focusRequester.requestFocus()
                            keyboard?.show()
                        },
                        onLongClick = { showMenu = true },
                    ),
            ) {
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(with(density) { canvasHeight.toDp() }),
                ) {
                    // Read the frame state so the canvas redraws on new output, and scrollState.value
                    // below so it redraws while scrolling.
                    @Suppress("UNUSED_EXPRESSION") frameState.value
                    val first = (scrollState.value / lineH).toInt().coerceAtLeast(0)
                    val last = (first + rows + 1).coerceAtMost(totalLines)
                    val maxWidthPx = widthPx.toInt().coerceAtLeast(1)
                    val maxHeightPx = lineH.toInt().coerceAtLeast(1)
                    emulator.readLocked {
                        for (index in first until last) {
                            val cells = emulator.screenLine(index) ?: continue
                            val isCursorRow = index == emulator.cursorRow
                            val layout = rowCache.layout(
                                index = index,
                                cells = cells,
                                cursorCol = if (isCursorRow) emulator.cursorCol else -1,
                                showCursor = isCursorRow && emulator.isCursorVisible,
                                defaultFg = defaultFg,
                                defaultBg = defaultBg,
                                maxWidth = maxWidthPx,
                                maxHeight = maxHeightPx,
                            )
                            drawText(
                                textLayoutResult = layout,
                                topLeft = androidx.compose.ui.geometry.Offset(0f, index * lineH),
                            )
                        }
                    }
                    rowCache.prune(first - 32, last + 32)
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Copy visible screen") },
                        onClick = { showMenu = false; copyVisible() },
                    )
                    DropdownMenuItem(
                        text = { Text("Copy whole scrollback") },
                        onClick = { showMenu = false; copyAll() },
                    )
                    if (onAskAgent != null) {
                        DropdownMenuItem(
                            text = { Text("Ask agent about visible screen") },
                            onClick = { showMenu = false; askVisible?.invoke() },
                        )
                        DropdownMenuItem(
                            text = { Text("Ask agent about all output") },
                            onClick = { showMenu = false; askAll?.invoke() },
                        )
                    }
                }
            }

            if (!following) {
                FloatingActionButton(
                    onClick = { scope.launch { scrollState.scrollTo(Int.MAX_VALUE) } },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).minTouchTarget(),
                    containerColor = OcTheme.colors.primaryDim,
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Scroll to bottom", tint = OcTheme.colors.onAccent)
                }
            }
        }

        if (keysVisible) {
            KeyRow(
                ctrl = ctrl,
                onCtrlToggle = { ctrl = !ctrl },
                onKey = { key -> vm.send(key); if (key.contains('\r')) input = "" },
            )
        }

        TerminalActionBar(
            connected = ui.connected,
            status = when {
                ui.connected -> "connected"
                ui.status == "paused" -> "paused"
                else -> ui.status
            },
            onCopyVisible = { copyVisible() },
            onCopyAll = { copyAll() },
            onAskVisible = askVisible,
            onAskAll = askAll,
            onPaste = {
                val text = clipboard.getText()?.text
                if (!text.isNullOrEmpty()) vm.send(text)
            },
            onKeyboard = {
                focusRequester.requestFocus()
                keyboard?.show()
            },
            keysVisible = keysVisible,
            onToggleKeys = onToggleKeys,
            renderer = renderer,
            xtermSupported = xtermSupported,
            webViewLabel = webViewLabel,
            onRenderer = onRenderer,
            onClear = { vm.clearScrollback() },
            onDetach = { vm.detach() },
        )

        // Invisible capture field: keys go straight to the terminal (the shell echoes them).
        BasicTextField(
            value = input,
            onValueChange = { new ->
                when {
                    new.length > input.length -> {
                        val added = new.substring(input.length)
                        vm.send(if (ctrl) toCtrl(added) else added)
                        ctrl = false
                    }
                    new.length < input.length -> vm.send("\u007f".repeat(input.length - new.length))
                }
                input = new
            },
            keyboardOptions = KeyboardOptions(
                imeAction = ImeAction.Send,
                keyboardType = KeyboardType.Ascii,
                autoCorrectEnabled = false,
            ),
            keyboardActions = KeyboardActions(onSend = { vm.send("\r"); input = "" }),
            singleLine = true,
            cursorBrush = SolidColor(Color.Transparent),
            modifier = Modifier
                .size(1.dp)
                .alpha(0f)
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    if (native.action != android.view.KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                    if (native.isCtrlPressed && native.isShiftPressed) {
                        when (native.keyCode) {
                            android.view.KeyEvent.KEYCODE_C -> {
                                copyVisible()
                                return@onPreviewKeyEvent true
                            }
                            android.view.KeyEvent.KEYCODE_V -> {
                                clipboard.getText()?.text?.takeIf { it.isNotEmpty() }?.let(vm::send)
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                    val sequence = TerminalKeys.sequence(
                        keyCode = native.keyCode,
                        ctrl = native.isCtrlPressed,
                        alt = native.isAltPressed,
                        shift = native.isShiftPressed,
                        inputEmpty = input.isEmpty(),
                    ) ?: return@onPreviewKeyEvent false
                    vm.send(sequence)
                    if (native.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
                        native.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER ||
                        (native.isCtrlPressed && native.keyCode == android.view.KeyEvent.KEYCODE_C)
                    ) {
                        input = ""
                    }
                    true
                },
        )
    }
}

private fun copyToClipboard(
    context: android.content.Context,
    clipboard: androidx.compose.ui.platform.ClipboardManager,
    text: String,
) {
    if (text.isBlank()) return
    clipboard.setText(AnnotatedString(text))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

private fun rowAnnotated(
    cells: List<Cell>,
    cursorCol: Int,
    showCursor: Boolean,
    defaultFg: Color,
    defaultBg: Color,
): AnnotatedString = buildAnnotatedString {
    for ((index, cell) in cells.withIndex()) {
        val inverse = cell.attr and Attr.INVERSE != 0
        var fg = ansiColor(cell.fg, defaultFg)
        var bg = ansiColor(cell.bg, defaultBg)
        if (inverse) {
            val t = fg; fg = bg; bg = t
        }
        val isCursor = showCursor && index == cursorCol
        if (isCursor) {
            val t = fg; fg = bg; bg = t
        }
        val span = SpanStyle(
            color = fg,
            background = if (bg == defaultBg) Color.Unspecified else bg,
            fontWeight = if (cell.attr and Attr.BOLD != 0) FontWeight.Bold else null,
            fontStyle = if (cell.attr and Attr.ITALIC != 0) FontStyle.Italic else null,
            textDecoration = if (cell.attr and Attr.UNDERLINE != 0) TextDecoration.Underline else null,
        )
        withStyle(span) { append(if (cell.ch == '\u0000') ' ' else cell.ch) }
    }
}

/**
 * Per-row layout cache: rebuilding a styled [AnnotatedString] and re-measuring it for every visible
 * row on every frame was the main source of terminal jank. A row is only re-laid-out when its cells
 * or cursor state actually change; the check compares the raw cell attributes (no allocation).
 */
private class RowLayoutCache(
    private val measure: (AnnotatedString, Int, Int) -> TextLayoutResult,
) {
    private class Entry(
        val ch: CharArray,
        val fg: IntArray,
        val bg: IntArray,
        val attr: IntArray,
    ) {
        var cursorCol = Int.MIN_VALUE
        var showCursor = false
        var layout: TextLayoutResult? = null

        fun matches(cells: List<Cell>): Boolean {
            val size = ch.size
            if (cells.size != size) return false
            for (i in 0 until size) {
                val c = cells[i]
                if (ch[i] != c.ch || fg[i] != c.fg || bg[i] != c.bg || attr[i] != c.attr) return false
            }
            return true
        }

        fun copyFrom(cells: List<Cell>) {
            for (i in ch.indices) {
                val c = cells[i]
                ch[i] = c.ch; fg[i] = c.fg; bg[i] = c.bg; attr[i] = c.attr
            }
        }
    }

    private val entries = HashMap<Int, Entry>()

    fun layout(
        index: Int,
        cells: List<Cell>,
        cursorCol: Int,
        showCursor: Boolean,
        defaultFg: Color,
        defaultBg: Color,
        maxWidth: Int,
        maxHeight: Int,
    ): TextLayoutResult {
        val cached = entries[index]
        if (cached?.layout != null && cached.cursorCol == cursorCol &&
            cached.showCursor == showCursor && cached.matches(cells)
        ) {
            return cached.layout!!
        }
        val entry = cached?.takeIf { it.ch.size == cells.size }
            ?: Entry(CharArray(cells.size), IntArray(cells.size), IntArray(cells.size), IntArray(cells.size))
        entry.copyFrom(cells)
        entry.cursorCol = cursorCol
        entry.showCursor = showCursor
        entry.layout = measure(rowAnnotated(cells, cursorCol, showCursor, defaultFg, defaultBg), maxWidth, maxHeight)
        entries[index] = entry
        return entry.layout!!
    }

    /** Drop rows that scrolled far out of the viewport so the cache can't grow without bound. */
    fun prune(lo: Int, hi: Int) {
        if (entries.size <= 128) return
        entries.entries.removeAll { it.key < lo || it.key > hi }
    }
}
