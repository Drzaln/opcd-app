@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.opencode.mobile.ui.settings

import android.Manifest
import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.LastPage
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.model.TerminalProfile
import dev.opencode.mobile.data.model.TerminalProfiles
import dev.opencode.mobile.data.model.UsageWindow
import dev.opencode.mobile.data.net.HelperState
import dev.opencode.mobile.notify.NotificationPermission
import dev.opencode.mobile.notify.NotificationStatus
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.KeyboardShortcutsDialog
import dev.opencode.mobile.ui.common.LocalToaster
import dev.opencode.mobile.ui.common.OcCard
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.SectionHeader
import dev.opencode.mobile.ui.common.Segmented
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.common.readableWidth
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import dev.opencode.mobile.ui.theme.ThemeMode
import dev.opencode.mobile.update.UpdateState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Settings: appearance, terminal profiles, notifications, the optional Mac helper, MCP servers,
 * OpenCode Go, security and About. Everything applies through ServerStore/AppViewModel flows, so the editor,
 * terminals and watcher pick changes up live. Sections live on one readable-width page; the back
 * arrow appears only when the screen was pushed (as a tab the bottom bar owns navigation).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    appVm: AppViewModel,
    onBack: () -> Unit,
    /** As a top-level tab (inside a server): bottom bar instead of a back arrow. */
    onTab: ((dev.opencode.mobile.ui.common.AppTab) -> Unit)? = null,
) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp
    val store = app.serverStore
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()

    val themeMode by appVm.themeMode.collectAsState()
    val paneShortcuts by store.paneShortcuts.collectAsState(initial = true)
    val appShortcuts by store.appShortcuts.collectAsState(initial = true)
    val codeChatDock by store.codeChatDock.collectAsState(initial = false)
    val editorFont by store.editorFontSize.collectAsState(initial = dev.opencode.mobile.ui.common.FontScale.DEFAULT_EDITOR)
    val terminalFont by store.terminalFontSize.collectAsState(initial = dev.opencode.mobile.ui.common.FontScale.DEFAULT_TERMINAL)
    val terminalProfiles by store.terminalProfiles.collectAsState(initial = emptyList())
    val defaultTerminalProfile by store.defaultTerminalProfile.collectAsState(initial = null)
    val formatOnSave by store.formatOnSave.collectAsState(initial = true)

    val notificationStatus by appVm.notificationStatus.collectAsState()
    val activeServer by appVm.activeServer.collectAsState()
    val currentDirectory by appVm.currentDirectory.collectAsState()
    val helperState by appVm.helper.collectAsState()
    val update by appVm.update.collectAsState()
    val updateMessage by appVm.updateMessage.collectAsState()
    val checkingUpdate by appVm.checkingUpdate.collectAsState()
    val foreground by appVm.foreground.collectAsState()

    var permissionAsked by rememberSaveable { mutableStateOf(false) }
    var permissionGranted by remember { mutableStateOf(NotificationPermission.isGranted(context)) }
    var enableWhenReady by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissionAsked = true
        permissionGranted = granted
        if (granted) {
            enableWhenReady = false
            appVm.setNotificationsEnabled(true)
        } else {
            enableWhenReady = false
            appVm.refreshNotificationState()
        }
    }

    // The system permission/channel can change while the app is in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        permissionGranted = NotificationPermission.isGranted(context)
        appVm.refreshNotificationState()
        if (enableWhenReady && NotificationPermission.canPost(context)) {
            enableWhenReady = false
            appVm.setNotificationsEnabled(true)
        }
    }

    val usageVm: UsageViewModel = viewModel(
        key = "opencode_go_usage",
        factory = viewModelFactory { initializer { UsageViewModel(app = app) } },
    )
    val apiKey by usageVm.apiKey.collectAsState()
    val usageState by usageVm.state.collectAsState()
    var goKeyDraft by remember(apiKey) { mutableStateOf(apiKey) }
    var goReveal by remember { mutableStateOf(false) }

    // Poll only in the foreground; the settings tab may stay composed while the app is stopped.
    LaunchedEffect(apiKey, foreground) {
        if (apiKey.isBlank() || !foreground) return@LaunchedEffect
        usageVm.refresh()
        while (true) {
            delay(60_000)
            usageVm.refresh()
        }
    }

    var editingProfile by remember { mutableStateOf<TerminalProfile?>(null) }
    var addingProfile by remember { mutableStateOf(false) }
    var deletingProfile by remember { mutableStateOf<TerminalProfile?>(null) }
    var confirmUnpair by remember { mutableStateOf(false) }
    var confirmClearCache by remember { mutableStateOf(false) }
    var showShortcuts by rememberSaveable { mutableStateOf(false) }

    var pairingCode by remember { mutableStateOf<String?>(null) }
    var pairingJob by remember { mutableStateOf<Job?>(null) }
    var helperError by remember { mutableStateOf<String?>(null) }
    var helperNotice by remember { mutableStateOf<String?>(null) }
    val deviceName = remember { "${Build.MANUFACTURER} ${Build.MODEL}".trim() }

    LaunchedEffect(Unit) { appVm.refreshHelper() }
    LaunchedEffect(helperState) {
        if (helperState is HelperState.Ready) {
            helperError = null
            helperNotice = null
        }
    }

    val startPairing: () -> Unit = start@{
        if (pairingJob?.isActive == true) return@start
        helperError = null
        helperNotice = null
        pairingJob = scope.launch {
            try {
                app.helper.pair(deviceName) { code -> pairingCode = code }
                pairingCode = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pairingCode = null
                helperError = e.message ?: "Pairing failed"
            } finally {
                pairingJob = null
            }
        }
    }
    val cancelPairing: () -> Unit = {
        pairingJob?.cancel()
        pairingJob = null
        pairingCode = null
        helperNotice = "Pairing cancelled. If the Mac still shows a request, deny it there."
    }

    val versionLine = remember {
        val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            SettingsLogic.versionLine(info.versionName, PackageInfoCompat.getLongVersionCode(info), debuggable)
        }.getOrElse { SettingsLogic.versionLine(null, 0, debuggable) }
    }

    val notificationMessage = NotificationPermission.message(notificationStatus)
    val permissionDenied = !permissionGranted && permissionAsked && notificationStatus == NotificationStatus.OFF

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = OcType.appBarTitle()) },
                navigationIcon = {
                    if (onTab == null) {
                        OcIconButton(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            onClick = onBack,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            if (onTab != null) {
                dev.opencode.mobile.ui.common.AppBottomBar(dev.opencode.mobile.ui.common.AppTab.SETTINGS, onTab)
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).readableWidth(),
            contentPadding = PaddingValues(horizontal = OcSpace.screen, vertical = OcSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OcSpace.md),
        ) {
            item { SectionHeader("Appearance") }
            item {
                AppearanceCard(
                    themeMode = themeMode,
                    onTheme = appVm::setThemeMode,
                    editorFont = editorFont,
                    terminalFont = terminalFont,
                    onEditorFont = { value -> scope.launch { store.setEditorFontSize(value) } },
                    onTerminalFont = { value -> scope.launch { store.setTerminalFontSize(value) } },
                    paneShortcuts = paneShortcuts,
                    onPaneShortcuts = { value -> scope.launch { store.setPaneShortcuts(value) } },
                    appShortcuts = appShortcuts,
                    onAppShortcuts = { value -> scope.launch { store.setAppShortcuts(value) } },
                    codeChatDock = codeChatDock,
                    onCodeChatDock = { value -> scope.launch { store.setCodeChatDock(value) } },
                    onShowShortcuts = { showShortcuts = true },
                )
            }

            item { SectionHeader("Terminal profiles") }
            item {
                TerminalProfilesCard(
                    profiles = terminalProfiles,
                    defaultProfileId = defaultTerminalProfile,
                    onDefault = { id -> scope.launch { store.setDefaultTerminalProfile(id) } },
                    onEdit = { editingProfile = it },
                    onDelete = { deletingProfile = it },
                    onAdd = { addingProfile = true },
                )
            }

            item { SectionHeader("Notifications") }
            item {
                NotificationsCard(
                    status = notificationStatus,
                    permissionGranted = permissionGranted,
                    permissionAsked = permissionAsked,
                    message = notificationMessage,
                    denied = permissionDenied,
                    onToggle = { want ->
                        when {
                            !want -> {
                                enableWhenReady = false
                                appVm.setNotificationsEnabled(false)
                            }
                            !NotificationPermission.isGranted(context) -> {
                                permissionAsked = true
                                enableWhenReady = true
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            !NotificationPermission.canPost(context) -> {
                                enableWhenReady = true
                                NotificationPermission.openSettings(context)
                            }
                            else -> appVm.setNotificationsEnabled(true)
                        }
                    },
                    onAllow = {
                        permissionAsked = true
                        enableWhenReady = true
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                    onOpenSettings = { NotificationPermission.openSettings(context) },
                )
            }

            item { SectionHeader("Mac helper") }
            item {
                HelperCard(
                    state = helperState,
                    formatOnSave = formatOnSave,
                    error = helperError,
                    notice = helperNotice,
                    onFormatOnSave = { value -> scope.launch { store.setFormatOnSave(value) } },
                    onPair = startPairing,
                    onCancelPairing = cancelPairing,
                    onUnpair = { confirmUnpair = true },
                    onRefresh = appVm::refreshHelper,
                )
            }

            item { SectionHeader("MCP servers") }
            item {
                McpServersCard(app = app, server = activeServer, directory = currentDirectory)
            }

            item { SectionHeader("OpenCode Go") }
            item {
                GoUsageCard(
                    apiKey = apiKey,
                    keyDraft = goKeyDraft,
                    reveal = goReveal,
                    state = usageState,
                    onKeyDraft = { goKeyDraft = it },
                    onReveal = { goReveal = !goReveal },
                    onSave = {
                        usageVm.saveKey(goKeyDraft)
                        goReveal = false
                        toaster.show("OpenCode Go key saved")
                    },
                    onClear = {
                        goKeyDraft = ""
                        goReveal = false
                        usageVm.clearKey()
                        toaster.show("OpenCode Go key removed")
                    },
                    onRefresh = usageVm::refresh,
                )
            }

            item { SectionHeader("Security") }
            item {
                SecurityCard(
                    activeUrl = activeServer?.baseUrl,
                    onClearCache = { confirmClearCache = true },
                )
            }

            item { SectionHeader("About") }
            item {
                AboutCard(
                    versionLine = versionLine,
                    checking = checkingUpdate,
                    message = updateMessage,
                    update = update,
                    onCheck = { appVm.checkForUpdate(force = true) },
                )
            }
        }
    }

    if (addingProfile || editingProfile != null) {
        val initial = editingProfile ?: TerminalProfile(id = UUID.randomUUID().toString(), name = "")
        TerminalProfileSheet(
            initial = initial,
            isNew = editingProfile == null,
            existingNames = terminalProfiles
                .filterNot { it.id == editingProfile?.id }
                .map { it.name.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .toSet(),
            onDismiss = {
                addingProfile = false
                editingProfile = null
            },
            onSave = { profile ->
                addingProfile = false
                editingProfile = null
                scope.launch {
                    store.saveTerminalProfile(profile)
                    toaster.show("Profile saved")
                }
            },
        )
    }

    deletingProfile?.let { profile ->
        AlertDialog(
            onDismissRequest = { deletingProfile = null },
            title = { Text("Delete ${profile.name}?") },
            text = { Text("The saved profile is removed. Running terminals are not affected.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingProfile = null
                        scope.launch {
                            store.deleteTerminalProfile(profile.id)
                            toaster.show("Profile deleted")
                        }
                    },
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Delete", color = OcTheme.colors.red) }
            },
            dismissButton = {
                TextButton(
                    onClick = { deletingProfile = null },
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Cancel") }
            },
        )
    }

    pairingCode?.let { shown ->
        AlertDialog(
            onDismissRequest = cancelPairing,
            title = { Text("Confirm on your Mac") },
            text = {
                Column {
                    Text("Press Allow on the Mac if it shows this code:")
                    Text(
                        shown,
                        style = MaterialTheme.typography.displayMedium,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    Text(
                        "Pairing stops if you cancel here; the request on the Mac will time out.",
                        style = OcType.meta(),
                        color = OcTheme.colors.textSecondary,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = cancelPairing, modifier = Modifier.heightIn(min = OcSize.touch)) {
                    Text("Cancel")
                }
            },
        )
    }

    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text("Unpair this phone?") },
            text = { Text("The Mac forgets this phone's token. TypeScript, format on save, Metro and device tools stop until you pair again.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUnpair = false
                        appVm.unpairHelper()
                    },
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Unpair", color = OcTheme.colors.red) }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmUnpair = false },
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Cancel") }
            },
        )
    }

    if (confirmClearCache) {
        AlertDialog(
            onDismissRequest = { confirmClearCache = false },
            title = { Text("Delete saved copies?") },
            text = {
                Text(
                    "Sessions, messages, diffs and file copies saved for offline use are deleted from this device. Queued prompts that haven't been sent are deleted too. The server is not changed.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearCache = false
                        scope.launch {
                            // Drop queued prompts from memory first, then the persisted cache; a
                            // later outbox save must not resurrect what was just deleted.
                            for (id in app.outbox.items.value.map { it.id }) app.outbox.remove(id)
                            app.cacheStore.clear()
                            toaster.show("Saved copies deleted")
                        }
                    },
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Delete", color = OcTheme.colors.red) }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmClearCache = false },
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Cancel") }
            },
        )
    }

    if (showShortcuts) {
        KeyboardShortcutsDialog(onDismiss = { showShortcuts = false })
    }
}

@Composable
private fun AppearanceCard(
    themeMode: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    editorFont: Float,
    terminalFont: Float,
    onEditorFont: (Float) -> Unit,
    onTerminalFont: (Float) -> Unit,
    paneShortcuts: Boolean,
    onPaneShortcuts: (Boolean) -> Unit,
    appShortcuts: Boolean,
    onAppShortcuts: (Boolean) -> Unit,
    codeChatDock: Boolean,
    onCodeChatDock: (Boolean) -> Unit,
    onShowShortcuts: () -> Unit,
) {
    val modes = listOf("System" to ThemeMode.SYSTEM, "Dark" to ThemeMode.DARK, "Light" to ThemeMode.LIGHT)
    OcCard {
        SettingRow(
            icon = Icons.Filled.DarkMode,
            title = "Theme",
            description = "Follow the system or force dark / light.",
        )
        Box(Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp)) {
            Segmented(
                labels = modes.map { it.first },
                selected = modes.indexOfFirst { it.second == themeMode }.coerceAtLeast(0),
                onSelect = { index -> modes.getOrNull(index)?.let { onTheme(it.second) } },
            )
        }
        HorizontalDivider(color = OcTheme.colors.borderSoft)
        FontRow(
            icon = Icons.Filled.Code,
            label = "Editor font size",
            hint = "10–24 sp · pinch to zoom in the editor",
            value = editorFont,
            reset = dev.opencode.mobile.ui.common.FontScale.DEFAULT_EDITOR,
            onChange = onEditorFont,
        )
        HorizontalDivider(color = OcTheme.colors.borderSoft)
        FontRow(
            icon = Icons.Filled.Keyboard,
            label = "Terminal font size",
            hint = "10–24 sp · both renderers",
            value = terminalFont,
            reset = dev.opencode.mobile.ui.common.FontScale.DEFAULT_TERMINAL,
            onChange = onTerminalFont,
        )
        HorizontalDivider(color = OcTheme.colors.borderSoft)
        SwitchRow(
            icon = Icons.Filled.Keyboard,
            title = "Editor pane shortcuts",
            description = "Ctrl+B file tree · Ctrl+J panel · Ctrl+` terminal. Turn off when a shell (tmux) uses Ctrl+B.",
            checked = paneShortcuts,
            onCheckedChange = onPaneShortcuts,
        )
        HorizontalDivider(color = OcTheme.colors.borderSoft)
        SwitchRow(
            icon = Icons.AutoMirrored.Outlined.LastPage,
            title = "Agent chat in Code",
            description = "Right-side chat sidebar in the Code tab (tablet/landscape). Off by default; Ask agent opens the session chat instead.",
            checked = codeChatDock,
            onCheckedChange = onCodeChatDock,
        )
        HorizontalDivider(color = OcTheme.colors.borderSoft)
        SwitchRow(
            icon = Icons.Filled.Keyboard,
            title = "Tab shortcuts",
            description = "Ctrl+1–4 switch tabs · Ctrl+Tab cycles. Turn off when the terminal needs those keys.",
            checked = appShortcuts,
            onCheckedChange = onAppShortcuts,
        )
        HorizontalDivider(color = OcTheme.colors.borderSoft)
        SettingRow(
            icon = Icons.Filled.Keyboard,
            title = "Keyboard shortcuts",
            description = "F1 opens the full list · Tab moves focus · Enter activates.",
            onClick = onShowShortcuts,
            trailing = {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = OcTheme.colors.faint,
                    modifier = Modifier.size(20.dp),
                )
            },
        )
    }
}

@Composable
private fun FontRow(
    icon: ImageVector,
    label: String,
    hint: String,
    value: Float,
    reset: Float,
    onChange: (Float) -> Unit,
) {
    val current = value.roundToInt().toFloat()
    SettingRow(icon = icon, title = label, description = hint)
    Row(
        Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OcIconButton(
            Icons.Filled.Remove,
            contentDescription = "Decrease $label",
            onClick = { onChange(dev.opencode.mobile.ui.common.FontScale.clamp(current - 1f)) },
            enabled = current > dev.opencode.mobile.ui.common.FontScale.MIN,
        )
        Text(
            SettingsLogic.fontLabel(value),
            modifier = Modifier.widthIn(min = 52.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelLarge,
            color = OcTheme.colors.textPrimary,
        )
        OcIconButton(
            Icons.Filled.Add,
            contentDescription = "Increase $label",
            onClick = { onChange(dev.opencode.mobile.ui.common.FontScale.clamp(current + 1f)) },
            enabled = current < dev.opencode.mobile.ui.common.FontScale.MAX,
        )
        Spacer(Modifier.weight(1f))
        TextButton(
            onClick = { onChange(reset) },
            enabled = current != reset,
            modifier = Modifier.heightIn(min = OcSize.touch),
        ) { Text("Reset") }
    }
}

@Composable
private fun TerminalProfilesCard(
    profiles: List<TerminalProfile>,
    defaultProfileId: String?,
    onDefault: (String?) -> Unit,
    onEdit: (TerminalProfile) -> Unit,
    onDelete: (TerminalProfile) -> Unit,
    onAdd: () -> Unit,
) {
    OcCard {
        SettingRow(
            icon = Icons.Filled.Terminal,
            title = "Saved profiles",
            description = "The default is checked in a terminal's + menu; every saved profile is listed there too.",
        )
        RadioRow(
            title = "Project shell",
            description = "No saved profile is marked default; the + menu still offers the server's default shell.",
            selected = defaultProfileId == null || profiles.none { it.id == defaultProfileId },
            onSelect = { onDefault(null) },
        )
        for (profile in profiles) {
            HorizontalDivider(color = OcTheme.colors.borderSoft)
            ProfileRow(
                profile = profile,
                selected = profile.id == defaultProfileId,
                onSelect = { onDefault(profile.id) },
                onEdit = { onEdit(profile) },
                onDelete = { onDelete(profile) },
            )
        }
        if (profiles.isEmpty()) {
            Text(
                "Save a command, arguments, working directory and environment for one-tap shells. Environment values may hold secrets: they stay on this device.",
                style = OcType.meta(),
                color = OcTheme.colors.textSecondary,
                modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 8.dp),
            )
        }
        OutlinedButton(
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp).heightIn(min = OcSize.touch),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(OcSpace.sm))
            Text("Add profile")
        }
    }
}

