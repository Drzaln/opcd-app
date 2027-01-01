package dev.opencode.mobile.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.opencode.mobile.ui.common.AppBottomBar
import dev.opencode.mobile.ui.common.AppNavRail
import dev.opencode.mobile.ui.common.AppTab
import dev.opencode.mobile.ui.common.HorizontalSplit
import dev.opencode.mobile.ui.common.KeyboardShortcutsDialog
import dev.opencode.mobile.ui.common.rememberPaneState
import dev.opencode.mobile.ui.theme.OpenCodeTheme
import dev.opencode.mobile.ui.theme.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Shell accessibility/adaptive checks at the three widths from the redesign brief: 390 dp phone,
 * 800 dp tablet and 1200 dp large tablet, in both themes. Runs on a device/emulator
 * (`./gradlew :app:connectedDebugAndroidTest`).
 */
@RunWith(AndroidJUnit4::class)
class ShellUiTest {

    @get:Rule
    val rule = createComposeRule()

    private fun setShell(
        width: Int,
        height: Int,
        mode: ThemeMode = ThemeMode.DARK,
        content: @Composable (ShellInfo) -> Unit,
    ) {
        rule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(width.dp, height.dp))) {
                OpenCodeTheme(mode = mode, reducedMotion = true) {
                    ShellProvider(Modifier.size(width.dp, height.dp)) { info ->
                        Column(Modifier.fillMaxSize().testTag("shell")) {
                            Text("${info.size.name}|${info.wide}|${info.railLabels}", Modifier.testTag("probe"))
                            content(info)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun phone390UsesBottomBar() {
        setShell(390, 844) { info ->
            if (info.wide) AppNavRail(AppTab.SESSIONS, {}, labels = info.railLabels)
            else AppBottomBar(selected = AppTab.SESSIONS, onSelect = {})
        }
        rule.onNodeWithTag("probe").assertTextEquals("COMPACT|false|true")
        rule.onNodeWithTag("tab_sessions").assertIsSelected()
        rule.onNodeWithTag("tab_code").assertIsNotSelected()
        rule.onNodeWithText("Sessions").assertExists()
    }

    @Test
    fun tablet800UsesLabelledRail() {
        setShell(800, 600) { info ->
            if (info.wide) AppNavRail(AppTab.SESSIONS, {}, labels = info.railLabels)
            else AppBottomBar(selected = AppTab.SESSIONS, onSelect = {})
        }
        rule.onNodeWithTag("probe").assertTextEquals("MEDIUM|true|true")
        rule.onNodeWithTag("tab_sessions").assertIsSelected()
        rule.onNodeWithText("Sessions").assertExists()
    }

    @Test
    fun largeTablet1200UsesRail() {
        setShell(1200, 800) { info ->
            if (info.wide) AppNavRail(AppTab.CODE, {}, labels = info.railLabels)
            else AppBottomBar(selected = AppTab.CODE, onSelect = {})
        }
        rule.onNodeWithTag("probe").assertTextEquals("EXPANDED|true|true")
        rule.onNodeWithTag("tab_code").assertIsSelected()
        rule.onNodeWithTag("tab_sessions").assertIsNotSelected()
    }

    @Test
    fun shortLandscapeRailKeepsIconOnlyTargets() {
        setShell(900, 420) { info ->
            if (info.wide) AppNavRail(AppTab.TERMINAL, {}, labels = info.railLabels)
            else AppBottomBar(selected = AppTab.TERMINAL, onSelect = {})
        }
        rule.onNodeWithTag("probe").assertTextEquals("MEDIUM|true|false")
        rule.onNodeWithTag("tab_terminal").assertIsSelected()
    }

    @Test
    fun darkThemeRendersTheNavigation() = themeRenders(ThemeMode.DARK)

    @Test
    fun lightThemeRendersTheNavigation() = themeRenders(ThemeMode.LIGHT)

    private fun themeRenders(mode: ThemeMode) {
        rule.setContent {
            OpenCodeTheme(mode = mode, reducedMotion = true) {
                Box(Modifier.size(390.dp, 844.dp)) { AppBottomBar(selected = AppTab.SETTINGS, onSelect = {}) }
            }
        }
        rule.onNodeWithTag("tab_settings").assertIsSelected()
    }

    @Test
    fun segmentedControlKeepsOneRowHeight() {
        rule.setContent {
            OpenCodeTheme(mode = ThemeMode.DARK, reducedMotion = true) {
                Column(Modifier.fillMaxSize()) {
                    dev.opencode.mobile.ui.common.Segmented(
                        labels = listOf("Changes", "Git"),
                        selected = 0,
                        onSelect = {},
                    )
                }
            }
        }
        // Regression: fillMaxHeight() on the segments stretched the track to the whole screen.
        val bounds = rule.onNodeWithText("Changes").getUnclippedBoundsInRoot()
        val height = bounds.bottom - bounds.top
        org.junit.Assert.assertTrue("segment height $height > 56 dp", height <= 56.dp)
    }

    @Test
    fun splitPaneDividerIsExposedToAccessibilityServices() {
        rule.setContent {
            OpenCodeTheme(mode = ThemeMode.DARK, reducedMotion = true) {
                val pane = rememberPaneState("shell.test.split", default = 320.dp, min = 240.dp, max = 520.dp)
                HorizontalSplit(
                    state = pane,
                    modifier = Modifier.fillMaxSize(),
                    paneLabel = "session list",
                    sized = { Text("LIST") },
                ) { Text("DETAIL") }
            }
        }
        rule.onNodeWithContentDescription("Resize session list").assertExists()
        rule.onNodeWithText("LIST").assertExists()
        rule.onNodeWithText("DETAIL").assertExists()
    }

    @Test
    fun keyboardShortcutsDialogListsTheBindings() {
        var dismissed = false
        rule.setContent {
            OpenCodeTheme(mode = ThemeMode.DARK, reducedMotion = true) {
                KeyboardShortcutsDialog(onDismiss = { dismissed = true })
            }
        }
        rule.onNodeWithText("Keyboard shortcuts").assertExists()
        rule.onNodeWithText("Ctrl+1 / 2 / 3 / 4 / 5").assertExists()
        rule.onNodeWithText("Ctrl+Enter").assertExists()
        rule.onNodeWithText("Done").performClick()
        assertTrue(dismissed)
    }
}
