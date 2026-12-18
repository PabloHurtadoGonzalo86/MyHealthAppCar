package com.myhealthappcar.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myhealthappcar.ui.model.HealthLevel
import com.myhealthappcar.ui.theme.AppColors
import com.myhealthappcar.ui.theme.AppFonts
import com.myhealthappcar.ui.theme.DesignColors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/*
 * Piezas compartidas por Resumen y Escaneo que traducen reglas CSS concretas del diseno:
 * `transition: ... ease`, `line-height` sin unidades, caja con borde (box-sizing: border-box), degradados con angulo.
 */

/** CSS `ease` = `cubic-bezier(0.25, 0.1, 0.25, 1)`. */
internal val CssEase: Easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

/** `transition: <prop> <durationMillis>ms ease`. */
internal fun <T> cssTween(durationMillis: Int): TweenSpec<T> = tween(durationMillis = durationMillis, easing = CssEase)

/** `html, body { line-height: 1.45 }`: lo heredan todos los textos que no lo cambian. */
internal const val BODY_LINE_HEIGHT = 1.45f

private val HalfLeading = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

/**
 * Estilo de texto equivalente a las propiedades CSS del diseno.
 *
 * @param size `font-size` en px (= sp).
 * @param lineHeight `line-height` sin unidades (se multiplica por [size]); `null` = `normal` (botones del navegador).
 *   El semi-interlineado se reparte arriba y abajo como en CSS ([LineHeightStyle.Alignment.Center], sin recortar).
 * @param letterSpacingEm `letter-spacing` en em (se multiplica por [size]).
 */
internal fun designStyle(
    family: FontFamily,
    size: Float,
    weight: FontWeight,
    color: Color,
    lineHeight: Float? = BODY_LINE_HEIGHT,
    letterSpacingEm: Float = 0f,
    textAlign: TextAlign = TextAlign.Unspecified,
): TextStyle = TextStyle(
    color = color,
    fontSize = size.sp,
    fontWeight = weight,
    fontFamily = family,
    letterSpacing = (size * letterSpacingEm).sp,
    lineHeight = if (lineHeight != null) (size * lineHeight).sp else TextUnit.Unspecified,
    lineHeightStyle = if (lineHeight != null) HalfLeading else null,
    textAlign = textAlign,
)

/** Caja CSS con `background`, `border` y `border-radius`; el borde ocupa sitio (se suma al padding posterior). */
internal fun Modifier.cssBox(
    shape: Shape,
    color: Color,
    borderColor: Color,
    borderWidth: Dp = 1.dp,
): Modifier = cssBox(shape, SolidColor(color), borderColor, borderWidth)

internal fun Modifier.cssBox(
    shape: Shape,
    brush: Brush,
    borderColor: Color,
    borderWidth: Dp = 1.dp,
): Modifier = this
    .clip(shape)
    .background(brush, shape)
    .border(borderWidth, borderColor, shape)
    .padding(borderWidth)

/**
 * `border: 1px dashed`. Chrome pinta los guiones de un borde < 3px con trazo = 3 x grosor y hueco = 2 x grosor;
 * el borde queda centrado en el trazo, dentro de la caja.
 */
internal fun Modifier.dashedBorder(
    color: Color,
    cornerRadius: Dp,
    width: Dp = 1.dp,
): Modifier = drawBehind {
    val strokeWidth = width.toPx()
    val inset = strokeWidth / 2f
    drawRoundRect(
        color = color,
        topLeft = Offset(inset, inset),
        size = Size(size.width - strokeWidth, size.height - strokeWidth),
        cornerRadius = CornerRadius((cornerRadius.toPx() - inset).coerceAtLeast(0f)),
        style = Stroke(
            width = strokeWidth,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f * strokeWidth, 2f * strokeWidth)),
        ),
    )
}

/**
 * `linear-gradient(<angle>deg, ...)` con la geometria de CSS: la linea del degradado pasa por el centro de la caja y
 * mide `|w sin a| + |h cos a|`, de modo que las esquinas opuestas toman exactamente el primer y el ultimo color.
 */
