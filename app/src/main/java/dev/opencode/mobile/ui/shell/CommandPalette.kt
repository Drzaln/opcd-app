package dev.opencode.mobile.ui.shell

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.data.model.Session
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.AppTab
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.SearchField
import dev.opencode.mobile.ui.common.SectionHeader
import dev.opencode.mobile.ui.common.shortenPath
import dev.opencode.mobile.ui.files.FileSearchModel
import dev.opencode.mobile.ui.sessions.SessionFilters
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/** Where an entry lives in the palette; also the section header shown above it. */
enum class PaletteGroup(val label: String) {
    RECENT("Recent"),
    TABS("Tabs"),
    SETTINGS("Settings"),
    SESSIONS("Sessions"),
    FILES("Files"),
    COMMANDS("Commands"),
}

/** What picking an entry does. The activity owns navigation and side effects. */
sealed interface PaletteAction {
    data class SwitchTab(val tab: AppTab) : PaletteAction

    /** Opens Settings (as a tab); [section] is the row the palette aimed at. */
    data class OpenSettings(val section: String? = null) : PaletteAction

    data object NewSession : PaletteAction

    data object Refresh : PaletteAction

    data object ToggleTheme : PaletteAction

    data class OpenSession(val sessionId: String) : PaletteAction

    data class OpenFile(val path: String) : PaletteAction

    data class CopySessionId(val sessionId: String) : PaletteAction
}

/** Resolved at draw time, so the pure model never holds a Compose vector. */
enum class PaletteIcon {
    TAB,
    SETTINGS,
    SESSION,
    FILE,
    NEW,
    REFRESH,
    THEME,
    COPY,
    COMMAND,
}

/** One searchable palette row. [recentable] keeps dynamic sessions/files out of the recents list. */
data class PaletteEntry(
    val id: String,
    val title: String,
    val group: PaletteGroup,
    val action: PaletteAction,
    val subtitle: String? = null,
    val keywords: String = "",
    val icon: PaletteIcon = PaletteIcon.COMMAND,
    val recentable: Boolean = true,
)

data class PaletteSection(val group: PaletteGroup, val entries: List<PaletteEntry>)

/**
 * Ranking and shaping for the global command palette. Pure so ordering, recents and empty states
 * are unit-tested; the composable only renders what this returns.
 */
object CommandPaletteModel {
    const val MAX_PER_GROUP = 10
    const val MAX_RECENTS = 6
    const val SESSION_PREVIEW = 6
    private const val RECENT_BOOST = 35

    /** Tabs (when a project is open), Settings sections and app commands. */
    fun staticEntries(hasProject: Boolean, currentSessionId: String?): List<PaletteEntry> = buildList {
        if (hasProject) {
            for (tab in AppTab.entries) {
                add(
                    PaletteEntry(
                        id = "tab.${tab.name.lowercase()}",
                        title = "Go to ${tab.label}",
                        group = PaletteGroup.TABS,
                        action = PaletteAction.SwitchTab(tab),
                        subtitle = "Tab",
                        keywords = "tab switch ${tab.label}",
                        icon = PaletteIcon.TAB,
                    ),
                )
            }
        }

        add(
            PaletteEntry(
                id = "settings.open",
                title = "Settings",
                group = PaletteGroup.SETTINGS,
                action = PaletteAction.OpenSettings(),
                subtitle = "Open the settings tab",
                keywords = "preferences configuration",
                icon = PaletteIcon.SETTINGS,
            ),
        )
        fun section(id: String, title: String, keywords: String) = add(
            PaletteEntry(
                id = "settings.$id",
                title = title,
                group = PaletteGroup.SETTINGS,
                action = PaletteAction.OpenSettings(title),
                subtitle = "Settings section",
                keywords = keywords,
                icon = PaletteIcon.SETTINGS,
            ),
        )
        section("appearance", "Appearance", "theme fonts keyboard shortcuts")
        section("notifications", "Notifications", "alerts watcher permission")
        section("mcp", "MCP servers", "mcp tools servers status")
        section("helper", "Mac helper", "mac helper lsp prettier metro adb")
        section("go", "OpenCode Go", "go plan usage key zen")
        section("security", "Security", "cache secrets clear")
        section("about", "About", "update version build")

        if (hasProject) {
            add(
                PaletteEntry(
                    id = "cmd.new-session",
                    title = "New session",
                    group = PaletteGroup.COMMANDS,
                    action = PaletteAction.NewSession,
                    subtitle = "Start a chat in this folder",
                    keywords = "new chat create session",
                    icon = PaletteIcon.NEW,
                ),
            )
        }
        add(
            PaletteEntry(
                id = "cmd.refresh",
                title = "Refresh connection",
                group = PaletteGroup.COMMANDS,
                action = PaletteAction.Refresh,
                subtitle = "Re-check the server and pending prompts",
                keywords = "refresh reload reconnect",
                icon = PaletteIcon.REFRESH,
            ),
        )
        add(
            PaletteEntry(
                id = "cmd.toggle-theme",
                title = "Toggle theme",
                group = PaletteGroup.COMMANDS,
                action = PaletteAction.ToggleTheme,
                subtitle = "Switch between light and dark",
                keywords = "theme dark light appearance",
                icon = PaletteIcon.THEME,
            ),
        )
        if (!currentSessionId.isNullOrBlank()) {
            add(
                PaletteEntry(
                    id = "cmd.copy-session-id",
                    title = "Copy session ID",
                    group = PaletteGroup.COMMANDS,
                    action = PaletteAction.CopySessionId(currentSessionId),
                    subtitle = currentSessionId,
                    keywords = "copy session id clipboard",
                    icon = PaletteIcon.COPY,
                ),
            )
        }
    }

