package dev.opencode.mobile.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.ViewKanban
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.minTouchTarget

/** The five top-level destinations. [label] is what TalkBack reads and the rail/bottom bar shows. */
enum class AppTab(val label: String, val icon: ImageVector) {
    CODE("Code", Icons.Outlined.Code),
    SESSIONS("Sessions", Icons.AutoMirrored.Outlined.Chat),
    BEADS("Beads", Icons.Outlined.ViewKanban),
    TERMINAL("Terminal", Icons.Outlined.Terminal),
    SETTINGS("Settings", Icons.Outlined.Settings),
}

/**
 * Keeps the tab strip focusable after a keyboard tab switch (Ctrl+1–4 / Ctrl+Tab): the target
 * destination's bar registers its requester here, so focus lands on the selected tab instead of
 * staying on the old one. Tracks whether focus actually was on a tab, so switching from the editor
 * does not steal focus away from it.
 */
object TabFocus {
    private val requesters = mutableMapOf<AppTab, FocusRequester>()
    private var focusedTab: AppTab? = null

    fun register(tab: AppTab, requester: FocusRequester) { requesters[tab] = requester }

    fun unregister(tab: AppTab, requester: FocusRequester) {
        if (requesters[tab] === requester) requesters.remove(tab)
        if (focusedTab == tab) focusedTab = null
    }

    fun noteFocus(tab: AppTab, focused: Boolean) {
        if (focused) focusedTab = tab else if (focusedTab == tab) focusedTab = null
    }

    fun wasOnTabs(): Boolean = focusedTab != null

    fun focus(tab: AppTab) {
        requesters[tab]?.let { runCatching { it.requestFocus() } }
    }
}

/** True while the activity draws the tabs as a side rail (wide screens): bottom bars then stay hidden. */
val LocalNavRail = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * Phone navigation: five 48 dp destinations with a 48×30 selected pill, a 10.5 sp label that may
 * grow with dynamic type, and its own navigation-bar inset so it can be the bottom bar of any
 * layout. Selected state is exposed to TalkBack (`Role.Tab` + `selected`).
 */
@Composable
fun AppBottomBar(selected: AppTab, onSelect: (AppTab) -> Unit) {
    if (LocalNavRail.current) return
    val c = OcTheme.colors
    Column(Modifier.fillMaxWidth().background(c.bg)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                .heightIn(min = 64.dp)
                .padding(horizontal = OcSpace.sm, vertical = 4.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (tab in AppTab.entries) {
                Box(Modifier.weight(1f).testTag(OcTags.tab(tab))) {
                    BottomTabItem(
                        tab = tab,
                        selected = tab == selected,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { if (tab != selected) onSelect(tab) },
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomTabItem(tab: AppTab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = OcTheme.colors
    val focusRequester = remember { FocusRequester() }
    DisposableEffect(tab, focusRequester) {
        TabFocus.register(tab, focusRequester)
        onDispose { TabFocus.unregister(tab, focusRequester) }
    }
    Column(
        modifier
            .testTag("tab_${tab.name.lowercase()}")
            .minTouchTarget()
            .clip(RoundedCornerShape(OcRadius.card))
            .focusRing(RoundedCornerShape(OcRadius.card))
            .focusRequester(focusRequester)
            .onFocusChanged { TabFocus.noteFocus(tab, it.isFocused) }
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = OcSpace.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .widthIn(min = 48.dp)
                .height(30.dp)
                .clip(RoundedCornerShape(OcRadius.navPill))
                .background(if (selected) c.accentSoft else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                tab.icon,
                contentDescription = null,
                tint = if (selected) c.link else c.textSecondary,
                modifier = Modifier.size(OcSize.icon),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            tab.label,
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) c.textPrimary else c.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The same destinations as a side rail (82 dp): labels on screens at least 480 dp tall, icons only
 * on short landscape layouts. Selected state is exposed as a tab; the rail pads itself for the
 * status/navigation bars so every screen can draw edge to edge.
 */
@Composable
fun AppNavRail(
    selected: AppTab,
    onSelect: (AppTab) -> Unit,
    labels: Boolean = false,
    modifier: Modifier = Modifier,
    footer: @Composable () -> Unit = {},
) {
    val c = OcTheme.colors
    Column(
        modifier
            .width(OcSize.rail)
            .fillMaxHeight()
            .background(c.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
            .padding(horizontal = 6.dp, vertical = OcSpace.sm)
            .selectableGroup(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for (tab in AppTab.entries) {
            Box(Modifier.fillMaxWidth().testTag(OcTags.tab(tab))) {
                RailItem(
                    tab = tab,
                    selected = tab == selected,
                    labels = labels,
                    onClick = { if (tab != selected) onSelect(tab) },
                )
            }
            Spacer(Modifier.height(2.dp))
        }
        Spacer(Modifier.weight(1f))
        footer()
    }
}

@Composable
private fun RailItem(tab: AppTab, selected: Boolean, labels: Boolean, onClick: () -> Unit) {
    val c = OcTheme.colors
    val focusRequester = remember { FocusRequester() }
    DisposableEffect(tab, focusRequester) {
        TabFocus.register(tab, focusRequester)
        onDispose { TabFocus.unregister(tab, focusRequester) }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .testTag("tab_${tab.name.lowercase()}")
            .heightIn(min = if (labels) OcSize.railItem else OcSize.touch)
            .clip(RoundedCornerShape(OcRadius.card))
            .focusRing(RoundedCornerShape(OcRadius.card))
            .focusRequester(focusRequester)
            .onFocusChanged { TabFocus.noteFocus(tab, it.isFocused) }
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(width = 36.dp, height = 28.dp)
                .clip(RoundedCornerShape(OcRadius.navPill - 2.dp))
                .background(if (selected) c.accentSoft else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                tab.icon,
                contentDescription = if (labels) null else tab.label,
                tint = if (selected) c.link else c.textSecondary,
                modifier = Modifier.size(OcSize.icon),
            )
        }
        if (labels) {
            Spacer(Modifier.height(4.dp))
            Text(
                tab.label,
                fontSize = 9.5.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) c.textPrimary else c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