internal fun cssLinearGradient(angleDegrees: Float, colorList: List<Color>): Brush {
    return object : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            val radians = Math.toRadians(angleDegrees.toDouble())
            val dx = sin(radians).toFloat()
            val dy = -cos(radians).toFloat()
            val length = abs(size.width * dx) + abs(size.height * dy)
            val centerX = size.width / 2f
            val centerY = size.height / 2f
            return LinearGradientShader(
                from = Offset(centerX - dx * length / 2f, centerY - dy * length / 2f),
                to = Offset(centerX + dx * length / 2f, centerY + dy * length / 2f),
                colors = colorList,
            )
        }
    }
}

/** Linea de 1px (`.divider`, `border-bottom`, `border-top`). */
@Composable
internal fun Hairline(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

private val SectionLabelStyle = designStyle(
    family = AppFonts.Mono,
    size = 11f,
    weight = FontWeight.Medium,
    color = AppColors.InkDim,
    letterSpacingEm = 0.08f,
)

/** `.section-label`: mono 11px, `text-transform: uppercase`, `margin-bottom: -6px`. */
@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text = text.uppercase(),
        modifier = modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val negativeMargin = 6.dp.roundToPx()
            layout(placeable.width, (placeable.height - negativeMargin).coerceAtLeast(0)) {
                placeable.place(0, 0)
            }
        },
        style = SectionLabelStyle,
    )
}

/** Colores `ok / warn / err / none` de `.sys-icon`, `.sys-badge` y `.ecu-state`. */
internal data class LevelColors(val content: Color, val container: Color, val border: Color)

internal fun HealthLevel.colors(): LevelColors = when (this) {
    HealthLevel.OK -> LevelColors(AppColors.Mint, AppColors.MintBg, AppColors.MintBorder)
    HealthLevel.ATENCION -> LevelColors(AppColors.Amber, AppColors.AmberBg, AppColors.AmberBorder)
    HealthLevel.FALLO -> LevelColors(AppColors.Red, AppColors.RedBg, AppColors.RedBorder)
    HealthLevel.SIN_DATOS -> LevelColors(AppColors.InkMuted, AppColors.SurfaceRaised, AppColors.BorderStrong)
}

/**
 * `.btn-primary`: degradado 135deg menta, radio 14, texto `#080A0C` Inter 700 con `letter-spacing: -0.01em`.
 * `:active` => `opacity: 0.9; transform: translateY(1px)` (transiciones de 150 ms y 120 ms).
 * `enabled = false` solo desactiva el clic/semantica: el diseno no define aspecto deshabilitado.
 */
@Composable
internal fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 52.dp,
    fontSize: Float = 15f,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val alpha by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = cssTween(150),
        label = "primaryButtonAlpha",
    )
    val offsetY by animateDpAsState(
        targetValue = if (pressed) 1.dp else 0.dp,
        animationSpec = cssTween(120),
        label = "primaryButtonOffset",
    )
    val shape = remember { RoundedCornerShape(14.dp) }
    val gradient = remember { cssLinearGradient(135f, listOf(AppColors.Mint, DesignColors.MintDeep)) }
    val textStyle = remember(fontSize) {
        designStyle(
            family = AppFonts.Sans,
            size = fontSize,
            weight = FontWeight.Bold,
            color = DesignColors.OnMint,
            lineHeight = null,
            letterSpacingEm = -0.01f,
        )
    }
    Row(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                this.alpha = alpha
                translationY = offsetY.toPx()
            }
            .clip(shape)
            .background(gradient, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = DesignColors.OnMint)
        }
        BasicText(text = text, style = textStyle)
    }
}

/**
 * `.btn-secondary`: alto 48, radio 14, borde 1px `border-strong`, fondo `surface` (`:active` => `surface-pressed`,
 * 150 ms ease), texto Inter 600 14px.
 */
@Composable
internal fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val container by animateColorAsState(
        targetValue = if (pressed) AppColors.SurfacePressed else AppColors.Surface,
        animationSpec = cssTween(150),
        label = "secondaryButtonContainer",
    )
    val shape = remember { RoundedCornerShape(14.dp) }
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .background(container, shape)
            .border(1.dp, AppColors.BorderStrong, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(1.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(text = text, style = SecondaryButtonTextStyle)
    }
}

private val SecondaryButtonTextStyle = designStyle(
    family = AppFonts.Sans,
    size = 14f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkPrimary,
    lineHeight = null,
)
