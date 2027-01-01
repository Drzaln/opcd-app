@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.opencode.mobile.ui.chat

import android.net.Uri
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.opencode.mobile.AppViewModel
import dev.opencode.mobile.ConnectionStatus
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.cache.OutboxItem
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Todo
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.ConnectionIndicator
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.LocalToaster
import dev.opencode.mobile.ui.common.MutedLabel
import dev.opencode.mobile.ui.common.OcCard
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.OfflineBanner
import dev.opencode.mobile.ui.common.OnAppShortcut
import dev.opencode.mobile.ui.common.SavedCopyNote
import dev.opencode.mobile.ui.common.SearchField
import dev.opencode.mobile.ui.common.SheetDivider
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.common.isCtrlShortcut
import dev.opencode.mobile.ui.common.isSendShortcut
import dev.opencode.mobile.ui.common.shortenPath
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Chat route: one conversation with live streaming, grouped turns, paging and a composer that
 * keeps its 48 dp controls and 720 dp measure on tablets. Extras plug in through [ChatSlots].
 */
@Composable
fun ChatScreen(
    appVm: AppViewModel,
    serverId: String,
    sessionId: String,
    onBack: () -> Unit,
    onDiff: () -> Unit,
    onMessageDiff: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenSession: (String) -> Unit,
    /** Wide screens: show/hide the diff+preview pane beside the chat. */
    onToggleReview: (() -> Unit)? = null,
    reviewOpen: Boolean = false,
    slots: ChatSlots = DefaultChatSlots,
    /**
     * The Code dock / bottom-panel chat: no app bar, no back handling and no IME inset of its own
     * (the Code layout pads for the keyboard). The host draws the pane chrome; this still renders
     * the status strip, the conversation, the composer and every attachment/ask path.
     */
    embedded: Boolean = false,
    /**
     * Own the VM at the activity so the Code dock and the Sessions chat share one conversation:
     * same messages, input, attachments and a single SSE subscriber while either is visible.
     */
    sharedChatViewModel: Boolean = false,
    /** Embedded: open this chat in the Sessions tab (dock header). */
    onExpand: (() -> Unit)? = null,
    /** Overrides the composer's navigation-bar padding; null = padded everywhere but the dock. */
    composerNavigationBars: Boolean? = null,
    /** The session was deleted (404): the host resets to its start state or leaves the screen. */
    onSessionGone: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val app = context.applicationContext as OpenCodeApp

    val servers by appVm.servers.collectAsState()
    val actualServer = remember(servers, serverId) { servers.firstOrNull { it.id == serverId } }

    if (actualServer == null) {
        Box(Modifier.fillMaxSize().padding(OcSpace.xl), contentAlignment = Alignment.Center) {
            EmptyState(
                icon = Icons.Outlined.Dns,
                title = "Server not found",
                body = "This server was removed. Pick another one from the server list.",
                action = "Go back",
                onAction = onBack,
            )
        }
        return
    }

    var foreground by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { foreground = true }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { foreground = false }
    var showSummarize by remember { mutableStateOf(false) }
    var showSessionSheet by remember { mutableStateOf(false) }
    var showMedia by rememberSaveable(sessionId) { mutableStateOf(false) }
    var mediaAt by rememberSaveable(sessionId) { mutableStateOf<Int?>(null) }
    var openMediaRequest by remember(sessionId) { mutableStateOf<MediaOpenRequest?>(null) }
    var mediaOpenNonce by remember(sessionId) { mutableIntStateOf(0) }
    var showSketch by remember { mutableStateOf(false) }
    var scrollToBottomSignal by remember { mutableIntStateOf(0) }
    var sketchUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Find-in-conversation: the panel owns its query/results; this state only says whether it is up.
    var showSearch by remember(sessionId) { mutableStateOf(false) }
    var searchWasOpen by remember(sessionId) { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    val chatFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    fun closeSearch() {
        showSearch = false
    }

    // The Code dock and the wide Sessions pane use the activity store, so picking the chat up in
    // either place shows the same conversation (and never a second subscriber for one session).
    val activityOwner = LocalContext.current as? ComponentActivity
    val storeOwner: ViewModelStoreOwner =
        if (sharedChatViewModel && activityOwner != null) activityOwner
        else androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current!!
    val vm: ChatViewModel = viewModel(
        viewModelStoreOwner = storeOwner,
        key = "chat_${serverId}_$sessionId",
        factory = viewModelFactory {
            initializer {
                ChatViewModel(
                    app,
                    actualServer,
                    sessionId,
                    projectDir = { appVm.currentDirectory.value },
                    isOffline = { appVm.connection.value.status == ConnectionStatus.OFFLINE },
                )
            }
        },
    )
    val ui by vm.ui.collectAsState()
    // Re-entering the screen (or the Code dock) reconciles once, so a session deleted elsewhere
    // lands on the start state instead of waiting for the next poll.
    LaunchedEffect(Unit) { vm.refresh() }
    LaunchedEffect(ui.sessionMissing) {
        if (ui.sessionMissing) onSessionGone?.invoke()
    }
    // Ref-counted: a tab transition may briefly compose both hosts of a shared VM.
    val foregroundOwner = remember(vm) { Any() }
    LaunchedEffect(vm, foreground) { vm.holdForeground(foregroundOwner, foreground) }
    // A surface that leaves composition (the dock collapsing, a tab switch) stops counting as a
    // foreground host; a shared activity-scoped VM would otherwise keep its SSE stream subscribed.
    DisposableEffect(vm) { onDispose { vm.holdForeground(foregroundOwner, false) } }
    val input by vm.input.collectAsState()
    val attachments by vm.attachments.collectAsState()
    val queuedPrompts by vm.outbox.collectAsState()
    val connection by appVm.connection.collectAsState()
    val draft by appVm.draft.collectAsState()
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()

    /** Adds a viewer image to this composer; the loader/toast run off-thread, nothing is sent. */
    fun attachToComposer(image: MediaImage) {
        scope.launch {
            when (val result = vm.attachImage(image)) {
                is MediaAttachResult.Attached -> toaster.show(
                    if (result.alreadyPresent) "${result.attachment.name} is already in the message"
                    else "${result.attachment.name} added to the message",
                )
                is MediaAttachResult.Failed -> toaster.show(result.message)
            }
        }
    }

    // Activity-wide Ctrl+Enter belongs to the chat route. Embedded in Code it would swallow the
    // shortcut while the editor WebView has focus, so the dock relies on the composer's own key
    // handler (it sends only when the composer itself has focus).
    if (!embedded) {
        OnAppShortcut(priority = 20) { event ->
            if (!event.isSendShortcut()) return@OnAppShortcut false
            if (input.isNotBlank() || attachments.isNotEmpty()) {
                vm.send()
                scrollToBottomSignal++
            }
            true
        }
    }

    // Scoped to the chat while it is composed: Esc closes the find panel, Ctrl+F opens it. The Code
    // dock leaves Ctrl+F to the editor (its WebView owns focus inside Code).
    OnAppShortcut(priority = 25) { event ->
        if (event.action != KeyEvent.ACTION_DOWN) return@OnAppShortcut false
        when {
            showSearch && event.keyCode == KeyEvent.KEYCODE_ESCAPE -> {
                closeSearch()
                true
            }
            !embedded && event.keyCode == KeyEvent.KEYCODE_F && event.isCtrlShortcut() -> {
                showSearch = true
                true
            }
            else -> false
        }
    }
    LaunchedEffect(showSearch) {
        if (showSearch) {
            searchWasOpen = true
            withFrameNanos { }
            runCatching { searchFocus.requestFocus() }
            keyboard?.show()
        } else if (searchWasOpen) {
            // Hide only after the panel left the tree, so closing (Esc, a jump) never leaves the
            // IME up over the conversation. Focus goes back to the conversation, not the first
            // focusable chrome control (which would draw a ring on Back/the tab rail).
            searchWasOpen = false
            withFrameNanos { }
            runCatching { chatFocus.requestFocus() }
            keyboard?.hide()
        }
    }

    // Sketch copies live in cache; delete them once they leave the composer (removed or sent).
    LaunchedEffect(attachments) {
        val next = attachments.map { it.uri }.filter {
            SketchFiles.nameFromPath(runCatching { Uri.parse(it).path }.getOrNull()) != null
        }.toSet()
        (sketchUris - next).forEach { SketchFiles.delete(context, it) }
        sketchUris = next
    }
    // "Ask agent" or an outside share landed here: prefill the composer (never auto-send) and remember this chat.
    LaunchedEffect(draft) {
        val d = draft ?: return@LaunchedEffect
        if (d.serverId != serverId) return@LaunchedEffect
        if (d.sessionId != null && d.sessionId != sessionId) return@LaunchedEffect
        vm.prefill(d.text)
        vm.addPreparedAttachments(d.attachments)
        appVm.consumeDraft(d)
    }
    // "Ask agent about this image" from another chat's viewer: attach the image it handed over.
    LaunchedEffect(serverId, sessionId) {
        val pending = MediaAskQueue.take(serverId, sessionId) ?: return@LaunchedEffect
        attachToComposer(pending)
    }
    LaunchedEffect(serverId, sessionId, ui.session?.directory) {
        appVm.noteChat(serverId, sessionId, ui.session?.directory ?: appVm.currentDirectory.value)
    }
    BackHandler(enabled = showSearch || reviewOpen) {
        if (showSearch) closeSearch() else onToggleReview?.invoke()
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) vm.addAttachments(uris.map { it.toString() })
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.addAttachments(uris.map { it.toString() })
    }

    // What this session is actually using when the user hasn't overridden it: the last assistant
    // message carries the agent and provider/model that produced it.
    val lastAssistant = remember(ui.messages) { ui.messages.lastOrNull { it.info.role == "assistant" } }
    val effectiveAgent = remember(lastAssistant) {
        lastAssistant?.let { message ->
            message.parts.firstOrNull { it.agent.isNotBlank() }?.agent
                ?: message.info.agent
                ?: message.info.mode
        }
    }
    val effectiveModelOption = remember(ui.messages, ui.models) { effectiveModelOption(ui.messages, ui.models) }
    val effectiveVariant = remember(ui.messages, effectiveModelOption) { effectiveReasoningVariant(ui.messages, effectiveModelOption) }
    val effectiveModel = remember(lastAssistant, effectiveModelOption) {
        effectiveModelOption?.shortLabel
            ?: lastAssistant?.info?.modelID?.ifBlank { lastAssistant?.info?.providerID }
    }
    val contextStatus = remember(ui.messages, ui.models, ui.session) {
        sessionTotals(ui.messages, ui.models, ui.session?.cost)
    }
    // The gallery only rescans the changed tail of the transcript, not every message per delta.
    val imageCache = remember { SessionImagesCache() }
    val media = remember(ui.messages) { imageCache.images(ui.messages) }

    fun revealMessage(messageId: String) {
        showMedia = false
        mediaAt = null
        openMediaRequest = MediaOpenRequest(messageId, ++mediaOpenNonce)
    }

    // "Ask agent about this image": hand the image to the composer (never send, never focus the
    // keyboard). An image from another chat's message goes through the pending hand-off instead.
    fun askAboutImage(image: MediaImage) {
        showMedia = false
        mediaAt = null
        val otherChat = appVm.lastChat.value?.takeIf { it.serverId == serverId && it.sessionId != sessionId }
        if (mediaAskTarget(image, ui.messages) == MediaAskTarget.OTHER_CHAT && otherChat != null) {
            MediaAskQueue.offer(serverId, otherChat.sessionId, image)
            onOpenSession(otherChat.sessionId)
        } else {
            attachToComposer(image)
        }
    }

    val composerBar: @Composable () -> Unit = {
        ChatComposer(
            value = input,
            onValueChange = { vm.onInputChange(it) },
            onSend = { vm.send(); scrollToBottomSignal++ },
            onStop = { vm.abort() },
            busy = ui.busy,
            enabled = true,
            queued = ui.queued,
            onCancelQueued = { vm.cancelQueued() },
            commands = ui.commands,
            agents = ui.agents,
            models = ui.models,
            selectedAgent = ui.selectedAgent,
            selectedModel = ui.selectedModel,
            selectedVariant = ui.selectedVariant,
            effectiveAgent = effectiveAgent,
            effectiveModel = effectiveModel,
            effectiveModelOption = effectiveModelOption,
            effectiveVariant = effectiveVariant,
            onSelectAgent = { vm.selectAgent(it) },
            onSelectModel = { vm.selectModel(it) },
            onSelectVariant = { vm.selectVariant(it) },
            attachments = attachments,
            onRemoveAttachment = { vm.removeAttachment(it) },
            onPickPhoto = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onPickFile = { filePicker.launch(arrayOf("*/*")) },
            onSketch = { showSketch = true },
            slots = slots,
            // The dock lives inside the Code layout, which already pads for the system bars — unless
            // that layout is a pushed Code route with no side rail, where the composer must pad itself.
            navigationBarsInset = composerNavigationBars ?: !embedded,
        )
    }
    val conversation: @Composable (PaddingValues) -> Unit = { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OfflineBanner(
                connection,
                onRetry = { appVm.refreshConnection() },
                savedNote = if (queuedPrompts.isEmpty()) {
                    "Showing the copy saved on this phone. Prompts you send now wait and go out when it's back."
                } else {
                    "Showing the copy saved on this phone."
                },
            )
            ui.savedCopyAt?.takeIf { connection.status != ConnectionStatus.OFFLINE }?.let { savedAt ->
                SavedCopyNote(savedAt = savedAt, onRetry = { vm.refresh() }, modifier = Modifier.padding(horizontal = OcSpace.md, vertical = OcSpace.xs))
            }
            ui.error?.let { error ->
                Banner(
                    text = error,
                    error = true,
                    modifier = Modifier.padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
                    actionLabel = "Retry",
                    onAction = {
                        if (input.isNotBlank()) {
                            vm.dismissError()
                            vm.send()
                            scrollToBottomSignal++
                        } else {
                            vm.dismissError()
                            vm.refresh()
                        }
                    },
                    onDismiss = vm::dismissError,
                )
            }
            val sessionStatusSlot = slots.sessionStatus
            SessionStatusStrip(
                tokens = contextStatus.tokens,
                percent = contextStatus.percent,
                cost = contextStatus.cost,
                status = if (sessionStatusSlot != null) {
                    { sessionStatusSlot(ui.session, ui.status) }
                } else {
                    null
                },
            )
            slots.aboveList?.invoke()
            val todosSlot = slots.todos
            if (todosSlot != null) todosSlot(ui.todos) else ChatTodosPanel(ui.todos)
            Box(Modifier.weight(1f)) {
                // Fresh list state per session: the wide layout reuses this ChatScreen slot when
                // another session is picked, so remembered scroll/selection state must not leak.
                key(sessionId) {
                    CompositionLocalProvider(LocalMediaAsk provides { image -> askAboutImage(image) }) {
                        ChatMessageList(
                            messages = ui.messages,
                            models = ui.models,
                            busy = ui.busy,
                            loading = ui.loading,
                            loadingOlder = ui.loadingOlder,
                            hasMore = ui.hasMore,
                            refreshAt = ui.refreshAt,
                            scrollToBottomSignal = scrollToBottomSignal,
                            openMessage = openMediaRequest,
                            onLoadOlder = { vm.loadOlder() },
                            onRefresh = { vm.refresh() },
                            onOpenFile = onOpenFile,
                            onMessageDiff = onMessageDiff,
                            onFork = { messageId -> vm.forkFrom(messageId, onOpenSession) },
                            onRevert = { messageId -> vm.revertTo(messageId) },
                            onDelete = { messageId -> vm.deleteMessage(messageId) },
                            slots = slots,
                            listFocusRequester = chatFocus,
                        )
                    }
                }
                if (showSearch) {
                    ChatSearchPanel(
                        messages = ui.messages,
                        hasMore = ui.hasMore,
                        loadingOlder = ui.loadingOlder,
                        focusRequester = searchFocus,
                        onLoadOlder = { vm.loadOlder() },
                        onJump = { messageId ->
                            closeSearch()
                            revealMessage(messageId)
                        },
                        onClose = { closeSearch() },
                    )
                }
            }
            val outboxSlot = slots.outbox
            if (outboxSlot != null) {
                outboxSlot(queuedPrompts, vm::retryQueued, vm::removeQueued)
            } else {
                QueuedPrompts(queuedPrompts, onRemove = vm::removeQueued, onRetry = vm::retryQueued)
            }
        }
    }

    if (embedded) {
        // No Scaffold and no imePadding: the host (Code) owns the window chrome and keyboard inset.
        // Nothing here requests focus — the composer only focuses on an explicit tap.
        Column(Modifier.fillMaxSize().background(OcTheme.colors.bg)) {
            EmbeddedChatHeader(
                title = ui.session?.title?.ifEmpty { null } ?: "New session",
                directory = ui.session?.directory,
                agent = effectiveAgent,
                model = effectiveModel,
                status = ui.status?.type,
                mediaCount = media.size,
                onOpenMedia = { showMedia = true },
                onSearch = { showSearch = true },
                onActions = { showSessionSheet = true },
                onExpand = onExpand,
            )
            Box(Modifier.weight(1f).fillMaxWidth()) { conversation(PaddingValues.Zero) }
            if (!showSearch) composerBar()
        }
    } else {
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                ui.session?.title?.ifEmpty { "Session" } ?: "Session",
                                style = OcType.appBarTitle(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            ui.session?.directory?.takeIf { it.isNotBlank() }?.let { dir ->
                                Text(
                                    shortenPath(dir),
                                    style = OcType.meta(),
                                    color = OcTheme.colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        OcIconButton(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            onClick = onBack,
                        )
                    },
                    actions = {
                        ConnectionIndicator(state = connection, onRecheck = { appVm.refreshConnection() })
                        OcIconButton(
                            Icons.Outlined.Search,
                            contentDescription = if (showSearch) "Close search" else "Search conversation",
                            tint = if (showSearch) OcTheme.colors.link else OcTheme.colors.textSecondary,
                            onClick = { if (showSearch) closeSearch() else showSearch = true },
                        )
                        if (media.isNotEmpty()) {
                            BadgedBox(
                                badge = {
                                    Badge(
                                        containerColor = OcTheme.colors.accent,
                                        contentColor = OcTheme.colors.onAccent,
                                    ) {
                                        Text("${media.size}", fontSize = 10.sp)
                                    }
                                },
                            ) {
                                OcIconButton(
                                    Icons.Outlined.PhotoLibrary,
                                    contentDescription = if (media.size == 1) "Media, 1 image" else "Media, ${media.size} images",
                                    onClick = { showMedia = true },
                                    modifier = Modifier.testTag(OcTags.CHAT_MEDIA),
                                )
                            }
                        }
                        if (onToggleReview != null) {
                            OcIconButton(
                                Icons.AutoMirrored.Outlined.ViewSidebar,
                                contentDescription = if (reviewOpen) "Hide review pane" else "Review changes",
                                tint = if (reviewOpen) OcTheme.colors.link else OcTheme.colors.textSecondary,
                                onClick = onToggleReview,
                            )
                        }
                        OcIconButton(
                            Icons.Filled.MoreVert,
                            contentDescription = "Session actions",
                            onClick = { showSessionSheet = true },
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                )
            },
            bottomBar = { if (!showSearch) composerBar() },
        ) { padding -> conversation(padding) }
    }
    if (showSketch) {
        SketchDialog(
            onDismiss = { showSketch = false },
            onAttach = { uri ->
                vm.addAttachment(uri.toString())
                showSketch = false
            },
        )
    }
    if (showMedia) {
        MediaSheet(
            images = media,
            onDismiss = { showMedia = false },
            onOpen = { mediaAt = it },
            onOpenMessage = { revealMessage(it) },
            onAsk = { askAboutImage(it) },
        )
    }
    mediaAt?.let { index ->
        ImagePager(
            images = media,
            start = index,
            onDismiss = { mediaAt = null },
            onOpenMessage = { revealMessage(it) },
            onAsk = { askAboutImage(it) },
        )
    }
    if (showSummarize) {
        AlertDialog(
            onDismissRequest = { showSummarize = false },
            title = { Text("Summarize session?") },
            text = { Text("This compacts the conversation context using the selected model. Older turns are replaced by a summary.") },
            confirmButton = {
                TextButton(onClick = { showSummarize = false; vm.summarize() }) { Text("Summarize") }
            },
            dismissButton = {
                TextButton(onClick = { showSummarize = false }) { Text("Cancel") }
            },
        )
    }
    if (showSessionSheet) {
        val extraSheet = slots.sessionSheet
        if (extraSheet != null) {
            extraSheet(
                serverId,
                ui.session,
                ui.busy,
                { showSessionSheet = false },
                { showSessionSheet = false; showSummarize = true },
                { showSessionSheet = false; onDiff() },
                { showSessionSheet = false; vm.unrevert() },
                { showSessionSheet = false; vm.abort() },
                { vm.refresh() },
            )
        } else {
            SessionActionsSheet(
                sessionId = ui.session?.id ?: sessionId,
                canUndoRevert = ui.session?.revert != null,
                busy = ui.busy,
                onDismiss = { showSessionSheet = false },
                onSummarize = { showSessionSheet = false; showSummarize = true },
                onViewDiff = { showSessionSheet = false; onDiff() },
                onUndoRevert = { showSessionSheet = false; vm.unrevert() },
                onStop = { showSessionSheet = false; vm.abort() },
            )
        }
    }
}

