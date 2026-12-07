package dev.opencode.mobile.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.opencode.mobile.ui.common.AppNavRail
import dev.opencode.mobile.ui.common.AppTab
import dev.opencode.mobile.ui.common.LocalNavRail
import dev.opencode.mobile.ui.theme.OcTheme

/**
 * The adaptive app shell: a side rail beside the content on wide windows, nothing extra on phones
 * (their screens draw [dev.opencode.mobile.ui.common.AppBottomBar] themselves). It publishes
 * [LocalNavRail] and [LocalShellInfo]; pushed screens (chat, diff, editor) pass `railTab = null`
 * and keep the full width. Foundation owns this composable — features should not wrap it again.
 */
@Composable
fun AppShell(
    info: ShellInfo,
    railTab: AppTab?,
    onSelectTab: (AppTab) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val c = OcTheme.colors
    val tab = if (info.wide) railTab else null
    Row(modifier.fillMaxSize().background(c.bg)) {
        if (tab != null) {
            AppNavRail(
                selected = tab,
                onSelect = onSelectTab,
                labels = info.railLabels,
            )
            Box(Modifier.width(1.dp).fillMaxHeight().background(c.border))
        }
        CompositionLocalProvider(
            LocalNavRail provides (tab != null),
            LocalShellInfo provides info,
        ) {
            Box(Modifier.weight(1f).fillMaxHeight()) { content() }
        }
    }
}
