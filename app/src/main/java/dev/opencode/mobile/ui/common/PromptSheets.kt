package dev.opencode.mobile.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.data.model.PermissionRequest
import dev.opencode.mobile.data.model.QuestionInfo
import dev.opencode.mobile.data.model.QuestionRequest
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Permission decisions in the wire form both API generations (and the notification actions) use:
 * `once`, `always`, `reject`. Keeping the mapping here makes the sheet and tests agree.
 */
enum class PermissionDecision(val wire: String) {
    ONCE("once"),
    ALWAYS("always"),
    DENY("reject"),
    ;

    companion object {
        fun fromWire(value: String?): PermissionDecision? = entries.firstOrNull { it.wire == value }
    }
}

/** Pure answer construction for question sheets, so single/multi/custom validation is testable. */
object PromptAnswers {
    fun answer(question: QuestionInfo, selected: Set<String>, custom: String): List<String> {
        val chosen = LinkedHashSet<String>()
        if (!question.multiple) {
            val typed = custom.trim()
            if (question.custom && typed.isNotEmpty()) return listOf(typed)
            question.options.firstOrNull { it.label in selected }?.let { chosen += it.label }
            return chosen.toList()
        }
        for (option in question.options) {
            if (option.label in selected) chosen += option.label
        }
        val typed = custom.trim()
        if (question.custom && typed.isNotEmpty()) chosen += typed
        return chosen.toList()
    }

    fun build(
        questions: List<QuestionInfo>,
        selected: List<Set<String>>,
        custom: List<String>,
    ): List<List<String>> = questions.mapIndexed { index, question ->
        answer(question, selected.getOrElse(index) { emptySet() }, custom.getOrElse(index) { "" })
    }

    fun unanswered(
        questions: List<QuestionInfo>,
        selected: List<Set<String>>,
        custom: List<String>,
    ): List<Int> = build(questions, selected, custom).mapIndexedNotNull { index, answers ->
        index.takeIf { answers.isEmpty() }
    }

    fun canSubmit(
        questions: List<QuestionInfo>,
        selected: List<Set<String>>,
        custom: List<String>,
    ): Boolean = questions.isNotEmpty() && unanswered(questions, selected, custom).isEmpty()

    /** "+2 more waiting" for the sheet header, null when this is the only pending prompt. */
    fun pendingLabel(pending: Int): String? = if (pending > 1) "${pending - 1} more waiting" else null
}

/** Command/details extraction for the permission sheet; pure so the JSON shape is covered by tests. */
object PromptDetails {
    fun command(request: PermissionRequest): String? {
        val value = (request.metadata?.get("command") as? JsonPrimitive)?.contentOrNull
        return value?.trim()?.trim('"')?.takeIf { it.isNotBlank() }
    }

    fun description(request: PermissionRequest): String? {
        val value = (request.metadata?.get("description") as? JsonPrimitive)?.contentOrNull
        return value?.trim()?.trim('"')?.takeIf { it.isNotBlank() }
    }

    fun patterns(request: PermissionRequest): List<String> =
        request.patterns.map { it.trim() }.filter { it.isNotBlank() }

    fun always(request: PermissionRequest): List<String> =
        request.always.map { it.trim() }.filter { it.isNotBlank() }
}

/**
 * Blocking permission prompt: what is being asked, the command/patterns it applies to, how many
 * more prompts are waiting, and 48 dp Allow once / Always allow / Deny buttons. It cannot be
 * swiped or scrim-dismissed, so the turn stays blocked until the user decides.
 */