/**
 * The dock's own header: session title, the agent/model actually in use, a live status dot and the
 * shortcuts out (open in Sessions, session actions). It is plain clickable chrome — nothing here
 * asks for focus, so opening the dock leaves the editor's caret and IME alone.
 */
@Composable
private fun EmbeddedChatHeader(
    title: String,
    directory: String?,
    agent: String?,
    model: String?,
    status: String?,
    mediaCount: Int,
    onOpenMedia: () -> Unit,
    onSearch: () -> Unit,
    onActions: () -> Unit,
    onExpand: (() -> Unit)?,
) {
    val c = OcTheme.colors
    val dot = when (status) {
        "busy" -> c.link
        "retry" -> c.orange
        "idle" -> c.green
        else -> c.faint
    }
    val meta = listOfNotNull(
        agent?.takeIf { it.isNotBlank() },
        model?.takeIf { it.isNotBlank() },
    ).joinToString(" · ").ifBlank {
        directory?.takeIf { it.isNotBlank() }?.let(::shortenPath).orEmpty()
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = OcSpace.md, end = OcSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(OcSpace.sm))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotBlank()) {
                Text(
                    meta,
                    fontSize = 10.5.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (mediaCount > 0) {
            OcIconButton(
                Icons.Outlined.PhotoLibrary,
                contentDescription = if (mediaCount == 1) "Media, 1 image" else "Media, $mediaCount images",
                onClick = onOpenMedia,
                tint = c.textSecondary,
            )
        }
        OcIconButton(
            Icons.Outlined.Search,
            contentDescription = "Search conversation",
            onClick = onSearch,
            tint = c.textSecondary,
        )
        if (onExpand != null) {
            OcIconButton(
                Icons.Outlined.OpenInFull,
                contentDescription = "Open in Sessions",
                onClick = onExpand,
                tint = c.textSecondary,
            )
        }
        OcIconButton(
            Icons.Filled.MoreVert,
            contentDescription = "Session actions",
            onClick = onActions,
            tint = c.textSecondary,
        )
    }
}

