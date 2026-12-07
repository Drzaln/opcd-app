package dev.opencode.mobile.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import dev.opencode.mobile.ui.theme.OcType

/**
 * The app's small design system: one look for empty screens, segmented choices, status pills and
 * section headers, so every screen reads the same. Sizes come from [OcSize]/[OcSpace]: 16 dp screen
 * gutter, 12 dp card radius, 8 dp control radius, 48 dp minimum interactive target.
 */
object Ui {
    val gutter = OcSpace.screen
    val cardShape = RoundedCornerShape(OcRadius.card)
    val controlShape = RoundedCornerShape(OcRadius.control)
    /** Widest a single column of cards/forms gets on tablets; beyond it lines get hard to scan. */
    val readableWidth = OcSize.readableWidth
}

/** Fills the space but keeps the content a centered column no wider than [Ui.readableWidth]. */
fun Modifier.readableWidth(): Modifier = this
    .wrapContentWidth(Alignment.CenterHorizontally)
    .widthIn(max = Ui.readableWidth)

/** Caps chat turns at the prototype's 720 dp measure, centred on tablets. */
fun Modifier.chatMeasure(): Modifier = this
    .wrapContentWidth(Alignment.CenterHorizontally)
    .widthIn(max = OcSize.chatMeasure)

/**
 * A centered empty / not-ready state: tinted icon, title, one or two lines of help and an optional
 * action. Use it instead of a bare line of grey text.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    tint: Color = OcTheme.colors.link,
) {
    val c = OcTheme.colors
    Column(
        modifier.padding(horizontal = OcSpace.xxl, vertical = OcSpace.xl).widthIn(max = 420.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(tint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(28.dp)) }
        Spacer(Modifier.height(OcSpace.lg))
        Text(
            title,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        if (body != null) {
            Spacer(Modifier.height(OcSpace.xs + 2.dp))
            Text(body, fontSize = 13.sp, lineHeight = 19.sp, color = c.textSecondary, textAlign = TextAlign.Center)
        }
        if (action != null && onAction != null) {
            Spacer(Modifier.height(OcSpace.xl - 4.dp))
            Button(onClick = onAction) { Text(action) }
        }
    }
}

/**
 * A segmented control (tabs inside a panel, filter modes): a rounded track with the selected
 * segment raised. Each segment keeps a 48 dp touch target while the visual thumb stays compact.
 * [labels] and [badges] line up by index; a badge shows a small count or dot.
 */
@Composable
fun Segmented(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    badges: List<String?> = emptyList(),
) {
    val c = OcTheme.colors
    Row(
        modifier
            .clip(Ui.controlShape)
            .background(c.surfaceVariant.copy(alpha = 0.6f))
            .heightIn(min = OcSize.touch)
            .padding(horizontal = 3.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val thumb by animateColorAsState(if (on) c.bg else Color.Transparent, label = "segment")
            Box(
                Modifier
                    .fillMaxHeight()
                    .selectable(selected = on, role = Role.RadioButton) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier
                        .fillMaxHeight()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(OcRadius.control - 2.dp))
                        .background(thumb)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        label,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (on) c.textPrimary else c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    badges.getOrNull(i)?.let { b ->
                        Spacer(Modifier.size(6.dp))
                        if (b.isEmpty()) Box(Modifier.size(6.dp).clip(CircleShape).background(c.warning))
                        else Text(
                            b, fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = c.errorText,
                            modifier = Modifier.clip(RoundedCornerShape(OcRadius.control))
                                .background(c.errorBg).padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }
}

/** A small rounded status label with a colored dot ("Running", "Booted", "slim"). */
@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier, dot: Boolean = true) {
    Row(
        modifier.clip(CircleShape).background(color.copy(alpha = 0.14f))
            .padding(horizontal = OcSpace.sm, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
            Spacer(Modifier.size(5.dp))
        }
        Text(text, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

/** An uppercase section label above a group of cards, with an optional trailing action. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    val c = OcTheme.colors
    Row(
        modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = OcSpace.sm, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text.uppercase(),
            style = OcType.section(),
            color = c.faint,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke(this)
    }
}

/** Low-emphasis one-line label (metadata, counts, captions). */
@Composable
fun MutedLabel(text: String, modifier: Modifier = Modifier, style: TextStyle = OcType.meta()) {
    Text(text, modifier = modifier, style = style, color = OcTheme.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** A thin bordered surface with the card radius: groups related rows. */
@Composable
fun OcCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = OcTheme.colors
    Column(
        modifier.fillMaxWidth().clip(Ui.cardShape).background(c.surface)
            .border(1.dp, c.border, Ui.cardShape),
    ) { content() }
}

/**
 * A banner (error or info) shown under a top bar or panel header. It announces itself to TalkBack
 * (`liveRegion`), offers an optional named action and an optional dismiss button — never a
 * whole-surface invisible tap target.
 */
@Composable
fun Banner(
    text: String,
    error: Boolean,
    onDismiss: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = OcTheme.colors
    Row(
        modifier.fillMaxWidth()
            .clip(Ui.cardShape)
            .background(if (error) c.errorBg else c.surfaceVariant.copy(alpha = 0.6f))
            .border(1.dp, if (error) c.red.copy(alpha = 0.35f) else c.borderSoft, Ui.cardShape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 12.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (error) Icons.Outlined.ErrorOutline else Icons.Outlined.Info,
            contentDescription = null,
            tint = if (error) c.errorText else c.textSecondary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = if (error) c.errorText else c.textBody,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 10.dp, end = 4.dp),
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 12.dp)) {
                Text(actionLabel, maxLines = 1)
            }
        }
        if (onDismiss != null) {
            OcIconButton(Icons.Filled.Close, contentDescription = "Dismiss", onClick = onDismiss)
        }
    }
}

/** "Offline · showing the copy saved 3 hours ago" — when a screen fell back to its saved copy. */
@Composable
fun SavedCopyNote(savedAt: Long, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val ago = android.text.format.DateUtils.getRelativeTimeSpanString(
        savedAt,
        System.currentTimeMillis(),
        android.text.format.DateUtils.MINUTE_IN_MILLIS,
    )
    Banner(
        "Can't reach the server · showing the copy saved $ago.",
        error = false,
        onAction = onRetry,
        actionLabel = "Retry",
        modifier = modifier,
    )
}
