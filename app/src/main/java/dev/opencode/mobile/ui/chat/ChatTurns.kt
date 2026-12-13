package dev.opencode.mobile.ui.chat

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Part
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.ImageViewerDialog
import dev.opencode.mobile.ui.common.JsonUtil
import dev.opencode.mobile.ui.common.LocalToaster
import dev.opencode.mobile.ui.common.MarkdownText
import dev.opencode.mobile.ui.common.MutedLabel
import dev.opencode.mobile.ui.common.OcCard
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.common.chatMeasure
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.common.shareText
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The conversation: grouped turns, pull-to-refresh, load-older paging that keeps the reader's
 * place, a follow-tail that stops the moment the reader scrolls up, and a jump-to-bottom button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatMessageList(
    messages: List<MessageData>,
    models: List<ModelOption>,
    busy: Boolean,
    loading: Boolean,
    loadingOlder: Boolean,
    hasMore: Boolean,
    refreshAt: Long,
    scrollToBottomSignal: Int,
    openMessage: MediaOpenRequest? = null,
    onLoadOlder: () -> Unit,
    onRefresh: () -> Unit,
    onOpenFile: (String) -> Unit,
    onMessageDiff: (String) -> Unit,
    onFork: (String) -> Unit,
    onRevert: (String) -> Unit,
    onDelete: (String) -> Unit,
    slots: ChatSlots,
    modifier: Modifier = Modifier,
    /** Lets the chat host put keyboard focus back on the conversation after a search overlay closes. */
    listFocusRequester: FocusRequester? = null,
) {
    // One cache for the life of this list: a stream patch regroups only the changed turn instead of
    // rebuilding every entry on each delta.
    val turnCache = remember { ChatTurnCache() }
    val entries = remember(messages) { turnCache.entries(messages) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    var refreshing by remember { mutableStateOf(false) }
    val atBottom by remember { derivedStateOf { !listState.canScrollForward } }
    var autoFollow by remember { mutableStateOf(true) }
    var userHasScrolled by remember { mutableStateOf(false) }
    var highlightKey by remember { mutableStateOf<String?>(null) }
    var handledOpen by remember { mutableStateOf<MediaOpenRequest?>(null) }
    // The item the reader was looking at when "load older" started; restoring it after the prepend
    // is what keeps the viewport from jumping.
    var olderAnchor by remember { mutableStateOf<OlderAnchor?>(null) }

    suspend fun scrollToEnd() {
        val count = listState.layoutInfo.totalItemsCount
        if (count > 0) listState.scrollToItem(count - 1, scrollOffset = 1_000_000)
    }

    fun requestOlder() {
        // Anchor on the first visible *message*, not the "load older" row that triggers it.
        val first = listState.layoutInfo.visibleItemsInfo.firstOrNull { info -> entries.any { it.key == info.key } }
        olderAnchor = first?.let { OlderAnchor(it.key, it.offset, messages.size) }
        onLoadOlder()
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .collect { scrolling ->
                // Stop following as soon as a gesture starts, not when it ends: a streamed delta
                // arriving mid-scroll must not fight the reader's finger.
                if (scrolling) {
                    autoFollow = false
                } else {
                    autoFollow = !listState.canScrollForward
                    userHasScrolled = true
                }
            }
    }
    // Follow new messages and streamed text, but never while the reader is above the fold. Loading
    // older messages changes neither the last id nor its length, so it never triggers a scroll here.
    val tail = remember(messages) { tailSignature(messages) }
    LaunchedEffect(tail) {
        if (autoFollow && entries.isNotEmpty()) scrollToEnd()
    }
    // The first frame may not have measured the list yet; land on the newest turn once it has.
    LaunchedEffect(Unit) {
        snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
        if (autoFollow) scrollToEnd()
    }
    LaunchedEffect(scrollToBottomSignal) {
        if (scrollToBottomSignal > 0 && entries.isNotEmpty()) {
            autoFollow = true
            scrollToEnd()
        }
    }
    // "Open message" from the media gallery: page older messages until it is loaded, then scroll to
    // its turn. Streamed updates keep the same request, so they must not yank the list again.
    LaunchedEffect(openMessage, entries, hasMore, loadingOlder) {
        val request = openMessage ?: return@LaunchedEffect
        if (request == handledOpen) return@LaunchedEffect
        val index = chatEntryIndexOfMessage(entries, request.messageId)
        if (index != null) {
            handledOpen = request
            autoFollow = false
            olderAnchor = null
            listState.scrollToItem(lazyItemIndex(index, hasMore || loadingOlder))
            highlightKey = entries[index].key
        } else if (hasMore && !loadingOlder) {
            requestOlder()
        } else if (!hasMore && !loadingOlder) {
            handledOpen = request
            toaster.show("Couldn't find that message")
        }
    }
    LaunchedEffect(highlightKey) {
        val key = highlightKey ?: return@LaunchedEffect
        delay(1_800)
        if (highlightKey == key) highlightKey = null
    }
    LaunchedEffect(listState, hasMore, loadingOlder, userHasScrolled) {
        if (!hasMore || loadingOlder) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                if (shouldAutoLoadOlder(index, hasMore, loadingOlder, userHasScrolled)) requestOlder()
            }
    }
    // Restore the reading position once the older page has landed. If the reader scrolled away
    // meanwhile, drop the anchor instead of yanking them back.
    LaunchedEffect(messages.size, loadingOlder) {
        val anchor = olderAnchor ?: return@LaunchedEffect
        if (loadingOlder || messages.size <= anchor.size) return@LaunchedEffect
        if (listState.firstVisibleItemIndex <= 2) {
            val index = lazyItemIndex(indexOfEntry(entries, anchor.key), hasMore || loadingOlder)
            if (index >= 0) listState.scrollToItem(index, anchor.offset)
        }
        olderAnchor = null
    }
    LaunchedEffect(refreshAt) { refreshing = false }

    Box(modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                onRefresh()
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag(OcTags.CHAT_LIST)
                    .then(
                        if (listFocusRequester != null) {
                            Modifier.focusRequester(listFocusRequester).focusable()
                        } else {
                            Modifier
                        },
                    ),
                contentPadding = PaddingValues(horizontal = OcSpace.lg, vertical = OcSpace.md),
                verticalArrangement = Arrangement.spacedBy(OcSpace.lg),
            ) {
                if (hasMore || loadingOlder) {
                    item(key = "load-older") {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (loadingOlder) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(OcSpace.sm))
                                MutedLabel("Loading older messages…")
                            } else {
                                TextButton(onClick = ::requestOlder, modifier = Modifier.heightIn(min = OcSize.touch)) {
                                    Text("Load older messages")
                                }
                            }
                        }
                    }
                }
                if (entries.isEmpty() && loading) {
                    item(key = "loading") {
                        Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                                Spacer(Modifier.size(OcSpace.md))
                                MutedLabel("Loading conversation…")
                            }
                        }
                    }
                }
                if (entries.isEmpty() && !loading) {
                    item(key = "empty") {
                        Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyState(
                                icon = Icons.Outlined.ChatBubbleOutline,
                                title = "Ask opencode anything",
                                body = "This session is empty. Send a prompt to get started.",
                            )
                        }
                    }
                }
                items(
                    items = entries,
                    key = { it.key },
                    // Two row shapes: lets the lazy list reuse slots across user/turn items.
                    contentType = { if (it is ChatEntry.User) "user" else "turn" },
                ) { entry ->
                    val highlighted = entry.key == highlightKey
                    val highlight by animateColorAsState(
                        targetValue = if (highlighted) OcTheme.colors.accentSoft else Color.Transparent,
                        animationSpec = tween(durationMillis = if (highlighted) 140 else 600),
                        label = "mediaTarget",
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(OcRadius.card))
                            .background(highlight)
                            .then(if (highlighted) Modifier.testTag(OcTags.MEDIA_TARGET) else Modifier),
                    ) {
                        when (entry) {
                            is ChatEntry.User -> UserMessageRow(
                                message = entry.message,
                                onOpenFile = onOpenFile,
                                onMessageDiff = onMessageDiff,
                                onFork = { onFork(entry.message.info.id) },
                                onRevert = { onRevert(entry.message.info.id) },
                                onDelete = { onDelete(entry.message.info.id) },
                                slots = slots,
                            )
                            is ChatEntry.Turn -> AssistantTurnRow(
                                turn = entry,
                                models = models,
                                busy = busy,
                                isLast = entry === entries.last(),
                                onOpenFile = onOpenFile,
                                onDelete = { onDelete(entry.steps.last().info.id) },
                                slots = slots,
                            )
                        }
                    }
                }
                if (busy) {
                    item(key = "working") {
                        Row(Modifier.fillMaxWidth().padding(vertical = OcSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(OcSpace.sm))
                            MutedLabel("opencode is working…")
                        }
                    }
                }
            }
        }
        if (!atBottom && entries.isNotEmpty()) {
            FloatingActionButton(
                onClick = {
                    autoFollow = true
                    scope.launch { scrollToEnd() }
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(OcSpace.lg),
                containerColor = OcTheme.colors.accentSoft,
                contentColor = OcTheme.colors.link,
            ) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Scroll to bottom")
            }
        }
    }
}

