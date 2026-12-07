package dev.opencode.mobile.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.opencode.mobile.ui.common.LocalToaster
import dev.opencode.mobile.ui.common.Toaster

/**
 * App-level surfaces the shell owns and feature screens plug into. A slot is a composable lambda
 * so an owning workstream can replace the content without touching `MainActivity`:
 *
 *  • [connection] — the status chip (owned by .1.2) for screens that want it in their app bar.
 *  • [offline]    — the offline banner (owned by .6) for screens that show saved copies.
 *  • [update]     — the update dialog host (shell default is [UpdateHost]).
 *  • [prompts]    — permission/question sheet host (shell default is [PromptsHost]).
 *  • [toaster]    — the one app-wide toast queue, also exposed as
 *                   [dev.opencode.mobile.ui.common.LocalToaster].
 */
data class AppSlots(
    val connection: @Composable () -> Unit = {},
    val offline: @Composable () -> Unit = {},
    val update: @Composable () -> Unit = {},
    val prompts: @Composable () -> Unit = {},
    val toaster: Toaster = Toaster(),
)

val LocalAppSlots = androidx.compose.runtime.staticCompositionLocalOf { AppSlots() }

/** Installs [slots] for everything below (screens, feature panels, shell overlays). */
@Composable
fun ProvideAppSlots(slots: AppSlots, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalAppSlots provides slots,
        LocalToaster provides slots.toaster,
        content = content,
    )
}

/** Renders the dialog-style slots (update prompt, permission/question sheets). */
@Composable
fun AppOverlays(slots: AppSlots) {
    slots.update()
    slots.prompts()
}
