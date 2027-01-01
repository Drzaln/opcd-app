package dev.opencode.mobile.ui.common

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType

/**
 * Activity-level shortcut routing. Compose `onPreviewKeyEvent` only sees keys while one of its
 * nodes has focus; the editor and xterm WebViews own focus while they are being typed in. Screens
 * register their keys here (via [OnAppShortcut]) so they also work over a WebView, and the activity
 * sends each hardware key to the highest-priority handler first.
 */
class ShortcutHost {
    private data class Registration(
        val id: Long,
        val priority: Int,
        val handler: (KeyEvent) -> Boolean,
    )

    private val registrations = mutableListOf<Registration>()
    private var nextId = 0L

    fun register(priority: Int, handler: (KeyEvent) -> Boolean): () -> Unit {
        val registration = Registration(nextId++, priority, handler)
        registrations += registration
        registrations.sortWith(
            compareByDescending<Registration> { it.priority }.thenByDescending { it.id },
        )
        return { registrations.removeAll { it.id == registration.id } }
    }

    /** True when a handler consumed the key (handlers must check ACTION_DOWN themselves). */
    fun dispatch(event: KeyEvent): Boolean =
        registrations.any { runCatching { it.handler(event) }.getOrDefault(false) }
}

/**
 * One process, one activity: screens register on the shared host without threading a provider
 * through every route. A handler only lives while its screen is composed (DisposableEffect).
 */
val AppShortcutHost = ShortcutHost()
val LocalShortcutHost = staticCompositionLocalOf { AppShortcutHost }

/**
 * Registers [handler] with the app shortcut host for as long as this composable is in the tree.
 * Higher [priority] wins; equal priorities go newest-first, so a nested screen can override its
 * host screen (wide Chat over Sessions). The latest lambda is always called.
 */
@Composable
fun OnAppShortcut(priority: Int = 0, handler: (KeyEvent) -> Boolean) {
    val host = LocalShortcutHost.current
    val latest by rememberUpdatedState(handler)
    DisposableEffect(host, priority) {
        val unregister = host.register(priority) { event -> latest(event) }
        onDispose(unregister)
    }
}

/** A key-down Ctrl shortcut (`Ctrl+Shift+…` included, Alt/Meta excluded). */
fun KeyEvent.isCtrlShortcut(): Boolean =
    action == KeyEvent.ACTION_DOWN && isCtrlPressed && !isAltPressed && !isMetaPressed

/** Ctrl+Enter / Cmd+Enter; hardware keyboards map Cmd to Meta on Android. */
fun KeyEvent.isSendShortcut(): Boolean =
    action == KeyEvent.ACTION_DOWN && isEnterKey() && (isCtrlPressed || isMetaPressed) && !isAltPressed

fun KeyEvent.isEnterKey(): Boolean =
    keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

data class Shortcut(val keys: String, val description: String)

data class ShortcutGroup(val title: String, val shortcuts: List<Shortcut>)

/**
 * The F1 / Settings → Appearance list. Keep this in step with the handlers: it is the only place
 * a tablet-keyboard user can discover the bindings.
 */