private data class OlderAnchor(val key: Any?, val offset: Int, val size: Int)

@Composable
private fun UserMessageRow(
    message: MessageData,
    onOpenFile: (String) -> Unit,
    onMessageDiff: (String) -> Unit,
    onFork: () -> Unit,
    onRevert: () -> Unit,
    onDelete: () -> Unit,
    slots: ChatSlots,
) {
    val c = OcTheme.colors
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val toaster = LocalToaster.current
    var menu by remember { mutableStateOf(false) }
    val text = message.parts.filter { it.type == "text" }.joinToString("\n") { it.text }.trim()
    val attachments = message.parts.filter { it.type != "text" }
    val fullText = message.parts.joinToString("\n") { it.text }.trim()

    Column(
        Modifier.fillMaxWidth().chatMeasure(),
        horizontalAlignment = Alignment.End,
    ) {
        // Fill the measure: without this the inner column wraps to the bubble width and the
        // (centered) chat measure leaves the bubble floating in the middle on tablets.
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            if (text.isNotBlank()) {
                Box(
                    Modifier
                        .testTag("user_bubble")
                        .widthIn(max = 520.dp)
                        .fillMaxWidth(0.86f)
                        .combinedClickable(onClick = {}, onLongClick = { menu = true }),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp))
                            .background(c.accent)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text,
                                color = c.onAccent,
                                fontSize = 15.sp,
                                lineHeight = 22.sp,
                            )
                        }
                    }
                }
            }
            if (attachments.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = OcSpace.xs), horizontalAlignment = Alignment.End) {
                    attachments.forEach { PartView(it, onOpenFile) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(relativeTime(message.info.time?.created), fontSize = 10.sp, color = c.faint)
                TextButton(
                    onClick = { onMessageDiff(message.info.id) },
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.heightIn(min = OcSize.touch),
                ) { Text("Diff", fontSize = 11.sp) }
                Box {
                    OcIconButton(
                        Icons.Filled.MoreVert,
                        contentDescription = "Message actions",
                        onClick = { menu = true },
                    )
                    MessageMenu(
                        expanded = menu,
                        onDismiss = { menu = false },
                        text = fullText,
                        isUser = true,
                        message = message,
                        onCopy = {
                            clipboard.setText(AnnotatedString(fullText))
                            toaster.show("Copied")
                        },
                        onShare = { shareText(context, fullText) },
                        onDiff = { onMessageDiff(message.info.id) },
                        onFork = onFork,
                        onRevert = onRevert,
                        onDelete = onDelete,
                        slots = slots,
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantTurnRow(
    turn: ChatEntry.Turn,
    models: List<ModelOption>,
    busy: Boolean,
    isLast: Boolean,
    onOpenFile: (String) -> Unit,
    onDelete: () -> Unit,
    slots: ChatSlots,
) {
    val c = OcTheme.colors
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val stats = remember(turn) { turnStats(turn) }
    val usage = remember(turn, models) {
        turnUsage(turn) { providerId, modelId -> contextLimitOf(models, providerId, modelId) }
    }
    val usageLine = remember(usage) { formatUsage(usage) }
    val agent = remember(turn) { turnAgent(turn) ?: "opencode" }
    val modelLabel = remember(turn, models) { turnModelLabel(turn, models) }
    val blocks = remember(turn) { turnBlocks(turn) }
    val lastActivityIndex = remember(blocks) { blocks.indexOfLast { it is TurnBlock.Activity } }
    val text = remember(turn) { turnText(turn) }
    var menu by remember { mutableStateOf(false) }
    val time = relativeTime(turn.steps.first().info.time?.created)
    val turnError = remember(turn) { turn.steps.firstNotNullOfOrNull { it.info.error } }

    Column(Modifier.fillMaxWidth().chatMeasure()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(if (stats.failed) c.red else c.link))
            Spacer(Modifier.width(OcSpace.sm))
            Text(agent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary, maxLines = 1)
            if (modelLabel != null) {
                Text(
                    " · $modelLabel",
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (stats.failed) {
                StatusPill("Failed", c.red)
            }
            Box {
                OcIconButton(
                    Icons.Filled.MoreVert,
                    contentDescription = "Turn actions",
                    onClick = { menu = true },
                )
                MessageMenu(
                    expanded = menu,
                    onDismiss = { menu = false },
                    text = text,
                    isUser = false,
                    message = turn.steps.first(),
                    onCopy = {
                        clipboard.setText(AnnotatedString(text))
                        toaster.show("Copied")
                    },
                    onShare = { shareText(context, text) },
                    onDiff = null,
                    onFork = null,
                    onRevert = null,
                    onDelete = onDelete,
                    slots = slots,
                )
            }
        }
        if (turnError != null) {
            Surface(
                color = c.errorBg,
                shape = RoundedCornerShape(OcRadius.card),
                modifier = Modifier.fillMaxWidth().padding(bottom = OcSpace.xs),
            ) {
                Column(Modifier.padding(OcSpace.md)) {
                    Text("Message failed", color = c.errorText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        turnError.toString(),
                        color = c.errorText,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        blocks.forEachIndexed { index, block ->
            when (block) {
                is TurnBlock.Content -> PartView(block.part, onOpenFile)
                is TurnBlock.Activity -> ActivityCard(
                    stateKey = "${turn.key}:$index",
                    entries = block.parts,
                    stats = remember(block.parts) { activityStats(block.parts) },
                    defaultExpanded = busy && isLast && index == lastActivityIndex,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (usageLine != null) MutedLabel(usageLine, Modifier.weight(1f))
            else Spacer(Modifier.weight(1f))
            if (time.isNotEmpty()) Text(time, fontSize = 10.sp, color = c.faint)
        }
        slots.turnFooter?.invoke(turn)
    }
}

@Composable
private fun MessageMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    text: String,
    isUser: Boolean,
    message: MessageData,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDiff: (() -> Unit)?,
    onFork: (() -> Unit)?,
    onRevert: (() -> Unit)?,
    onDelete: () -> Unit,
    slots: ChatSlots,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (text.isNotBlank()) {
            DropdownMenuItem(text = { Text("Copy") }, onClick = { onDismiss(); onCopy() })
            DropdownMenuItem(text = { Text("Share") }, onClick = { onDismiss(); onShare() })
        }
        if (isUser && onFork != null) {
            DropdownMenuItem(text = { Text("Fork from here") }, onClick = { onDismiss(); onFork() })
        }
        if (isUser && onRevert != null) {
            DropdownMenuItem(text = { Text("Revert to here") }, onClick = { onDismiss(); onRevert() })
        }
        if (onDiff != null) {
            DropdownMenuItem(text = { Text("Diff from here") }, onClick = { onDismiss(); onDiff() })
        }
        slots.messageActions?.invoke(message)
        DropdownMenuItem(
            text = { Text("Delete message", color = OcTheme.colors.red) },
            onClick = { onDismiss(); onDelete() },
        )
    }
}

@Composable
private fun ActivityCard(
    stateKey: String,
    entries: List<Part>,
    stats: TurnStats,
    defaultExpanded: Boolean,
) {
    val c = OcTheme.colors
    var touched by rememberSaveable(stateKey) { mutableStateOf(false) }
    var expanded by rememberSaveable(stateKey) { mutableStateOf(defaultExpanded) }
    LaunchedEffect(defaultExpanded) {
        if (!touched && defaultExpanded) expanded = true
    }
    val title = when {
        stats.toolCalls > 0 -> "${stats.toolCalls} tool ${if (stats.toolCalls == 1) "call" else "calls"}"
        stats.hasReasoning -> "Thinking"
        else -> "Activity"
    }
    val detail = buildList {
        if (stats.filesChanged > 0) add("${stats.filesChanged} file${if (stats.filesChanged == 1) "" else "s"} changed")
        if (stats.failed) add("failed")
    }.joinToString(" · ")
    OcCard {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = OcSize.touch)
                .focusRing(RoundedCornerShape(OcRadius.card))
                .clickable(
                    onClick = {
                        touched = true
                        expanded = !expanded
                    },
                    role = androidx.compose.ui.semantics.Role.Button,
                )
                .padding(horizontal = OcSpace.md, vertical = OcSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Terminal, contentDescription = null, tint = if (stats.failed) c.red else c.textSecondary, modifier = Modifier.size(OcSize.iconSmall))
            Spacer(Modifier.width(OcSpace.sm))
            Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
            if (detail.isNotBlank()) {
                Spacer(Modifier.width(OcSpace.sm))
                Text(detail, fontSize = 11.sp, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (stats.running) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(OcSpace.sm))
            } else if (stats.failed) {
                Icon(Icons.Filled.ErrorOutline, contentDescription = "Failed", tint = c.red, modifier = Modifier.size(OcSize.iconSmall))
                Spacer(Modifier.width(OcSpace.sm))
            }
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Hide steps" else "Show steps",
                tint = c.textSecondary,
                modifier = Modifier.size(OcSize.iconSmall),
            )
        }
        AnimatedVisibility(visible = expanded, enter = expandVertically(), exit = shrinkVertically()) {
            Column {
                HorizontalDivider(color = c.border)
                Column(Modifier.padding(start = OcSpace.md, end = OcSpace.md, bottom = OcSpace.sm)) {
                    for (part in entries) {
                        when (part.type) {
                            "tool" -> ToolCard(part)
                            "reasoning" -> ReasoningRow(part)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReasoningRow(part: Part) {
    val c = OcTheme.colors
    var expanded by rememberSaveable(part.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = OcSize.touch)
                .focusRing(RoundedCornerShape(OcRadius.control))
                .clickable(enabled = part.text.isNotBlank(), role = androidx.compose.ui.semantics.Role.Button) { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Lightbulb, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(OcSize.iconSmall))
            Spacer(Modifier.width(OcSpace.sm))
            Text("Thinking", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c.textSecondary, modifier = Modifier.weight(1f))
            if (part.text.isNotBlank()) {
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Hide thinking" else "Show thinking",
                    tint = c.textSecondary,
                    modifier = Modifier.size(OcSize.iconSmall),
                )
            }
        }
        if (expanded && part.text.isNotBlank()) {
            Text(
                part.text,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = c.textSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(start = OcSpace.xl, end = OcSpace.sm, bottom = OcSpace.sm),
            )
        }
    }
}

@Composable
private fun ToolCard(part: Part) {
    val c = OcTheme.colors
    val state = part.state
    var expanded by rememberSaveable(part.id) { mutableStateOf(false) }
    var viewerAt by rememberSaveable(part.id) { mutableStateOf<Int?>(null) }
    val attachments = state?.attachments.orEmpty()
    val images = remember(attachments) { mediaImages(attachments) }
    val files = remember(attachments) {
        attachments.filter { it.type == "file" && !it.mime.startsWith("image/") }
    }
    val status = state?.status.orEmpty()
    val running = status == "running" || status == "pending"
    val failed = status == "error"
    val completed = status == "completed" || status == "success"
    val inputText = remember(state?.input) { JsonUtil.pretty(state?.input) }
    val output = state?.output.orEmpty()
    val error = state?.error.orEmpty()
    val hasDetails = inputText.isNotBlank() || output.isNotBlank() || error.isNotBlank()
    val icon = when (part.tool.substringAfterLast('_').lowercase()) {
        "bash", "shell" -> Icons.Filled.Terminal
        "edit", "write", "patch", "multiedit" -> Icons.Filled.Edit
        "read", "view" -> Icons.Filled.Description
        "grep", "glob", "list", "ls", "search", "codesearch" -> Icons.Filled.Search
        "webfetch", "websearch", "fetch" -> Icons.Filled.Public
        "task" -> Icons.Filled.AccountTree
        "todowrite", "todoread" -> Icons.Filled.Checklist
        else -> Icons.Filled.Build
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = OcSize.touch)
                .focusRing(RoundedCornerShape(OcRadius.control))
                .clickable(enabled = hasDetails, role = androidx.compose.ui.semantics.Role.Button) { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = if (failed) c.red else c.textSecondary, modifier = Modifier.size(OcSize.iconSmall))
            Spacer(Modifier.width(OcSpace.sm))
            Text(part.tool, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary, maxLines = 1)
            val subject = state?.title?.takeIf { it.isNotBlank() } ?: toolSubject(state?.input)
            if (subject.isNotBlank()) {
                Spacer(Modifier.width(OcSpace.sm))
                Text(
                    subject,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            when {
                running -> CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                failed -> Icon(Icons.Filled.ErrorOutline, contentDescription = "Failed", tint = c.red, modifier = Modifier.size(OcSize.iconSmall))
                completed -> Icon(Icons.Filled.Check, contentDescription = "Done", tint = c.green, modifier = Modifier.size(OcSize.iconSmall))
            }
            if (hasDetails) {
                Spacer(Modifier.width(OcSpace.xs))
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Hide details" else "Show details",
                    tint = c.textSecondary,
                    modifier = Modifier.size(OcSize.iconSmall),
                )
            }
        }
        if (images.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = OcSpace.xs),
                horizontalArrangement = Arrangement.spacedBy(OcSpace.sm),
            ) {
                images.forEachIndexed { index, image ->
                    MediaThumb(
                        image = image,
                        modifier = Modifier.height(MediaThumbHeight).width(MediaThumbHeight),
                        onClick = { viewerAt = index },
                    )
                }
            }
        }
        files.forEach { file ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = OcSpace.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Description, contentDescription = null, tint = c.link, modifier = Modifier.size(OcSize.iconSmall))
                Spacer(Modifier.width(OcSpace.sm))
                Text(
                    file.filename?.takeIf { it.isNotBlank() } ?: file.url,
                    color = c.link,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (failed && error.isNotBlank() && !expanded) {
            Text(
                error,
                color = c.red,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 24.dp, end = OcSpace.xs, bottom = OcSpace.sm),
            )
        }
        if (expanded) {
            Column(Modifier.padding(bottom = OcSpace.sm)) {
                if (inputText.isNotBlank()) ToolBlock("Input", inputText, 14)
                if (error.isNotBlank()) ToolBlock("Error", error, 12)
                if (output.isNotBlank()) ToolBlock("Output", output.take(8000), 200)
            }
        }
    }
    if (viewerAt != null) ImagePager(images, viewerAt!!, onDismiss = { viewerAt = null })
}

@Composable
private fun ToolBlock(label: String, text: String, maxLines: Int) {
    val c = OcTheme.colors
    Text(
        label.uppercase(),
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        color = c.textSecondary,
        modifier = Modifier.padding(top = OcSpace.xs, bottom = OcSpace.xs),
    )
    Text(
        text,
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = c.textBody,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(OcRadius.control))
            .background(c.bg)
            .padding(OcSpace.sm),
    )
}

@Composable
private fun PartView(part: Part, onOpenFile: (String) -> Unit) {
    when (part.type) {
        "text" -> MarkdownText(markdown = part.text, modifier = Modifier.padding(bottom = OcSpace.xs))
        "snapshot" -> MutedLabel("snapshot ${part.snapshot}", modifier = Modifier.padding(vertical = OcSpace.xxs))
        "patch" -> MutedLabel("patch · ${part.files.size} file(s)", modifier = Modifier.padding(vertical = OcSpace.xxs))
        "compaction" -> MutedLabel("context compacted", modifier = Modifier.padding(vertical = OcSpace.xxs))
        "agent" -> Text(
            "⇄ subagent ${part.name}",
            color = OcTheme.colors.purple,
            style = dev.opencode.mobile.ui.theme.OcType.meta(),
            modifier = Modifier.padding(vertical = OcSpace.xxs),
        )
        "subtask" -> MutedLabel("subtask: ${part.description.ifEmpty { part.prompt }}", modifier = Modifier.padding(vertical = OcSpace.xxs))
        "retry" -> MutedLabel("retry attempt ${part.attempt}", modifier = Modifier.padding(vertical = OcSpace.xxs))
        "file" -> FilePart(part, onOpenFile)
    }
}

@Composable
private fun FilePart(part: Part, onOpenFile: (String) -> Unit) {
    val sourcePath = part.source?.get("path")?.let { it.toString().trim('"') }
    val display = part.filename ?: sourcePath ?: part.url
    if (part.mime.startsWith("image/") && (part.url.startsWith("data:") || RemoteImagePolicy.isAllowed(part.url))) {
        ImagePart(url = part.url, filename = display)
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = OcSize.touch)
                .clickable(enabled = sourcePath != null) { sourcePath?.let(onOpenFile) }
                .padding(vertical = OcSpace.xxs),
        ) {
            Icon(Icons.Filled.Description, contentDescription = null, tint = OcTheme.colors.link, modifier = Modifier.size(OcSize.iconSmall))
            Spacer(Modifier.width(OcSpace.sm))
            Text(
                display,
                color = OcTheme.colors.link,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ImagePart(url: String, filename: String) {
    val context = LocalContext.current.applicationContext
    val loaded by produceState<LoadedImage?>(initialValue = null, url) {
        value = LoadedImage(RemoteImages.load(context, url))
    }
    val image = loaded?.bitmap
    when {
        loaded == null -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = OcSpace.xs),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(OcSpace.sm))
            MutedLabel(filename)
        }
        image == null -> MutedLabel("Couldn't load image · $filename", modifier = Modifier.padding(vertical = OcSpace.xxs))
        else -> {
            var viewer by rememberSaveable(url) { mutableStateOf(false) }
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = filename,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = OcSpace.xs)
                    .clickable { viewer = true },
            )
            if (viewer) ImageViewerDialog(bitmap = image, filename = filename, onDismiss = { viewer = false })
        }
    }
}

private data class LoadedImage(val bitmap: android.graphics.Bitmap?)

fun contextLimitOf(models: List<ModelOption>, providerId: String?, modelId: String?): Long =
    models.firstOrNull { it.providerId == providerId && it.modelId == modelId }?.contextLimit ?: 0L

/** The turn byline's model name: resolved through the model list, else the short id. */
fun turnModelLabel(turn: ChatEntry.Turn, models: List<ModelOption>): String? {
    val info = turnModel(turn) ?: return null
    val resolved = models.firstOrNull { it.providerId == info.providerID && it.modelId == info.modelID }
    return resolved?.shortLabel
        ?: info.modelID?.ifBlank { info.providerID }
        ?: info.providerID
}

internal fun relativeTime(created: Long?): String {
    if (created == null || created <= 0L) return ""
    val now = System.currentTimeMillis()
    if (now - created < 60_000L) return "just now"
    return DateUtils.getRelativeTimeSpanString(created, now, DateUtils.MINUTE_IN_MILLIS).toString()
}
