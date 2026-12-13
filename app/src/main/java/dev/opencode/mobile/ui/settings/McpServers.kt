package dev.opencode.mobile.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.McpServerInfo
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.MutedLabel
import dev.opencode.mobile.ui.common.OcCard
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException

private data class McpUiState(
    val loading: Boolean = false,
    val servers: List<McpServerInfo> = emptyList(),
    val error: String? = null,
    val unavailable: Boolean = false,
)

/**
 * Read-only view of the MCP servers the active opencode server knows about: name, connection state
 * and the server's error text (a failed local MCP often explains exactly what to fix on the Mac).
 * One fetch per visit/refresh — no polling, and no reconnect action because the API has none.
 */
@Composable
internal fun McpServersCard(
    app: OpenCodeApp,
    server: ServerConfig?,
    directory: String?,
) {
    var state by remember(server?.id, directory) { mutableStateOf(McpUiState(loading = server != null)) }
    var reload by remember { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(server?.id, directory, reload) {
        val active = server
        if (active == null) {
            state = McpUiState()
            return@LaunchedEffect
        }
        state = state.copy(loading = true, error = null)
        state = try {
            state.copy(
                loading = false,
                servers = app.repository.apiFor(active).mcpServers(directory),
                unavailable = false,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            if (e.code() == 404) state.copy(loading = false, servers = emptyList(), unavailable = true)
            else state.copy(loading = false, error = "Couldn't load MCP servers (HTTP ${e.code()}).")
        } catch (e: Exception) {
            state.copy(loading = false, error = "Couldn't load MCP servers: ${e.message ?: "unreachable"}")
        }
    }

    OcCard(Modifier.testTag(OcTags.SETTINGS_MCP)) {
        Row(
            Modifier.fillMaxWidth().padding(start = OcSpace.md, end = OcSpace.xs, top = OcSpace.sm, bottom = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Extension,
                contentDescription = null,
                tint = OcTheme.colors.textSecondary,
                modifier = Modifier.size(OcSize.iconSmall),
            )
            Spacer(Modifier.width(OcSpace.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    server?.let { "On ${it.name.ifBlank { it.baseUrl }}" } ?: "No server selected",
                    fontSize = 14.sp,
                    color = OcTheme.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MutedLabel(
                    when {
                        state.unavailable -> "This server doesn't expose MCP status"
                        state.error != null && state.servers.isEmpty() -> "MCP status unavailable"
                        else -> "Agents' tool servers · connection state"
                    },
                )
            }
            if (state.loading) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(OcSpace.sm))
            } else {
                OcIconButton(
                    Icons.Filled.Refresh,
                    contentDescription = "Refresh MCP servers",
                    onClick = { reload++ },
                )
            }
        }
        when {
            server == null -> MutedLabel(
                "Pick a server first.",
                modifier = Modifier.padding(start = OcSpace.xl + OcSpace.xxl, end = OcSpace.md, bottom = OcSpace.sm),
            )
            state.unavailable -> MutedLabel(
                "This opencode version has no MCP status route.",
                modifier = Modifier.padding(start = OcSpace.xl + OcSpace.xxl, end = OcSpace.md, bottom = OcSpace.sm),
            )
            state.servers.isEmpty() && state.loading -> MutedLabel(
                "Loading…",
                modifier = Modifier.padding(start = OcSpace.xl + OcSpace.xxl, end = OcSpace.md, bottom = OcSpace.sm),
            )
            state.servers.isEmpty() && state.error != null -> Text(
                state.error.orEmpty(),
                color = OcTheme.colors.red,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = OcSpace.xl + OcSpace.xxl, end = OcSpace.md, bottom = OcSpace.sm),
            )
            state.servers.isEmpty() -> MutedLabel(
                "No MCP servers configured.",
                modifier = Modifier.padding(start = OcSpace.xl + OcSpace.xxl, end = OcSpace.md, bottom = OcSpace.sm),
            )
            else -> {
                state.servers.forEach { info ->
                    McpServerRow(
                        info = info,
                        expanded = expanded == info.name,
                        onToggle = { expanded = if (expanded == info.name) null else info.name },
                    )
                }
                state.error?.let {
                    Text(
                        "$it Showing the last known state.",
                        color = OcTheme.colors.orange,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(start = OcSpace.xl + OcSpace.xxl, end = OcSpace.md, bottom = OcSpace.sm),
                    )
                }
            }
        }
    }
}

@Composable
private fun McpServerRow(info: McpServerInfo, expanded: Boolean, onToggle: () -> Unit) {
    val c = OcTheme.colors
    val (label, color) = when (info.status) {
        "connected" -> "Connected" to c.green
        "failed" -> "Failed" to c.red
        "needs_auth" -> "Needs auth" to c.orange
        "needs_client_registration" -> "Needs registration" to c.orange
        "disabled" -> "Disabled" to c.textSecondary
        else -> info.status.replace('_', ' ').replaceFirstChar { it.uppercase() } to c.textSecondary
    }
    Column(Modifier.fillMaxWidth().padding(start = OcSpace.xl + OcSpace.xxl, end = OcSpace.md)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = OcSpace.xxs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OcSpace.sm),
        ) {
            Box(Modifier.size(6.dp).background(color, CircleShape))
            Text(
                info.name,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StatusPill(label, color, dot = false)
        }
        info.error?.let { error ->
            val long = error.length > 140 || error.contains('\n')
            Text(
                error,
                color = if (info.status == "failed") c.red else c.orange,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (long) Modifier.clickable(onClick = onToggle) else Modifier)
                    .padding(bottom = if (expanded) 2.dp else OcSpace.xs),
            )
            if (long) {
                Text(
                    if (expanded) "Show less" else "Show more",
                    color = c.link,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .heightIn(min = OcSize.touch / 2)
                        .clickable(onClick = onToggle)
                        .padding(bottom = OcSpace.xs),
                )
            }
        }
    }
}
