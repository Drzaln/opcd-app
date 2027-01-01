package dev.opencode.mobile.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.data.model.Agent
import dev.opencode.mobile.data.model.Command
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcTags
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.common.chatMeasure
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType

/**
 * The composer card: auto-growing text, queue-while-busy, send/stop, slash commands, attachments
 * and labelled agent/model/reasoning chips that show the effective value when nothing is picked.
 * The 48 dp action and navigation-bar padding keep it reachable and clear of the keyboard.
 */
@Composable
internal fun ChatComposer(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    busy: Boolean,
    enabled: Boolean,
    queued: Int,
    onCancelQueued: () -> Unit,
    commands: List<Command>,
    agents: List<Agent>,
    models: List<ModelOption>,
    selectedAgent: String?,
    selectedModel: ModelOption?,
    selectedVariant: String?,
    effectiveAgent: String?,
    effectiveModel: String?,
    effectiveModelOption: ModelOption?,
    effectiveVariant: String? = null,
    onSelectAgent: (String?) -> Unit,
    onSelectModel: (ModelOption?) -> Unit,
    onSelectVariant: (String?) -> Unit,
    attachments: List<Attachment>,
    onRemoveAttachment: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onPickFile: () -> Unit,
    onSketch: () -> Unit,
    slots: ChatSlots,
    modifier: Modifier = Modifier,
    /** False when the host layout already pads for the navigation bar (the Code dock). */
    navigationBarsInset: Boolean = true,
) {
    val c = OcTheme.colors
    val canSend = enabled && (value.isNotBlank() || attachments.isNotEmpty())
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val inset = if (navigationBarsInset) Modifier.navigationBarsPadding() else Modifier
    Surface(color = c.bg, modifier = modifier.then(inset)) {
        Column(
            Modifier
                .fillMaxWidth()
                .chatMeasure()
                .padding(OcSpace.sm),
        ) {
            if (queued > 0 && !busy) {
                Row(Modifier.fillMaxWidth().padding(horizontal = OcSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill("$queued queued", c.orange)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onCancelQueued, modifier = Modifier.heightIn(min = OcSize.touch)) {
                        Text("Cancel queued", color = c.red)
                    }
                }
            }
            SlashSuggestions(value = value, commands = commands, onPick = { onValueChange("/${it.name} ") })
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(OcRadius.composer))
                    .background(c.surface)
                    .border(1.dp, c.control, RoundedCornerShape(OcRadius.composer))
                    .padding(OcSpace.lg),
            ) {
                if (attachments.isNotEmpty()) {
                    val override = slots.composerAttachments
                    if (override != null) {
                        override(attachments, onRemoveAttachment)
                    } else {
                        AttachmentChips(attachments, onRemoveAttachment)
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    if (commands.isNotEmpty() && !busy) {
                        CommandMenu(commands = commands, onPick = { name -> onValueChange("/$name ") })
                    }
                    AttachMenu(enabled = enabled, onPickPhoto = onPickPhoto, onPickFile = onPickFile, onSketch = onSketch)
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = OcSize.touch, max = 160.dp)
                            .testTag(OcTags.CHAT_INPUT)
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                if (event.key == Key.Enter && (event.isCtrlPressed || event.isMetaPressed) && !event.isAltPressed) {
                                    if (canSend) onSend()
                                    return@onPreviewKeyEvent true
                                }
                                if (event.key == Key.Escape) {
                                    focusManager.clearFocus()
                                    keyboard?.hide()
                                    return@onPreviewKeyEvent true
                                }
                                false
                            }
                            .padding(horizontal = OcSpace.xs, vertical = 12.dp),
                        textStyle = OcType.body().copy(fontSize = 15.sp, lineHeight = 22.sp, color = c.textPrimary),
                        maxLines = 7,
                        cursorBrush = SolidColor(c.link),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Default,
                        ),
                        decorationBox = { inner ->
                            Box {
                                if (value.isEmpty()) {
                                    Text(
                                        if (busy) "opencode is working… you can queue a message" else "Message opencode",
                                        fontSize = 15.sp,
                                        lineHeight = 22.sp,
                                        color = c.textSecondary,
                                        maxLines = 2,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                    if (busy) {
                        FilledIconButton(
                            onClick = onStop,
                            modifier = Modifier.size(OcSize.touch).testTag(OcTags.CHAT_STOP).focusRing(RoundedCornerShape(14.dp)),
                            shape = RoundedCornerShape(14.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = c.red,
                                contentColor = c.onAccent,
                            ),
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = "Stop", modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(OcSpace.md))
                    }
                    FilledIconButton(
                        onClick = onSend,
                        enabled = canSend,
                        modifier = Modifier.size(OcSize.touch).testTag(OcTags.CHAT_SEND).focusRing(RoundedCornerShape(14.dp)),
                        shape = RoundedCornerShape(14.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = c.accent,
                            contentColor = c.onAccent,
                            disabledContainerColor = c.accent,
                            disabledContentColor = c.onAccent,
                        ),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", modifier = Modifier.size(20.dp))
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = OcSpace.sm),
                    horizontalArrangement = Arrangement.spacedBy(OcSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (queued > 0 && busy) StatusPill("$queued queued", c.orange)
                    if (agents.isNotEmpty()) {
                        SelectionChip(
                            label = "Agent",
                            fallbackLabel = effectiveAgent ?: "Default",
                            defaultLabel = "Default agent",
                            options = agents,
                            optionLabel = { it.name },
                            selected = agents.firstOrNull { it.name == selectedAgent },
                            effective = agents.firstOrNull { it.name == effectiveAgent },
                            onSelect = { agent -> onSelectAgent(agent?.name) },
                        )
                    }
                    if (models.isNotEmpty()) {
                        SelectionChip(
                            label = "Model",
                            fallbackLabel = effectiveModel ?: "Default",
                            defaultLabel = "Default model",
                            options = models,
                            optionLabel = { it.label },
                            selected = selectedModel,
                            selectedLabel = { it.shortLabel },
                            effective = effectiveModelOption,
                            onSelect = onSelectModel,
                        )
                    }
                    val variants = (selectedModel ?: effectiveModelOption)?.variants.orEmpty()
                    if (variants.isNotEmpty()) {
                        SelectionChip(
                            label = "Reasoning",
                            fallbackLabel = "Default",
                            defaultLabel = "Default reasoning",
                            options = variants,
                            optionLabel = { it },
                            selected = selectedModel?.let { ReasoningVariants.effective(selectedVariant, variants) },
                            effective = if (selectedModel == null) ReasoningVariants.effective(effectiveVariant, variants) else null,
                            onSelect = onSelectVariant,
                        )
                    }
                }
                slots.composerFooter?.let { footer ->
                    Box(Modifier.fillMaxWidth().padding(top = OcSpace.sm)) { footer() }
                }
            }
        }
    }
}

@Composable
private fun AttachmentChips(attachments: List<Attachment>, onRemove: (String) -> Unit) {
    val c = OcTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(bottom = OcSpace.sm),
        horizontalArrangement = Arrangement.spacedBy(OcSpace.xs),
    ) {
        for (attachment in attachments) {
            Row(
                Modifier
                    .heightIn(min = OcSize.touch)
                    .clip(RoundedCornerShape(OcRadius.control))
                    .background(c.surfaceVariant)
                    .padding(start = OcSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.AttachFile, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(OcSize.iconSmall))
                Spacer(Modifier.width(OcSpace.xs))
                Text(
                    attachment.name,
                    fontSize = 12.sp,
                    color = c.textBody,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 150.dp),
                )
                OcIconButton(
                    Icons.Filled.Close,
                    contentDescription = "Remove ${attachment.name}",
                    onClick = { onRemove(attachment.uri) },
                )
            }
        }
    }
}

