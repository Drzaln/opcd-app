package dev.opencode.mobile.ui.servers

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.ServerProbeResult
import dev.opencode.mobile.data.net.DiscoveredServer
import dev.opencode.mobile.data.net.ServerAddress
import dev.opencode.mobile.data.net.ServerAddressCheck
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.MutedLabel
import dev.opencode.mobile.ui.common.OcCard
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.SectionHeader
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

// ---------------------------------------------------------------------------------------------
// Add / edit
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ServerFormSheet(
    existing: ServerConfig?,
    appVm: AppViewModel,
    onDismiss: () -> Unit,
    onSave: (ServerConfig, Boolean) -> Unit,
) {
    val c = OcTheme.colors
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var url by remember(existing?.id) { mutableStateOf(existing?.baseUrl.orEmpty()) }
    var username by remember(existing?.id) {
        mutableStateOf(existing?.username?.takeIf { it.isNotBlank() } ?: "opencode")
    }
    var password by remember(existing?.id) { mutableStateOf(existing?.password.orEmpty()) }
    var touched by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ServerProbeResult?>(null) }
    val address = ServerAddress.check(url)
    val valid = address is ServerAddressCheck.Valid

    OcSheet(
        title = if (existing == null) "Add server" else "Edit server",
        onDismissRequest = onDismiss,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OcSpace.md),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name (optional)") },
                placeholder = { Text("Mac Studio") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Defaults to the address.") },
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it; touched = true; result = null },
                label = { Text("Server address") },
                placeholder = { Text("100.x.y.z:4096") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                    autoCorrectEnabled = false,
                ),
                keyboardActions = KeyboardActions(onNext = { focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }),
                isError = touched && !valid,
                supportingText = {
                    val error = address as? ServerAddressCheck.Invalid
                    if (touched && error != null) {
                        Text(error.message)
                    } else {
                        Text("http:// or https:// is optional — for example 100.x.y.z:4096")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it; result = null },
                label = { Text("Username") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }),
                modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Username },
                supportingText = { Text("The server's auth user. opencode's default is “opencode”.") },
            )
            PasswordField(
                value = password,
                onValueChange = { password = it; result = null },
                supporting = "The password you set on the Mac (OPENCODE_SERVER_PASSWORD).",
                modifier = Modifier.fillMaxWidth(),
                onDone = { focus.clearFocus() },
            )
            result?.let { ProbeResultView(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(OcSpace.sm)) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            testing = true
                            result = null
                            result = appVm.probe(
                                ServerConfig(
                                    id = existing?.id.orEmpty(),
                                    name = name.trim(),
                                    baseUrl = url,
                                    username = username.trim().ifBlank { "opencode" },
                                    password = password,
                                ),
                            )
                            testing = false
                        }
                    },
                    enabled = valid && !testing,
                    modifier = Modifier.weight(1f).heightIn(min = OcSize.touch),
                ) {
                    if (testing) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Test connection")
                    }
                }
                Button(
                    onClick = {
                        val check = ServerAddress.check(url)
                        if (check !is ServerAddressCheck.Valid) {
                            touched = true
                            return@Button
                        }
                        onSave(
                            ServerConfig(
                                id = existing?.id ?: UUID.randomUUID().toString(),
                                name = name.trim().ifBlank { ServerAddress.suggestName(check.url) },
                                baseUrl = check.url,
                                username = username.trim().ifBlank { "opencode" },
                                password = password,
                            ),
                            existing == null,
                        )
                    },
                    enabled = valid && !testing,
                    modifier = Modifier.weight(1f).heightIn(min = OcSize.touch),
                ) { Text("Save") }
            }
            MutedLabel("Test runs before saving. Nothing is sent to the Mac except the health check.")
        }
    }
}

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    onDone: () -> Unit = {},
) {
    var reveal by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text("Password") },
        singleLine = true,
        visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        trailingIcon = {
            OcIconButton(
                icon = if (reveal) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                contentDescription = if (reveal) "Hide password" else "Show password",
                onClick = { reveal = !reveal },
            )
        },
        supportingText = if (supporting != null) {
            { Text(supporting) }
        } else {
            null
        },
        modifier = modifier.semantics { contentType = ContentType.Password },
    )
}

