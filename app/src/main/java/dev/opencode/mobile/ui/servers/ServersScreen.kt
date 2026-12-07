package dev.opencode.mobile.ui.servers

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.ServerProbeResult
import dev.opencode.mobile.data.net.ServerAddress
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.ConnectionIndicator
import dev.opencode.mobile.ui.common.LocalToaster
import dev.opencode.mobile.ui.common.MutedLabel
import dev.opencode.mobile.ui.common.OcCard
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.SectionHeader
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.common.readableWidth
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import kotlinx.coroutines.launch

private data class ProbeUi(val checking: Boolean = false, val result: ServerProbeResult? = null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServersScreen(
    appVm: AppViewModel,
    onOpen: (String) -> Unit,
    onSettings: () -> Unit,
) {
    val servers by appVm.servers.collectAsState()
    val active by appVm.activeServer.collectAsState()
    val connection by appVm.connection.collectAsState()
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current

    var showForm by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ServerConfig?>(null) }
    var showScan by remember { mutableStateOf(false) }
    var showRemote by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<ServerConfig?>(null) }
    var probes by remember { mutableStateOf<Map<String, ProbeUi>>(emptyMap()) }

    fun openForm(server: ServerConfig?) {
        editing = server
        showForm = true
    }

    fun test(server: ServerConfig) {
        probes = probes + (server.id to ProbeUi(checking = true))
        scope.launch {
            val result = appVm.probe(server)
            probes = probes + (server.id to ProbeUi(result = result))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Servers", style = OcType.appBarTitle()) },
                actions = {
                    if (active != null) {
                        ConnectionIndicator(state = connection, onRecheck = { appVm.refreshConnection() })
                    }
                    OcIconButton(Icons.Filled.Add, contentDescription = "Add server", onClick = { openForm(null) })
                    OcIconButton(Icons.Filled.Settings, contentDescription = "Settings", onClick = onSettings)
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).readableWidth(),
            contentPadding = PaddingValues(horizontal = OcSpace.screen, vertical = OcSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OcSpace.sm),
        ) {
            if (servers.isEmpty()) {
                item {
                    MutedLabel("Connect this phone to opencode running on your Mac — over the same Wi-Fi or Tailscale.")
                }
                item { FirstRunCard(onScan = { showScan = true }, onManual = { openForm(null) }, onRemote = { showRemote = true }) }
            } else {
                item {
                    MutedLabel("Tap a server to use it. The green pill marks the one in use.")
                }
                item { SectionHeader("Your servers") }
                items(servers, key = { it.id }) { server ->
                    ServerCard(
                        server = server,
                        active = server.id == active?.id,
                        probe = probes[server.id],
                        onOpen = { appVm.setActive(server.id); onOpen(server.id) },
                        onEdit = { openForm(server) },
                        onTest = { test(server) },
                        onDisconnect = {
                            appVm.clearActive()
                            toaster.show("Disconnected from ${server.name.ifBlank { "server" }}")
                        },
                        onDelete = { deleting = server },
                    )
                }
                item {
                    AddAnotherCard(
                        onScan = { showScan = true },
                        onRemote = { showRemote = true },
                        onManual = { openForm(null) },
                    )
                }
            }
        }
    }

    if (showForm) {
        ServerFormSheet(
            existing = editing,
            appVm = appVm,
            onDismiss = { showForm = false },
            onSave = { config, isNew ->
                val firstServer = servers.isEmpty()
                appVm.addServer(config)
                showForm = false
                if (isNew && firstServer) {
                    appVm.setActive(config.id)
                } else {
                    toaster.show(if (isNew) "Server saved" else "Server updated")
                }
            },
        )
    }

    if (showScan) {
        DiscoverSheet(
            appVm = appVm,
            existingServers = servers,
            onDismiss = { showScan = false },
            onConnected = { config ->
                showScan = false
                toaster.show("Connected to ${config.name.ifBlank { "server" }}")
                onOpen(config.id)
            },
        )
    }

    if (showRemote) {
        RemoteServerSheet(
            appVm = appVm,
            existingServers = servers,
            onDismiss = { showRemote = false },
            onConnected = { config ->
                showRemote = false
                toaster.show("Connected to ${config.name.ifBlank { "server" }}")
                onOpen(config.id)
            },
        )
    }

    deleting?.let { server ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Remove ${server.name.ifBlank { "this server" }}?") },
            text = { Text("The app forgets its address and password. Nothing changes on the Mac, and saved sessions stay in the app's cache.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    appVm.removeServer(server.id)
                    if (active?.id == server.id) appVm.clearActive()
                    toaster.show("Server removed")
                }) { Text("Remove", color = OcTheme.colors.red) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun FirstRunCard(
    onScan: () -> Unit,
    onManual: () -> Unit,
    onRemote: () -> Unit,
) {
    val c = OcTheme.colors
    OcCard {
        Column(Modifier.padding(OcSpace.lg), verticalArrangement = Arrangement.spacedBy(OcSpace.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(c.accentSoft),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Computer, contentDescription = null, tint = c.link, modifier = Modifier.size(24.dp)) }
                Spacer(Modifier.width(OcSpace.md))
                Column {
                    Text("Connect to your Mac", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    MutedLabel("opencode runs on the Mac; this app is a client.")
                }
            }
            Text(
                "Start the server so it listens on your network and asks for a password:",
                style = OcType.body(),
                color = c.textBody,
            )
            CommandBlock(
                listOf(
                    "opencode service set hostname 0.0.0.0",
                    "opencode service set password <password>",
                    "opencode service start",
                ),
            )
            MutedLabel(
                "opencode 1.x: OPENCODE_SERVER_PASSWORD=<password> opencode serve --hostname 0.0.0.0 --port 4096 --mdns",
            )
            Text(
                "Same Wi-Fi: scan for it. Anywhere else: connect over Tailscale with the Mac's 100.x address or MagicDNS name.",
                style = OcType.body(),
                color = c.textSecondary,
            )
            Button(
                onClick = onScan,
                modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
            ) {
                Icon(Icons.Filled.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(OcSpace.sm))
                Text("Find on this network")
            }
            OutlinedButton(
                onClick = onManual,
                modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
            ) {
                Icon(Icons.Filled.Keyboard, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(OcSpace.sm))
                Text("Enter the address manually")
            }
            TextButton(
                onClick = onRemote,
                modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
            ) {
                Icon(Icons.Filled.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(OcSpace.sm))
                Text("Connect over Tailscale")
            }
        }
    }
}

@Composable
private fun CommandBlock(lines: List<String>) {
    val c = OcTheme.colors
    SelectionContainer {
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(OcSpace.sm))
                .background(c.bg)
                .border(1.dp, c.borderSoft, RoundedCornerShape(OcSpace.sm))
                .padding(horizontal = OcSpace.md, vertical = OcSpace.sm),
        ) {
            lines.forEach { line ->
                Text(
                    line,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    color = c.textBody,
                )
            }
        }
    }
}

