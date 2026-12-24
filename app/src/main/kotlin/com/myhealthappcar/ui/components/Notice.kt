package com.myhealthappcar.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.myhealthappcar.ui.theme.AppColors
import com.myhealthappcar.ui.theme.AppFonts
import com.myhealthappcar.ui.theme.AppRadius

private val NoticeStyle = designStyle(
    family = AppFonts.Sans,
    size = 13f,
    weight = FontWeight.Medium,
    color = AppColors.Amber,
)

private val FootnoteStyle = designStyle(
    family = AppFonts.Mono,
    size = 11f,
    weight = FontWeight.Normal,
    color = AppColors.InkDim,
    textAlign = TextAlign.Center,
)

/** Aviso en la pantalla donde el usuario esta: tarjeta como las demas con texto ambar; se anuncia sin interrumpir. */
@Composable
internal fun NoticeCard(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text = text,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
            .cssBox(RoundedCornerShape(AppRadius.Md), AppColors.Surface, AppColors.Border)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        style = NoticeStyle,
    )
}

/** Aclaracion discreta sobre lo que se lista, con el aspecto de la nota de solo lectura. */
@Composable
internal fun Footnote(text: String, modifier: Modifier = Modifier) {
    BasicText(text = text, modifier = modifier.fillMaxWidth(), style = FootnoteStyle)
}
