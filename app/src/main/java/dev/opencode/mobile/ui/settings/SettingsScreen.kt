package dev.opencode.mobile.ui.settings

import dev.opencode.mobile.ui.common.readableWidth
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.Computer
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.UsageWindow
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.ThemeMode
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    appVm: AppViewModel,
    onBack: () -> Unit,
    /** As a top-level tab (inside a server): bottom bar instead of a back arrow. */
    onTab: ((dev.opencode.mobile.ui.common.AppTab) -> Unit)? = null,
) {
    val context = LocalContext.current
    val themeMode by appVm.themeMode.collectAsState()
    val notificationsEnabled by appVm.notificationsEnabled.collectAsState()
    val paneShortcuts by (context.applicationContext as dev.opencode.mobile.OpenCodeApp).serverStore.paneShortcuts.collectAsState(initial = true)
    val editorFont by (context.applicationContext as dev.opencode.mobile.OpenCodeApp).serverStore.editorFontSize
        .collectAsState(initial = dev.opencode.mobile.ui.common.FontScale.DEFAULT_EDITOR)
    val terminalFont by (context.applicationContext as dev.opencode.mobile.OpenCodeApp).serverStore.terminalFontSize
        .collectAsState(initial = dev.opencode.mobile.ui.common.FontScale.DEFAULT_TERMINAL)
    val terminalProfiles by (context.applicationContext as dev.opencode.mobile.OpenCodeApp).serverStore.terminalProfiles
        .collectAsState(initial = emptyList())
    val defaultTerminalProfile by (context.applicationContext as dev.opencode.mobile.OpenCodeApp).serverStore.defaultTerminalProfile
        .collectAsState(initial = null)
    var editingProfile by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<dev.opencode.mobile.data.model.TerminalProfile?>(null) }
    var addingProfile by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var deletingProfile by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<dev.opencode.mobile.data.model.TerminalProfile?>(null) }
    val settingsScope = androidx.compose.runtime.rememberCoroutineScope()
    val updateMessage by appVm.updateMessage.collectAsState()
    val checkingUpdate by appVm.checkingUpdate.collectAsState()
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            appVm.setNotificationsEnabled(true)
            dev.opencode.mobile.notify.SessionWatchService.start(context)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    if (onTab == null) IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        bottomBar = { if (onTab != null) dev.opencode.mobile.ui.common.AppBottomBar(dev.opencode.mobile.ui.common.AppTab.SETTINGS, onTab) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).readableWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SectionLabel("Appearance") }
            item {
                SettingsCard {
                    ListItem(
                        headlineContent = { Text("Theme") },
                        supportingContent = { Text("Follow the system or force dark / light") },
                        leadingContent = { Icon(Icons.Filled.DarkMode, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                    SingleChoiceSegmentedButtonRow(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
                    ) {
                        val options = listOf(
                            "System" to ThemeMode.SYSTEM,
                            "Dark" to ThemeMode.DARK,
                            "Light" to ThemeMode.LIGHT,
                        )
                        options.forEachIndexed { index, (label, mode) ->
                            SegmentedButton(
                                selected = themeMode == mode,
                                onClick = { appVm.setThemeMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                                label = { Text(label) },
                            )
                        }
                    }
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("Editor pane shortcuts") },
                        supportingContent = {
                            Text("Ctrl+B file tree · Ctrl+J panel · Ctrl+` terminal. Turn off when a shell (tmux) uses Ctrl+B.")
                        },
                        leadingContent = { Icon(Icons.Filled.Keyboard, contentDescription = null) },
                        trailingContent = {
                            Switch(
                                checked = paneShortcuts,
                                onCheckedChange = { on -> settingsScope.launch { (context.applicationContext as dev.opencode.mobile.OpenCodeApp).serverStore.setPaneShortcuts(on) } },
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                    HorizontalDivider()
                    FontSizeSetting(
                        label = "Editor font size",
                        value = editorFont,
                        reset = dev.opencode.mobile.ui.common.FontScale.DEFAULT_EDITOR,
                        onChange = { v -> settingsScope.launch { (context.applicationContext as dev.opencode.mobile.OpenCodeApp).serverStore.setEditorFontSize(v) } },
                    )
                    HorizontalDivider()
                    FontSizeSetting(
                        label = "Terminal font size",
                        value = terminalFont,
                        reset = dev.opencode.mobile.ui.common.FontScale.DEFAULT_TERMINAL,
                        onChange = { v -> settingsScope.launch { (context.applicationContext as dev.opencode.mobile.OpenCodeApp).serverStore.setTerminalFontSize(v) } },
                    )
                }
            }

            item { SectionLabel("Terminal profiles") }
            item {
                SettingsCard {
                    if (terminalProfiles.isEmpty()) {
                        Text(
                            "Save a command, working directory and environment for one-tap shells.",
                            color = OcTheme.colors.textSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                    for (profile in terminalProfiles) {
                        ListItem(
                            headlineContent = { Text(profile.name) },
                            supportingContent = { Text(profile.summary, maxLines = 2) },
                            leadingContent = {
                                RadioButton(
                                    selected = profile.id == defaultTerminalProfile,
                                    onClick = {
                                        settingsScope.launch {
                                            (context.applicationContext as dev.opencode.mobile.OpenCodeApp).serverStore
                                                .setDefaultTerminalProfile(profile.id)
                                        }
                                    },
                                )
                            },
                            trailingContent = {
                                Row {
                                    IconButton(onClick = { editingProfile = profile }) {
                                        Icon(Icons.Filled.Edit, contentDescription = "Edit ${profile.name}")
                                    }
                                    IconButton(onClick = { deletingProfile = profile }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete ${profile.name}")
                                    }
                                }
                            },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                        HorizontalDivider()
                    }
                    TextButton(
                        onClick = { addingProfile = true },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) { Text("Add profile") }
                }
            }

            item { SectionLabel("Notifications") }
            item {
                SettingsCard {
                    ListItem(
                        headlineContent = { Text("Notify when a turn finishes") },
                        supportingContent = {
                            Text("Background connection (plus a periodic fallback) so you hear when opencode is done or needs input.")
                        },
                        leadingContent = { Icon(Icons.Filled.Notifications, contentDescription = null) },
                        trailingContent = {
                            Switch(
                                checked = notificationsEnabled,
                                onCheckedChange = { want ->
                                    if (want) {
                                        val granted = Build.VERSION.SDK_INT < 33 ||
                                            ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.POST_NOTIFICATIONS,
                                            ) == PackageManager.PERMISSION_GRANTED
                                        if (granted) {
                                            appVm.setNotificationsEnabled(true)
                                            dev.opencode.mobile.notify.SessionWatchService.start(context)
                                        } else {
                                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    } else {
                                        appVm.setNotificationsEnabled(false)
                                        dev.opencode.mobile.notify.SessionWatchService.stop(context)
                                    }
                                },
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                }
            }

            item { SectionLabel("Mac helper") }
            item { HelperCard(appVm) }

            item { SectionLabel("OpenCode Go") }
            item {
                val usageVm: UsageViewModel = viewModel(
                    key = "opencode_go_usage",
                    factory = viewModelFactory { initializer { UsageViewModel(app = context.applicationContext as OpenCodeApp) } },
                )
                val apiKey by usageVm.apiKey.collectAsState()
                val usageState by usageVm.state.collectAsState()
                var keyDraft by remember(apiKey) { mutableStateOf(apiKey) }
                var revealKey by remember { mutableStateOf(false) }

                LaunchedEffect(apiKey) {
                    if (apiKey.isNotBlank()) usageVm.refresh()
                }
                LaunchedEffect(apiKey) {
                    while (true) {
                        delay(60_000)
                        usageVm.refresh()
                    }
                }
                LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { usageVm.refresh() }

                SettingsCard {
                    ListItem(
                        headlineContent = { Text("API key") },
                        supportingContent = { Text("Paste your OpenCode Go key to show plan usage.") },
                        leadingContent = { Icon(Icons.Filled.VpnKey, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        label = { Text("sk-...") },
                        singleLine = true,
                        visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { revealKey = !revealKey }) {
                                Icon(
                                    if (revealKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (revealKey) "Hide API key" else "Show API key",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = { usageVm.saveKey(keyDraft) },
                            enabled = keyDraft != apiKey,
                        ) { Text("Save") }
                    }
                    if (apiKey.isNotBlank()) {
                        HorizontalDivider()
                        UsageBars(state = usageState, onRefresh = { usageVm.refresh() })
                    }
                }
            }

            item { SectionLabel("About") }
            item {
                SettingsCard {
                    ListItem(
                        headlineContent = { Text("Version") },
                        supportingContent = { Text(version.ifBlank { "unknown" }) },
                        leadingContent = { Icon(Icons.Filled.Info, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("Check for updates") },
                        supportingContent = {
                            val message = updateMessage
                            Text(
                                when {
                                    checkingUpdate -> "Checking…"
                                    !message.isNullOrBlank() -> message
                                    else -> "Fetched from GitHub Releases"
                                },
                            )
                        },
                        leadingContent = {
                            if (checkingUpdate) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.Refresh, contentDescription = null)
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        modifier = Modifier.clickable(enabled = !checkingUpdate) { appVm.checkForUpdate(force = true) },
                    )
                }
            }

            item { SectionLabel("Security") }
            item {
                SettingsCard {
                    ListItem(
                        headlineContent = { Text("Plain HTTP with Basic auth") },
                        supportingContent = {
                            Text(
                                "The app talks to your server over HTTP(S) with HTTP Basic auth. Use Tailscale so traffic never leaves the tailnet.",
                            )
                        },
                        leadingContent = { Icon(Icons.Filled.Security, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                }
            }
        }
    }

    val profileStore = (context.applicationContext as dev.opencode.mobile.OpenCodeApp).serverStore
    val editing = editingProfile
    if (addingProfile || editing != null) {
        TerminalProfileDialog(
            initial = editing ?: dev.opencode.mobile.data.model.TerminalProfile(
                id = java.util.UUID.randomUUID().toString(),
                name = "",
            ),
            onDismiss = { addingProfile = false; editingProfile = null },
            onSave = { profile ->
                addingProfile = false
                editingProfile = null
                settingsScope.launch { profileStore.saveTerminalProfile(profile) }
            },
        )
    }
    deletingProfile?.let { profile ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deletingProfile = null },
            title = { Text("Delete ${profile.name}?") },
            text = { Text("The saved profile is removed. Running terminals are not affected.") },
            confirmButton = {
                TextButton(onClick = {
                    deletingProfile = null
                    settingsScope.launch { profileStore.deleteTerminalProfile(profile.id) }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingProfile = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TerminalProfileDialog(
    initial: dev.opencode.mobile.data.model.TerminalProfile,
    onDismiss: () -> Unit,
    onSave: (dev.opencode.mobile.data.model.TerminalProfile) -> Unit,
) {
    var name by androidx.compose.runtime.remember(initial.id) { androidx.compose.runtime.mutableStateOf(initial.name) }
    var command by androidx.compose.runtime.remember(initial.id) { androidx.compose.runtime.mutableStateOf(initial.command.orEmpty()) }
    var args by androidx.compose.runtime.remember(initial.id) {
        androidx.compose.runtime.mutableStateOf(dev.opencode.mobile.data.model.TerminalProfiles.formatArgs(initial.args))
    }
    var env by androidx.compose.runtime.remember(initial.id) {
        androidx.compose.runtime.mutableStateOf(dev.opencode.mobile.data.model.TerminalProfiles.formatEnv(initial.env))
    }
    var customCwd by androidx.compose.runtime.remember(initial.id) { androidx.compose.runtime.mutableStateOf(initial.cwd != null) }
    var cwd by androidx.compose.runtime.remember(initial.id) { androidx.compose.runtime.mutableStateOf(initial.cwd.orEmpty()) }
    var loginShell by androidx.compose.runtime.remember(initial.id) { androidx.compose.runtime.mutableStateOf(initial.loginShell) }
    var error by androidx.compose.runtime.remember(initial.id) { androidx.compose.runtime.mutableStateOf<String?>(null) }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.name.isBlank()) "New terminal profile" else "Edit profile") },
        text = {
            androidx.compose.foundation.layout.Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.heightIn(max = 520.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        name = "tmux"
                        command = "tmux"
                        args = "new\n-A\n-s\nopencode"
                        customCwd = false
                    }) { Text("tmux") }
                    TextButton(onClick = {
                        name = "Git status"
                        command = "git"
                        args = "status"
                        customCwd = false
                    }) { Text("Git status") }
                    TextButton(onClick = {
                        name = "Project shell"
                        command = ""
                        args = ""
                        customCwd = false
                    }) { Text("Shell") }
                }
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    command,
                    { command = it },
                    label = { Text("Command (empty = default shell)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    args,
                    { args = it },
                    label = { Text("Arguments — one per line") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                ListItem(
                    headlineContent = { Text("Login shell (-l)") },
                    supportingContent = { Text("Only for shell commands") },
                    trailingContent = { Switch(checked = loginShell, onCheckedChange = { loginShell = it }) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                )
                ListItem(
                    headlineContent = { Text("Custom working directory") },
                    supportingContent = { Text(if (customCwd) cwd.ifBlank { "/absolute/path" } else "Project folder") },
                    trailingContent = { Switch(checked = customCwd, onCheckedChange = { customCwd = it }) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                )
                if (customCwd) {
                    OutlinedTextField(
                        cwd,
                        { cwd = it },
                        label = { Text("Absolute path on the Mac") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    env,
                    { env = it },
                    label = { Text("Environment — KEY=VALUE per line") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = OcTheme.colors.red, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isBlank()) { error = "Name is required"; return@TextButton }
                val parsedEnv = dev.opencode.mobile.data.model.TerminalProfiles.parseEnv(env)
                    .getOrElse { error = it.message; return@TextButton }
                if (customCwd && !dev.opencode.mobile.data.model.TerminalProfiles.isAcceptableCwd(cwd.ifBlank { null })) {
                    error = "Use an absolute path without .."
                    return@TextButton
                }
                onSave(
                    dev.opencode.mobile.data.model.TerminalProfiles.sanitize(
                        initial.copy(
                            name = name,
                            command = command.ifBlank { null },
                            args = dev.opencode.mobile.data.model.TerminalProfiles.parseArgs(args),
                            cwd = if (customCwd) cwd.ifBlank { null } else null,
                            env = parsedEnv,
                            loginShell = loginShell,
                        ),
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun UsageBars(state: UsageUiState, onRefresh: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Plan usage", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (state.loading) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh usage")
            }
        }
        val usage = state.usage
        if (usage == null) {
            Text(
                state.error ?: "No usage data",
                style = MaterialTheme.typography.bodySmall,
                color = OcTheme.colors.textSecondary,
            )
        } else {
            UsageRow("5 hours", usage.rolling)
            UsageRow("Weekly", usage.weekly)
            UsageRow("Monthly", usage.monthly)
        }
        state.error?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = OcTheme.colors.red)
        }
    }
}

@Composable
private fun UsageRow(label: String, window: UsageWindow?) {
    if (window == null) return
    val percent = window.percent.coerceIn(0, 100)
    val color = when {
        percent >= 90 -> OcTheme.colors.red
        percent >= 70 -> OcTheme.colors.orange
        else -> MaterialTheme.colorScheme.primary
    }
    Column(Modifier.padding(vertical = 6.dp)) {
        Row {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text("$percent%", style = MaterialTheme.typography.labelMedium, color = color)
        }
        LinearProgressIndicator(
            progress = { percent / 100f },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
        window.resetsAt?.let {
            Text(
                "resets in ${formatReset(it)}",
                style = MaterialTheme.typography.labelSmall,
                color = OcTheme.colors.textSecondary,
            )
        }
    }
}

private fun formatReset(iso: String): String = runCatching {
    val minutes = Duration.between(Instant.now(), Instant.parse(iso)).toMinutes()
    when {
        minutes <= 0 -> "now"
        minutes < 60 -> "${minutes}m"
        minutes < 1440 -> "${minutes / 60}h ${minutes % 60}m"
        else -> "${minutes / 1440}d ${(minutes % 1440) / 60}h"
    }
}.getOrDefault("")

@Composable
private fun SectionLabel(text: String) = dev.opencode.mobile.ui.common.SectionHeader(text)

@Composable
private fun SettingsCard(content: @Composable () -> Unit) = dev.opencode.mobile.ui.common.OcCard(content = content)

/** −/+ stepping for the editor/terminal text size, with pinch as the fast path on the surface. */
@Composable
private fun FontSizeSetting(
    label: String,
    value: Float,
    reset: Float,
    onChange: (Float) -> Unit,
) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = { Text("Pinch to zoom (10–24 sp) or step with − / +") },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onChange(dev.opencode.mobile.ui.common.FontScale.clamp(value - 1f)) }) { Text("−") }
                Text("${value.toInt()}", style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = { onChange(dev.opencode.mobile.ui.common.FontScale.clamp(value + 1f)) }) { Text("+") }
                TextButton(onClick = { onChange(reset) }) { Text("Reset") }
            }
        },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
    )
}


/**
 * Optional companion daemon on the Mac (`helper/` in the repo): TypeScript language server for the
 * editor and format on save; later Metro, adb and the emulator view. Lights up only when it answers.
 */
@Composable
private fun HelperCard(appVm: AppViewModel) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    val state by appVm.helper.collectAsState()
    val formatOnSave by app.serverStore.formatOnSave.collectAsState(initial = true)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var code by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) { appVm.refreshHelper() }

    val (title, detail) = when (val s = state) {
        is dev.opencode.mobile.data.net.HelperState.Ready -> "Connected" to "${s.info.hostname} · helper ${s.info.version}"
        is dev.opencode.mobile.data.net.HelperState.Unpaired -> "Found on ${s.info.hostname}" to "Pair this phone to use TypeScript completions, errors and format on save."
        is dev.opencode.mobile.data.net.HelperState.Pairing -> "Pairing…" to "Check the Mac: allow the request if it shows ${s.code}."
        is dev.opencode.mobile.data.net.HelperState.Connecting -> "Connecting…" to s.info.hostname
        is dev.opencode.mobile.data.net.HelperState.Absent -> "Not running" to "Nothing answered at ${s.url}. On the Mac: cd helper && npm ci && npm start"
        is dev.opencode.mobile.data.net.HelperState.Failed -> "Not connected" to s.message
        dev.opencode.mobile.data.net.HelperState.Checking -> "Looking for the helper…" to ""
        dev.opencode.mobile.data.net.HelperState.Idle -> "No server selected" to ""
    }
    SettingsCard {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { if (detail.isNotBlank()) Text(detail) },
            leadingContent = { Icon(Icons.Filled.Computer, contentDescription = null) },
            trailingContent = {
                val c = dev.opencode.mobile.ui.theme.OcTheme.colors
                when (state) {
                    is dev.opencode.mobile.data.net.HelperState.Ready -> dev.opencode.mobile.ui.common.StatusPill("Live", c.green)
                    is dev.opencode.mobile.data.net.HelperState.Absent, is dev.opencode.mobile.data.net.HelperState.Failed -> dev.opencode.mobile.ui.common.StatusPill("Off", c.textSecondary)
                    else -> {}
                }
            },
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        )
        (state as? dev.opencode.mobile.data.net.HelperState.Ready)?.let { ready ->
            // What this Mac can do, in words (the wire names are for the protocol).
            val names = mapOf(
                "lsp" to "TypeScript", "format" to "Format on save", "metro" to "Metro", "adb" to "Android devices",
                "search" to "Content search",
                "screen" to "Device screen", "emulator" to "Emulators", "ios" to "iOS simulators", "simscreen" to "iOS screen",
            )
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(
                Modifier.padding(start = 56.dp, end = 16.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (f in ready.info.features) names[f]?.let { label ->
                    dev.opencode.mobile.ui.common.StatusPill(label, dev.opencode.mobile.ui.theme.OcTheme.colors.link, dot = false)
                }
            }
        }
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
        }
        androidx.compose.foundation.layout.Row(Modifier.padding(horizontal = 8.dp).padding(bottom = 8.dp)) {
            when (state) {
                is dev.opencode.mobile.data.net.HelperState.Unpaired -> androidx.compose.material3.TextButton(onClick = {
                    error = null
                    appVm.pairHelper(onCode = { code = it }, onDone = { err -> code = null; error = err })
                }) { Text("Pair") }
                is dev.opencode.mobile.data.net.HelperState.Ready, is dev.opencode.mobile.data.net.HelperState.Failed,
                is dev.opencode.mobile.data.net.HelperState.Connecting -> androidx.compose.material3.TextButton(onClick = { appVm.unpairHelper() }) { Text("Unpair") }
                else -> androidx.compose.material3.TextButton(onClick = { appVm.refreshHelper() }) { Text("Check again") }
            }
        }
        ListItem(
            headlineContent = { Text("Format on save") },
            supportingContent = { Text("Prettier, then ESLint --fix when the project has it (needs the helper)") },
            trailingContent = { Switch(checked = formatOnSave, onCheckedChange = { v -> scope.launch { app.serverStore.setFormatOnSave(v) } }) },
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        )
    }
    code?.let { shown ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {},
            title = { Text("Confirm on your Mac") },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text("Your Mac is asking whether to allow this phone. Press Allow there if it shows this code:")
                    Text(
                        shown,
                        style = MaterialTheme.typography.displayMedium,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            },
            confirmButton = {},
        )
    }
}