/** Totals on the left, session badges (Working/Retrying/Shared/Reverted) pinned to the right edge. */
@Composable
internal fun SessionStatusStrip(
    tokens: Long,
    percent: Int?,
    cost: Double?,
    status: (@Composable () -> Unit)? = null,
) {
    val c = OcTheme.colors
    val percentColor = when {
        (percent ?: 0) >= 90 -> c.red
        (percent ?: 0) >= 70 -> c.orange
        else -> c.textSecondary
    }
    val hasTotals = tokens > 0 || percent != null || (cost != null && cost > 0)
    if (!hasTotals && status == null) return
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (hasTotals) Modifier.heightIn(min = OcSize.statusStrip) else Modifier)
            .padding(horizontal = OcSpace.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OcSpace.md),
    ) {
        Row(
            Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OcSpace.md),
        ) {
            if (tokens > 0) {
                Text("${formatCount(tokens)} tokens", fontSize = 11.sp, color = c.textSecondary)
            }
            percent?.let {
                Text("$it% used", fontSize = 11.sp, color = percentColor, fontWeight = FontWeight.Medium)
            }
            if (cost != null && cost > 0) {
                Text(formatCost(cost) + " spent", fontSize = 11.sp, color = c.textSecondary)
            }
        }
        status?.invoke()
    }
}