@Composable
fun PermissionSheet(
    request: PermissionRequest,
    pending: Int,
    onRespond: (String) -> Unit,
) {
    val c = OcTheme.colors
    var choice by remember(request.id) { mutableStateOf<PermissionDecision?>(null) }
    val command = remember(request.id) { PromptDetails.command(request) }
    val description = remember(request.id) { PromptDetails.description(request) }
    val patterns = remember(request.id) { PromptDetails.patterns(request) }
    val always = remember(request.id) { PromptDetails.always(request) }

    fun respond(decision: PermissionDecision) {
        if (choice != null) return
        choice = decision
        onRespond(decision.wire)
    }

    PromptSheet(
        icon = Icons.Filled.Shield,
        tint = c.orange,
        title = "Permission requested",
        meta = request.type.takeIf { it.isNotBlank() } ?: "opencode needs your approval",
        pending = pending,
    ) {
        Text(
            request.label,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.textPrimary,
        )
        if (description != null) {
            Text(
                description,
                style = OcType.body(),
                color = c.textBody,
                modifier = Modifier.padding(top = OcSpace.xs),
            )
        }
        if (command != null) {
            PromptSection("Command")
            PromptCode(command)
        }
        if (patterns.isNotEmpty()) {
            PromptSection(if (patterns.size == 1) "Pattern" else "Patterns")
            PromptCode(patterns.joinToString("\n"))
        }
        if (always.isNotEmpty()) {
            PromptSection("Always allows")
            Text(
                always.joinToString(", "),
                style = OcType.body(),
                color = c.textSecondary,
            )
        }
        Spacer(Modifier.height(OcSpace.md))
        Text(
            "The current turn stays paused until you answer.",
            style = OcType.meta(),
            color = c.textSecondary,
        )
        Spacer(Modifier.height(OcSpace.lg))
        Button(
            onClick = { respond(PermissionDecision.ONCE) },
            enabled = choice == null,
            shape = RoundedCornerShape(OcRadius.control),
            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
            modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
        ) { Text("Allow once", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        Spacer(Modifier.height(OcSpace.sm))
        Button(
            onClick = { respond(PermissionDecision.ALWAYS) },
            enabled = choice == null,
            shape = RoundedCornerShape(OcRadius.control),
            colors = ButtonDefaults.buttonColors(containerColor = c.surfaceVariant, contentColor = c.textPrimary),
            modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
        ) { Text("Always allow", fontSize = 14.sp) }
        Spacer(Modifier.height(OcSpace.sm))
        OutlinedButton(
            onClick = { respond(PermissionDecision.DENY) },
            enabled = choice == null,
            shape = RoundedCornerShape(OcRadius.control),
            border = androidx.compose.foundation.BorderStroke(1.dp, c.control),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = c.red),
            modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
        ) { Text("Deny", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        if (choice != null) {
            Text(
                "Waiting for the server…",
                style = OcType.meta(),
                color = c.textSecondary,
                modifier = Modifier.padding(top = OcSpace.sm).fillMaxWidth(),
            )
        }
    }
}

/**
 * Blocking agent question: single or multiple choice plus a free-text answer. Submit stays disabled
 * until every question has an answer; Reject sends the explicit rejection. 48 dp targets and
 * selectable/radio semantics for TalkBack.
 */
@Composable
fun QuestionSheet(
    request: QuestionRequest,
    pending: Int,
    onSubmit: (List<List<String>>) -> Unit,
    onDismiss: () -> Unit,
) {
    val selections = remember(request.id) {
        mutableStateListOf(*Array(request.questions.size) { emptySet<String>() })
    }
    val customs = remember(request.id) { mutableStateListOf(*Array(request.questions.size) { "" }) }
    var sent by remember(request.id) { mutableStateOf(false) }
    val c = OcTheme.colors
    val answers = PromptAnswers.build(request.questions, selections, customs)
    val missing = PromptAnswers.unanswered(request.questions, selections, customs)
    val canSubmit = !sent && PromptAnswers.canSubmit(request.questions, selections, customs)

    PromptSheet(
        icon = Icons.AutoMirrored.Filled.HelpOutline,
        tint = c.link,
        title = "Question from opencode",
        meta = "The agent is waiting for an answer",
        pending = pending,
    ) {
        if (request.questions.isEmpty()) {
            Text("This request has no questions.", style = OcType.body(), color = c.textSecondary)
            Spacer(Modifier.height(OcSpace.lg))
            OutlinedButton(
                onClick = { sent = true; onDismiss() },
                enabled = !sent,
                shape = RoundedCornerShape(OcRadius.control),
                border = androidx.compose.foundation.BorderStroke(1.dp, c.control),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = c.textPrimary),
                modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
            ) { Text("Reject") }
            return@PromptSheet
        }
        for ((index, question) in request.questions.withIndex()) {
            if (index > 0) {
                Spacer(Modifier.height(OcSpace.lg))
                SheetDivider()
                Spacer(Modifier.height(OcSpace.lg))
            }
            if (question.header.isNotBlank()) {
                Text(
                    question.header.uppercase(),
                    style = OcType.section(),
                    color = c.link,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(OcSpace.xs))
            }
            Text(
                question.question,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                color = c.textPrimary,
            )
            Text(
                buildString {
                    append(if (question.multiple) "Select one or more." else "Select one.")
                    if (question.custom) append(" Or type your own.")
                },
                style = OcType.meta(),
                color = c.textSecondary,
                modifier = Modifier.padding(top = OcSpace.xxs),
            )
            Spacer(Modifier.height(OcSpace.xs))
            val optionsModifier = if (question.multiple) Modifier else Modifier.selectableGroup()
            Column(optionsModifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OcSpace.xs)) {
                for (option in question.options) {
                    val selected = option.label in selections[index]
                    OptionRow(
                        label = option.label,
                        description = option.description,
                        selected = selected,
                        multiple = question.multiple,
                        enabled = !sent,
                        onToggle = {
                            val current = selections[index]
                            selections[index] = if (question.multiple) {
                                if (selected) current - option.label else current + option.label
                            } else {
                                setOf(option.label)
                            }
                        },
                    )
                }
            }
            if (question.custom) {
                OutlinedTextField(
                    value = customs[index],
                    onValueChange = { customs[index] = it },
                    placeholder = { Text("Or type your own answer") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = OcSpace.sm)
                        .semantics {
                            contentDescription = "Custom answer for ${question.header.ifBlank { question.question }}"
                        },
                    enabled = !sent,
                    shape = Ui.controlShape,
                    maxLines = 3,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = c.bg,
                        unfocusedContainerColor = c.bg,
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.control,
                        cursorColor = c.link,
                    ),
                )
                if (!question.multiple) {
                    Text(
                        "Typing your own answer replaces the selected option.",
                        style = OcType.meta(),
                        color = c.faint,
                        modifier = Modifier.padding(top = OcSpace.xxs),
                    )
                }
            }
        }
        Spacer(Modifier.height(OcSpace.lg))
        if (missing.isNotEmpty()) {
            Text(
                if (request.questions.size == 1) "Choose an answer or type one to continue."
                else "${missing.size} of ${request.questions.size} questions still need an answer.",
                style = OcType.meta(),
                color = c.textSecondary,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(OcSpace.sm))
        }
        Button(
            onClick = {
                if (sent) return@Button
                sent = true
                onSubmit(answers)
            },
            enabled = canSubmit,
            shape = RoundedCornerShape(OcRadius.control),
            colors = ButtonDefaults.buttonColors(
                containerColor = c.accent,
                contentColor = c.onAccent,
                disabledContainerColor = c.surfaceVariant,
                disabledContentColor = c.textSecondary,
            ),
            contentPadding = PaddingValues(horizontal = OcSpace.lg),
            modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
        ) { Text(if (sent) "Sending answer…" else "Send answer", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        Spacer(Modifier.height(OcSpace.xs))
        TextButton(
            onClick = { if (!sent) { sent = true; onDismiss() } },
            enabled = !sent,
            modifier = Modifier.fillMaxWidth().heightIn(min = OcSize.touch),
        ) { Text("Reject request", color = c.red) }
    }
}

@Composable
private fun OptionRow(
    label: String,
    description: String,
    selected: Boolean,
    multiple: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control)
    val toggle = if (multiple) {
        Modifier.toggleable(value = selected, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
    } else {
        Modifier.selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onToggle)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = OcSize.touch)
            .clip(shape)
            .background(if (selected) c.accentSoft else c.bg)
            .border(1.dp, if (selected) c.accent else c.control, shape)
            .focusRing(shape)
            .then(toggle)
            .padding(horizontal = OcSpace.sm, vertical = OcSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (multiple) {
            Checkbox(
                checked = selected,
                onCheckedChange = null,
                enabled = enabled,
                modifier = Modifier.padding(horizontal = OcSpace.sm),
                colors = CheckboxDefaults.colors(checkedColor = c.accent, checkmarkColor = c.onAccent),
            )
        } else {
            RadioButton(
                selected = selected,
                onClick = null,
                enabled = enabled,
                modifier = Modifier.padding(horizontal = OcSpace.sm),
                colors = RadioButtonDefaults.colors(selectedColor = c.accent, unselectedColor = c.control),
            )
        }
        Column(Modifier.weight(1f).padding(end = OcSpace.sm)) {
            Text(
                label,
                style = OcType.body(),
                fontWeight = if (selected) FontWeight.SemiBold else null,
                color = c.textPrimary,
            )
            if (description.isNotBlank()) {
                Text(description, fontSize = 12.sp, lineHeight = 16.sp, color = c.textSecondary)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PromptSheet(
    icon: ImageVector,
    tint: Color,
    title: String,
    meta: String,
    pending: Int,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = OcTheme.colors
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden },
    )
    ModalBottomSheet(
        onDismissRequest = {},
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = OcRadius.sheet, topEnd = OcRadius.sheet),
        containerColor = c.popup,
        contentColor = c.textPrimary,
        scrimColor = c.scrim,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = OcSpace.md, bottom = OcSpace.xs)
                    .size(width = OcSize.sheetHandleWidth, height = OcSize.sheetHandleHeight)
                    .clip(CircleShape)
                    .background(c.borderSoft),
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(start = OcSpace.xl, end = OcSpace.xl, bottom = OcSpace.xl),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(tint.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(OcSize.icon))
                }
                Spacer(Modifier.width(OcSpace.md))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = OcType.appBarTitle(),
                        color = c.textPrimary,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        meta,
                        style = OcType.meta(),
                        color = c.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PromptAnswers.pendingLabel(pending)?.let { more ->
                    Spacer(Modifier.width(OcSpace.sm))
                    StatusPill(more, c.orange, dot = false)
                }
            }
            Spacer(Modifier.height(OcSpace.lg))
            content()
        }
    }
}

@Composable
private fun PromptSection(label: String) {
    Text(
        label.uppercase(),
        style = OcType.section(),
        color = OcTheme.colors.faint,
        modifier = Modifier.padding(top = OcSpace.md, bottom = OcSpace.xxs),
    )
}

@Composable
private fun PromptCode(text: String) {
    val c = OcTheme.colors
    Text(
        text,
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = c.textBody,
        maxLines = 10,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(OcRadius.control))
            .background(c.bg)
            .border(1.dp, c.borderSoft, RoundedCornerShape(OcRadius.control))
            .padding(OcSpace.sm),
    )
}
