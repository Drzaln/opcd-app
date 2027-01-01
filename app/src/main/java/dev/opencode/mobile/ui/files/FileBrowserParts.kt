package dev.opencode.mobile.ui.files

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.OpenCodeApp
import dev.opencode.mobile.data.net.FileOpsScripts
import dev.opencode.mobile.data.net.ServerConfig
import dev.opencode.mobile.download.FileDownloadLogic
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcTheme

internal enum class NameKind { NEW_FILE, NEW_FOLDER, RENAME }

internal data class NameTarget(
    val kind: NameKind,
    val parentDir: String,
    val node: dev.opencode.mobile.data.model.FileNode? = null,
)

/** Quiet per-type tint so a long listing scans faster (code blue, data amber, docs grey). */
@Composable
internal fun fileTint(name: String): Color {
    val c = OcTheme.colors
    return when (name.substringAfterLast('.', "").lowercase()) {
        "ts", "tsx", "js", "jsx", "mjs", "cjs", "kt", "kts", "java", "swift", "py", "go", "rs" -> c.syntax.number
        "json", "yaml", "yml", "toml", "xml", "gradle", "properties", "lock" -> c.orange
        "css", "scss", "html", "htm", "svg", "vue" -> c.purple
        "png", "jpg", "jpeg", "gif", "webp", "ico", "bmp", "avif" -> c.green
        "md", "markdown", "mdx", "txt" -> c.textBody
        else -> c.textSecondary
    }
}

/** Clickable project path: root / folder / subfolder. Empty [path] is the project root. */
@Composable
internal fun FileBreadcrumb(
    path: String,
    rootLabel: String,
    onOpenDir: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = OcTheme.colors
    val absolute = path.startsWith("/")
    val segments = path.trimStart('/').split('/').filter { it.isNotEmpty() }
    fun targetAt(index: Int): String {
        val joined = segments.take(index + 1).joinToString("/")
        return if (absolute) "/$joined" else joined
    }
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        BreadcrumbCrumb(
            label = rootLabel,
            leadingHome = true,
            selected = segments.isEmpty(),
            onClick = { onOpenDir("") },
        )
        for (index in segments.indices) {
            Text("/", color = c.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 2.dp))
            BreadcrumbCrumb(
                label = segments[index],
                leadingHome = false,
                selected = index == segments.lastIndex,
                onClick = { onOpenDir(targetAt(index)) },
            )
        }
    }
}

@Composable
private fun BreadcrumbCrumb(label: String, leadingHome: Boolean, selected: Boolean, onClick: () -> Unit) {
    val c = OcTheme.colors
    Row(
        Modifier
            .heightIn(min = OcSize.touch)
            .clip(RoundedCornerShape(OcRadius.control))
            .clickable(enabled = !selected, onClick = onClick)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingHome) {
            Icon(
                Icons.Filled.Home,
                contentDescription = null,
                tint = if (selected) c.textPrimary else c.textSecondary,
                modifier = Modifier.padding(end = 4.dp).width(14.dp),
            )
        }
        Text(
            label,
            fontSize = 12.sp,
            color = if (selected) c.textPrimary else c.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Long-press download: SAF destination picker, then app-scoped transfer with progress notification. */
@Composable
internal fun rememberFileDownload(
    app: OpenCodeApp,
    server: ServerConfig,
    directory: () -> String?,
): (String) -> Unit {
    val pending = remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { target ->
        val path = pending.value
        pending.value = null
        if (target == null || path == null) return@rememberLauncherForActivityResult
        val dir = directory()
        app.fileDownloads.start(
            key = FileDownloadLogic.key(server.id, dir, path),
            server = server,
            path = path,
            directory = dir,
            target = target,
            fileName = FileDownloadLogic.fileName(path),
        )
    }
    return { path ->
        pending.value = path
        launcher.launch(FileDownloadLogic.fileName(path))
    }
}

/** Long-press/overflow actions for a file or folder row. */
@Composable
internal fun FileEntryMenu(
    expanded: Boolean,
    isDirectory: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onEdit: (() -> Unit)?,
    onViewReadOnly: (() -> Unit)?,
    onDownload: (() -> Unit)? = null,
    onNewFile: () -> Unit,
    onNewFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onCopyPath: (() -> Unit)? = null,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (!isDirectory) {
            DropdownMenuItem(text = { Text("Open") }, onClick = { onDismiss(); onOpen() })
            onEdit?.let { edit ->
                DropdownMenuItem(text = { Text("Edit") }, onClick = { onDismiss(); edit() })
            }
            onViewReadOnly?.let { view ->
                DropdownMenuItem(text = { Text("View read-only") }, onClick = { onDismiss(); view() })
            }
            onDownload?.let { download ->
                DropdownMenuItem(text = { Text("Download") }, onClick = { onDismiss(); download() })
            }
        }
        if (isDirectory) {
            DropdownMenuItem(text = { Text("New file here") }, onClick = { onDismiss(); onNewFile() })
            DropdownMenuItem(text = { Text("New folder here") }, onClick = { onDismiss(); onNewFolder() })
        }
        onCopyPath?.let { copy ->
            DropdownMenuItem(text = { Text("Copy path") }, onClick = { onDismiss(); copy() })
        }
        DropdownMenuItem(text = { Text("Rename…") }, onClick = { onDismiss(); onRename() })
        DropdownMenuItem(
            text = { Text(if (isDirectory) "Delete folder…" else "Delete file…", color = OcTheme.colors.red) },
            onClick = { onDismiss(); onDelete() },
        )
    }
}

/** New file/folder/rename dialog with inline validation; names never contain a path separator. */
@Composable
internal fun FileNameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    existingNames: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable(initial) { mutableStateOf(initial) }
    val check = FileOpsScripts.checkName(name.trim())
    val duplicate = check is FileOpsScripts.NameCheck.Ok && name.trim() != initial && name.trim() in existingNames
    val error = when {
        name.isEmpty() -> null
        check is FileOpsScripts.NameCheck.Rejected -> check.reason
        duplicate -> "An entry with that name already exists"
        else -> null
    }
    val valid = check is FileOpsScripts.NameCheck.Ok && !duplicate
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                isError = error != null,
                label = { Text("Name") },
                supportingText = error?.let { { Text(it, color = OcTheme.colors.errorText) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) onConfirm(name.trim()) }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = valid) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun DeleteEntryDialog(
    path: String,
    isDirectory: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val name = path.substringAfterLast('/')
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isDirectory) "Delete folder?" else "Delete file?") },
        text = {
            val detail = if (isDirectory) ", including everything inside it. This can't be undone." else ". This can't be undone."
            Text("$name will be removed from the Mac$detail")
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Delete", color = OcTheme.colors.red) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Small monospace label used by the tree and the browser's search results. */
@Composable
internal fun FilePathLabel(path: String, modifier: Modifier = Modifier) {
    Text(
        path,
        modifier = modifier,
        color = OcTheme.colors.textSecondary,
        fontFamily = FontFamily.Monospace,
        fontSize = 10.sp,
        maxLines = 1,
        overflow = TextOverflow.StartEllipsis,
    )
}

/** A folder icon in the shared accent colour. */
@Composable
internal fun FolderIcon(modifier: Modifier = Modifier) {
    Icon(Icons.Filled.Folder, contentDescription = null, tint = OcTheme.colors.link, modifier = modifier)
}