    /** Sessions in the current project, newest first; [SessionFilters] keeps the folder rule. */
    fun sessionEntries(sessions: List<Session>, directory: String?): List<PaletteEntry> =
        SessionFilters.apply(sessions, directory, "").map { session ->
            val title = session.title.ifBlank { "Untitled session" }
            PaletteEntry(
                id = "session:${session.id}",
                title = title,
                group = PaletteGroup.SESSIONS,
                action = PaletteAction.OpenSession(session.id),
                subtitle = shortenPath(session.directory, 1)
                    .ifEmpty { "Session ${session.id.take(8)}" },
                keywords = "${session.id} ${session.directory}",
                icon = PaletteIcon.SESSION,
                recentable = false,
            )
        }

    fun fileEntries(paths: List<String>): List<PaletteEntry> =
        FileSearchModel.normalizeFiles(paths).map { path ->
            val name = path.substringAfterLast('/').ifBlank { path }
            val folder = shortenPath(path.substringBeforeLast('/', ""), 2)
            PaletteEntry(
                id = "file:$path",
                title = name,
                group = PaletteGroup.FILES,
                action = PaletteAction.OpenFile(path),
                subtitle = folder.ifEmpty { "Project root" },
                keywords = path,
                icon = PaletteIcon.FILE,
                recentable = false,
            )
        }

    /**
     * Grouped, ranked rows. A blank query shows recents first, then everything in group order;
     * a typed query is scored by title/subtitle/keywords (recent picks get a small boost) and the
     * groups follow their best match.
     */
    fun sections(
        entries: List<PaletteEntry>,
        query: String,
        recents: List<String> = emptyList(),
    ): List<PaletteSection> {
        val needle = query.trim()
        if (needle.isEmpty()) {
            val byId = entries.associateBy { it.id }
            val recent = recents.asSequence()
                .mapNotNull { byId[it] }
                .filter { it.recentable }
                .distinctBy { it.id }
                .take(MAX_RECENTS)
                .toList()
            return buildList {
                if (recent.isNotEmpty()) add(PaletteSection(PaletteGroup.RECENT, recent))
                for (group in PaletteGroup.entries) {
                    if (group == PaletteGroup.RECENT) continue
                    val matches = entries.filter { it.group == group }
                    if (matches.isEmpty()) continue
                    val visible = if (group == PaletteGroup.SESSIONS) {
                        matches.take(SESSION_PREVIEW)
                    } else {
                        matches.take(MAX_PER_GROUP)
                    }
                    add(PaletteSection(group, visible))
                }
            }
        }

        val recentIds = recents.toSet()
        val ranked = entries.asSequence()
            .mapNotNull { entry ->
                score(entry, needle)?.let { value ->
                    entry to (value + if (entry.id in recentIds) RECENT_BOOST else 0)
                }
            }
            .sortedWith(
                compareByDescending<Pair<PaletteEntry, Int>> { it.second }
                    .thenBy { it.first.title.lowercase() },
            )
            .toList()

        val grouped = LinkedHashMap<PaletteGroup, MutableList<PaletteEntry>>()
        for ((entry, _) in ranked) {
            grouped.getOrPut(entry.group) { mutableListOf() }.add(entry)
        }
        return grouped.map { (group, matches) -> PaletteSection(group, matches.take(MAX_PER_GROUP)) }
    }

