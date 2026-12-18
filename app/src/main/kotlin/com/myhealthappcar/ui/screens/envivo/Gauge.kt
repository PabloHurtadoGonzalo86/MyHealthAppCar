package com.myhealthappcar.ui.screens.envivo

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myhealthappcar.ui.theme.AppColors
import com.myhealthappcar.ui.theme.AppFonts
import com.myhealthappcar.ui.theme.AppRadius
import kotlin.math.PI

/*
 * Geometria del <svg class="gauge-svg" viewBox="0 0 150 86"> (1 unidad = 1 dp):
 *   <path d="M 16 74 A 59 59 0 0 1 134 74"> -> semicirculo de centro (75, 74) y radio 59,
 *   trazo de 11 con extremos redondeados; el arco de color usa stroke-dasharray 185
 *   (longitud visible = 185 x fraccion, medida sobre el arco).
 */
private val GaugeTrackColor = Color(0xFF262D38) // .gauge-track { stroke: #262D38 }, sin token
private const val GaugeRadius = 59f
private const val GaugeCenterX = 75f
private const val GaugeCenterY = 74f
private const val GaugeStrokeWidth = 11f
private const val GaugeDashLength = 185f
private const val GaugeTransitionMillis = 700

/** `transition: stroke-dashoffset 700ms cubic-bezier(0.22, 1, 0.36, 1)`. */
private val GaugeEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Tarjeta de reloj semicircular (`.gauge-card`).
 * [fraction] 0..1 del arco de color; null = reposo (solo la pista, sin arco).
 * El cambio de [fraction] se anima como la transicion CSS (700 ms, misma curva).
 */
@Composable
internal fun GaugeCard(
    label: String,
    value: String,
    unit: String,
    fraction: Float?,
    arcColor: Color,
    description: String,
    modifier: Modifier = Modifier,
) {
    val animatedFraction = animateFloatAsState(
        targetValue = fraction ?: 0f,
        animationSpec = tween(durationMillis = GaugeTransitionMillis, easing = GaugeEasing),
        label = "gaugeFraction",
    )
    Column(
        modifier = modifier
            .semantics(mergeDescendants = true) { contentDescription = description }
            .envivoCard(RoundedCornerShape(AppRadius.Md), AppColors.Surface, AppColors.Border)
            .padding(start = 12.dp, top = 14.dp, end = 12.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(
            text = label,
            style = envivoTextStyle(
                fontFamily = AppFonts.Mono,
                fontSize = 10f,
                fontWeight = FontWeight.SemiBold,
                color = AppColors.InkDim,
                letterSpacingEm = 0.08f,
            ),
        )
        Spacer(Modifier.height(6.dp))
        // El SVG mide 150 dp y la tarjeta solo deja 148 dp: desborda 1 dp por lado, centrado.
        Canvas(modifier = Modifier.requiredSize(width = 150.dp, height = 86.dp)) {
            val unitPx = 1.dp.toPx()
            val stroke = Stroke(width = GaugeStrokeWidth * unitPx, cap = StrokeCap.Round)
            val topLeft = Offset((GaugeCenterX - GaugeRadius) * unitPx, (GaugeCenterY - GaugeRadius) * unitPx)
            val arcSize = Size(2f * GaugeRadius * unitPx, 2f * GaugeRadius * unitPx)
            drawArc(
                color = GaugeTrackColor,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke,
            )
            val visibleLength = GaugeDashLength * animatedFraction.value.coerceIn(0f, 1f)
            if (visibleLength > 0f) {
                drawArc(
                    color = arcColor,
                    startAngle = 180f,
                    sweepAngle = visibleLength / GaugeRadius * (180f / PI.toFloat()),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke,
                )
            }
        }
        BasicText(
            text = value,
            modifier = Modifier.negativeTopMargin(18.dp).cssLineBox(26.sp),
            style = envivoTextStyle(
                fontFamily = AppFonts.Mono,
                fontSize = 26f,
                fontWeight = FontWeight.Bold,
                color = AppColors.InkPrimary,
                lineHeightMultiplier = null,
                letterSpacingEm = -0.03f,
            ),
        )
        BasicText(
            text = unit,
            modifier = Modifier.padding(top = 4.dp),
            style = envivoTextStyle(
                fontFamily = AppFonts.Mono,
                fontSize = 11f,
                fontWeight = FontWeight.Normal,
                color = AppColors.InkMuted,
            ),
        )
    }
}
