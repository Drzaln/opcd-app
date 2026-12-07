package dev.opencode.mobile.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhoneIphone
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.automirrored.outlined.ScreenShare
import androidx.compose.material.icons.outlined.Subway
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import dev.opencode.mobile.data.net.HelperManager
import dev.opencode.mobile.data.net.HelperState
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.theme.OcTheme

/**
 * A capability that only works with the optional Mac helper. Availability is what the helper
 * advertises in `/helper/info` (`adb` also covers iOS simulators, `screen` also covers `simscreen`).
 */
enum class HelperFeature(
    val label: String,
    val what: String,
    val tool: String? = null,
    val icon: ImageVector = Icons.Outlined.Computer,
) {
    LSP(
        label = "TypeScript",
        what = "Completions, hover, diagnostics, go to definition and project-wide rename run in a language server on the Mac.",
        icon = Icons.Outlined.Language,
    ),
    FORMAT(
        label = "Format on save",
        what = "Prettier, then ESLint --fix when the project has it, run on the Mac before the file is written.",
        icon = Icons.AutoMirrored.Outlined.FormatAlignLeft,
    ),
    SEARCH(
        label = "Content search",
        what = "Search inside project files with ripgrep, git grep or grep on the Mac.",
        icon = Icons.Outlined.Search,
    ),
    METRO(
        label = "Metro",
        what = "Start, reload and read the React Native / Expo bundler on the Mac.",
        icon = Icons.Outlined.Subway,
    ),
    ANDROID(
        label = "Android devices",
        what = "Build & run, logcat, wireless pairing and the live screen for devices connected to the Mac.",
        tool = "adb",
        icon = Icons.Outlined.PhoneAndroid,
    ),
    IOS(
        label = "iOS simulators",
        what = "Boot simulators, build & run on them, and read their log.",
        tool = "Xcode",
        icon = Icons.Outlined.PhoneIphone,
    ),
    SCREEN(
        label = "Live device screen",
        what = "Mirror a device's screen with touch and Back / Home / Recents.",
        tool = "scrcpy or idb-companion",
        icon = Icons.AutoMirrored.Outlined.ScreenShare,
    ),
}

/** Pure helper-state wording (unit-tested): every panel says the same thing and never leaks a token. */
object HelperStatus {
    fun available(state: HelperState, feature: HelperFeature): Boolean {
        val features = HelperManager.features(state)
        return when (feature) {
            HelperFeature.ANDROID -> "adb" in features || "ios" in features
            HelperFeature.SCREEN -> "screen" in features || "simscreen" in features
            HelperFeature.LSP -> "lsp" in features
            HelperFeature.FORMAT -> "format" in features
            HelperFeature.SEARCH -> "search" in features
            HelperFeature.METRO -> "metro" in features
            HelperFeature.IOS -> "ios" in features
        }
    }

    /** True while discovery/pairing is still in flight (no action, just wait). */
    fun busy(state: HelperState): Boolean =
        state is HelperState.Checking || state is HelperState.Connecting || state is HelperState.Pairing

    /** One line for a status pill. */
    fun summary(state: HelperState): String = when (state) {
        HelperState.Idle -> "No server"
        HelperState.Checking -> "Looking…"
        is HelperState.Absent -> "Not running"
        is HelperState.Unpaired -> "Not paired"
        is HelperState.Pairing -> "Pairing…"
        is HelperState.Connecting -> "Connecting…"
        is HelperState.Ready -> "Connected"
        is HelperState.Failed -> "Not connected"
    }

    /**
     * Why [feature] can't be used and what to do about it. Ready means the helper answered: the
     * remaining reason is a missing tool on the Mac, not a connectivity problem.
     */
    fun detail(state: HelperState, feature: HelperFeature): String = when (state) {
        HelperState.Idle ->
            "No opencode server is selected, so the app can't look for the Mac helper."
        HelperState.Checking ->
            "Looking for the Mac helper on this server's Mac…"
        is HelperState.Absent ->
            "Nothing answered at ${state.url}. On the Mac: cd helper && npm ci && npm start."
        is HelperState.Unpaired ->
            "Found on ${state.info.hostname}, but this phone isn't paired yet. Pair it in Settings → Mac helper."
        is HelperState.Pairing ->
            "Allow the request on the Mac if it shows ${state.code}, then this panel starts on its own."
        is HelperState.Connecting ->
            "Connecting to ${state.info.hostname}…"
        is HelperState.Failed ->
            "${state.message}. Check the helper on the Mac, then retry."
        is HelperState.Ready ->
            "Connected to ${state.info.hostname}, but this Mac didn't advertise ${feature.label}." +
                (feature.tool?.let { " Install $it on the Mac, then restart the helper." } ?: "")
    }
}

/** Shared inline state for helper-only panels: what's missing, why, and an optional retry. */
@Composable
fun HelperRequired(
    feature: HelperFeature,
    state: HelperState,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState(
            icon = feature.icon,
            title = when {
                HelperStatus.busy(state) -> "Looking for the Mac helper…"
                state is HelperState.Ready -> "Can't use ${feature.label}"
                else -> "Mac helper needed"
            },
            body = HelperStatus.detail(state, feature) + "\n\n" + feature.what,
            action = if (onRetry != null && !HelperStatus.busy(state)) "Check again" else null,
            onAction = onRetry,
            tint = if (state is HelperState.Ready) OcTheme.colors.warning else OcTheme.colors.link,
        )
    }
}