object KeyboardShortcutCatalog {
    val groups: List<ShortcutGroup> = listOf(
        ShortcutGroup(
            "App",
            listOf(
                Shortcut("Ctrl+1 / 2 / 3 / 4 / 5", "Code · Sessions · Beads · Terminal · Settings"),
                Shortcut("Ctrl+Tab / Ctrl+Shift+Tab", "Next / previous tab"),
                Shortcut("Ctrl+Shift+P / Ctrl+K", "Command palette"),
                Shortcut("Tab / Shift+Tab", "Move focus"),
                Shortcut("Enter / Space", "Activate the focused control"),
                Shortcut("F1", "Show this list (Sessions/Chat/Settings; Code/Terminal use F1 for the shell)"),
                Shortcut("Ctrl+Shift+/", "Show this list anywhere"),
            ),
        ),
        ShortcutGroup(
            "Sessions",
            listOf(
                Shortcut("Ctrl+F", "Focus the session filter"),
                Shortcut("Ctrl+N", "New session"),
                Shortcut("Ctrl+R", "Refresh sessions"),
                Shortcut("↑ / ↓", "Move between sessions"),
                Shortcut("Enter", "Open the focused session"),
            ),
        ),
        ShortcutGroup(
            "Chat",
            listOf(
                Shortcut("Ctrl+Enter", "Send"),
                Shortcut("Shift+Enter", "New line"),
                Shortcut("Esc", "Leave the composer"),
            ),
        ),
        ShortcutGroup(
            "Code",
            listOf(
                Shortcut("Ctrl+S", "Save"),
                Shortcut("Ctrl+P", "Go to file"),
                Shortcut("Ctrl+F", "Find"),
                Shortcut("Ctrl+G", "Go to line"),
                Shortcut("Ctrl+/", "Toggle comment"),
                Shortcut("Ctrl+D", "Select next occurrence"),
                Shortcut("Ctrl+Alt+↑ / ↓", "Add cursor above / below"),
                Shortcut("Alt+↑ / ↓", "Move line"),
                Shortcut("Ctrl+W", "Close tab"),
                Shortcut("Ctrl+B", "File tree"),
                Shortcut("Ctrl+J", "Bottom panel"),
                Shortcut("Ctrl+`", "Terminal panel"),
                Shortcut("Ctrl+Shift+J", "Agent chat dock"),
                Shortcut("Ctrl+Alt+B", "Chat / device column"),
            ),
        ),
        ShortcutGroup(
            "Beads",
            listOf(
                Shortcut("Ctrl+F", "Focus the ticket filter"),
                Shortcut("Ctrl+N", "New ticket"),
                Shortcut("Ctrl+R", "Refresh tickets"),
            ),
        ),
        ShortcutGroup(
            "Files",
            listOf(
                Shortcut("Ctrl+F", "Focus the file search"),
                Shortcut("Enter", "Open the focused file or folder"),
            ),
        ),
        ShortcutGroup(
            "Terminal",
            listOf(
                Shortcut("Type", "Keys go straight to the shell"),
                Shortcut("Ctrl+C / Ctrl+D / …", "Control characters reach the shell"),
                Shortcut("Arrows · Tab · Esc", "Cursor keys, completion, Esc"),
                Shortcut("Ctrl+Shift+C / V", "Copy visible / paste (native renderer)"),
            ),
        ),
    )
}

/** The shortcut cheat sheet, opened with F1 or from Settings → Appearance. */
@Composable
fun KeyboardShortcutsDialog(onDismiss: () -> Unit) {
    val c = OcTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Keyboard shortcuts", style = OcType.appBarTitle())
                Text(
                    "Physical keyboard · tablet and phone",
                    style = OcType.meta(),
                    color = c.textSecondary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        },
        text = {
            BoxWithConstraints(Modifier.heightIn(max = 480.dp)) {
                val stacked = maxWidth < 420.dp
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for ((index, group) in KeyboardShortcutCatalog.groups.withIndex()) {
                        if (index > 0) Spacer(Modifier.height(OcSpace.lg))
                        Text(
                            group.title.uppercase(),
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textSecondary,
                            modifier = Modifier.padding(bottom = OcSpace.xs),
                        )
                        for (shortcut in group.shortcuts) {
                            if (stacked) {
                                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    ShortcutKeyCap(shortcut.keys)
                                    Text(
                                        shortcut.description,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        color = c.textBody,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                            } else {
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ShortcutKeyCap(shortcut.keys, Modifier.widthIn(min = 156.dp))
                                    Spacer(Modifier.width(OcSpace.md))
                                    Text(
                                        shortcut.description,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        color = c.textBody,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = OcSize.touch)) {
                Text("Done")
            }
        },
    )
}

@Composable
private fun ShortcutKeyCap(keys: String, modifier: Modifier = Modifier) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control)
    Box(
        modifier
            .heightIn(min = 30.dp)
            .border(1.dp, c.borderSoft, shape)
            .background(c.surfaceVariant, shape)
            .padding(horizontal = OcSpace.sm, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            keys,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            color = c.textPrimary,
        )
    }
}
