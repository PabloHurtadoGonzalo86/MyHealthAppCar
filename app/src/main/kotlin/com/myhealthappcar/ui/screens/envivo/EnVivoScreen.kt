package com.myhealthappcar.ui.screens.envivo

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myhealthappcar.R
import com.myhealthappcar.ui.components.NoticeCard
import com.myhealthappcar.ui.model.EnVivoUiState
import com.myhealthappcar.ui.model.LiveReading
import com.myhealthappcar.ui.theme.AppColors
import com.myhealthappcar.ui.theme.AppFonts
import com.myhealthappcar.ui.theme.AppRadius

/*
 * El script de design_v2.html NO mueve los relojes: los arcos son estaticos
 * (stroke-dasharray 185; stroke-dashoffset 118 para 1.420 rpm y 126 para 54 km/h).
 * Los fondos de escala se derivan de esos desplazamientos para que el diseno se reproduzca
 * exactamente: 185 x 1420 / 3920 = 67 de arco visible y 185 x 54 / 169 = 59.
 */
private const val RpmGaugeMax = 3920f
private const val SpeedGaugeMax = 169f

/** Color del polyline de cada tarjeta, por posicion (LiveReading no lleva color): mint, blue, amber, mint, blue, blue. */
private val SparklineColors = listOf(
    AppColors.Mint,
    AppColors.Blue,
    AppColors.Amber,
    AppColors.Mint,
    AppColors.Blue,
    AppColors.Blue,
)

/**
 * Pantalla "En vivo" (`#screen-envivo`): dos relojes semicirculares y la rejilla "Telemetria OBD2".
 *
 * Es el contenido de `.screen` (columna con gap 16). El padding de `.content` (16 / 16 / 96 dp)
 * y el desplazamiento vertical los aporta el contenedor, no esta funcion.
 */
