package com.myhealthappcar.ui.screens.envivo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

/*
 * Geometria del <svg class="sparkline" viewBox="0 0 120 26" preserveAspectRatio="none">:
 * el polyline va de x = 2 a x = 118 y el lienzo se estira al ancho de la tarjeta (alto fijo 26 dp).
 */
internal const val SparklineViewBoxWidth = 120f
internal const val SparklineViewBoxHeight = 26f
internal const val SparklineFirstX = 2f
internal const val SparklineLastX = 118f
private const val SparklineStrokeWidth = 2f

/**
 * Sparkline de [history] (muestras normalizadas 0..1, repartidas a intervalos iguales entre x=2 y x=118).
 * Valor 0 = borde inferior del lienzo (y=26), valor 1 = borde superior (y=0).
 * Con menos de 2 muestras no dibuja nada pero conserva sus 26 dp de alto.
 *
 * El trazo se dibuja en unidades del viewBox bajo una escala no uniforme (como `preserveAspectRatio="none"`),
 * de modo que el grosor del trazo se deforma igual que en el SVG. Se recorta a sus limites (el svg inline recorta).
 */
@Composable
internal fun Sparkline(history: List<Float>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.height(26.dp).clipToBounds()) {
        if (history.size < 2) return@Canvas
        val lastIndex = history.lastIndex
        val path = Path()
        history.forEachIndexed { index, value ->
            val x = SparklineFirstX + (SparklineLastX - SparklineFirstX) * index / lastIndex
            val y = SparklineViewBoxHeight * (1f - value.coerceIn(0f, 1f))
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        scale(
            scaleX = size.width / SparklineViewBoxWidth,
            scaleY = size.height / SparklineViewBoxHeight,
            pivot = Offset.Zero,
        ) {
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = SparklineStrokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}
