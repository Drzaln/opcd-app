package dev.opencode.mobile.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme

/** A full-width 1 dp rule between editor chrome rows. */
@Composable
internal fun EditorDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(OcTheme.colors.border))
}

/**
 * Editing shortcuts that work while a Compose control (top bar, tabs, dialogs) owns focus. The
 * CodeMirror page handles the same keys while the WebView is focused; a Compose-only handler cannot
 * see them then (see PROGRESS.md).
 */
internal fun Modifier.editorShortcuts(vm: EditorViewModel): Modifier = onPreviewKeyEvent { event ->
    if (event.type != KeyEventType.KeyDown || !event.isCtrlPressed) return@onPreviewKeyEvent false
    when (event.key) {
        Key.S -> { vm.save(); true }
        Key.P -> { vm.showPalette(true); true }
        Key.F -> { vm.command("find"); true }
        Key.G -> { vm.command("goToLine"); true }
        Key.W -> { vm.closeActive(); true }
        else -> false
    }
}

/**
 * Tabs and the file/status strip shared by the phone editor and the wide Code layout.
 *
 * Phone ([inlineStatus] = false): two compact rows — open tabs, then branch · language · position ·
 * saved state. Wide ([inlineStatus] = true): one strip — tabs on the left, status on the right (the
 * header above it already carries the project and branch).
 */
@Composable
internal fun EditorTabStrip(
    vm: EditorViewModel,
    ui: EditorUi,
    inlineStatus: Boolean,
    showBranch: Boolean,
    onOpenChanges: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = OcTheme.colors
    Column(modifier.fillMaxWidth().background(c.bg).testTag(OcTags.EDITOR_TABS)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = OcSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OcSpace.xxs),
            ) {
                if (ui.tabs.isEmpty()) {
                    Text(
                        "No file open",
                        fontSize = 12.sp,
                        color = c.textSecondary,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = OcSpace.sm),
                    )
                }
                for (tab in ui.tabs) {
                    EditorTabItem(vm = vm, tab = tab, active = tab.path == ui.active)
                }
            }
            if (inlineStatus) {
                ui.activeTab?.let { tab ->
                    EditorStatusLine(
                        tab = tab,
                        cursor = ui.cursor,
                        lsp = ui.lsp,
                        modifier = Modifier.widthIn(max = 340.dp).padding(horizontal = OcSpace.sm),
                    )
                }
            }
        }
        val activeTab = ui.activeTab
        if (!inlineStatus && activeTab != null) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = OcSize.touch).padding(start = OcSpace.xs, end = OcSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showBranch && ui.branch != null) {
                    EditorBranchChip(ui = ui, onClick = onOpenChanges, modifier = Modifier.widthIn(max = 170.dp))
                }
                EditorStatusLine(
                    tab = activeTab,
                    cursor = ui.cursor,
                    lsp = ui.lsp,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
    }
}

@Composable
private fun EditorTabItem(vm: EditorViewModel, tab: EditorTab, active: Boolean) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control)
    Row(
        Modifier
            .heightIn(min = OcSize.touch)
            .clip(shape)
            .background(if (active) c.surface else Color.Transparent)
            .then(
                if (active) Modifier.drawBehind {
                    val h = 2.dp.toPx()
                    drawRect(
                        c.link,
                        topLeft = Offset(8.dp.toPx(), size.height - h),
                        size = Size((size.width - 16.dp.toPx()).coerceAtLeast(0f), h),
                    )
                } else Modifier,
            )
            .focusRing(shape)
            .clickable(role = Role.Tab) { vm.select(tab.path) }
            .padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (tab.isImage) Icons.Outlined.Image else Icons.Outlined.Description,
            contentDescription = null,
            tint = if (active) c.link else c.textSecondary,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            tab.name,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) c.textPrimary else c.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!tab.isImage) {
            if (tab.dirty) {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(7.dp).clip(CircleShape).background(c.warning)
                        .semantics { contentDescription = "Unsaved changes" },
                )
            } else {
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Outlined.Check, contentDescription = "Saved", tint = c.green, modifier = Modifier.size(14.dp))
            }
        } else {
            Spacer(Modifier.width(4.dp))
        }
        Box(
            Modifier
                .size(OcSize.touch)
                .clip(RoundedCornerShape(OcRadius.control))
                .focusRing(RoundedCornerShape(OcRadius.control))
                .clickable(role = Role.Button) { vm.requestClose(tab.path) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Close, contentDescription = "Close ${tab.name}", tint = c.textSecondary, modifier = Modifier.size(14.dp))
        }
    }
}

