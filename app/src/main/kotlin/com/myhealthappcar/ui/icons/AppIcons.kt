package com.myhealthappcar.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Iconos del diseno (SVG `viewBox="0 0 24 24"`, `fill="none"`, `stroke="currentColor"`, extremos y uniones redondos).
 * Cada icono es un [ImageVector] con los datos de trazo del HTML; el color real lo pone `Icon(tint = ...)`.
 * Las primitivas SVG (rect/circle/line/polyline) se han traducido a datos de path equivalentes.
 */
object AppIcons

private const val VIEWPORT = 24f

/** Construye un icono de solo trazo: un `path` por cada cadena de [pathData], todos con el mismo [strokeWidth]. */
internal fun strokeIcon(name: String, strokeWidth: Float, vararg pathData: String): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = VIEWPORT.dp,
        defaultHeight = VIEWPORT.dp,
        viewportWidth = VIEWPORT,
        viewportHeight = VIEWPORT,
    )
    for (data in pathData) {
        builder.addPath(
            pathData = addPathNodes(data),
            fill = null,
            // El color real lo sustituye el tint del Icon; solo importa que sea opaco.
            stroke = SolidColor(Color.Black),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    return builder.build()
}