    /** Best of title (highest weight), subtitle and keywords; null when [query] doesn't match. */
    fun score(entry: PaletteEntry, query: String): Int? {
        val needle = query.trim()
        if (needle.isEmpty()) return 0
        val title = fuzzyScore(needle, entry.title)?.plus(60)
        val subtitle = entry.subtitle?.let { fuzzyScore(needle, it) }
        val keywords = entry.keywords.takeIf { it.isNotBlank() }?.let { fuzzyScore(needle, it)?.minus(8) }
        return listOfNotNull(title, subtitle, keywords).maxOrNull()
    }

    /**
     * Subsequence score with word-boundary and consecutive-run bonuses, so "cod" ranks "Go to
     * Code" above a scattered match. Case-insensitive; null when [query] is not a subsequence.
     */
    fun fuzzyScore(query: String, text: String): Int? {
        val needle = query.trim()
        if (needle.isEmpty()) return 0
        if (text.isEmpty()) return null
        var score = 0
        var matched = 0
        var previous = -2
        var streak = 0
        var first = -1
        for (index in text.indices) {
            if (matched == needle.length) break
            if (!text[index].equals(needle[matched], ignoreCase = true)) continue
            val boundary = index == 0 ||
                !text[index - 1].isLetterOrDigit() ||
                (text[index].isUpperCase() && text[index - 1].isLowerCase())
            var points = 1
            if (boundary) points += 6
            if (index == previous + 1) {
                streak++
                points += 3 + streak
            } else {
                streak = 0
            }
            if (first < 0) first = index
            previous = index
            score += points
            matched++
        }
        if (matched != needle.length) return null
        val span = previous - first + 1
        score += (needle.length * 4 - span).coerceAtLeast(0) / 2
        if (text.startsWith(needle, ignoreCase = true)) score += 30
        if (text.equals(needle, ignoreCase = true)) score += 40
        return score
    }

    /** Wrapping ↑/↓ selection over [count] rows. */
    fun moveSelection(current: Int, delta: Int, count: Int): Int =
        if (count <= 0) 0 else ((current + delta) % count + count) % count
}

private data class PaletteRow(val header: String? = null, val entry: PaletteEntry? = null)

/**
 * The app-wide command palette. Composed only while open, so nothing loads (sessions/files) and
 * nothing holds focus until the shortcut opens it. A Dialog keeps it above the editor/terminal
 * WebViews; the field takes focus here, once.
 */
