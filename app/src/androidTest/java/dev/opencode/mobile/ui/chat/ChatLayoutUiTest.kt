package dev.opencode.mobile.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.opencode.mobile.data.model.Message
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.MessageTime
import dev.opencode.mobile.data.model.Part
import dev.opencode.mobile.data.model.SessionStatus
import dev.opencode.mobile.ui.theme.OpenCodeTheme
import dev.opencode.mobile.ui.theme.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Wide chat layout regressions (the user bubble must sit at the chat measure's right edge). */
@RunWith(AndroidJUnit4::class)
class ChatLayoutUiTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun userBubbleIsRightAlignedInTheTabletMeasure() {
        rule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(800.dp, 600.dp))) {
                OpenCodeTheme(mode = ThemeMode.DARK, reducedMotion = true) {
                    Box(Modifier.fillMaxSize()) {
                        ChatMessageList(
                            messages = listOf(
                                MessageData(
                                    info = Message(
                                        id = "u1",
                                        sessionID = "s1",
                                        role = "user",
                                        time = MessageTime(created = 1_700_000_000_000),
                                    ),
                                    parts = listOf(Part(id = "p1", type = "text", text = "hello bubble")),
                                ),
                            ),
                            models = emptyList(),
                            busy = false,
                            loading = false,
                            loadingOlder = false,
                            hasMore = false,
                            refreshAt = 0,
                            scrollToBottomSignal = 0,
                            onLoadOlder = {},
                            onRefresh = {},
                            onOpenFile = {},
                            onMessageDiff = {},
                            onFork = {},
                            onRevert = {},
                            onDelete = {},
                            slots = ChatSlots(),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        val bubble = rule.onNodeWithTag("user_bubble").getUnclippedBoundsInRoot()
        // 800 dp window, 720 dp chat measure centered → content right edge at 760 dp. A wrap-content
        // row used to center the 520 dp bubble and leave it ~100 dp short of that edge.
        assertTrue("bubble right edge ${bubble.right} dp", bubble.right.value > 720f)
    }

    @Test
    fun workingBadgeSitsAtTheRightEdgeOfTheTotalsRow() {
        rule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(800.dp, 600.dp))) {
                OpenCodeTheme(mode = ThemeMode.DARK, reducedMotion = true) {
                    SessionStatusStrip(
                        tokens = 479_803,
                        percent = 48,
                        cost = 0.16,
                        status = {
                            ChatSessionStatus(session = null, status = SessionStatus(type = "busy"))
                        },
                    )
                }
            }
        }
        val working = rule.onNodeWithText("Working").getUnclippedBoundsInRoot()
        val tokens = rule.onNodeWithText("479,803 tokens").getUnclippedBoundsInRoot()
        // One row: the badge must overlap the totals line vertically instead of owning its own row.
        assertTrue(
            "Working ${working.top}..${working.bottom} vs tokens ${tokens.top}..${tokens.bottom}",
            working.top < tokens.bottom && working.bottom > tokens.top,
        )
        // 800 dp wide, 16 dp end padding → the badge must end at the strip's right edge.
        assertTrue("Working right edge ${working.right} dp", working.right.value > 760f)
    }
}