@Composable
private fun AddAnotherCard(
    onScan: () -> Unit,
    onRemote: () -> Unit,
    onManual: () -> Unit,
) {
    OcCard {
        Column(Modifier.padding(OcSpace.lg), verticalArrangement = Arrangement.spacedBy(OcSpace.sm)) {
            Text("Add another server", style = MaterialTheme.typography.titleSmall, color = OcTheme.colors.textPrimary)
            MutedLabel("Scan the local network, or connect to the Mac over Tailscale from anywhere.")
            Row(horizontalArrangement = Arrangement.spacedBy(OcSpace.sm)) {
                OutlinedButton(
                    onClick = onScan,
                    modifier = Modifier.weight(1f).heightIn(min = OcSize.touch),
                ) {
                    Icon(Icons.Filled.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Scan")
                }
                OutlinedButton(
                    onClick = onRemote,
                    modifier = Modifier.weight(1f).heightIn(min = OcSize.touch),
                ) {
                    Icon(Icons.Filled.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Tailscale")
                }
            }
            TextButton(
                onClick = onManual,
                modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = OcSize.touch),
            ) { Text("Enter an address manually") }
        }
    }
}

@Composable
private fun ServerCard(
    server: ServerConfig,
    active: Boolean,
    probe: ProbeUi?,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onTest: () -> Unit,
    onDisconnect: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = OcTheme.colors
    var menu by remember { mutableStateOf(false) }
    OcCard {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClick = onOpen)
                .semantics { stateDescription = if (active) "Active server" else "Not active" }
                .heightIn(min = 64.dp)
                .padding(start = OcSpace.md, top = OcSpace.md, bottom = OcSpace.md, end = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp)) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(c.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Computer, contentDescription = null, tint = c.link, modifier = Modifier.size(22.dp))
                }
                if (active) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).size(11.dp).clip(CircleShape)
                            .background(c.green).border(2.dp, c.surface, CircleShape),
                    )
                }
            }
            Spacer(Modifier.width(OcSpace.md))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        server.name.ifBlank { ServerAddress.suggestName(server.baseUrl) },
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (active) {
                        Spacer(Modifier.width(OcSpace.sm))
                        StatusPill("Active", c.green)
                    }
                }
                Text(
                    ServerAddress.display(server.baseUrl).ifBlank { "No address yet" },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                probe?.let { ProbeLine(it) }
            }
            Box {
                OcIconButton(Icons.Filled.MoreVert, contentDescription = "Server options", onClick = { menu = true })
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Test connection") },
                        leadingIcon = { Icon(Icons.Filled.Wifi, contentDescription = null) },
                        onClick = { menu = false; onTest() },
                    )
                    DropdownMenuItem(
                        text = { Text("Edit") },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = { menu = false; onEdit() },
                    )
                    if (active) {
                        DropdownMenuItem(
                            text = { Text("Disconnect") },
                            leadingIcon = { Icon(Icons.Filled.LinkOff, contentDescription = null) },
                            onClick = { menu = false; onDisconnect() },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Remove", color = c.red) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = c.red) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProbeLine(probe: ProbeUi) {
    val c = OcTheme.colors
    val result = probe.result
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            probe.checking -> {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = c.textSecondary)
                Spacer(Modifier.width(6.dp))
                Text("Testing…", style = OcType.meta(), color = c.textSecondary)
            }
            result == null -> Unit
            result.ok -> {
                StatusPill("Live", c.green)
                Spacer(Modifier.width(6.dp))
                val summary = buildString {
                    append("opencode ")
                    append(result.version.ifBlank { "server" })
                    result.latencyMs?.let { append(" · $it ms") }
                }
                Text(summary, style = OcType.meta(), color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            else -> {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = c.errorText, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    result.title.ifBlank { result.error.ifBlank { "Test failed" } },
                    style = OcType.meta(),
                    color = c.errorText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