@Composable
fun CommandPalette(
    appVm: AppViewModel,
    server: ServerConfig?,
    directory: String?,
    currentSessionId: String?,
    recents: List<String>,
    onPick: (PaletteEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = OcTheme.colors
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    var searchFocused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focus.requestFocus() }
    }

    var sessions by remember { mutableStateOf<List<Session>>(emptyList()) }
    var sessionsLoading by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf<List<String>>(emptyList()) }
    var filesLoading by remember { mutableStateOf(false) }
    var filesFailed by remember { mutableStateOf(false) }

    LaunchedEffect(server?.id, directory) {
        val target = server ?: return@LaunchedEffect
        sessionsLoading = true
        val loaded = runCatching {
            withContext(Dispatchers.IO) { appVm.apiFor(target).sessions(directory) }
        }.getOrDefault(emptyList())
        sessions = loaded
        sessionsLoading = false
    }

    val needle = query.trim()
    LaunchedEffect(server?.id, directory, needle) {
        val target = server
        if (target == null || needle.length < 2) {
            files = emptyList()
            filesFailed = false
            filesLoading = false
            return@LaunchedEffect
        }
        delay(180)
        filesLoading = true
        filesFailed = false
        try {
            val loaded = withContext(Dispatchers.IO) {
                appVm.apiFor(target).findFiles(needle, 40, directory)
            }
            files = FileSearchModel.normalizeFiles(loaded)
            filesFailed = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            files = emptyList()
            filesFailed = true
        } finally {
            filesLoading = false
        }
    }

    val entries = remember(server?.id, currentSessionId, sessions, files) {
        CommandPaletteModel.staticEntries(
            hasProject = server != null,
            currentSessionId = currentSessionId,
        ) + CommandPaletteModel.sessionEntries(sessions, directory) +
            CommandPaletteModel.fileEntries(files)
    }
    val sections = remember(entries, needle, recents) {
        CommandPaletteModel.sections(entries, needle, recents)
    }
    val rows = remember(sections) {
        sections.flatMap { section ->
            buildList {
                add(PaletteRow(header = section.group.label))
                section.entries.forEach { add(PaletteRow(entry = it)) }
            }
        }
    }
    val selectable = rows.mapNotNull { it.entry }
    var selected by remember { mutableIntStateOf(0) }
    LaunchedEffect(needle) {
        selected = 0
    }
    LaunchedEffect(selectable.size) {
        if (selected >= selectable.size) selected = (selectable.size - 1).coerceAtLeast(0)
    }
    val selectedEntry = selectable.getOrNull(selected)

    val listState = rememberLazyListState()
    LaunchedEffect(selectedEntry?.id, rows) {
        val index = rows.indexOfFirst { it.entry?.id == selectedEntry?.id }
        if (index >= 0) listState.animateScrollToItem(index)
    }

    fun pick(entry: PaletteEntry) {
        onPick(entry)
    }

    val shape = RoundedCornerShape(OcRadius.card + 4.dp)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.36f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                    if (native.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                        onDismiss()
                        return@onPreviewKeyEvent true
                    }
                    val chord = (native.isCtrlPressed || native.isMetaPressed) && !native.isAltPressed
                    if (chord && (native.keyCode == KeyEvent.KEYCODE_K ||
                            (native.keyCode == KeyEvent.KEYCODE_P && native.isShiftPressed))
                    ) {
                        onDismiss()
                        return@onPreviewKeyEvent true
                    }
                    when (native.keyCode) {
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (selectable.isNotEmpty()) {
                                selected = CommandPaletteModel.moveSelection(selected, 1, selectable.size)
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (selectable.isNotEmpty()) {
                                selected = CommandPaletteModel.moveSelection(selected, -1, selectable.size)
                            }
                            true
                        }
                        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (!searchFocused) return@onPreviewKeyEvent false
                            selectedEntry?.let(::pick)
                            true
                        }
                        else -> false
                    }
                }
                .imePadding()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .padding(top = 40.dp)
                    .clip(shape)
                    .background(c.popup)
                    .border(1.dp, c.border, shape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .testTag(OcTags.PALETTE),
            ) {
                SearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search tabs, sessions, files, commands",
                    focusRequester = focus,
                    trailingHint = "Esc",
                    onSearch = { selectedEntry?.let(::pick) },
                    testTag = OcTags.PALETTE_SEARCH,
                    modifier = Modifier.padding(12.dp),
                    onFocusChanged = { searchFocused = it },
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.borderSoft))
                if (sessionsLoading || filesLoading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                }

                if (rows.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            if (needle.isEmpty()) "Type to search" else "No matches for \"$needle\"",
                            fontSize = 14.sp,
                            color = c.textPrimary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            when {
                                needle.isEmpty() -> "Tabs, sessions, files and commands."
                                filesLoading -> "Searching files…"
                                filesFailed -> "Try a tab, session title or command; file search isn't available."
                                else -> "Try a tab, session title, file name or command."
                            },
                            fontSize = 12.sp,
                            color = c.textSecondary,
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                    ) {
                        itemsIndexed(rows) { _, row ->
                            val header = row.header
                            val entry = row.entry
                            if (header != null) {
                                SectionHeader(
                                    header,
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                )
                            } else if (entry != null) {
                                PaletteRowView(
                                    entry = entry,
                                    selected = entry.id == selectedEntry?.id,
                                    onPick = { pick(entry) },
                                )
                            }
                        }
                    }
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(c.borderSoft))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OcSpace.sm),
                ) {
                    Text("↑↓ navigate · Enter open · Esc close", fontSize = 11.sp, color = c.faint)
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (selectable.isEmpty()) "No results" else "${selectable.size} results",
                        fontSize = 11.sp,
                        color = c.faint,
                    )
                }
            }
        }
    }
}

@Composable
private fun PaletteRowView(entry: PaletteEntry, selected: Boolean, onPick: () -> Unit) {
    val c = OcTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) c.accentSoft else Color.Transparent)
            .clickable(onClick = onPick)
            .focusProperties { canFocus = false }
            .heightIn(min = OcSize.touch)
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag(OcTags.PALETTE_ROW),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            paletteIcon(entry),
            contentDescription = null,
            tint = if (selected) c.accent else c.textSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entry.title,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            entry.subtitle?.let { subtitle ->
                Text(
                    subtitle,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
        }
    }
}

private fun paletteIcon(entry: PaletteEntry): ImageVector = when (entry.icon) {
    PaletteIcon.TAB -> (entry.action as? PaletteAction.SwitchTab)?.tab?.icon ?: Icons.Outlined.Code
    PaletteIcon.SETTINGS -> Icons.Outlined.Settings
    PaletteIcon.SESSION -> Icons.AutoMirrored.Outlined.Chat
    PaletteIcon.FILE -> Icons.Outlined.Description
    PaletteIcon.NEW -> Icons.Filled.Add
    PaletteIcon.REFRESH -> Icons.Filled.Refresh
    PaletteIcon.THEME -> Icons.Filled.DarkMode
    PaletteIcon.COPY -> Icons.Filled.ContentCopy
    PaletteIcon.COMMAND -> Icons.Outlined.PlayArrow
}