/** Branch + changed count; opens the Git panel/sheet. */
@Composable
internal fun EditorBranchChip(ui: EditorUi, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control)
    Row(
        modifier
            .heightIn(min = OcSize.touch)
            .clip(shape)
            .focusRing(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = OcSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            gitLabel(ui),
            fontSize = 12.sp,
            color = c.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Language · cursor · saved state, with a small language-server dot for TS/JS tabs. */
@Composable
internal fun EditorStatusLine(
    tab: EditorTab,
    cursor: Pair<Int, Int>?,
    lsp: LspStatus,
    modifier: Modifier = Modifier,
) {
    val c = OcTheme.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
        if (tab.language in LSP_LANGUAGES) {
            LspDot(lsp)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            editorStatusText(tab, cursor, lsp),
            fontSize = 11.sp,
            color = when {
                tab.status == SaveStatus.FAILED -> c.errorText
                tab.message != null -> c.warning
                else -> c.textSecondary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LspDot(lsp: LspStatus) {
    val c = OcTheme.colors
    val (color, label) = when (lsp) {
        LspStatus.READY -> c.green to "Language server ready"
        LspStatus.STARTING -> c.warning to "Language server starting"
        LspStatus.FAILED -> c.red to "Language server failed"
        LspStatus.OFF -> c.faint to "Language server off"
    }
    Box(
        Modifier.size(7.dp).clip(CircleShape).background(color)
            .semantics { contentDescription = label },
    )
}

/** "TypeScript · LSP ready · Edited · Ln 12, Col 4" — pure so it can be unit-tested. */
internal fun editorStatusText(tab: EditorTab, cursor: Pair<Int, Int>?, lsp: LspStatus): String {
    if (tab.isImage) return "${tab.language.label} · Preview"
    val status = when (tab.status) {
        SaveStatus.SAVING -> "Saving…"
        SaveStatus.SAVED -> if (tab.dirty) "Edited" else "Saved"
        SaveStatus.FAILED -> "Failed: ${tab.message ?: "unknown error"}"
        SaveStatus.IDLE -> tab.message ?: if (tab.dirty) "Edited" else "Saved"
    }
    val server = if (tab.language in LSP_LANGUAGES) when (lsp) {
        LspStatus.READY -> " · LSP ready"
        LspStatus.STARTING -> " · LSP starting…"
        LspStatus.FAILED -> " · LSP failed"
        LspStatus.OFF -> ""
    } else ""
    val position = cursor?.let { " · Ln ${it.first}, Col ${it.second}" }.orEmpty()
    return "${tab.language.label}$server · $status$position"
}

/** "main · 3 changed" — branch label shared by the status strip and header chip. */
fun gitLabel(ui: EditorUi): String {
    val count = ui.changes?.size
    return buildString {
        append(ui.branch ?: "")
        if (count != null) append(" · ").append(if (count == 0) "clean" else "$count changed")
    }
}

/** The app-bar save affordance: accented when there is something to save, a green check when clean. */
@Composable
internal fun SaveStatusButton(vm: EditorViewModel, tab: EditorTab, modifier: Modifier = Modifier) {
    val c = OcTheme.colors
    val saving = tab.status == SaveStatus.SAVING
    val failed = tab.status == SaveStatus.FAILED
    val shape = RoundedCornerShape(OcRadius.control)
    Box(
        modifier
            .size(OcSize.touch)
            .testTag(OcTags.CODE_SAVE)
            .clip(shape)
            .focusRing(shape)
            .clickable(enabled = !saving, role = Role.Button) { vm.save(tab.path) },
        contentAlignment = Alignment.Center,
    ) {
        when {
            saving -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = c.link)
            failed -> Icon(
                Icons.Outlined.Check,
                contentDescription = "Save ${tab.name} (last save failed)",
                tint = c.red,
                modifier = Modifier.size(OcSize.icon),
            )
            tab.dirty -> Icon(
                Icons.Outlined.Check,
                contentDescription = "Save ${tab.name}",
                tint = c.link,
                modifier = Modifier.size(OcSize.icon),
            )
            else -> Icon(
                Icons.Outlined.Check,
                contentDescription = "Saved",
                tint = c.green,
                modifier = Modifier.size(OcSize.icon),
            )
        }
    }
}

/** Wide header's "Go to file" search pill (Ctrl P); the phone uses the top-bar search icon. */
@Composable
internal fun EditorGoToFilePill(vm: EditorViewModel, modifier: Modifier = Modifier) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control)
    Row(
        modifier
            .widthIn(min = 160.dp, max = 280.dp)
            .testTag(OcTags.CODE_GOTO_FILE)
            .heightIn(min = OcSize.touch)
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.control, shape)
            .focusRing(shape)
            .clickable(role = Role.Button) { vm.showPalette(true) }
            .padding(horizontal = OcSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(OcSpace.sm))
        Text("Go to file", fontSize = 12.sp, color = c.textSecondary, maxLines = 1, modifier = Modifier.weight(1f))
        Text("Ctrl P", fontSize = 10.sp, color = c.faint, maxLines = 1)
    }
}

/** Coding keys above the soft keyboard; horizontally scrollable, every key is a 48 dp target. */
@Composable
internal fun EditorKeyRow(vm: EditorViewModel, modifier: Modifier = Modifier) {
    val c = OcTheme.colors
    val keys: List<Pair<String, String>> = listOf(
        "Ask" to "askAgent",
        "Tab" to "insertTab",
        "//" to "toggleComment",
        "⇡" to "addCursorAbove",
        "⇣" to "addCursorBelow",
        "Sel+" to "selectNextOccurrence",
        "←" to "left",
        "→" to "right",
    )
    val inserts = listOf("{ }" to "{}", "( )" to "()", "[ ]" to "[]", "< >" to "<>", "=" to "=", "'" to "'", "\"" to "\"", ";" to ";")
    Row(
        modifier
            .fillMaxWidth()
            .background(c.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = OcSpace.sm, vertical = OcSpace.xs),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for ((label, command) in keys) {
            EditorKeyCap(
                description = keyDescription(label),
                onClick = { if (command == "toggleComment") vm.toggleComment() else vm.command(command) },
            ) {
                Text(label, fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = c.textPrimary)
            }
        }
        for ((label, text) in inserts) {
            EditorKeyCap(description = "Insert $label", onClick = { vm.insert(text) }) {
                Text(label, fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = c.textPrimary)
            }
        }
        EditorKeyCap(description = "Undo", onClick = { vm.command("undo") }) {
            Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = null, tint = c.textPrimary, modifier = Modifier.size(16.dp))
        }
    }
}

private fun keyDescription(label: String): String = when (label) {
    "←" -> "Cursor left"
    "→" -> "Cursor right"
    "⇡" -> "Add cursor above"
    "⇣" -> "Add cursor below"
    "Sel+" -> "Select next occurrence"
    "Ask" -> "Ask agent about selection"
    "//" -> "Toggle comment"
    "Tab" -> "Insert tab"
    else -> label
}

@Composable
private fun EditorKeyCap(description: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control)
    Box(
        Modifier
            .heightIn(min = OcSize.touch)
            .widthIn(min = OcSize.touch)
            .clip(shape)
            .background(c.bg)
            .border(1.dp, c.borderSoft, shape)
            // Tapping a key must not pull DOM focus (and the IME) away from CodeMirror.
            .focusProperties { canFocus = false }
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = OcSpace.md),
        contentAlignment = Alignment.Center,
    ) { content() }
}
