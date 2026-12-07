package dev.opencode.mobile.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcTheme

/**
 * A keyboard/TalkBack focus outline, matching the prototype's `:focus-visible` ring. Put it
 * *before* the focusable modifier (e.g. `clickable`) in the chain so it observes that node.
 */
@Composable
fun Modifier.focusRing(
    shape: Shape = RoundedCornerShape(OcRadius.control),
    enabled: Boolean = true,
): Modifier {
    var focused by remember { mutableStateOf(false) }
    val color = OcTheme.colors.focusRing
    return this
        .onFocusChanged { focused = it.isFocused }
        .then(if (enabled && focused) Modifier.border(2.dp, color, shape) else Modifier)
}

/**
 * The shared 48 dp icon button (app bars, sheet headers, toolbars): focus ring, pressed state,
 * ripple, role and content description. Prefer this over a bare `IconButton` when building new UI.
 */
@Composable
fun OcIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = OcTheme.colors.textSecondary,
    container: Color = Color.Transparent,
) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .size(OcSize.touch)
            .clip(shape)
            .background(if (pressed) c.surfaceVariant else container)
            .focusRing(shape, enabled)
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true, radius = 20.dp),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else c.faint,
            modifier = Modifier.size(OcSize.icon),
        )
    }
}
