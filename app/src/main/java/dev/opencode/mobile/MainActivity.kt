package dev.opencode.mobile

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.opencode.mobile.ui.beads.BeadsScreen
import dev.opencode.mobile.ui.chat.ChatScreen
import dev.opencode.mobile.ui.chat.ReviewPane
import dev.opencode.mobile.ui.common.AppShortcutHost
import dev.opencode.mobile.ui.common.AppTab
import dev.opencode.mobile.ui.common.ConnectionIndicator
import dev.opencode.mobile.ui.common.HorizontalSplit
import dev.opencode.mobile.ui.common.KeyboardShortcutsDialog
import dev.opencode.mobile.ui.common.OfflineBanner
import dev.opencode.mobile.ui.common.OnAppShortcut
import dev.opencode.mobile.ui.common.TabFocus
import dev.opencode.mobile.ui.common.ToastHost
import dev.opencode.mobile.ui.common.isCtrlShortcut
import dev.opencode.mobile.ui.common.rememberPaneState
import dev.opencode.mobile.ui.diff.DiffScreen
import dev.opencode.mobile.ui.diff.GitScreen
import dev.opencode.mobile.ui.editor.CodeScreen
import dev.opencode.mobile.ui.editor.EditorScreen
import dev.opencode.mobile.ui.file.FileViewerScreen
import dev.opencode.mobile.ui.files.FilesScreen
import dev.opencode.mobile.ui.servers.ServersScreen
import dev.opencode.mobile.ui.sessions.SessionsScreen
import dev.opencode.mobile.ui.settings.SettingsScreen
import dev.opencode.mobile.ui.shell.AppOverlays
import dev.opencode.mobile.ui.shell.AppShell
import dev.opencode.mobile.ui.shell.AppSlots
import dev.opencode.mobile.ui.shell.CommandPalette
import dev.opencode.mobile.ui.shell.CommandPaletteModel
import dev.opencode.mobile.ui.shell.DebugLink
import dev.opencode.mobile.ui.shell.DebugRoutes
import dev.opencode.mobile.ui.shell.PaletteAction
import dev.opencode.mobile.ui.shell.PaletteEntry
import dev.opencode.mobile.ui.shell.PromptsHost
import dev.opencode.mobile.ui.shell.ProvideAppSlots
import dev.opencode.mobile.ui.shell.ShareTargetSheet
import dev.opencode.mobile.ui.shell.ShellProvider
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.update.UpdateDialog
import dev.opencode.mobile.ui.terminal.TerminalScreen
import dev.opencode.mobile.ui.theme.Motion
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import dev.opencode.mobile.ui.theme.OpenCodeTheme
import dev.opencode.mobile.ui.theme.ThemeMode
import dev.opencode.mobile.ui.theme.rememberSystemReducedMotion
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** A debug (`oc://`) link waiting for the shell; cleared once navigated so it re-plays once. */
    private var debugLink by mutableStateOf<DebugLink?>(null)

    /** Content from an incoming Android share, waiting for the active server/composer. */
    private var pendingShare by mutableStateOf<SharedPayload?>(null)
    /** A parsed share waiting on the session/New-session picker sheet. */
    private var shareChoice by mutableStateOf<ShareChoice?>(null)
    private var shareSerial = 0

    /**
     * Hardware keys are routed before the view hierarchy: Compose's `onPreviewKeyEvent` only sees
     * them while one of its nodes has focus, and the editor/terminal WebViews own focus while they
     * are being typed in. Screens register their handlers on the shared host (OnAppShortcut).
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (AppShortcutHost.dispatch(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        DebugRoutes.parse(intent.data)?.let { debugLink = it }
        receiveShare(intent)
    }

    private fun receiveShare(intent: Intent?) {
        if (!ShareIntake.accepts(intent)) return
        val source = intent ?: return
        val serial = ++shareSerial
        lifecycleScope.launch {
            val payload = ShareIntake.read(applicationContext, source)
            if (serial != shareSerial) return@launch
            if (payload != null) pendingShare = payload
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only a fresh launch honours the intent: a recreated activity (rotation) replays the same
        // intent, and the nav stack is restored, so the link must not navigate again.
        if (savedInstanceState == null) {
            debugLink = DebugRoutes.parse(intent?.data)
            receiveShare(intent)
        }
        setContent {
            val app = application as OpenCodeApp
            val appVm: AppViewModel = viewModel(
                factory = viewModelFactory { initializer { AppViewModel(app) } },
            )
            val themeMode by appVm.themeMode.collectAsState()
            val reducedMotion = rememberSystemReducedMotion()
            OpenCodeTheme(mode = themeMode, reducedMotion = reducedMotion) {
                // The window background shows through for any frame the app doesn't fully paint (e.g. while
                // the editor/terminal WebViews attach when opening Code). The XML theme can only hold one
                // colour (dark), so keep it in step with the theme in use, or light mode flashes black.
                val windowBg = OcTheme.colors.bg
                androidx.compose.runtime.SideEffect {
                    window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(windowBg.toArgb()))
                }
                val active by appVm.activeServer.collectAsState()
                val navController = rememberNavController()
                val navigationShortcuts by app.serverStore.appShortcuts.collectAsState(initial = true)
                val codeChatDock by app.serverStore.codeChatDock.collectAsState(initial = false)
                var showShortcuts by rememberSaveable { mutableStateOf(false) }

                val update by appVm.update.collectAsState()
                val connection by appVm.connection.collectAsState()
                val prompts by appVm.prompts.collectAsState()
                LaunchedEffect(Unit) { appVm.checkForUpdate() }
                // No sticky "dismissed" flag: a manual check in Settings must be able to re-open the
                // prompt. Skipping from the launch check is remembered in DataStore instead.
                LaunchedEffect(active?.id, appVm) { appVm.refreshPrompts() }
                LifecycleEventEffect(Lifecycle.Event.ON_START) { appVm.setForeground(true) }
                LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
                    // Rotation recreates the activity; only a real background counts.
                    if (!isChangingConfigurations) appVm.setForeground(false)
                }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { appVm.refreshPrompts() }

                // ---- app-level slots: the shell owns the surfaces, feature workstreams own their content.
                // (update prompt, permission/question sheets, connection chip, offline banner, toasts)
                val slots = remember(appVm, update, prompts, connection) {
                    AppSlots(
                        connection = {
                            ConnectionIndicator(connection, onRecheck = { appVm.refreshConnection() })
                        },
                        offline = {
                            OfflineBanner(connection, onRetry = { appVm.refreshConnection() })
                        },
                        update = {
                            UpdateDialog(
                                state = update,
                                onDownload = { version -> appVm.downloadUpdate(version) },
                                onInstall = { file -> appVm.installUpdate(file) },
                                onDismiss = { appVm.dismissUpdate((update as? dev.opencode.mobile.update.UpdateState.Available)?.version) },
                                onRetry = { version -> appVm.downloadUpdate(version) },
                            )
                        },
                        prompts = {
                            PromptsHost(
                                permissions = prompts.permissions,
                                questions = prompts.questions,
                                onRespondPermission = { request, response -> appVm.respondPermission(request, response) },
                                onAnswerQuestion = { request, answers -> appVm.answerQuestion(request, answers) },
                                onRejectQuestion = { request -> appVm.rejectQuestion(request) },
                            )
                        },
                    )
                }

                LaunchedEffect(active?.id) {
                    val destination = if (active == null) Routes.SERVERS else Routes.sessions(active!!.id)
                    navController.navigate(destination) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                }

                // Debug `oc://` links navigate after the active server is known, then clear the
                // pending link so rotation/recomposition cannot replay it. Declared after the root
                // navigation effect so the deep link is what the user lands on.
                LaunchedEffect(debugLink, active?.id) {
                    val link = debugLink ?: return@LaunchedEffect
                    val current = active ?: return@LaunchedEffect
                    debugLink = null
                    val serverId = DebugRoutes.serverFor(link, current.id, appVm.servers.value.map { it.id })
                        ?: return@LaunchedEffect
                    val destination = DebugRoutes.destination(link, serverId)
                    if (destination == null) {
                        android.util.Log.w("DebugRoutes", "Ignoring $link: missing arguments")
                        return@LaunchedEffect
                    }
                    link.dir?.let { appVm.setDirectory(it) }
                    navController.navigate(destination) { launchSingleTop = true }
                }

                GlobalKeyboardShortcuts(
                    navController = navController,
                    serverId = active?.id,
                    enabled = navigationShortcuts,
                    onShowHelp = { showShortcuts = true },
                )

                // The shell measures the real window content (and its LocalConfiguration override in
                // tests) so split-screen resizes pick the right rail/pane layout immediately.
                ShellProvider(Modifier.fillMaxSize()) { shell ->
                    val wide = shell.wide
                    var selectedSession by remember { mutableStateOf<String?>(null) }
                    var selectedFile by remember { mutableStateOf<String?>(null) }
                    var selectedLine by remember { mutableStateOf<Int?>(null) }
                    var reviewOpen by remember { mutableStateOf(false) }
                    var reviewMessageId by remember { mutableStateOf<String?>(null) }
                    // The Code dock's chat. MainActivity owns it so "Ask agent" and the dock agree;
                    // the request counter asks CodeScreen to open it without navigating.
                    var codeChatSession by remember { mutableStateOf<String?>(null) }
                    var codeChatRequest by remember { mutableIntStateOf(0) }
                    LaunchedEffect(active?.id) {
                        selectedSession = null
                        selectedFile = null
                        reviewOpen = false
                        reviewMessageId = null
                        codeChatSession = null
                        codeChatRequest = 0
                    }

                    // "Ask agent" from the editor / terminal / diff / logcat: put the prompt in the chat
                    // composer (never send it), reusing the last chat for this project or creating one.
                    val scope = rememberCoroutineScope()

                    // One navigation rule for every chat opener (palette, ask agent, new session):
                    // wide shows the chat beside the list, phones push it.
                    fun openChat(serverId: String, sessionId: String) {
                        if (wide) {
                            selectedSession = sessionId
                            if (navController.currentDestination?.route?.startsWith("sessions/") != true) {
                                navigateTab(navController, serverId, AppTab.SESSIONS)
                            }
                        } else {
                            navController.navigate(Routes.chat(serverId, sessionId)) { launchSingleTop = true }
                        }
                    }

                    fun deliverPrompt(
                        serverId: String,
                        sessionId: String?,
                        text: String,
                        attachments: List<SharedAttachment>,
                        notice: String?,
                    ) {
                        appVm.setDraft(serverId, text, attachments, sessionId)
                        notice?.let { slots.toaster.show(it) }
                        if (sessionId == null) return
                        // Wide + Code: prefill the docked chat in place. No navigation, no focus
                        // change, nothing sent; the editor keeps its caret and IME.
                        if (wide && codeChatDock && currentTab(navController) == AppTab.CODE) {
                            codeChatSession = sessionId
                            codeChatRequest++
                        } else {
                            openChat(serverId, sessionId)
                        }
                    }

                    fun promptAgent(
                        serverId: String,
                        text: String,
                        attachments: List<SharedAttachment> = emptyList(),
                        notice: String? = null,
                    ) {
                        val dir = appVm.currentDirectory.value
                        val lastChat = appVm.lastChat.value?.takeIf { it.serverId == serverId && it.directory == dir }
                        if (wide && codeChatDock && currentTab(navController) == AppTab.CODE) {
                            if (lastChat != null) {
                                deliverPrompt(serverId, lastChat.sessionId, text, attachments, notice)
                            } else scope.launch {
                                val created = appVm.createSession(serverId, dir)
                                if (created != null) {
                                    deliverPrompt(serverId, created, text, attachments, notice)
                                } else {
                                    slots.toaster.show("Couldn't start a chat")
                                }
                            }
                        } else if (lastChat != null) {
                            deliverPrompt(serverId, lastChat.sessionId, text, attachments, notice)
                        } else scope.launch {
                            val created = appVm.createSession(serverId, dir)
                            if (created != null) {
                                deliverPrompt(serverId, created, text, attachments, notice)
                            } else {
                                if (text.isNotBlank() || attachments.isNotEmpty()) {
                                    deliverPrompt(serverId, null, text, attachments, notice)
                                }
                                if (wide) navigateTab(navController, serverId, AppTab.SESSIONS)
                                else navController.navigate(Routes.sessions(serverId))
                            }
                        }
                    }

                    val askAgent: (String, String) -> Unit = { serverId, text ->
                        promptAgent(serverId, text)
                    }

                    LaunchedEffect(pendingShare, active?.id) {
                        val share = pendingShare ?: return@LaunchedEffect
                        if (share.text.isBlank() && share.attachments.isEmpty()) {
                            pendingShare = null
                            share.notice?.let { slots.toaster.show(it) }
                            return@LaunchedEffect
                        }
                        val current = active ?: return@LaunchedEffect
                        pendingShare = null
                        shareChoice = ShareChoice(current, appVm.currentDirectory.value, share)
                    }

                    val backEntry by navController.currentBackStackEntryAsState()
                    val railTab = if (wide) {
                        RouteContract.tabFor(
                            route = backEntry?.destination?.route,
                            settingsAsTab = backEntry?.arguments?.getBoolean("tab") == true,
                        )
                    } else {
                        null
                    }
                    val railServer = backEntry?.arguments?.getString("serverId")

                    // The palette is activity-global: the shortcut route sees hardware keys even while
                    // the editor/terminal WebViews own focus. It only exists while open, so nothing
                    // fetches sessions or files (and nothing takes focus) until then.
                    var showPalette by remember { mutableStateOf(false) }
                    val paletteRecents = remember { mutableStateListOf<String>() }
                    val systemDark = isSystemInDarkTheme()
                    val paletteSessionId = selectedSession
                        ?: backEntry?.arguments?.getString("sessionId")?.takeIf { it.isNotBlank() }
                    val clipboard = LocalClipboardManager.current
                    OnAppShortcut(priority = 400) { event ->
                        if (showPalette) return@OnAppShortcut false
                        if (event.action != android.view.KeyEvent.ACTION_DOWN || event.repeatCount > 0) {
                            return@OnAppShortcut false
                        }
                        val chord = (event.isCtrlPressed || event.isMetaPressed) && !event.isAltPressed
                        if (!chord) return@OnAppShortcut false
                        when {
                            event.keyCode == android.view.KeyEvent.KEYCODE_K -> {
                                showPalette = true
                                true
                            }
                            event.keyCode == android.view.KeyEvent.KEYCODE_P && event.isShiftPressed -> {
                                showPalette = true
                                true
                            }
                            else -> false
                        }
                    }

                    val runPaletteAction: (PaletteAction) -> Unit = execute@ { action ->
                        val serverId = active?.id
                        when (action) {
                            is PaletteAction.SwitchTab -> {
                                serverId ?: return@execute
                                navigateTab(navController, serverId, action.tab)
                            }
                            is PaletteAction.OpenSettings -> {
                                if (serverId != null) navigateTab(navController, serverId, AppTab.SETTINGS)
                                else navController.navigate(Routes.settings())
                                action.section?.let { slots.toaster.show("Settings → $it") }
                            }
                            PaletteAction.NewSession -> {
                                serverId ?: return@execute
                                scope.launch {
                                    val created = appVm.createSession(serverId, appVm.currentDirectory.value)
                                    if (created != null) openChat(serverId, created)
                                    else slots.toaster.show("Couldn't create a session")
                                }
                            }
                            PaletteAction.Refresh -> {
                                appVm.refreshConnection()
                                appVm.refreshPrompts()
                                slots.toaster.show("Re-checking the server…")
                            }
                            PaletteAction.ToggleTheme -> {
                                val dark = when (themeMode) {
                                    ThemeMode.DARK -> true
                                    ThemeMode.LIGHT -> false
                                    ThemeMode.SYSTEM -> systemDark
                                }
                                appVm.setThemeMode(if (dark) ThemeMode.LIGHT else ThemeMode.DARK)
                                slots.toaster.show(if (dark) "Light theme" else "Dark theme")
                            }
                            is PaletteAction.OpenSession -> openChat(
                                serverId ?: return@execute,
                                action.sessionId,
                            )
                            is PaletteAction.OpenFile -> {
                                serverId ?: return@execute
                                navController.navigate(Routes.editor(serverId, action.path)) { launchSingleTop = true }
                            }
                            is PaletteAction.CopySessionId -> {
                                clipboard.setText(AnnotatedString(action.sessionId))
                                slots.toaster.show("Session ID copied")
                            }
                        }
                    }

                    // Reduced motion collapses every shell transition to zero duration.
                    val fastFade = tween<Float>(Motion.duration(Motion.FAST, reducedMotion))
                    val mediumFade = tween<Float>(Motion.duration(Motion.MEDIUM, reducedMotion), easing = FastOutSlowInEasing)
                    val fastSlide = tween<androidx.compose.ui.unit.IntOffset>(Motion.duration(Motion.FAST, reducedMotion))
                    val mediumSlide = tween<androidx.compose.ui.unit.IntOffset>(Motion.duration(Motion.MEDIUM, reducedMotion), easing = FastOutSlowInEasing)

                    ProvideAppSlots(slots) {
                        // Debug builds expose Compose test tags as accessibility resource-ids, so
                        // `uiautomator dump` / Appium can address the `oc.*` flow controls.
                        val debugSemantics = if (BuildConfig.DEBUG) {
                            Modifier.semantics { testTagsAsResourceId = true }
                        } else {
                            Modifier
                        }
                        Box(Modifier.fillMaxSize().background(OcTheme.colors.bg).then(debugSemantics)) {
                            AppShell(
                                info = shell,
                                railTab = railTab,
                                onSelectTab = { tab -> railServer?.let { navigateTab(navController, it, tab) } },
                            ) {
                                NavHost(
                                    modifier = Modifier.fillMaxSize(),
                                    navController = navController,
                                    startDestination = Routes.SERVERS,
                                    enterTransition = {
                                        if (Routes.isTab(initialState.destination.route) && Routes.isTab(targetState.destination.route))
                                            androidx.compose.animation.fadeIn(fastFade)
                                        else slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left, animationSpec = mediumSlide)
                                    },
                                    exitTransition = {
                                        if (Routes.isTab(initialState.destination.route) && Routes.isTab(targetState.destination.route))
                                            androidx.compose.animation.fadeOut(fastFade)
                                        else slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Left, animationSpec = mediumSlide)
                                    },
                                    popEnterTransition = {
                                        if (Routes.isTab(initialState.destination.route) && Routes.isTab(targetState.destination.route))
                                            androidx.compose.animation.fadeIn(fastFade)
                                        else slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Right, animationSpec = mediumSlide)
                                    },
                                    popExitTransition = {
                                        if (Routes.isTab(initialState.destination.route) && Routes.isTab(targetState.destination.route))
                                            androidx.compose.animation.fadeOut(fastFade)
                                        else slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Right, animationSpec = mediumSlide)
                                    },
                                ) {
                                    composable(Routes.SERVERS) {
                                        ServersScreen(
                                            appVm = appVm,
                                            onOpen = { id -> navController.navigate(Routes.sessions(id)) },
                                            onSettings = { navController.navigate(Routes.settings()) },
                                        )
                                    }
                                    composable(
                                        route = Routes.SETTINGS,
                                        arguments = listOf(
                                            androidx.navigation.navArgument("serverId") { type = androidx.navigation.NavType.StringType; defaultValue = "" },
                                            androidx.navigation.navArgument("tab") { type = androidx.navigation.NavType.BoolType; defaultValue = false },
                                        ),
                                    ) { entry ->
                                        val serverId = entry.arguments?.getString("serverId").orEmpty()
                                        val asTab = entry.arguments?.getBoolean("tab") == true
                                        SettingsScreen(
                                            appVm = appVm,
                                            onBack = { navController.popBackStack() },
                                            onTab = if (!asTab) null else { tab -> navigateTab(navController, serverId, tab) },
                                        )
                                    }
                                    composable(
                                        route = Routes.TERMINAL,
                                        arguments = listOf(androidx.navigation.navArgument("serverId") { type = androidx.navigation.NavType.StringType }),
                                    ) { entry ->
                                        val serverId = entry.arguments?.getString("serverId") ?: return@composable
                                        TerminalScreen(
                                            appVm = appVm,
                                            serverId = serverId,
                                            onBack = { navController.popBackStack() },
                                            onTab = { tab -> navigateTab(navController, serverId, tab) },
                                            onAskAgent = { text -> askAgent(serverId, text) },
                                        )
                                    }
                                    composable(
                                        route = Routes.BEADS,
                                        arguments = listOf(androidx.navigation.navArgument("serverId") { type = androidx.navigation.NavType.StringType }),
                                    ) { entry ->
                                        val serverId = entry.arguments?.getString("serverId") ?: return@composable
                                        BeadsScreen(
                                            appVm = appVm,
                                            serverId = serverId,
                                            onTab = { tab -> navigateTab(navController, serverId, tab) },
                                        )
                                    }
                                    composable(
                                        route = Routes.SESSIONS,
                                        arguments = listOf(androidx.navigation.navArgument("serverId") { type = androidx.navigation.NavType.StringType }),
                                    ) { entry ->
                                        val serverId = entry.arguments?.getString("serverId") ?: return@composable
                                        val sessionsPane: @Composable () -> Unit = {
                                            SessionsScreen(
                                                appVm = appVm,
                                                serverId = serverId,
                                                onChat = { sessionId ->
                                                    if (wide) selectedSession = sessionId
                                                    else navController.navigate(Routes.chat(serverId, sessionId))
                                                },
                                                onFiles = { navigateTab(navController, serverId, AppTab.CODE) },
                                                onBeads = { navigateTab(navController, serverId, AppTab.BEADS) },
                                                onSettings = { navigateTab(navController, serverId, AppTab.SETTINGS) },
                                                onTerminal = { navigateTab(navController, serverId, AppTab.TERMINAL) },
                                                onDiff = { sessionId -> navController.navigate(Routes.diff(serverId, sessionId)) },
                                                onBack = { appVm.clearActive(); navController.navigate(Routes.SERVERS) { popUpTo(0) { inclusive = true } } },
                                                selectedId = if (wide) selectedSession else null,
                                            )
                                        }
                                        if (wide) {
                                            // Session list │ chat, and while reviewing: chat │ diff/file. Opening the
                                            // review pane hides the list (its prior visibility is restored on close),
                                            // so chat and review each keep ≥ 360 dp.
                                            val listPane = rememberPaneState(
                                                key = "sessions.list",
                                                default = shell.listPaneDefault,
                                                min = 260.dp,
                                                max = 640.dp,
                                            )
                                            val reviewPane = rememberPaneState("chat.review", default = 440.dp, min = 360.dp, max = 760.dp)
                                            var listWasVisible by remember { mutableStateOf(true) }
                                            fun openReview(messageId: String?) {
                                                reviewMessageId = messageId
                                                if (!reviewOpen) {
                                                    listWasVisible = listPane.visible
                                                    listPane.show(false)
                                                }
                                                reviewPane.show(true)
                                                reviewOpen = true
                                            }
                                            fun closeReview() {
                                                reviewOpen = false
                                                listPane.show(listWasVisible)
                                            }
                                            HorizontalSplit(
                                                state = listPane,
                                                modifier = Modifier.fillMaxSize().background(OcTheme.colors.bg),
                                                restMin = 360.dp,
                                                paneLabel = "session list",
                                                sized = sessionsPane,
                                            ) {
                                                val sessionId = selectedSession
                                                if (sessionId == null) {
                                                    EmptyPane("Pick a session to open it here")
                                                } else {
                                                    val chat: @Composable () -> Unit = {
                                                        ChatScreen(
                                                            appVm = appVm,
                                                            serverId = serverId,
                                                            sessionId = sessionId,
                                                            onBack = { selectedSession = null; if (reviewOpen) closeReview() },
                                                            onDiff = { openReview(null) },
                                                            onMessageDiff = { messageId -> openReview(messageId) },
                                                            onOpenFile = { path -> navController.navigate(Routes.editor(serverId, path)) },
                                                            onOpenSession = { selectedSession = it },
                                                            onSessionGone = { selectedSession = null; if (reviewOpen) closeReview() },
                                                            onToggleReview = { if (reviewOpen) closeReview() else openReview(null) },
                                                            reviewOpen = reviewOpen,
                                                            // Same activity-scoped chat as the Code dock.
                                                            sharedChatViewModel = true,
                                                        )
                                                    }
                                                    if (reviewOpen) {
                                                        HorizontalSplit(
                                                            state = reviewPane,
                                                            modifier = Modifier.fillMaxSize(),
                                                            sizedAtEnd = true,
                                                            restMin = 360.dp,
                                                            paneLabel = "review pane",
                                                            sized = {
                                                                ReviewPane(
                                                                    appVm = appVm,
                                                                    serverId = serverId,
                                                                    sessionId = sessionId,
                                                                    messageId = reviewMessageId,
                                                                    onClose = { closeReview() },
                                                                    onEditFile = { path -> navController.navigate(Routes.editor(serverId, path)) },
                                                                    onAskAgent = { text -> askAgent(serverId, text) },
                                                                )
                                                            },
                                                            rest = chat,
                                                        )
                                                    } else {
                                                        chat()
                                                    }
                                                }
                                            }
                                        } else {
                                            sessionsPane()
                                        }
                                    }
                                    composable(
                                        route = Routes.CHAT,
                                        arguments = listOf(
                                            androidx.navigation.navArgument("serverId") { type = androidx.navigation.NavType.StringType },
                                            androidx.navigation.navArgument("sessionId") { type = androidx.navigation.NavType.StringType },
                                        ),
                                    ) { entry ->
                                        val serverId = entry.arguments?.getString("serverId") ?: return@composable
                                        val sessionId = entry.arguments?.getString("sessionId") ?: return@composable
                                        ChatScreen(
                                            appVm = appVm,
                                            serverId = serverId,
                                            sessionId = sessionId,
                                            onBack = { navController.popBackStack() },
                                            onDiff = { navController.navigate(Routes.diff(serverId, sessionId)) },
                                            onMessageDiff = { messageId -> navController.navigate(Routes.diff(serverId, sessionId, messageId)) },
                                            onOpenFile = { path -> navController.navigate(Routes.editor(serverId, path)) },
                                            onSessionGone = { navController.popBackStack() },
                                            onOpenSession = { newSessionId ->
                                                navController.navigate(Routes.chat(serverId, newSessionId)) {
                                                    popUpTo(Routes.chat(serverId, sessionId)) { inclusive = true }
                                                    launchSingleTop = true
                                                }
                                            },
                                        )
                                    }
                                    composable(
                                        route = Routes.FILES,
                                        arguments = listOf(
                                            androidx.navigation.navArgument("serverId") { type = androidx.navigation.NavType.StringType },
                                            androidx.navigation.navArgument("dir") {
                                                type = androidx.navigation.NavType.StringType
                                                defaultValue = ""
                                            },
                                        ),
                                    ) { entry ->
                                        val serverId = entry.arguments?.getString("serverId") ?: return@composable
                                        val dir = entry.arguments?.getString("dir") ?: ""
                                        val filesPane: @Composable () -> Unit = {
                                            FilesScreen(
                                                appVm = appVm,
                                                serverId = serverId,
                                                dir = dir,
                                                onOpenDir = { d -> navController.navigate(Routes.files(serverId, d)) },
                                                onOpenFile = { path, line ->
                                                    if (wide) {
                                                        selectedFile = path
                                                        selectedLine = line
                                                    } else {
                                                        navController.navigate(Routes.file(serverId, path, line))
                                                    }
                                                },
                                                onEditFile = { path -> navController.navigate(Routes.editor(serverId, path)) },
                                                onBack = { navController.popBackStack() },
                                            )
                                        }
                                        if (wide) {
                                            WideTwoPane(
                                                key = "files.list",
                                                listLabel = "file list",
                                                list = filesPane,
                                                detail = {
                                                    val path = selectedFile
                                                    if (path == null) EmptyPane("Pick a file to preview it here")
                                                    else FileViewerScreen(
                                                        appVm = appVm,
                                                        serverId = serverId,
                                                        path = path,
                                                        line = selectedLine,
                                                        onBack = { selectedFile = null },
                                                        onViewChanges = { p -> navController.navigate(Routes.git(serverId, p)) },
                                                    )
                                                },
                                            )
                                        } else {
                                            filesPane()
                                        }
                                    }
                                    composable(
                                        route = Routes.FILE,
                                        arguments = listOf(
                                            androidx.navigation.navArgument("serverId") { type = androidx.navigation.NavType.StringType },
                                            androidx.navigation.navArgument("path") {
                                                type = androidx.navigation.NavType.StringType
                                                defaultValue = ""
                                            },
                                            androidx.navigation.navArgument("line") {
                                                type = androidx.navigation.NavType.IntType
                                                defaultValue = -1
                                            },
                                        ),
                                    ) { entry ->
                                        val serverId = entry.arguments?.getString("serverId") ?: return@composable
                                        val path = entry.arguments?.getString("path") ?: ""
                                        val line = entry.arguments?.getInt("line")?.takeIf { it > 0 }
                                        FileViewerScreen(
                                            appVm = appVm,
                                            serverId = serverId,
                                            path = path,
                                            line = line,
                                            onBack = { navController.popBackStack() },
                                            onViewChanges = { p -> navController.navigate(Routes.git(serverId, p)) },
                                        )
                                    }
                                    composable(
                                        route = Routes.CODE,
                                        arguments = listOf(androidx.navigation.navArgument("serverId") { type = androidx.navigation.NavType.StringType }),
                                    ) { entry ->
                                        val serverId = entry.arguments?.getString("serverId") ?: return@composable
                                        CodeScreen(
                                            appVm = appVm,
                                            serverId = serverId,
                                            onOpenFile = { path, line -> navController.navigate(Routes.editor(serverId, path, line)) },
                                            onViewReadOnly = { path -> navController.navigate(Routes.file(serverId, path)) },
                                            onTab = { tab -> navigateTab(navController, serverId, tab) },
                                            onAskAgent = { text -> askAgent(serverId, text) },
                                            chatSessionId = codeChatSession,
                                            chatRequest = codeChatRequest,
                                            onChatSession = { codeChatSession = it },
                                            onOpenChat = { chatId -> openChat(serverId, chatId) },
                                            onChatDiff = { chatId, messageId ->
                                                navController.navigate(Routes.diff(serverId, chatId, messageId)) { launchSingleTop = true }
                                            },
                                        )
                                    }
                                    composable(
                                        route = Routes.EDITOR,
                                        arguments = listOf(
                                            androidx.navigation.navArgument("serverId") { type = androidx.navigation.NavType.StringType },
                                            androidx.navigation.navArgument("path") {
                                                type = androidx.navigation.NavType.StringType
                                                defaultValue = ""
                                            },
                                            androidx.navigation.navArgument("line") {
                                                type = androidx.navigation.NavType.IntType
                                                defaultValue = -1
                                            },
                                        ),
                                    ) { entry ->
                                        val serverId = entry.arguments?.getString("serverId") ?: return@composable
                                        val path = entry.arguments?.getString("path")?.ifBlank { null }
                                        val line = entry.arguments?.getInt("line")?.takeIf { it > 0 }
                                        if (wide) {
                                            // Tablets / landscape: file links land in the IDE layout, opened in place.
                                            CodeScreen(
                                                appVm = appVm,
                                                serverId = serverId,
                                                onOpenFile = { _, _ -> },
                                                onViewReadOnly = { p -> navController.navigate(Routes.file(serverId, p)) },
                                                onTab = { tab -> navigateTab(navController, serverId, tab) },
                                                openPath = path,
                                                openLine = line,
                                                onAskAgent = { text -> askAgent(serverId, text) },
                                                chatSessionId = codeChatSession,
                                                chatRequest = codeChatRequest,
                                                onChatSession = { codeChatSession = it },
                                                onOpenChat = { chatId -> openChat(serverId, chatId) },
                                                onChatDiff = { chatId, messageId ->
                                                    navController.navigate(Routes.diff(serverId, chatId, messageId)) { launchSingleTop = true }
                                                },
                                            )
                                        } else {
                                            EditorScreen(
                                                appVm = appVm,
                                                serverId = serverId,
                                                path = path,
                                                line = line,
                                                onBack = { navController.popBackStack() },
                                                onViewReadOnly = { p -> navController.navigate(Routes.file(serverId, p)) },
                                                onAskAgent = { text -> askAgent(serverId, text) },
                                            )
                                        }
                                    }
                                    composable(
                                        route = Routes.DIFF,
                                        arguments = listOf(
                                            androidx.navigation.navArgument("serverId") { type = androidx.navigation.NavType.StringType },
                                            androidx.navigation.navArgument("sessionId") { type = androidx.navigation.NavType.StringType },
                                            androidx.navigation.navArgument("messageID") {
                                                type = androidx.navigation.NavType.StringType
                                                defaultValue = ""
                                            },
                                        ),
                                    ) { entry ->
                                        val serverId = entry.arguments?.getString("serverId") ?: return@composable
                                        val sessionId = entry.arguments?.getString("sessionId") ?: return@composable
                                        val messageID = entry.arguments?.getString("messageID")?.ifBlank { null }
                                        DiffScreen(
                                            appVm = appVm,
                                            serverId = serverId,
                                            sessionId = sessionId,
                                            messageId = messageID,
                                            onBack = { navController.popBackStack() },
                                            onOpenFile = { path, line -> navController.navigate(Routes.editor(serverId, path, line)) },
                                            onAskAgent = { text -> askAgent(serverId, text) },
                                        )
                                    }
                                    composable(
                                        route = Routes.GIT,
                                        arguments = listOf(
                                            androidx.navigation.navArgument("serverId") { type = androidx.navigation.NavType.StringType },
                                            androidx.navigation.navArgument("path") {
                                                type = androidx.navigation.NavType.StringType
                                                defaultValue = ""
                                            },
                                        ),
                                    ) { entry ->
                                        val serverId = entry.arguments?.getString("serverId") ?: return@composable
                                        val path = entry.arguments?.getString("path")?.ifBlank { null }
                                        GitScreen(
                                            appVm = appVm,
                                            serverId = serverId,
                                            onBack = { navController.popBackStack() },
                                            initialPath = path,
                                            onOpenFile = { p, line -> navController.navigate(Routes.editor(serverId, p, line)) },
                                            onAskAgent = { text -> askAgent(serverId, text) },
                                        )
                                    }
                                }
                            }

                            ToastHost(
                                toaster = slots.toaster,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(bottom = 84.dp, start = 16.dp, end = 16.dp),
                            )
                        }
                        AppOverlays(slots)
                        if (showShortcuts) {
                            KeyboardShortcutsDialog(onDismiss = { showShortcuts = false })
                        }
                        if (showPalette) {
                            CommandPalette(
                                appVm = appVm,
                                server = active,
                                directory = appVm.currentDirectory.value,
                                currentSessionId = paletteSessionId,
                                recents = paletteRecents.toList(),
                                onDismiss = { showPalette = false },
                                onPick = { entry: PaletteEntry ->
                                    showPalette = false
                                    if (entry.recentable) {
                                        paletteRecents.remove(entry.id)
                                        paletteRecents.add(0, entry.id)
                                        while (paletteRecents.size > CommandPaletteModel.MAX_RECENTS) {
                                            paletteRecents.removeAt(paletteRecents.lastIndex)
                                        }
                                    }
                                    runPaletteAction(entry.action)
                                },
                            )
                        }
                        shareChoice?.let { choice ->
                            ShareTargetSheet(
                                appVm = appVm,
                                server = choice.server,
                                directory = choice.directory,
                                payload = choice.payload,
                                onDismiss = { shareChoice = null },
                                onPick = { sessionId ->
                                    shareChoice = null
                                    if (sessionId != null) {
                                        deliverPrompt(
                                            choice.server.id,
                                            sessionId,
                                            choice.payload.text,
                                            choice.payload.attachments,
                                            choice.payload.notice,
                                        )
                                    } else scope.launch {
                                        val created = appVm.createSession(choice.server.id, choice.directory)
                                        if (created != null) {
                                            deliverPrompt(
                                                choice.server.id,
                                                created,
                                                choice.payload.text,
                                                choice.payload.attachments,
                                                choice.payload.notice,
                                            )
                                        } else {
                                            if (choice.payload.text.isNotBlank() || choice.payload.attachments.isNotEmpty()) {
                                                deliverPrompt(
                                                    choice.server.id,
                                                    null,
                                                    choice.payload.text,
                                                    choice.payload.attachments,
                                                    choice.payload.notice,
                                                )
                                            } else {
                                                choice.payload.notice?.let { slots.toaster.show(it) }
                                            }
                                            slots.toaster.show("Couldn't start a chat")
                                            if (wide) navigateTab(navController, choice.server.id, AppTab.SESSIONS)
                                            else navController.navigate(Routes.sessions(choice.server.id))
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class ShareChoice(
    val server: ServerConfig,
    val directory: String?,
    val payload: SharedPayload,
)

@Composable
private fun GlobalKeyboardShortcuts(
    navController: androidx.navigation.NavHostController,
    serverId: String?,
    enabled: Boolean,
    onShowHelp: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    fun go(tab: AppTab) {
        val restoreTabFocus = TabFocus.wasOnTabs()
        if (restoreTabFocus) focusManager.clearFocus(force = true)
        navigateTab(navController, serverId ?: return, tab)
        if (restoreTabFocus) scope.launch {
            // Let the target destination's rail/bottom bar compose and register its requester.
            withFrameNanos { }
            withFrameNanos { }
            TabFocus.focus(tab)
        }
    }
    OnAppShortcut(priority = -100) { event ->
        if (event.action != android.view.KeyEvent.ACTION_DOWN) return@OnAppShortcut false
        if (event.isCtrlShortcut() && event.isShiftPressed &&
            event.keyCode == android.view.KeyEvent.KEYCODE_SLASH
        ) {
            onShowHelp()
            return@OnAppShortcut true
        }
        // F1 goes to the terminal's shell (htop, mc) — including the terminal embedded in Code.
        // The Settings row or Ctrl+Shift+/ opens help from those tabs.
        val tab = currentTab(navController)
        if (event.keyCode == android.view.KeyEvent.KEYCODE_F1 &&
            tab != AppTab.CODE && tab != AppTab.TERMINAL
        ) {
            onShowHelp()
            return@OnAppShortcut true
        }
        if (!enabled || serverId == null || !event.isCtrlShortcut()) return@OnAppShortcut false
        when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_1 -> { go(AppTab.CODE); true }
            android.view.KeyEvent.KEYCODE_2 -> { go(AppTab.SESSIONS); true }
            android.view.KeyEvent.KEYCODE_3 -> { go(AppTab.BEADS); true }
            android.view.KeyEvent.KEYCODE_4 -> { go(AppTab.TERMINAL); true }
            android.view.KeyEvent.KEYCODE_5 -> { go(AppTab.SETTINGS); true }
            android.view.KeyEvent.KEYCODE_TAB -> {
                val tabs = AppTab.entries
                val current = currentTab(navController) ?: AppTab.SESSIONS
                val step = if (event.isShiftPressed) -1 else 1
                go(tabs[(current.ordinal + step + tabs.size) % tabs.size])
                true
            }
            else -> false
        }
    }
}

private fun currentTab(navController: androidx.navigation.NavHostController): AppTab? {
    val entry = navController.currentBackStackEntry ?: return null
    return RouteContract.tabFor(
        route = entry.destination.route,
        settingsAsTab = entry.arguments?.getBoolean("tab") == true,
    )
}

private fun navigateTab(
    navController: androidx.navigation.NavHostController,
    serverId: String,
    tab: AppTab,
) {
    // Tabs, not a stack: Sessions is the root; switching to another tab replaces whatever tab was on
    // top of it (back from any tab returns to Sessions, then leaves), keeping each tab's state.
    if (tab == AppTab.SESSIONS) {
        if (!navController.popBackStack(Routes.SESSIONS, inclusive = false)) navController.navigate(Routes.sessions(serverId))
        return
    }
    navController.navigate(RouteContract.tabRoute(tab, serverId)) {
        popUpTo(Routes.SESSIONS) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun WideTwoPane(
    key: String,
    listLabel: String,
    list: @Composable () -> Unit,
    detail: @Composable () -> Unit,
) {
    // The list keeps a list's width (300-420 dp by default); the detail (chat, file) gets the rest. The
    // divider drags (and hides the list when dragged closed); the size is remembered per orientation.
    val shell = dev.opencode.mobile.ui.shell.LocalShellInfo.current
    val pane = rememberPaneState(
        key = key,
        default = shell.listPaneDefault,
        min = 260.dp,
        max = 640.dp,
    )
    val bg = OcTheme.colors.bg
    HorizontalSplit(
        state = pane,
        modifier = Modifier.fillMaxSize().background(bg),
        restMin = 360.dp,
        paneLabel = listLabel,
        sized = { list() },
    ) { detail() }
}

@Composable
private fun EmptyPane(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, color = OcTheme.colors.textSecondary, style = OcType.body())
    }
}
