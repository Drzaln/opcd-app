package dev.opencode.mobile.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme

/**
 * The shared bottom sheet: 18 dp top corners, popup surface, dimmed scrim, a 32×4 grab handle, a
 * title row with a labelled 48 dp close action and content that floats above the keyboard.
 * Feature screens should use this instead of styling [ModalBottomSheet] by hand.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OcSheet(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: androidx.compose.material3.SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(topStart = OcRadius.sheet, topEnd = OcRadius.sheet)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = shape,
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
        Row(
            Modifier.fillMaxWidth().padding(start = OcSpace.xl, end = OcSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary,
                modifier = Modifier.weight(1f),
            )
            OcIconButton(Icons.Filled.Close, contentDescription = "Close", onClick = onDismissRequest)
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = OcSpace.xl).padding(bottom = OcSpace.xl),
            content = content,
        )
    }
}

/** A full-width 1 dp rule used between sheet rows. */
@Composable
fun SheetDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(OcTheme.colors.border))
}