@Composable
private fun ProbeResultView(result: ServerProbeResult) {
    val c = OcTheme.colors
    if (result.ok) {
        OcCard {
            Row(
                Modifier.fillMaxWidth().padding(OcSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill("Live", c.green)
                Spacer(Modifier.width(OcSpace.sm))
                val summary = buildString {
                    append("opencode ")
                    append(result.version.ifBlank { "server" })
                    result.latencyMs?.let { append(" · $it ms") }
                }
                Text(summary, style = OcType.body(), color = c.textBody)
            }
        }
        return
    }
    val message = if (result.advice.isNullOrBlank()) {
        result.title.ifBlank { result.error.ifBlank { "Couldn't connect" } }
    } else {
        "${result.title.ifBlank { "Couldn't connect" }}. ${result.advice}"
    }
    Banner(message, error = true)
    if (result.error.isNotBlank() && result.error != result.title) {
        Spacer(Modifier.height(OcSpace.xs))
        SelectionContainer {
            Text(
                result.error,
                style = OcType.mono(),
                color = c.textSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// mDNS discovery
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoverSheet(
    appVm: AppViewModel,
    existingServers: List<ServerConfig>,
    onDismiss: () -> Unit,
    onConnected: (ServerConfig) -> Unit,
) {
    var scanKey by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(true) }
    var found by remember { mutableStateOf<List<DiscoveredServer>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<DiscoveredServer?>(null) }

    LaunchedEffect(scanKey) {
        scanning = true
        found = emptyList()
        error = null
        try {
            // NsdDiscovery stops the platform scan after 8 s; close the flow here as well so the
            // sheet can show its empty state instead of "Looking…" forever.
            withTimeoutOrNull(9_000) {
                appVm.nsd.discover().collect { server ->
                    found = (found + server).distinctBy { it.baseUrl }
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            error = t.message ?: "The network scan failed."
        } finally {
            scanning = false
        }
    }

    val target = picked
    OcSheet(
        title = target?.let { "Connect to ${it.name}" } ?: "Find a server",
        onDismissRequest = onDismiss,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OcSpace.md),
        ) {
            if (target == null) {
                MutedLabel("Looks for opencode on this Wi-Fi using mDNS. It doesn't find servers over Tailscale — use the Tailscale form for those.")
                if (scanning) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(OcSpace.sm))
                        Text("Looking for opencode on this network…", style = OcType.body(), color = OcTheme.colors.textBody)
                    }
                }
                error?.let { message ->
                    Banner(
                        message,
                        error = true,
                        actionLabel = "Scan again",
                        onAction = { scanKey++ },
                    )
                }
                if (!scanning && error == null && found.isEmpty()) {
                    EmptyState(
                        icon = Icons.Filled.Wifi,
                        title = "No server found",
                        body = "Make sure opencode is running on the Mac with mDNS enabled and this phone is on the same Wi-Fi. The Mac's firewall can also block the scan.",
                        action = "Scan again",
                        onAction = { scanKey++ },
                    )
                }
                if (found.isNotEmpty()) {
                    SectionHeader("Found on this network")
                    found.forEach { server ->
                        DiscoveredRow(server = server, onClick = { picked = server })
                    }
                    if (scanning) {
                        MutedLabel("Still looking…")
                    } else {
                        TextButton(
                            onClick = { scanKey++ },
                            modifier = Modifier.heightIn(min = OcSize.touch),
                        ) { Text("Scan again") }
                    }
                }
            } else {
                val normalized = ServerAddress.normalized(target.baseUrl)
                val existing = if (normalized == null) {
                    null
                } else {
                    existingServers.firstOrNull { ServerAddress.normalized(it.baseUrl) == normalized }
                }
                ProbeDiscoveredStep(
                    server = target,
                    existing = existing,
                    appVm = appVm,
                    onBack = { picked = null },
                    onConnected = onConnected,
                )
            }
        }
    }
}

@Composable
private fun DiscoveredRow(server: DiscoveredServer, onClick: () -> Unit) {
    val c = OcTheme.colors
    OcCard {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = OcSpace.md, vertical = OcSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(c.accentSoft),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Wifi, contentDescription = null, tint = c.link, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(OcSpace.md))
            Column(Modifier.weight(1f)) {
                Text(server.name, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 1)
                Text(
                    server.baseUrl,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = c.textSecondary)
        }
    }
}

@Composable
private fun ProbeDiscoveredStep(
    server: DiscoveredServer,
    existing: ServerConfig?,
    appVm: AppViewModel,
    onBack: () -> Unit,
    onConnected: (ServerConfig) -> Unit,
) {
    val c = OcTheme.colors
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var password by remember(server.baseUrl) { mutableStateOf(existing?.password.orEmpty()) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ServerProbeResult?>(null) }

    TextButton(
        onClick = onBack,
        modifier = Modifier.heightIn(min = OcSize.touch),
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(OcSpace.xs))
        Text("All servers")
    }
    OcCard {
        Column(Modifier.padding(OcSpace.md)) {
            Text(server.name, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
            Text(
                server.baseUrl,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = c.textSecondary,
            )
        }
    }
    PasswordField(
        value = password,
        onValueChange = { password = it; result = null },
        supporting = "The password you set on the Mac (OPENCODE_SERVER_PASSWORD).",
        modifier = Modifier.fillMaxWidth(),
        onDone = { focus.clearFocus() },
    )
    result?.let { ProbeResultView(it) }
    Button(
        onClick = {
            scope.launch {
                testing = true
                result = null
                val config = ServerConfig(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    name = existing?.name?.takeIf { it.isNotBlank() } ?: server.name,
                    baseUrl = server.baseUrl,
                    username = existing?.username?.takeIf { it.isNotBlank() } ?: "opencode",
                    password = password,
                )
                val probe = appVm.probe(config)
                testing = false
                result = probe
                if (probe.ok) {
                    appVm.addServerSync(config)
                    appVm.setActiveSync(config.id)
                    onConnected(config)
                }
            }
        },
        enabled = !testing,
        modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
    ) {
        if (testing) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(OcSpace.sm))
            Text("Connecting…")
        } else {
            Text("Connect")
        }
    }
    MutedLabel("Saved only after the server answers, so a typo in the password doesn't leave a broken entry.")
}

