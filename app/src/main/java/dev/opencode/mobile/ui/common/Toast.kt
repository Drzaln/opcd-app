package dev.opencode.mobile.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.tween
import dev.opencode.mobile.ui.theme.LocalReducedMotion
import dev.opencode.mobile.ui.theme.Motion
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.motionSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One transient message shown by [ToastHost]. */
data class ToastMessage(
    val id: Long,
    val text: String,
    val actionLabel: String? = null,
    val action: (() -> Unit)? = null,
)

/**
 * App-level transient feedback ("Saved", "Copied", "Commit failed"): the shell owns the single
 * host, features call [show]. Never used for anything the user must act on — use a banner or a
 * dialog for that.
 */
class Toaster {
    private val _message = MutableStateFlow<ToastMessage?>(null)
    val message: StateFlow<ToastMessage?> = _message.asStateFlow()
    private var nextId = 0L

    fun show(text: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        _message.value = ToastMessage(++nextId, text, actionLabel, action)
    }

    fun dismiss(id: Long? = null) {
        if (id == null || _message.value?.id == id) _message.value = null
    }
}

@Composable
fun rememberToaster(): Toaster = remember { Toaster() }

/** Available even outside the shell (previews, tests): a private, harmless instance. */
val LocalToaster = staticCompositionLocalOf { Toaster() }

/**
 * Bottom-centre toast host. Announcements go through a polite live region; animations collapse
 * to zero when [dev.opencode.mobile.ui.theme.LocalReducedMotion] is on.
 */
@Composable
fun ToastHost(toaster: Toaster, modifier: Modifier = Modifier) {
    val message by toaster.message.collectAsState()
    val c = OcTheme.colors
    val slideSpec = tween<IntOffset>(Motion.duration(Motion.FAST, LocalReducedMotion.current))
    LaunchedEffect(message?.id) {
        val current = message ?: return@LaunchedEffect
        delay(if (current.action != null) 5000 else 2800)
        toaster.dismiss(current.id)
    }
    AnimatedVisibility(
        visible = message != null,
        modifier = modifier,
        enter = fadeIn(motionSpec(dev.opencode.mobile.ui.theme.Motion.FAST)) +
            slideInVertically(slideSpec) { it / 3 },
        exit = fadeOut(motionSpec(dev.opencode.mobile.ui.theme.Motion.FAST)) +
            slideOutVertically(slideSpec) { it / 3 },
    ) {
        val current = message ?: return@AnimatedVisibility
        Row(
            Modifier
                .padding(horizontal = OcSpace.lg, vertical = OcSpace.sm)
                .widthIn(max = 420.dp)
                .clip(RoundedCornerShape(OcRadius.card))
                .background(c.popup)
                .border(1.dp, c.borderSoft, RoundedCornerShape(OcRadius.card))
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(start = OcSpace.lg, end = OcSpace.xs, top = OcSpace.xs, bottom = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                current.text,
                style = MaterialTheme.typography.bodyMedium,
                color = c.textPrimary,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (current.actionLabel != null && current.action != null) {
                TextButton(onClick = {
                    current.action.invoke()
                    toaster.dismiss(current.id)
                }) { Text(current.actionLabel) }
            }
        }
    }
}
