package dev.opencode.mobile.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Icons the Material set does not ship (matched to its 24 dp outlined grid). */
object OcIcons {
    /** Right-hand panel: outlined frame with the right column filled. */
    val RightSidebar: ImageVector by lazy {
        ImageVector.Builder(
            name = "RightSidebar",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4f, 4.8f)
                lineTo(20f, 4.8f)
                lineTo(20f, 19.2f)
                lineTo(4f, 19.2f)
                close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(14.2f, 6.2f)
                lineTo(18.6f, 6.2f)
                lineTo(18.6f, 17.8f)
                lineTo(14.2f, 17.8f)
                close()
            }
        }.build()
    }
}