// ---------------------------------------------------------------------------------------------
// Tailscale / remote
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemoteServerSheet(
    appVm: AppViewModel,
    existingServers: List<ServerConfig>,
    onDismiss: () -> Unit,
    onConnected: (ServerConfig) -> Unit,
) {
    val c = OcTheme.colors
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var httpsOverride by remember { mutableStateOf<Boolean?>(null) }
    var touched by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ServerProbeResult?>(null) }

    val suggestedHttps = host.trim().let { raw ->
        raw.startsWith("https://", ignoreCase = true) ||
            ServerAddress.host(raw)?.lowercase()?.endsWith(".ts.net") == true
    }
    val secure = httpsOverride ?: suggestedHttps
    val address = ServerAddress.fromHost(host, port, secure)
    val valid = address is ServerAddressCheck.Valid

    fun configFor(): ServerConfig? {
        val check = ServerAddress.fromHost(host, port, secure)
        if (check !is ServerAddressCheck.Valid) return null
        val existing = existingServers.firstOrNull { ServerAddress.normalized(it.baseUrl) == check.url }
        return ServerConfig(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = existing?.name?.takeIf { it.isNotBlank() } ?: ServerAddress.suggestName(check.url),
            baseUrl = check.url,
            username = existing?.username?.takeIf { it.isNotBlank() } ?: "opencode",
            password = password,
        )
    }

    fun connect(testFirst: Boolean) {
        val config = configFor() ?: return
        scope.launch {
            if (testFirst) {
                testing = true
                result = null
                val probe = appVm.probe(config)
                testing = false
                result = probe
                if (!probe.ok) return@launch
            }
            appVm.addServerSync(config)
            appVm.setActiveSync(config.id)
            onConnected(config)
        }
    }

    OcSheet(title = "Connect over Tailscale", onDismissRequest = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OcSpace.md),
        ) {
            MutedLabel("Works anywhere. Use the Mac's Tailscale IP (100.x.y.z) or its MagicDNS name (mac.tail1234.ts.net).")
            OutlinedTextField(
                value = host,
                onValueChange = { host = it; touched = true; result = null },
                label = { Text("Mac host or Tailscale address") },
                placeholder = { Text("100.x.y.z or mac.tail1234.ts.net") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                    autoCorrectEnabled = false,
                ),
                keyboardActions = KeyboardActions(onNext = { focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }),
                modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("No http:// needed. MagicDNS names default to https.") },
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Scheme", style = OcType.meta(), color = c.textSecondary, modifier = Modifier.weight(1f))
                dev.opencode.mobile.ui.common.Segmented(
                    labels = listOf("http", "https"),
                    selected = if (secure) 1 else 0,
                    onSelect = { httpsOverride = it == 1 },
                )
            }
            OutlinedTextField(
                value = port,
                onValueChange = { port = it.filter(Char::isDigit).take(5); touched = true; result = null },
                label = { Text("Port (optional)") },
                placeholder = { Text(if (secure) "443" else "4096") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Leave empty for ${if (secure) "443" else "4096"}.") },
            )
            PasswordField(
                value = password,
                onValueChange = { password = it; result = null },
                supporting = "The value of OPENCODE_SERVER_PASSWORD (or opencode service get password).",
                modifier = Modifier.fillMaxWidth(),
                onDone = { focus.clearFocus() },
            )
            val invalid = (address as? ServerAddressCheck.Invalid)?.message
            if (touched && invalid != null) {
                Banner(invalid, error = true)
            }
            result?.let { ProbeResultView(it) }
            Button(
                onClick = { connect(true) },
                enabled = valid && !testing,
                modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
            ) {
                if (testing) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(OcSpace.sm))
                    Text("Testing…")
                } else {
                    Text("Test and connect")
                }
            }
            OutlinedButton(
                onClick = { connect(false) },
                enabled = valid && !testing,
                modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
            ) { Text("Save without testing") }
            MutedLabel("Save without testing when the Mac is asleep now and you want to connect later.")
        }
    }
}
