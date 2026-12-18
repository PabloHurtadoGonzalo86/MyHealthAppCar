package com.myhealthappcar.ui.screens.fallos

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myhealthappcar.ui.theme.AppColors

/**
 * Iconos de la pantalla Fallos, construidos con la geometria exacta de los SVG del HTML
 * (viewBox 24x24, fill none, stroke-width 2, stroke-linecap/linejoin round).
 */
internal object FallosIcons {
    /**
     * Boton "Leer de nuevo": svg 16x16 con `currentColor` = ink-primary del boton.
     * `<polyline points="23 4 23 10 17 10">` + `<path d="M20.49 15a9 9 0 1 1-2.12-9.36L23 10">`.
     */
    val Refresh: ImageVector by lazy {
        strokeIcon(
            name = "Refresh",
            size = 16.dp,
            color = AppColors.InkPrimary,
            "M23 4L23 10L17 10",
            "M20.49 15a9 9 0 1 1-2.12-9.36L23 10",
        )
    }

    /** Estado vacio: svg 26x26 `<polyline points="20 6 9 17 4 12">` en mint. */
    val Check: ImageVector by lazy {
        strokeIcon(
            name = "Check",
            size = 26.dp,
            color = AppColors.Mint,
            "M20 6L9 17L4 12",
        )
    }

    private fun strokeIcon(name: String, size: Dp, color: Color, vararg paths: String): ImageVector {
        val builder = ImageVector.Builder(
            name = name,
            defaultWidth = size,
            defaultHeight = size,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
        paths.forEach { path ->
            builder.addPath(
                pathData = addPathNodes(path),
                fill = null,
                stroke = SolidColor(color),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return builder.build()
    }
}
