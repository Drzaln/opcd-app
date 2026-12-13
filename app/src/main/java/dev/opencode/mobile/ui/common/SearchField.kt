package dev.opencode.mobile.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.ui.theme.OcRadius
import dev.opencode.mobile.ui.theme.OcSize
import dev.opencode.mobile.ui.theme.OcTheme

/**
 * The shared search/filter field: quiet surface fill, 3:1 control boundary, 48 dp touch height,
 * search glyph, optional shortcut hint and a labelled clear action. Used by every search/filter
 * field so Files, Sessions and the palette look alike.
 */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: Boolean = true,
    trailingHint: String? = null,
    focusRequester: FocusRequester? = null,
    imeAction: ImeAction = ImeAction.Search,
    onSearch: (() -> Unit)? = null,
    testTag: String = OcTags.SEARCH,
    onFocusChanged: ((Boolean) -> Unit)? = null,
) {
    val c = OcTheme.colors
    val shape = RoundedCornerShape(OcRadius.control + 2.dp)
    var focused by remember { mutableStateOf(false) }
    val fieldModifier = modifier
        .fillMaxWidth()
        .testTag(testTag)
        .clip(shape)
        .background(c.surface)
        .heightIn(min = OcSize.touch)
        .border(
            width = if (focused) 2.dp else 1.dp,
            color = if (focused) c.focusRing else c.control,
            shape = shape,
        )
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        .onFocusChanged {
            focused = it.isFocused
            onFocusChanged?.invoke(it.isFocused)
        }
        .padding(horizontal = 12.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = c.textPrimary, fontSize = 13.sp),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
        modifier = fieldModifier,
        decorationBox = { inner ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (leadingIcon) {
                    Icon(
                        Icons.Outlined.Search,
                        contentDescription = null,
                        tint = c.textSecondary,
                        modifier = Modifier.size(OcSize.iconSmall),
                    )
                    Spacer(Modifier.width(dev.opencode.mobile.ui.theme.OcSpace.sm))
                }
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(placeholder, fontSize = 13.sp, color = c.textSecondary, maxLines = 1)
                    }
                    inner()
                }
                trailingHint?.let {
                    Spacer(Modifier.width(6.dp))
                    Text(it, fontSize = 11.sp, color = c.faint)
                }
                if (value.isNotEmpty()) {
                    OcIconButton(
                        Icons.Filled.Close,
                        contentDescription = "Clear",
                        onClick = { onValueChange("") },
                    )
                }
            }
        },
    )
}
