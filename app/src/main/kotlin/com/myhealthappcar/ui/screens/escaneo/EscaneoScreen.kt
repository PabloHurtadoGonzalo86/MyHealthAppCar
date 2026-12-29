package com.myhealthappcar.ui.screens.escaneo

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.myhealthappcar.R
import com.myhealthappcar.diag.CodesGap
import com.myhealthappcar.ui.DesignPreviewFrame
import com.myhealthappcar.ui.MainScaffold
import com.myhealthappcar.ui.components.Footnote
import com.myhealthappcar.ui.components.Hairline
import com.myhealthappcar.ui.components.NoticeCard
import com.myhealthappcar.ui.components.PrimaryButton
import com.myhealthappcar.ui.components.SecondaryButton
import com.myhealthappcar.ui.components.cssBox
import com.myhealthappcar.ui.components.cssTween
import com.myhealthappcar.ui.components.dashedBorder
import com.myhealthappcar.ui.components.designStyle
import com.myhealthappcar.ui.designSampleTopBar
import com.myhealthappcar.ui.model.AppTab
import com.myhealthappcar.ui.model.EcuRow
import com.myhealthappcar.ui.model.EcuStatus
import com.myhealthappcar.ui.model.EscaneoUiState
import com.myhealthappcar.ui.theme.AppColors
import com.myhealthappcar.ui.theme.AppFonts
import com.myhealthappcar.ui.theme.AppRadius
import kotlinx.coroutines.launch

/**
 * Pantalla Escaneo (`#screen-escaneo`): `.screen` = columna con gap 16. No hace scroll: lo hace el `MainScaffold`.
 * "Reescanear" ignora el clic mientras [EscaneoUiState.running] (sin cambio visual: el diseno no define aspecto
 * deshabilitado).
 */
@Composable
fun EscaneoScreen(
    state: EscaneoUiState,
    onReport: () -> Unit,
    onRescan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val header = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScanHeader(state, Modifier.bringIntoViewRequester(header))
        state.notice?.let { NoticeCard(it) }
        if (state.rows.isNotEmpty()) EcuList(state.rows)
        state.footnote?.let { Footnote(it) }
        // `.btn-row`: rejilla de 2 columnas iguales, gap 10.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(
                text = stringResource(R.string.escaneo_button_report),
                onClick = onReport,
                modifier = Modifier.weight(1f),
            )
            // style="height:48px;font-size:14px;"
            PrimaryButton(
                text = stringResource(R.string.escaneo_button_rescan),
                // El boton queda al final de una lista larga: se vuelve a la cabecera, donde estan progreso y avisos.
                onClick = {
                    onRescan()
                    scope.launch { header.bringIntoView() }
                },
                modifier = Modifier.weight(1f),
                height = 48.dp,
                fontSize = 14f,
                enabled = !state.running,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Cabecera con progreso
// ---------------------------------------------------------------------------------------------------------------

private val ScanTitleStyle = designStyle(
    family = AppFonts.Sans,
    size = 15f,
    weight = FontWeight.Bold,
    color = AppColors.InkPrimary,
)

private val ScanPercentStyle = designStyle(
    family = AppFonts.Mono,
    size = 20f,
    weight = FontWeight.Bold,
    color = AppColors.Mint,
)

/** `.scan-header`: borde 1px, radio 16, padding 16, columna con gap 10; fila superior alineada por la linea base. */
@Composable
private fun ScanHeader(state: EscaneoUiState, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .cssBox(RoundedCornerShape(AppRadius.Md), AppColors.Surface, AppColors.Border)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(
                text = state.title,
                modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                style = ScanTitleStyle,
            )
            BasicText(
                text = stringResource(R.string.escaneo_percent, state.progressPercent),
                modifier = Modifier.alignByBaseline(),
                style = ScanPercentStyle,
            )
        }
        ProgressBar(percent = state.progressPercent)
    }
}

/**
 * `.progress-track` (8px, pastilla, `overflow: hidden`) + `.progress-fill`: degradado 90deg menta -> azul sobre el
 * ancho actual del relleno; `transition: width 260ms ease`.
 */
@Composable
private fun ProgressBar(percent: Int) {
    val fraction by animateFloatAsState(
        targetValue = percent.coerceIn(0, 100) / 100f,
        animationSpec = cssTween(260),
        label = "scanProgress",
    )
    val pill = remember { RoundedCornerShape(AppRadius.Pill) }
    val gradient = remember { Brush.horizontalGradient(listOf(AppColors.Mint, AppColors.Blue)) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(pill)
            .background(AppColors.SurfaceRaised)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(current = percent.coerceIn(0, 100) / 100f, range = 0f..1f) },
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction)
                .clip(pill)
                .background(gradient),
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Lista de centralitas
// ---------------------------------------------------------------------------------------------------------------

/** `.ecu-list`: borde 1px, radio 16, `overflow: hidden`; cada fila lleva `border-bottom` salvo la ultima. */
@Composable
private fun EcuList(rows: List<EcuRow>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cssBox(RoundedCornerShape(AppRadius.Md), AppColors.Surface, AppColors.Border),
    ) {
        rows.forEachIndexed { index, row ->
            EcuRowView(row)
            if (index < rows.lastIndex) Hairline(AppColors.Border)
        }
    }
}

private val EcuNameStyle = designStyle(
    family = AppFonts.Sans,
    size = 13f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkPrimary,
)