private data class SessionTotals(val tokens: Long, val percent: Int?, val cost: Double?)

private fun sessionTotals(messages: List<MessageData>, models: List<ModelOption>, sessionCost: Double?): SessionTotals {
    val last = messages.lastOrNull {
        it.info.role == "assistant" && (it.info.tokens?.output ?: 0) > 0
    }?.info
    val tokens = last?.tokens?.let { tokenTotal(it) } ?: 0L
    val limit = models.firstOrNull {
        it.providerId == last?.providerID && it.modelId == last?.modelID
    }?.contextLimit ?: 0L
    val percent = if (limit > 0) ((tokens.toDouble() / limit) * 100).roundToInt() else null
    return SessionTotals(tokens, percent, sessionCost ?: last?.cost)
}

@Composable
private fun ChatTodosPanel(todos: List<Todo>) {
    if (todos.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val c = OcTheme.colors
    val done = todos.count { it.status == "completed" }
    OcCard(Modifier.padding(horizontal = OcSpace.lg, vertical = OcSpace.xs)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = OcSize.touch)
                .clickable { expanded = !expanded }
                .padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Checklist, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(OcSize.iconSmall))
            Spacer(Modifier.width(OcSpace.sm))
            Text("Todos", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
            Spacer(Modifier.width(OcSpace.sm))
            MutedLabel("$done/${todos.size}")
            Spacer(Modifier.weight(1f))
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Hide todos" else "Show todos",
                tint = c.textSecondary,
                modifier = Modifier.size(OcSize.iconSmall),
            )
        }
        AnimatedVisibility(visible = expanded, enter = expandVertically(), exit = shrinkVertically()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(start = OcSpace.md, end = OcSpace.md, bottom = OcSpace.sm),
            ) {
                todos.forEach { todo ->
                    Row(Modifier.padding(top = OcSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                        val color = when (todo.status) {
                            "completed" -> c.green
                            "in_progress" -> c.link
                            "cancelled" -> c.red
                            else -> c.textSecondary
                        }
                        Text(
                            when (todo.status) {
                                "completed" -> "☑"
                                "in_progress" -> "◐"
                                "cancelled" -> "✕"
                                else -> "○"
                            },
                            color = color,
                            fontSize = 14.sp,
                        )
                        Spacer(Modifier.width(OcSpace.sm))
                        Text(
                            todo.content,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            textDecoration = if (todo.status == "completed") androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                            color = if (todo.status == "cancelled") c.textSecondary else c.textBody,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionActionsSheet(
    sessionId: String,
    canUndoRevert: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSummarize: () -> Unit,
    onViewDiff: () -> Unit,
    onUndoRevert: () -> Unit,
    onStop: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val toaster = LocalToaster.current
    OcSheet(title = "Session", onDismissRequest = onDismiss) {
        SheetAction(Icons.Filled.Compress, "Summarize session", onSummarize)
        SheetDivider()
        SheetAction(Icons.Filled.ContentCopy, "Copy session ID", {
            clipboard.setText(AnnotatedString(sessionId))
            toaster.show("Session ID copied")
        })
        SheetDivider()
        SheetAction(Icons.AutoMirrored.Outlined.ViewSidebar, "View session diff", onViewDiff)
        if (canUndoRevert) {
            SheetDivider()
            SheetAction(Icons.AutoMirrored.Filled.Undo, "Undo revert", onUndoRevert)
        }
        if (busy) {
            SheetDivider()
            SheetAction(Icons.Filled.Stop, "Stop the current turn", onStop, danger = true)
        }
        Spacer(Modifier.size(OcSpace.sm))
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, onClick: () -> Unit, danger: Boolean = false) {
    val c = OcTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = OcSize.touch)
            .clip(RoundedCornerShape(OcRadius.control))
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = OcSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (danger) c.red else c.textSecondary, modifier = Modifier.size(OcSize.icon))
        Spacer(Modifier.width(OcSpace.md))
        Text(label, fontSize = 14.sp, color = if (danger) c.red else c.textPrimary)
    }
}

/**
 * Prompts typed while the server was unreachable, under the conversation and above the composer:
 * "waiting" until the connection is back (then they send by themselves), or failed with the
 * server's answer and a Retry.
 */
@Composable
private fun QueuedPrompts(
    items: List<OutboxItem>,
    onRemove: (String) -> Unit,
    onRetry: (String) -> Unit,
) {
    if (items.isEmpty()) return
    val c = OcTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = OcSpace.md, vertical = OcSpace.xs),
        verticalArrangement = Arrangement.spacedBy(OcSpace.xs),
    ) {
        for (item in items) {
            val failed = item.error != null
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(OcRadius.card))
                    .background(if (failed) c.errorBg else c.surfaceVariant.copy(alpha = 0.7f))
                    .padding(start = OcSpace.md, end = OcSpace.xs, top = OcSpace.sm, bottom = OcSpace.xxs),
            ) {
                Text(
                    if (failed) "Couldn't send" else "Waiting to send · goes out when the server is back",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (failed) c.errorText else c.textSecondary,
                )
                Text(
                    item.text,
                    fontSize = 14.sp,
                    color = c.textPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = OcSpace.xxs, end = OcSpace.sm),
                )
                if (failed) {
                    Text(
                        item.error.orEmpty(),
                        fontSize = 11.sp,
                        color = c.errorText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = OcSpace.xxs, end = OcSpace.sm),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (failed) {
                        TextButton(onClick = { onRetry(item.id) }, modifier = Modifier.heightIn(min = OcSize.touch)) {
                            Text("Retry")
                        }
                    }
                    TextButton(onClick = { onRemove(item.id) }, modifier = Modifier.heightIn(min = OcSize.touch)) {
                        Text(if (failed) "Delete" else "Cancel", color = c.textSecondary)
                    }
                }
            }
        }
    }
}