@Composable
private fun SlashSuggestions(value: String, commands: List<Command>, onPick: (Command) -> Unit) {
    val query = commandQuery(value) ?: return
    val matches = remember(commands, query) { matchingCommands(commands, query) }
    if (matches.isEmpty()) return
    val c = OcTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = OcSpace.xs, vertical = OcSpace.xs),
        horizontalArrangement = Arrangement.spacedBy(OcSpace.xs),
    ) {
        for (command in matches) {
            Row(
                Modifier
                    .heightIn(min = OcSize.touch)
                    .clip(RoundedCornerShape(OcRadius.control))
                    .background(c.surface)
                    .border(1.dp, c.borderSoft, RoundedCornerShape(OcRadius.control))
                    .clickable(role = Role.Button) { onPick(command) }
                    .padding(horizontal = OcSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("/${command.name}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, color = c.textPrimary)
                if (!command.description.isNullOrBlank()) {
                    Spacer(Modifier.width(OcSpace.sm))
                    Text(
                        command.description,
                        fontSize = 11.sp,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 180.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SlashButton(commands: List<Command>, onPick: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val c = OcTheme.colors
    Box {
        Box(
            Modifier
                .size(OcSize.touch)
                .clip(RoundedCornerShape(OcRadius.control))
                .focusRing()
                .clickable(role = Role.Button, onClickLabel = "Slash commands") { expanded = true }
                .padding(2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("/", fontSize = 17.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = c.textSecondary)
        }
        CommandDropdown(expanded = expanded, commands = commands, onDismiss = { expanded = false }, onPick = {
            expanded = false
            onPick(it)
        })
    }
}

@Composable
private fun CommandMenu(commands: List<Command>, onPick: (String) -> Unit) {
    SlashButton(commands, onPick)
}

@Composable
private fun CommandDropdown(expanded: Boolean, commands: List<Command>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val c = OcTheme.colors
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        for (command in commands) {
            DropdownMenuItem(
                text = {
                    Column {
                        Text("/${command.name}", fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                        if (!command.description.isNullOrBlank()) {
                            Text(
                                command.description,
                                fontSize = 11.sp,
                                color = c.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                onClick = { onPick(command.name) },
            )
        }
    }
}

@Composable
private fun AttachMenu(
    enabled: Boolean,
    onPickPhoto: () -> Unit,
    onPickFile: () -> Unit,
    onSketch: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OcIconButton(
            Icons.Filled.AttachFile,
            contentDescription = "Attach",
            enabled = enabled,
            onClick = { expanded = true },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Photos") }, onClick = { expanded = false; onPickPhoto() })
            DropdownMenuItem(text = { Text("Files") }, onClick = { expanded = false; onPickFile() })
            DropdownMenuItem(text = { Text("Sketch") }, onClick = { expanded = false; onSketch() })
        }
    }
}

@Composable
private fun <T> SelectionChip(
    label: String,
    fallbackLabel: String? = null,
    defaultLabel: String = "Default",
    options: List<T>,
    optionLabel: (T) -> String,
    selected: T?,
    onSelect: (T?) -> Unit,
    selectedLabel: (T) -> String = optionLabel,
    /** The value the session is actually using when [selected] is null (checked in the menu). */
    effective: T? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val c = OcTheme.colors
    val checked = selected ?: effective
    Box {
        Row(
            Modifier
                .heightIn(min = OcSize.touch)
                .clip(RoundedCornerShape(OcRadius.control))
                .background(c.surfaceVariant)
                .focusRing()
                .clickable(role = Role.Button) { expanded = true }
                .padding(start = OcSpace.md, end = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, fontSize = 11.sp, color = c.textSecondary)
            Spacer(Modifier.width(OcSpace.xs + 2.dp))
            Text(
                (selected ?: effective)?.let(selectedLabel) ?: fallbackLabel ?: defaultLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected != null) c.textPrimary else c.textBody,
                modifier = Modifier.widthIn(max = 160.dp),
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(defaultLabel) },
                onClick = { onSelect(null); expanded = false },
                leadingIcon = { if (checked == null) Icon(Icons.Filled.Check, contentDescription = "selected") },
            )
            val ordered = if (checked != null) listOf(checked) + options.filterNot { it == checked } else options
            for (option in ordered) {
                DropdownMenuItem(
                    text = { Text(optionLabel(option), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = { onSelect(option); expanded = false },
                    leadingIcon = {
                        if (option == checked) Icon(Icons.Filled.Check, contentDescription = "selected")
                    },
                )
            }
        }
    }
}
