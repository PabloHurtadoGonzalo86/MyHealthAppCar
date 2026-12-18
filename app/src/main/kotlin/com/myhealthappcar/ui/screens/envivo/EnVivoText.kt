package com.myhealthappcar.ui.screens.envivo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** `html { line-height: 1.45 }`: lo heredan todos los textos que no fijan el suyo. */
internal const val BodyLineHeight = 1.45f

/**
 * TextStyle completo equivalente a las reglas CSS del diseno.
 * - `lineHeight` = tamano x multiplicador (CSS unitless). Con `null` el texto conserva su alto natural
 *   y la caja de linea se fija con [cssLineBox] (necesario cuando el interlineado es MENOR que el alto
 *   natural de la fuente, p. ej. `line-height: 1`: Compose no encoge la primera/ultima linea).
 * - `letterSpacing` llega en em y se convierte a sp (em x tamano).
 * - El interlineado se reparte por igual arriba y abajo (half-leading de CSS).
 */
internal fun envivoTextStyle(
    fontFamily: FontFamily,
    fontSize: Float,
    fontWeight: FontWeight,
    color: Color,
    lineHeightMultiplier: Float? = BodyLineHeight,
    letterSpacingEm: Float = 0f,
    textAlign: TextAlign = TextAlign.Unspecified,
): TextStyle = TextStyle(
    color = color,
    fontSize = fontSize.sp,
    fontWeight = fontWeight,
    fontFamily = fontFamily,
    letterSpacing = (fontSize * letterSpacingEm).sp,
    lineHeight = lineHeightMultiplier?.let { (fontSize * it).sp } ?: TextUnit.Unspecified,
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

/**
 * Caja de linea de CSS para un texto de una sola linea: alto exacto [lineHeight] con el texto centrado
 * (half-leading, positivo o negativo) y la linea base desplazada igual, para que `align-items: baseline`
 * siga funcionando. Debe aplicarse a un texto sin `lineHeight` propio.
 */
internal fun Modifier.cssLineBox(lineHeight: TextUnit): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val boxHeight = lineHeight.roundToPx()
    val inset = ((placeable.height - boxHeight) / 2f).roundToInt()
    val baseline = placeable[FirstBaseline]
    val alignmentLines: Map<AlignmentLine, Int> =
        if (baseline == AlignmentLine.Unspecified) emptyMap() else mapOf(FirstBaseline to baseline - inset)
    layout(placeable.width, boxHeight, alignmentLines) {
        placeable.placeRelative(0, -inset)
    }
}