private val EcuAddressStyle = designStyle(
    family = AppFonts.Mono,
    size = 11f,
    weight = FontWeight.Normal,
    color = AppColors.InkDim,
)

private val EcuStateStyle = designStyle(
    family = AppFonts.Mono,
    size = 11f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkMuted,
)

/*
 * El diseno solo muestra 0 fallos (verde) y 3 fallos (ambar); `.ecu-state.err` existe en el CSS pero ninguna fila lo
 * usa. El umbral del rojo es una decision de esta capa: 5 o mas fallos.
 */
private const val ECU_ERROR_FAULT_THRESHOLD = 5

private class EcuStateLook(val text: String, val content: Color, val container: Color?, val dashed: Boolean = false)

/** `.ecu-row`: padding 12/14, gap 10, info a la izquierda (nombre + direccion mono) y estado a la derecha. */
@Composable
private fun EcuRowView(row: EcuRow) {
    val look = ecuStateLook(row)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(text = row.name, style = EcuNameStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(text = row.address, style = EcuAddressStyle)
            row.reference?.let { BasicText(text = stringResource(R.string.escaneo_ecu_reference, it), style = EcuAddressStyle) }
        }
        EcuStatePill(look)
    }
}

@Composable
private fun ecuStateLook(row: EcuRow): EcuStateLook = when (row.status) {
    EcuStatus.RESPONDIO -> {
        val faults = row.faultCount
        if (faults == null) {
            val text = when (row.codesGap) {
                CodesGap.SIN_LEER -> R.string.escaneo_ecu_codes_unread
                CodesGap.NO_LOS_DA -> R.string.escaneo_ecu_codes_refused
                CodesGap.SIN_CODIGOS_OBD -> R.string.escaneo_ecu_codes_obd_only
                null -> R.string.escaneo_ecu_responded_unknown_count
            }
            EcuStateLook(stringResource(text), AppColors.InkMuted, AppColors.SurfaceRaised)
        } else {
            val text = pluralStringResource(R.plurals.escaneo_ecu_responded, faults, faults)
            when {
                faults == 0 -> EcuStateLook(text, AppColors.Mint, AppColors.MintBg)
                faults < ECU_ERROR_FAULT_THRESHOLD -> EcuStateLook(text, AppColors.Amber, AppColors.AmberBg)
                else -> EcuStateLook(text, AppColors.Red, AppColors.RedBg)
            }
        }
    }
    EcuStatus.SIN_RESPUESTA ->
        EcuStateLook(stringResource(R.string.escaneo_ecu_no_response), AppColors.InkMuted, AppColors.SurfaceRaised)
    EcuStatus.NO_VERIFICADO ->
        EcuStateLook(stringResource(R.string.escaneo_ecu_unverified), AppColors.InkMuted, container = null, dashed = true)
}

/** `.ecu-state`: mono 11px/600, padding 4/8, radio 7; la variante `dashed` lleva borde 1px discontinuo y fondo transparente. */
@Composable
private fun EcuStatePill(look: EcuStateLook) {
    val shape = RoundedCornerShape(7.dp)
    var pill = Modifier.clip(shape)
    if (look.container != null) pill = pill.background(look.container)
    if (look.dashed) pill = pill.dashedBorder(AppColors.BorderDashed, cornerRadius = 7.dp).padding(1.dp)
    BasicText(
        text = look.text,
        modifier = pill.padding(horizontal = 8.dp, vertical = 4.dp),
        style = EcuStateStyle.copy(color = look.content),
        maxLines = 1,
        softWrap = false,
    )
}

// ---------------------------------------------------------------------------------------------------------------
// Datos de ejemplo (valores exactos del HTML) y vista previa
// ---------------------------------------------------------------------------------------------------------------

internal val designSampleEscaneo: EscaneoUiState = EscaneoUiState(
    title = "Auto-escaneo completado",
    progressPercent = 100,
    running = false,
    rows = listOf(
        EcuRow("Motor ECM", "CAN 0x7E0", EcuStatus.RESPONDIO, 0),
        EcuRow("Transmisión", "CAN 0x7E1", EcuStatus.RESPONDIO, 0),
        EcuRow("Sistema híbrido", "CAN 0x7E2", EcuStatus.RESPONDIO, 0),
        EcuRow("Batería HV", "CAN 0x7E3", EcuStatus.RESPONDIO, 0),
        EcuRow("ABS / VSA", "CAN 0x7B0", EcuStatus.RESPONDIO, 3),
        EcuRow("Airbag SRS", "CAN 0x780", EcuStatus.RESPONDIO, 0),
        EcuRow("Carrocería BCM", "CAN 0x750", EcuStatus.RESPONDIO, 0),
        EcuRow("Cuadro de instrumentos", "CAN 0x7C0", EcuStatus.SIN_RESPUESTA, null),
        EcuRow("Climatización", "CAN 0x7C4", EcuStatus.RESPONDIO, 0),
        EcuRow("Asistencia a la conducción", "CAN 0x7D0", EcuStatus.NO_VERIFICADO, null),
    ),
)

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun EscaneoScreenPreview() {
    DesignPreviewFrame {
        MainScaffold(
            topBar = designSampleTopBar,
            selectedTab = AppTab.ESCANEO,
            onTabSelected = {},
            onOpenConnection = {},
        ) {
            EscaneoScreen(state = designSampleEscaneo, onReport = {}, onRescan = {})
        }
    }
}
