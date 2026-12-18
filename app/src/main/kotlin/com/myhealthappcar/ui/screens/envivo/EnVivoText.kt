package com.myhealthappcar.ui.screens.envivo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** `html { line-height: 1.45 }`: lo heredan todos los textos que no fijan el suyo. */
internal const val BodyLineHeight = 1.45f

/**
 * TextStyle completo equivalente a las reglas CSS del diseno.
 * - `lineHeight` = tamano x multiplicador (CSS unitless).
 * - `letterSpacing` llega en em y se convierte a sp (em x tamano).
 * - El interlineado se reparte por igual arriba y abajo (half-leading de CSS).
 */
internal fun envivoTextStyle(
    fontFamily: FontFamily,
    fontSize: Float,
    fontWeight: FontWeight,
    color: Color,
    lineHeightMultiplier: Float = BodyLineHeight,
    letterSpacingEm: Float = 0f,
    textAlign: TextAlign = TextAlign.Unspecified,
): TextStyle = TextStyle(
    color = color,
    fontSize = fontSize.sp,
    fontWeight = fontWeight,
    fontFamily = fontFamily,
    letterSpacing = (fontSize * letterSpacingEm).sp,
    lineHeight = (fontSize * lineHeightMultiplier).sp,
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.None,
    ),
    textAlign = textAlign,
)

/**
 * Tarjeta del diseno: fondo + borde de 1 dp que SI ocupa espacio (box-sizing: border-box),
 * por eso el padding(1.dp) final antes del padding propio de cada tarjeta.
 */
internal fun Modifier.envivoCard(shape: Shape, containerColor: Color, borderColor: Color): Modifier =
    this
        .background(containerColor, shape)
        .border(1.dp, borderColor, shape)
        .padding(1.dp)

/**
 * Equivalente a `margin-top: -[pull]` de CSS: el elemento sube [pull] y ademas ocupa
 * [pull] menos de alto en el flujo (a diferencia de Modifier.offset, que no cambia el layout).
 */
internal fun Modifier.negativeTopMargin(pull: Dp): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val pullPx = pull.roundToPx()
    layout(placeable.width, placeable.height - pullPx) {
        placeable.placeRelative(0, -pullPx)
    }
}
