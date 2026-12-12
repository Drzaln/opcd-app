package dev.opencode.mobile.ui.sessions

import androidx.compose.foundation.background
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.data.model.Session
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.SearchField
import dev.opencode.mobile.ui.common.SectionHeader
import dev.opencode.mobile.ui.common.SheetDivider
import dev.opencode.mobile.ui.common.focusRing
import dev.opencode.mobile.ui.common.shortenPath
import dev.opencode.mobile.ui.shell.LocalShellInfo
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme

/**
 * The project selector: the current folder once, a filter, Recent / All projects, the server
 * default and a custom path behind a 48 dp step. Selecting a row closes the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProjectSheet(
    projects: List<String>,
    recent: List<String>,
    current: String?,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    val c = OcTheme.colors
    var query by remember { mutableStateOf("") }
    var showCustom by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(current.orEmpty()) }
    val choices = remember(projects, recent, current, query) {
        projectChoices(projects, recent, current, query)
    }
    val customError = if (showCustom) customPathError(custom) else null

    OcSheet(title = "Project folder", onDismissRequest = onDismiss) {
        Text(
            current?.let { shortenPath(it, keep = 4) } ?: "Server default",
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            color = c.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = OcSpace.sm),
        )
        SearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = "Filter folders",
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(OcSpace.xs))
        val listMax = (LocalShellInfo.current.heightDp - 300).dp.coerceIn(96.dp, 340.dp)
        Column(
            Modifier.fillMaxWidth().heightIn(max = listMax).verticalScroll(rememberScrollState()),
        ) {
            if (choices.isEmpty) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = OcSpace.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        if (query.isBlank()) {
                            "No folders yet. Open one in opencode, or use a custom path below."
                        } else {
                            "No folders match \"${query.trim()}\"."
                        },
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = c.textSecondary,
                    )
                    if (query.isNotBlank()) {
                        TextButton(onClick = { query = "" }) { Text("Clear filter") }
                    }
                }
            } else {
                if (choices.recent.isNotEmpty()) {
                    SectionHeader("Recent")
                    choices.recent.forEach { path -> ProjectRow(path, current, onSelect) }
                }
                if (choices.all.isNotEmpty()) {
                    SectionHeader("All projects")
                    choices.all.forEach { path -> ProjectRow(path, current, onSelect) }
                }
            }
            SheetDivider(Modifier.padding(top = OcSpace.xs))
            SheetRow(
                icon = Icons.Filled.Computer,
                label = "Server default",
                supporting = "Use the folder opencode started in",
                selected = current.isNullOrBlank(),
                onClick = { onSelect(null) },
            )
            SheetDivider()
            if (!showCustom) {
                SheetRow(
                    icon = Icons.Filled.Edit,
                    label = "Use a custom path",
                    trailingIcon = Icons.Filled.Add,
                    onClick = {
                        custom = current.orEmpty()
                        showCustom = true
                    },
                )
            } else {
                Column(Modifier.padding(top = OcSpace.sm, bottom = OcSpace.xs)) {
                    OutlinedTextField(
                        value = custom,
                        onValueChange = { custom = it },
                        label = { Text("Folder path") },
                        placeholder = { Text("/Users/you/project") },
                        singleLine = true,
                        isError = customError != null,
                        supportingText = customError?.let { { Text(it) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = OcSpace.sm),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { showCustom = false }) { Text("Cancel") }
                        Spacer(Modifier.width(OcSpace.sm))
                        Button(
                            enabled = customError == null,
                            onClick = { onSelect(custom.trim()) },
                        ) { Text("Open folder") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectRow(path: String, current: String?, onSelect: (String?) -> Unit) {
    val isCurrent = path == current
    SheetRow(
        icon = Icons.Filled.Folder,
        label = folderName(path),
        // The current path is in the sheet header; don't repeat it on its own row.
        supporting = if (isCurrent) null else shortenPath(path, keep = 3),
        selected = isCurrent,
        onClick = { onSelect(path) },
    )
}

/** Branch list, switch, and create; there is no push action (the server exposes none). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BranchSheet(
    directory: String?,
    current: String?,
    branchKnown: Boolean,
    changedCount: Int?,
    branches: List<String>,
    loading: Boolean,
    running: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onClearError: () -> Unit,
    onCheckout: (String) -> Unit,
    onCreate: (String) -> Unit,
) {
    val c = OcTheme.colors
    var name by remember { mutableStateOf("") }
    val nameError = if (name.isBlank()) null else branchNameError(name, branches)
    val canCreate = name.isNotBlank() && nameError == null && !running

    OcSheet(title = "Switch branch", onDismissRequest = onDismiss) {
        Text(
            when {
                !current.isNullOrBlank() -> "${folderName(directory)} · $current"
                branchKnown -> "No git branch in ${folderName(directory)}"
                else -> "Branch unknown for ${folderName(directory)}"
            },
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            color = c.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (changedCount != null) {
            Text(
                when (changedCount) {
                    0 -> "Working tree clean"
                    1 -> "1 changed file in the working tree"
                    else -> "$changedCount changed files in the working tree"
                },
                fontSize = 11.sp,
                color = if (changedCount > 0) c.orange else c.textSecondary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (running) {
            Row(
                Modifier.padding(top = OcSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(OcSpace.sm))
                Text("Updating branch…", fontSize = 12.sp, color = c.textSecondary)
            }
        }
        Spacer(Modifier.height(OcSpace.sm))
        val listMax = (LocalShellInfo.current.heightDp - 320).dp.coerceIn(96.dp, 340.dp)
        Column(
            Modifier.fillMaxWidth().heightIn(max = listMax).verticalScroll(rememberScrollState()),
        ) {
            if (error != null) {
                Banner(error, error = true, onDismiss = onClearError)
                Spacer(Modifier.height(OcSpace.sm))
            }
            if (loading) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = OcSpace.lg),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            } else if (branches.isEmpty()) {
                Text(
                    when {
                        !current.isNullOrBlank() -> "No branches found."
                        branchKnown -> "This folder isn't a git repository."
                        else -> "Couldn't read the branch. Check the connection, then try again."
                    },
                    fontSize = 13.sp,
                    color = c.textSecondary,
                    modifier = Modifier.padding(vertical = OcSpace.lg),
                )
            } else {
                branches.forEach { branch ->
                    val isCurrent = branch == current
                    SheetRow(
                        icon = Icons.Filled.AccountTree,
                        label = branch,
                        selected = isCurrent,
                        enabled = !running && !isCurrent,
                        mono = true,
                        supporting = if (isCurrent) "Current branch" else null,
                        onClick = { onCheckout(branch) },
                    )
                }
            }
            SheetDivider(Modifier.padding(top = OcSpace.xs))
            Column(Modifier.padding(top = OcSpace.sm)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("New branch") },
                    placeholder = { Text("feat/new-branch") },
                    singleLine = true,
                    enabled = !running,
                    isError = nameError != null,
                    supportingText = nameError?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth().padding(top = OcSpace.xs), horizontalArrangement = Arrangement.End) {
                    Button(
                        enabled = canCreate,
                        onClick = {
                            val created = name.trim()
                            name = ""
                            onCreate(created)
                        },
                    ) {
                        if (running) {
                            CircularProgressIndicator(
                                Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = c.onAccent,
                            )
                            Spacer(Modifier.width(OcSpace.sm))
                        }
                        Text("Create branch")
                    }
                }
            }
        }
    }
}

/** Visible per-session actions: no action is long-press-only. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionActionsSheet(
    session: Session,
    shareSupported: Boolean,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onFork: () -> Unit,
    onShare: () -> Unit,
    onCopyLink: () -> Unit,
    onUnshare: () -> Unit,
    onDelete: () -> Unit,
    onDiff: () -> Unit,
) {
    val c = OcTheme.colors
    OcSheet(title = "Session actions", onDismissRequest = onDismiss) {
        Text(
            session.title.ifBlank { "Untitled session" },
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val meta = listOfNotNull(
            shortenPath(session.directory, keep = 3).takeIf { it.isNotBlank() },
            relativeTime(sessionTimestamp(session)).takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        if (meta.isNotBlank()) {
            Text(
                meta,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(OcSpace.sm))
        SheetAction(Icons.Filled.Edit, "Rename", onClick = onRename)
        SheetAction(Icons.AutoMirrored.Filled.CallSplit, "Fork session", onClick = onFork)
        when {
            !shareSupported -> SheetAction(
                icon = Icons.Filled.Share,
                label = "Share link",
                supporting = "Not available on opencode 2.x",
                enabled = false,
                onClick = {},
            )
            session.share?.url.isNullOrBlank() -> SheetAction(
                icon = Icons.Filled.Share,
                label = "Share link",
                onClick = onShare,
            )
            else -> {
                SheetAction(Icons.Filled.Link, "Copy share link", onClick = onCopyLink)
                SheetAction(Icons.Filled.LinkOff, "Unshare", onClick = onUnshare)
            }
        }
        SheetDivider(Modifier.padding(vertical = OcSpace.xs))
        SheetAction(Icons.Filled.Difference, "View diff", onClick = onDiff)
        SheetAction(
            icon = Icons.Filled.DeleteOutline,
            label = "Delete session",
            danger = true,
            onClick = onDelete,
        )
    }
}

/** A 48 dp action row with an optional second line and trailing glyph. */
@Composable
internal fun SheetAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    danger: Boolean = false,
    supporting: String? = null,
    trailingIcon: ImageVector? = null,
) {
    val c = OcTheme.colors
    val color = when {
        !enabled -> c.faint
        danger -> c.red
        else -> c.textPrimary
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = OcSize.touch)
            .clip(RoundedCornerShape(OcRadius.control))
            .semantics(mergeDescendants = true) {}
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = OcSpace.sm, vertical = OcSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) color else c.faint, modifier = Modifier.size(OcSize.icon))
        Spacer(Modifier.width(OcSpace.md))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = color)
            if (supporting != null) {
                Text(
                    supporting,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = c.textSecondary,
                    maxLines = 2,
                )
            }
        }
        if (trailingIcon != null) {
            Icon(trailingIcon, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(OcSize.iconSmall))
        }
    }
}