/**
 * The find-in-conversation overlay: a search field, the loaded-message note and one row per hit.
 * It covers only the conversation (not the status strip or composer) and owns its query/selection,
 * so closing it clears everything. ↑/↓/Enter/Esc work while the field has focus, and a tap jumps
 * through the same "reveal message" path as the media gallery.
 */
@Composable
private fun ChatSearchPanel(
    messages: List<MessageData>,
    hasMore: Boolean,
    loadingOlder: Boolean,
    focusRequester: FocusRequester,
    onLoadOlder: () -> Unit,
    onJump: (String) -> Unit,
    onClose: () -> Unit,
) {
    val c = OcTheme.colors
    var query by remember { mutableStateOf("") }
    val hits = remember(messages, query) { searchChat(messages, query) }
    var selected by remember { mutableIntStateOf(0) }
    val resultState = rememberLazyListState()
    LaunchedEffect(hits) {
        if (selected > hits.lastIndex) selected = hits.lastIndex.coerceAtLeast(0)
    }
    LaunchedEffect(selected, hits) {
        if (hits.isNotEmpty()) resultState.animateScrollToItem(selected.coerceIn(0, hits.lastIndex))
    }

    fun jump(index: Int) {
        hits.getOrNull(index)?.let { onJump(it.messageId) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(c.bg)
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                when (native.keyCode) {
                    KeyEvent.KEYCODE_ESCAPE -> {
                        onClose()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (hits.isNotEmpty()) selected = (selected + 1).coerceAtMost(hits.lastIndex)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (hits.isNotEmpty()) selected = (selected - 1).coerceAtLeast(0)
                        true
                    }
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        jump(selected)
                        true
                    }
                    else -> false
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = OcSize.chatMeasure)
                .fillMaxWidth()
                .fillMaxHeight(),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(c.surface)
                    .padding(horizontal = OcSpace.lg, vertical = OcSpace.sm),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SearchField(
                        value = query,
                        onValueChange = {
                            query = it
                            selected = 0
                        },
                        placeholder = "Find in conversation",
                        focusRequester = focusRequester,
                        imeAction = ImeAction.Search,
                        onSearch = { jump(selected) },
                        testTag = OcTags.CHAT_SEARCH,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(OcSpace.xs))
                    OcIconButton(Icons.Filled.Close, contentDescription = "Close search", onClick = onClose)
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = OcSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val summary = when {
                        query.isBlank() -> "Messages, thinking and tool output"
                        hits.isEmpty() -> "No matches in loaded messages"
                        hits.size == 1 -> "1 result"
                        else -> "${hits.size} results"
                    }
                    Text(summary, fontSize = 11.sp, color = c.textSecondary)
                    if (hasMore || loadingOlder) {
                        Spacer(Modifier.weight(1f))
                        if (loadingOlder) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(OcSpace.xs))
                            MutedLabel("Loading older…")
                        } else {
                            TextButton(onClick = onLoadOlder, modifier = Modifier.heightIn(min = OcSize.touch)) {
                                Text("Load older", fontSize = 12.sp)
                            }
                        }
                    }
                }
                if (hasMore || loadingOlder) {
                    Text("Search covers loaded messages", fontSize = 11.sp, color = c.textSecondary)
                }
            }
            HorizontalDivider(color = c.border)
            LazyColumn(Modifier.fillMaxSize(), state = resultState) {
                itemsIndexed(hits) { index, hit ->
                    ChatSearchResultRow(
                        hit = hit,
                        selected = index == selected,
                        onClick = { jump(index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatSearchResultRow(hit: ChatSearchHit, selected: Boolean, onClick: () -> Unit) {
    val c = OcTheme.colors
    val snippet = remember(hit, c.accentSoft, c.link) {
        buildAnnotatedString {
            append(hit.snippet)
            val start = hit.matchStart.coerceIn(0, hit.snippet.length)
            val end = hit.matchEnd.coerceIn(start, hit.snippet.length)
            if (end > start) {
                addStyle(
                    SpanStyle(background = c.accentSoft, color = c.link, fontWeight = FontWeight.SemiBold),
                    start,
                    end,
                )
            }
        }
    }
    val time = remember(hit.createdAt) { relativeTime(hit.createdAt) }
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (selected) c.surfaceVariant else Color.Transparent)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = OcSpace.lg, vertical = OcSpace.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                chatSearchLabel(hit),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) c.link else c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (time.isNotBlank()) {
                Spacer(Modifier.width(OcSpace.sm))
                Text(time, fontSize = 10.sp, color = c.faint)
            }
        }
        Text(
            snippet,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = c.textBody,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
