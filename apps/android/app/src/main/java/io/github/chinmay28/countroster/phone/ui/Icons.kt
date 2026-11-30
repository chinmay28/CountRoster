package io.github.chinmay28.countroster.phone.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * The web client's inline SVG icons (AppLayout.tsx), path for path: 24-unit
 * boxes, 2-unit round strokes in the current colour.
 */
object WebIcons {
    private fun icon(name: String, vararg paths: String, stroke: Float = 2f): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            for (d in paths) {
                addPath(
                    PathParser().parsePathString(d).toNodes(),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = stroke,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Home = icon("home", "M3 10.5 12 3l9 7.5", "M5 9.5V21h14V9.5")
    val Groups = icon(
        "groups",
        "M4.5 3h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1-1.5 1.5h-4A1.5 1.5 0 0 1 3 8.5v-4A1.5 1.5 0 0 1 4.5 3z",
        "M15.5 3h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1-1.5 1.5h-4A1.5 1.5 0 0 1 14 8.5v-4A1.5 1.5 0 0 1 15.5 3z",
        "M4.5 14h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1-1.5 1.5h-4A1.5 1.5 0 0 1 3 19.5v-4A1.5 1.5 0 0 1 4.5 14z",
        "M15.5 14h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1-1.5 1.5h-4a1.5 1.5 0 0 1-1.5-1.5v-4a1.5 1.5 0 0 1 1.5-1.5z",
    )
    val Data = icon(
        "data",
        "M4 5a8 3 0 1 0 16 0a8 3 0 1 0-16 0",
        "M4 5v6c0 1.66 3.58 3 8 3s8-1.34 8-3V5",
        "M4 11v6c0 1.66 3.58 3 8 3s8-1.34 8-3v-6",
    )
    val Plus = icon("plus", "M12 5v14M5 12h14", stroke = 2.5f)
    val Eye = icon("eye", "M2 12s3.5-6.5 10-6.5S22 12 22 12s-3.5 6.5-10 6.5S2 12 2 12Z", "M9.5 12a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0")
    val More = icon("more", "M12 5h.01", "M12 12h.01", "M12 19h.01", stroke = 3f)
    val Back = icon("back", "M15 18l-6-6 6-6")
    val Close = icon("close", "M18 6 6 18", "M6 6l12 12")
    val Prev = icon("prev", "M15 18l-6-6 6-6")
    val Next = icon("next", "M9 18l6-6-6-6")
    val Switch = icon("switch", "M7 7h11l-3-3", "M17 17H6l3 3")
}