@Composable
private fun ProfileRow(
    profile: TerminalProfile,
    selected: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = OcSize.touch)) {
        Row(
            Modifier.weight(1f).heightIn(min = OcSize.touch)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null, modifier = Modifier.clearAndSetSemantics {})
            Spacer(Modifier.width(OcSpace.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    profile.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = OcTheme.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    profile.summary,
                    style = OcType.meta(),
                    color = OcTheme.colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        OcIconButton(Icons.Filled.Edit, contentDescription = "Edit ${profile.name}", onClick = onEdit)
        OcIconButton(Icons.Filled.Delete, contentDescription = "Delete ${profile.name}", onClick = onDelete)
    }
}

@Composable
private fun NotificationsCard(
    status: NotificationStatus,
    permissionGranted: Boolean,
    permissionAsked: Boolean,
    message: String?,
    denied: Boolean,
    onToggle: (Boolean) -> Unit,
    onAllow: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val c = OcTheme.colors
    val checked = status != NotificationStatus.OFF
    val pill = when (status) {
        NotificationStatus.ON -> "On" to c.green
        NotificationStatus.OFF -> "Off" to c.textSecondary
        NotificationStatus.PERMISSION_MISSING -> "Permission needed" to c.orange
        NotificationStatus.BLOCKED -> "Blocked" to c.red
    }
    OcCard {
        SwitchRow(
            icon = Icons.Filled.Notifications,
            title = "Notify when a turn finishes",
            description = "A background connection (plus a periodic fallback) so you hear when opencode is done or needs input.",
            checked = checked,
            onCheckedChange = onToggle,
            trailing = { StatusPill(pill.first, pill.second, Modifier.clearAndSetSemantics {}) },
        )
        when {
            message != null -> Banner(
                text = message,
                error = status == NotificationStatus.BLOCKED,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                actionLabel = if (!permissionGranted && !permissionAsked) "Allow" else "Open settings",
                onAction = if (!permissionGranted && !permissionAsked) onAllow else onOpenSettings,
            )
            denied -> Banner(
                text = "Notifications aren't allowed. Allow them in Android settings, then turn this on again.",
                error = true,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                actionLabel = "Open settings",
                onAction = onOpenSettings,
            )
        }
        Text(
            "Alerts cover a finished turn, a question and a permission request. Permission alerts have Allow once / Always / Deny; tapping any alert opens the app.",
            style = OcType.meta(),
            color = c.textSecondary,
            modifier = Modifier.padding(start = 56.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        )
        HorizontalDivider(color = c.borderSoft)
        SettingRow(
            icon = Icons.AutoMirrored.Filled.OpenInNew,
            title = "Android notification settings",
            description = "Channel, sound and app-level permission for opencode.",
            onClick = onOpenSettings,
        )
    }
}

@Composable
private fun HelperCard(
    state: HelperState,
    formatOnSave: Boolean,
    error: String?,
    notice: String?,
    onFormatOnSave: (Boolean) -> Unit,
    onPair: () -> Unit,
    onCancelPairing: () -> Unit,
    onUnpair: () -> Unit,
    onRefresh: () -> Unit,
) {
    val c = OcTheme.colors
    val (title, detail) = when (state) {
        HelperState.Idle -> "No server selected" to "Pick a server first; the helper runs on that Mac."
        HelperState.Checking -> "Looking for the helper…" to "On the same Mac as the opencode server."
        is HelperState.Absent -> "Helper not running" to
            "Nothing answered at ${state.url}. On the Mac: cd helper && npm ci && npm start"
        is HelperState.Unpaired -> "Helper found" to
            "${state.info.hostname} · pair this phone to use TypeScript, format on save, Metro and devices."
        is HelperState.Pairing -> "Pairing…" to "Press Allow on the Mac if it shows the code."
        is HelperState.Connecting -> "Connecting…" to state.info.hostname
        is HelperState.Ready -> "Connected" to "${state.info.hostname} · helper ${state.info.version}"
        is HelperState.Failed -> "Helper not connected" to "${state.message}. Check the Mac and try again."
    }
    val pill = when (state) {
        is HelperState.Ready -> "Live" to c.green
        is HelperState.Unpaired -> "Not paired" to c.orange
        is HelperState.Pairing -> "Pairing" to c.orange
        is HelperState.Connecting -> "Connecting" to c.orange
        HelperState.Checking -> "Checking" to c.textSecondary
        is HelperState.Absent -> "Not running" to c.textSecondary
        is HelperState.Failed -> "Offline" to c.red
        HelperState.Idle -> "No server" to c.textSecondary
    }
    OcCard {
        SettingRow(
            icon = Icons.Filled.Computer,
            title = title,
            description = detail,
            trailing = { StatusPill(pill.first, pill.second) },
        )
        (state as? HelperState.Ready)?.let { ready ->
            val names = mapOf(
                "lsp" to "TypeScript", "format" to "Format on save", "metro" to "Metro",
                "adb" to "Android devices", "search" to "Content search",
                "screen" to "Device screen", "emulator" to "Emulators",
                "ios" to "iOS simulators", "simscreen" to "iOS screen",
            )
            FlowRow(
                Modifier.padding(start = 56.dp, end = 16.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (feature in ready.info.features) {
                    names[feature]?.let { StatusPill(it, c.link, dot = false) }
                }
            }
        }
        error?.let {
            Text(
                it,
                color = c.errorText,
                style = OcType.meta(),
                modifier = Modifier.padding(start = 56.dp, end = 16.dp, top = 2.dp),
            )
        }
        notice?.let {
            Text(
                it,
                color = c.textSecondary,
                style = OcType.meta(),
                modifier = Modifier.padding(start = 56.dp, end = 16.dp, top = 2.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (state) {
                is HelperState.Unpaired -> Button(
                    onClick = onPair,
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Pair") }

                is HelperState.Pairing -> OutlinedButton(
                    onClick = onCancelPairing,
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Cancel pairing") }

                is HelperState.Ready, is HelperState.Connecting -> TextButton(
                    onClick = onUnpair,
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Unpair") }

                is HelperState.Absent, is HelperState.Failed -> Button(
                    onClick = onRefresh,
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Check again") }

                HelperState.Checking -> TextButton(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Looking…") }

                HelperState.Idle -> Unit
            }
        }
        HorizontalDivider(color = c.borderSoft)
        SwitchRow(
            icon = Icons.Filled.Code,
            title = "Format on save",
            description = "Prettier, then ESLint --fix when the project has it (needs the helper).",
            checked = formatOnSave,
            onCheckedChange = onFormatOnSave,
        )
    }
}

@Composable
private fun GoUsageCard(
    apiKey: String,
    keyDraft: String,
    reveal: Boolean,
    state: UsageUiState,
    onKeyDraft: (String) -> Unit,
    onReveal: () -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onRefresh: () -> Unit,
) {
    val c = OcTheme.colors
    val changed = keyDraft.trim() != apiKey
    OcCard {
        SettingRow(
            icon = Icons.Filled.VpnKey,
            title = "API key",
            description = "Used only to read plan usage from opencode.ai. It is not sent to your opencode server.",
            trailing = { if (apiKey.isNotBlank()) StatusPill("Saved", c.green) },
        )
        OutlinedTextField(
            value = keyDraft,
            onValueChange = onKeyDraft,
            label = { Text("OpenCode Go key") },
            placeholder = { Text("sk-…") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                OcIconButton(
                    if (reveal) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (reveal) "Hide API key" else "Show API key",
                    onClick = onReveal,
                )
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (apiKey.isNotBlank()) {
                TextButton(
                    onClick = onClear,
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Clear key", color = c.errorText) }
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onSave,
                enabled = changed && keyDraft.isNotBlank(),
                modifier = Modifier.heightIn(min = OcSize.touch),
            ) { Text("Save") }
        }
        HorizontalDivider(color = c.borderSoft)
        if (apiKey.isBlank()) {
            Text(
                "Add a key to see how much of the rolling, weekly and monthly plan you have used.",
                style = OcType.body(),
                color = c.textSecondary,
                modifier = Modifier.padding(start = 56.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            )
            return@OcCard
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Plan usage", style = MaterialTheme.typography.titleSmall, color = c.textPrimary, modifier = Modifier.weight(1f))
            if (state.loading) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            OcIconButton(Icons.Filled.Refresh, contentDescription = "Refresh usage", onClick = onRefresh, enabled = !state.loading)
        }
        val usage = state.usage
        when {
            state.error != null -> Banner(
                text = state.error,
                error = true,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                actionLabel = "Retry",
                onAction = onRefresh,
            )

            usage == null && state.loading -> Text(
                "Loading plan usage…",
                style = OcType.meta(),
                color = c.textSecondary,
                modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
            )

            usage == null -> Text(
                "No usage data yet. Refresh to try again.",
                style = OcType.meta(),
                color = c.textSecondary,
                modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
            )

            else -> Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                usage?.rolling?.let { UsageBar("Rolling · 5 hours", it) }
                usage?.weekly?.let { UsageBar("Weekly", it) }
                usage?.monthly?.let { UsageBar("Monthly", it) }
            }
        }
        if (usage != null && state.error == null) {
            SettingsLogic.updatedLabel(state.updatedAt)?.let { updated ->
                Text(
                    "Updated $updated",
                    style = OcType.meta(),
                    color = c.textSecondary,
                    modifier = Modifier.padding(start = 56.dp, end = 16.dp, top = 2.dp, bottom = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun UsageBar(label: String, window: UsageWindow) {
    val c = OcTheme.colors
    val percent = SettingsLogic.usagePercent(window)
    val color = when {
        percent >= 90 -> c.red
        percent >= 70 -> c.orange
        else -> c.link
    }
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary, modifier = Modifier.weight(1f))
            SettingsLogic.statusLabel(window.status)?.let { StatusPill(it, if (percent >= 90) c.red else c.orange) }
            Spacer(Modifier.width(OcSpace.sm))
            Text("$percent%", style = MaterialTheme.typography.labelMedium, color = color)
        }
        LinearProgressIndicator(
            progress = { percent / 100f },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
        SettingsLogic.resetLabel(window.resetsAt)?.let {
            Text(it, style = OcType.meta(), color = c.textSecondary, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun AboutCard(
    versionLine: String,
    checking: Boolean,
    message: String?,
    update: UpdateState,
    onCheck: () -> Unit,
) {
    val c = OcTheme.colors
    val detail = when {
        checking -> "Checking GitHub Releases…"
        update is UpdateState.Available -> "v${update.version} is available"
        update is UpdateState.Downloading -> "Downloading v${update.version} (${update.progress}%)"
        update is UpdateState.Ready -> "v${update.version} downloaded — install from the prompt"
        update is UpdateState.Failed -> update.message
        !message.isNullOrBlank() -> message
        else -> "Manual check for a newer GitHub release."
    }
    OcCard {
        SettingRow(
            icon = Icons.Filled.Info,
            title = "opencode mobile",
            description = versionLine,
        )
        HorizontalDivider(color = c.borderSoft)
        SettingRow(
            icon = Icons.Filled.Refresh,
            title = "Check for updates",
            description = detail,
            enabled = !checking,
            onClick = onCheck,
            trailing = {
                if (checking) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
                }
            },
        )
    }
}

@Composable
private fun SecurityCard(
    activeUrl: String?,
    onClearCache: () -> Unit,
) {
    val c = OcTheme.colors
    val transport = SettingsLogic.transport(activeUrl)
    val transportDetail = when {
        transport == null -> "No server selected. Credentials are entered when you add one."
        transport.secure -> "${transport.endpoint} over HTTPS. TLS protects the connection."
        else -> "${transport.endpoint} over plain HTTP. Use Tailscale (or Tailscale Serve) so traffic stays in your tailnet."
    }
    val transportPill: (@Composable () -> Unit)? = if (transport == null) {
        null
    } else {
        { StatusPill(if (transport.secure) "HTTPS" else "HTTP", if (transport.secure) c.green else c.orange) }
    }
    OcCard {
        SettingRow(
            icon = Icons.Filled.Security,
            title = "Transport",
            description = transportDetail,
            trailing = transportPill,
        )
        HorizontalDivider(color = c.borderSoft)
        SettingRow(
            icon = Icons.Filled.VpnKey,
            title = "Stored credentials",
            description = "Server passwords, the OpenCode Go key, the Mac helper token and terminal profile environment values are encrypted with a key held in the Android Keystore. They are never written to logs or notifications. Backups can't decrypt them after a restore, so re-enter the credentials then.",
        )
        HorizontalDivider(color = c.borderSoft)
        SettingRow(
            icon = Icons.Filled.DeleteSweep,
            title = "Saved copies",
            description = "Sessions, messages, diffs and file copies kept for offline use. Queued prompts are deleted too.",
            onClick = onClearCache,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TerminalProfileSheet(
    initial: TerminalProfile,
    isNew: Boolean,
    existingNames: Set<String>,
    onDismiss: () -> Unit,
    onSave: (TerminalProfile) -> Unit,
) {
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var command by remember(initial.id) { mutableStateOf(initial.command.orEmpty()) }
    var args by remember(initial.id) { mutableStateOf(TerminalProfiles.formatArgs(initial.args)) }
    var env by remember(initial.id) { mutableStateOf(TerminalProfiles.formatEnv(initial.env)) }
    var customCwd by remember(initial.id) { mutableStateOf(initial.cwd != null) }
    var cwd by remember(initial.id) { mutableStateOf(initial.cwd.orEmpty()) }
    var loginShell by remember(initial.id) { mutableStateOf(initial.loginShell) }
    var error by remember(initial.id) { mutableStateOf<String?>(null) }

    fun save() {
        val cleanName = name.trim()
        when {
            cleanName.isEmpty() -> {
                error = "Give the profile a name."
                return
            }
            cleanName.lowercase() in existingNames -> {
                error = "Another profile already uses that name."
                return
            }
        }
        if (customCwd && cwd.trim().isEmpty()) {
            error = "Enter an absolute path, or turn off the custom directory."
            return
        }
        val parsedEnv = TerminalProfiles.parseEnv(env).getOrElse {
            error = it.message
            return
        }
        if (customCwd && !TerminalProfiles.isAcceptableCwd(cwd.trim())) {
            error = "Use an absolute path without .."
            return
        }
        onSave(
            TerminalProfiles.sanitize(
                initial.copy(
                    name = cleanName,
                    command = command.ifBlank { null },
                    args = TerminalProfiles.parseArgs(args),
                    cwd = if (customCwd) cwd.trim().ifBlank { null } else null,
                    env = parsedEnv,
                    loginShell = loginShell,
                ),
            ),
        )
    }

    OcSheet(
        title = if (isNew) "New terminal profile" else "Edit profile",
        onDismissRequest = onDismiss,
    ) {
        Column(
            Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OcSpace.sm),
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(OcSpace.sm)) {
                OutlinedButton(
                    onClick = {
                        name = "tmux"
                        command = "tmux"
                        args = "new\n-A\n-s\nopencode"
                        customCwd = false
                    },
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("tmux") }
                OutlinedButton(
                    onClick = {
                        name = "Git status"
                        command = "git"
                        args = "status"
                        customCwd = false
                    },
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Git status") }
                OutlinedButton(
                    onClick = {
                        name = "Project shell"
                        command = ""
                        args = ""
                        customCwd = false
                    },
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Shell") }
            }
            OutlinedTextField(name, { name = it; error = null }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                command,
                { command = it; error = null },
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
            SwitchRow(
                icon = null,
                title = "Login shell (-l)",
                description = "Only for shell commands.",
                checked = loginShell,
                onCheckedChange = { loginShell = it },
            )
            SwitchRow(
                icon = null,
                title = "Custom working directory",
                description = if (customCwd) cwd.ifBlank { "/absolute/path" } else "Use the project folder.",
                checked = customCwd,
                onCheckedChange = { customCwd = it },
            )
            if (customCwd) {
                OutlinedTextField(
                    cwd,
                    { cwd = it; error = null },
                    label = { Text("Absolute path on the Mac") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                env,
                { env = it; error = null },
                label = { Text("Environment — KEY=VALUE per line") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Environment values can contain secrets. They stay on this device and are never logged.",
                style = OcType.meta(),
                color = OcTheme.colors.textSecondary,
            )
            error?.let { Text(it, color = OcTheme.colors.errorText, style = OcType.meta()) }
            Row(
                Modifier.fillMaxWidth().padding(top = OcSpace.sm),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = OcSize.touch)) { Text("Cancel") }
                Spacer(Modifier.width(OcSpace.sm))
                Button(onClick = { save() }, modifier = Modifier.heightIn(min = OcSize.touch)) { Text("Save") }
            }
        }
    }
}

@Composable
private fun SettingRow(
    icon: ImageVector?,
    title: String,
    description: String? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = OcTheme.colors
    val click = if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier
    Row(
        modifier.fillMaxWidth().heightIn(min = OcSize.touch).focusRing().then(click)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(c.accentSoft),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, contentDescription = null, tint = c.link, modifier = Modifier.size(18.dp)) }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                color = if (enabled) c.textPrimary else c.faint,
            )
            if (description != null) {
                Text(
                    description,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = if (enabled) c.textSecondary else c.faint,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        trailing?.let {
            Spacer(Modifier.width(OcSpace.sm))
            it()
        }
    }
}

@Composable
private fun SwitchRow(
    icon: ImageVector?,
    title: String,
    description: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = OcTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = OcSize.touch).focusRing()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(c.accentSoft),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, contentDescription = null, tint = c.link, modifier = Modifier.size(18.dp)) }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                color = if (enabled) c.textPrimary else c.faint,
            )
            if (description != null) {
                Text(
                    description,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = if (enabled) c.textSecondary else c.faint,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        trailing?.let {
            Spacer(Modifier.width(OcSpace.sm))
            it()
        }
        Spacer(Modifier.width(OcSpace.sm))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.clearAndSetSemantics {})
    }
}

@Composable
private fun RadioRow(
    title: String,
    description: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = OcSize.touch).focusRing()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(start = 12.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.clearAndSetSemantics {})
        Spacer(Modifier.width(OcSpace.sm))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = OcTheme.colors.textPrimary)
            Text(description, style = OcType.meta(), color = OcTheme.colors.textSecondary)
        }
    }
}