@Composable
fun EnVivoScreen(state: EnVivoUiState, modifier: Modifier = Modifier) {
    val unavailable = stringResource(R.string.envivo_value_unavailable)
    val rpmFraction = gaugeFraction(state.rpm, RpmGaugeMax)
    val speedFraction = gaugeFraction(state.speedKmh, SpeedGaugeMax)
    Column(modifier = modifier.fillMaxWidth()) {
        state.notice?.let {
            NoticeCard(it)
            Spacer(Modifier.height(16.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GaugeCard(
                label = stringResource(R.string.envivo_gauge_rpm_label),
                value = state.rpm?.let(::formatWithDots) ?: unavailable,
                unit = stringResource(R.string.envivo_gauge_rpm_unit),
                fraction = rpmFraction,
                arcColor = AppColors.Mint,
                description = state.rpm?.let { stringResource(R.string.envivo_rpm_description, it.toString()) }
                    ?: stringResource(R.string.envivo_rpm_description_unavailable),
                modifier = Modifier.weight(1f),
            )
            GaugeCard(
                label = stringResource(R.string.envivo_gauge_speed_label),
                value = state.speedKmh?.let(::formatWithDots) ?: unavailable,
                unit = stringResource(R.string.envivo_gauge_speed_unit),
                fraction = speedFraction,
                arcColor = AppColors.Blue,
                description = state.speedKmh?.let { stringResource(R.string.envivo_speed_description, it.toString()) }
                    ?: stringResource(R.string.envivo_speed_description_unavailable),
                modifier = Modifier.weight(1f),
            )
        }

        // .screen { gap: 16px }
        Spacer(Modifier.height(16.dp))
        BasicText(
            text = stringResource(R.string.envivo_telemetry_label).uppercase(),
            style = envivoTextStyle(
                fontFamily = AppFonts.Mono,
                fontSize = 11f,
                fontWeight = FontWeight.Medium,
                color = AppColors.InkDim,
                letterSpacingEm = 0.08f,
            ),
        )
        // .section-label { margin-bottom: -6px } -> 16 - 6 = 10 dp hasta la rejilla
        Spacer(Modifier.height(10.dp))

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            state.readings.chunked(2).forEachIndexed { rowIndex, pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    pair.forEachIndexed { columnIndex, reading ->
                        LiveCard(
                            reading = reading,
                            sparklineColor = SparklineColors.getOrElse(rowIndex * 2 + columnIndex) { AppColors.Blue },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun LiveCard(reading: LiveReading, sparklineColor: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .envivoCard(RoundedCornerShape(AppRadius.Md), AppColors.Surface, AppColors.Border)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(
            text = reading.label,
            style = envivoTextStyle(
                fontFamily = AppFonts.Sans,
                fontSize = 12f,
                fontWeight = FontWeight.Medium,
                color = AppColors.InkMuted,
            ),
        )
        // .live-num { display: flex; align-items: baseline; gap: 4px }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(
                text = reading.value,
                modifier = Modifier.alignByBaseline().cssLineBox(24.sp),
                style = envivoTextStyle(
                    fontFamily = AppFonts.Mono,
                    fontSize = 24f,
                    fontWeight = FontWeight.Bold,
                    color = AppColors.InkPrimary,
                    lineHeightMultiplier = null,
                    letterSpacingEm = -0.03f,
                ),
            )
            BasicText(
                text = reading.unit,
                modifier = Modifier.alignByBaseline(),
                style = envivoTextStyle(
                    fontFamily = AppFonts.Mono,
                    fontSize = 11f,
                    fontWeight = FontWeight.Medium,
                    color = AppColors.InkDim,
                ),
            )
        }
        Sparkline(
            history = reading.history,
            color = sparklineColor,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun gaugeFraction(value: Int?, max: Float): Float? = value?.let { (it / max).coerceIn(0f, 1f) }

/** "1420" -> "1.420": el diseno agrupa con punto tambien las cifras de cuatro digitos. */
private fun formatWithDots(value: Int): String =
    value.coerceAtLeast(0).toString().reversed().chunked(3).joinToString(".").reversed()

// ---------- Datos de ejemplo identicos al HTML ----------

private const val SampleStepX = 2f
private const val SampleCount = 59 // x = 2, 4, ..., 118: toca todos los vertices del polyline del HTML

/**
 * Convierte el atributo `points` de un `<polyline>` del HTML en muestras normalizadas 0..1.
 * Se muestrea cada 2 unidades del viewBox (los vertices caen en x = 2, 22, ..., 102, 118), de modo que
 * la interpolacion lineal de [Sparkline] reproduce el polyline original vertice por vertice.
 * Inversa exacta del mapeo de [Sparkline]: valor = 1 - y / 26.
 */
private fun polylineToHistory(points: String): List<Float> {
    val vertices = points.trim().split(' ').map { pair ->
        val coordinates = pair.split(',')
        coordinates[0].toFloat() to coordinates[1].toFloat()
    }
    val segments = vertices.zipWithNext()
    return List(SampleCount) { index ->
        val x = SparklineFirstX + SampleStepX * index
        val segment = segments.first { x <= it.second.first }
        val from = segment.first
        val to = segment.second
        val t = (x - from.first) / (to.first - from.first)
        val y = from.second + (to.second - from.second) * t
        1f - y / SparklineViewBoxHeight
    }
}

internal val designSampleEnVivo: EnVivoUiState = EnVivoUiState(
    rpm = 1420,
    speedKmh = 54,
    readings = listOf(
        LiveReading("Refrigerante", "88", "°C", polylineToHistory("2,20 22,19 42,16 62,15 82,12 102,11 118,10")),
        LiveReading("Carga motor", "34", "%", polylineToHistory("2,18 22,12 42,16 62,8 82,14 102,13 118,15")),
        LiveReading("Batería 12 V", "14,1", "V", polylineToHistory("2,13 22,13 42,12 62,13 82,12 102,12 118,12")),
        LiveReading("Batería híbrida", "84", "%", polylineToHistory("2,16 22,15 42,14 62,12 82,11 102,10 118,9")),
        LiveReading("Aire admisión", "26", "°C", polylineToHistory("2,15 22,16 42,15 62,14 82,14 102,13 118,14")),
        LiveReading("Acelerador", "18", "%", polylineToHistory("2,22 22,14 42,19 62,10 82,17 102,16 118,18")),
    ),
)

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun EnVivoScreenPreview() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
    ) {
        EnVivoScreen(state = designSampleEnVivo)
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun EnVivoScreenIdlePreview() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
    ) {
        EnVivoScreen(state = designSampleEnVivo.copy(rpm = null, speedKmh = null))
    }
}