/** A selectable 48 dp row used by the project and branch sheets. */
@Composable
private fun SheetRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    selected: Boolean = false,
    enabled: Boolean = true,
    supporting: String? = null,
    mono: Boolean = false,
    trailingIcon: ImageVector? = null,
) {
    val c = OcTheme.colors
    val tint = when {
        selected -> c.link
        !enabled -> c.faint
        else -> c.textSecondary
    }
    val labelColor = when {
        selected -> c.link
        enabled -> c.textPrimary
        else -> c.faint
    }
    val supportingColor = if (enabled || selected) c.textSecondary else c.faint
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = OcSize.touch)
            .clip(RoundedCornerShape(OcRadius.control))
            .background(if (selected) c.accentSoft else Color.Transparent)
            .focusRing(RoundedCornerShape(OcRadius.control))
            .semantics(mergeDescendants = true) {}
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = OcSpace.md, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(OcSize.icon))
        Spacer(Modifier.width(OcSpace.md))
        Column(Modifier.weight(1f)) {
            Text(
                label,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (supporting != null) {
                Text(
                    supporting,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = supportingColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Spacer(Modifier.width(OcSpace.sm))
            Icon(Icons.Filled.Check, contentDescription = null, tint = c.link, modifier = Modifier.size(OcSize.iconSmall))
        } else if (trailingIcon != null) {
            Spacer(Modifier.width(OcSpace.sm))
            Icon(trailingIcon, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(OcSize.iconSmall))
        }
    }
}
