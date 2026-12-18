package com.myhealthappcar.ui.screens.resumen

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.myhealthappcar.R
import com.myhealthappcar.ui.DesignPreviewFrame
import com.myhealthappcar.ui.MainScaffold
import com.myhealthappcar.ui.components.PrimaryButton
import com.myhealthappcar.ui.components.SectionLabel
import com.myhealthappcar.ui.components.Hairline
import com.myhealthappcar.ui.components.colors
import com.myhealthappcar.ui.components.cssBox
import com.myhealthappcar.ui.components.designStyle
import com.myhealthappcar.ui.designSampleTopBar
import com.myhealthappcar.ui.icons.AppIcons
import com.myhealthappcar.ui.icons.Refresh
import com.myhealthappcar.ui.icons.forSystem
import com.myhealthappcar.ui.model.AppTab
import com.myhealthappcar.ui.model.HealthLevel
import com.myhealthappcar.ui.model.ResumenUiState
import com.myhealthappcar.ui.model.SystemCard
import com.myhealthappcar.ui.model.SystemId
import com.myhealthappcar.ui.model.VehicleData
import com.myhealthappcar.ui.theme.AppColors
import com.myhealthappcar.ui.theme.AppFonts
import com.myhealthappcar.ui.theme.AppRadius
import com.myhealthappcar.ui.theme.DesignColors
import kotlin.math.PI

/**
 * Pantalla Resumen (`#screen-resumen`): `.screen` = columna con gap 16. No hace scroll: lo hace el `MainScaffold`.
 *
 * El boton "Iniciar auto-escaneo" no tiene aspecto "ocupado" en el diseno (el script solo cambia a la pestana
 * Escaneo y reinicia su barra); mientras [ResumenUiState.scanning] esta activo solo se ignora el clic.
 */
@Composable
fun ResumenScreen(
    state: ResumenUiState,
    onStartScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HealthCard(state)
        PrimaryButton(
            text = stringResource(R.string.resumen_start_scan),
            onClick = onStartScan,
            modifier = Modifier.fillMaxWidth(),
            icon = AppIcons.Refresh,
            enabled = !state.scanning,
        )
        SectionLabel(stringResource(R.string.resumen_section_systems))
        SystemsGrid(state.systems)
        SectionLabel(stringResource(R.string.resumen_section_vehicle))
        VehicleCard(state.vehicle)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Tarjeta de salud
// ---------------------------------------------------------------------------------------------------------------

private val HealthStatusStyleBase = designStyle(
    family = AppFonts.Sans,
    size = 18f,
    weight = FontWeight.Bold,
    color = AppColors.Mint,
    letterSpacingEm = -0.02f,
    textAlign = TextAlign.Center,
)

private val HealthSubStyle = designStyle(
    family = AppFonts.Sans,
    size = 12f,
    weight = FontWeight.Normal,
    color = AppColors.InkMuted,
    textAlign = TextAlign.Center,
)

/** `.health-card`: degradado 180deg `#161B22 -> #12171D`, borde 1px, radio 20, padding 20/16, contenido centrado. */
@Composable
private fun HealthCard(state: ResumenUiState) {
    val levelColor = state.scoreLevel.colors().content
    val gradient = remember { Brush.verticalGradient(listOf(AppColors.Surface, DesignColors.HealthCardEnd)) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cssBox(RoundedCornerShape(AppRadius.Lg), gradient, AppColors.Border)
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HealthRing(score = state.score, color = levelColor)
        BasicText(
            text = state.scoreLabel,
            modifier = Modifier.padding(top = 12.dp),
            style = HealthStatusStyleBase.copy(color = levelColor),
        )
        BasicText(
            text = state.lastScanText,
            modifier = Modifier.padding(top = 2.dp),
            style = HealthSubStyle,
        )
    }
}

/* `.ring-progress { transition: stroke-dashoffset 850ms cubic-bezier(0.22, 1, 0.36, 1) }`. */
private val RingEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/* `stroke-dasharray: 465` sobre un circulo de r = 74 (perimetro real 464,96). */
private const val RING_DASH_LENGTH = 465f
private const val RING_RADIUS = 74f
private const val RING_STROKE = 12f
private const val RING_SIZE = 176f

private val RingScoreStyle = designStyle(
    family = AppFonts.Mono,
    size = 46f,
    weight = FontWeight.Bold,
    color = AppColors.InkPrimary,
    lineHeight = 1f,
    letterSpacingEm = -0.04f,
)

private val RingUnitStyle = designStyle(
    family = AppFonts.Mono,
    size = 11f,
    weight = FontWeight.Medium,
    color = AppColors.InkDim,
)

/**
 * `.ring-wrap`: 176x176; circulo r=74 con trazo 12, pista `#262D38` y progreso con extremos redondos que arranca a las 12
 * (`rotate(-90deg)`). El largo del trazo es `465 * score / 100` (con 94 => `dashoffset` 28 del CSS) y sus cambios
 * se animan 850 ms; el primer dibujo ya sale completo, como en el HTML.
 */
@Composable
private fun HealthRing(score: Int?, color: Color) {
    val fraction by animateFloatAsState(
        targetValue = (score ?: 0).coerceIn(0, 100) / 100f,
        animationSpec = tween(durationMillis = 850, easing = RingEasing),
        label = "healthRing",
    )
    Box(modifier = Modifier.size(RING_SIZE.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val strokeWidth = RING_STROKE.dp.toPx()
            val radius = RING_RADIUS.dp.toPx()
            drawCircle(
                color = DesignColors.Track,
                radius = radius,
                center = center,
                style = Stroke(width = strokeWidth),
            )
            if (fraction > 0f) {
                val circumference = (2.0 * PI * RING_RADIUS).toFloat()
                val sweep = (RING_DASH_LENGTH * fraction / circumference * 360f).coerceAtMost(360f)
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = Size(radius * 2f, radius * 2f),
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(
                text = score?.toString() ?: stringResource(R.string.resumen_value_unknown),
                style = RingScoreStyle,
            )
            BasicText(
                text = stringResource(R.string.resumen_ring_unit),
                modifier = Modifier.padding(top = 4.dp),
                style = RingUnitStyle,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Sistemas del vehiculo
// ---------------------------------------------------------------------------------------------------------------

/** `.systems-grid`: 2 columnas iguales, gap 10; las tarjetas de una fila miden lo mismo (`align-items: stretch`). */
@Composable
private fun SystemsGrid(systems: List<SystemCard>) {
    val rows = remember(systems) { systems.chunked(2) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (pair in rows) {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (card in pair) {
                    SystemCardView(card, Modifier.weight(1f).fillMaxHeight())
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private val SysBadgeStyle = designStyle(
    family = AppFonts.Mono,
    size = 10f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkMuted,
    letterSpacingEm = 0.02f,
)

private val SysNameStyle = designStyle(
    family = AppFonts.Sans,
    size = 13f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkPrimary,
    lineHeight = 1.25f,
)

private val SysValueStyle = designStyle(
    family = AppFonts.Mono,
    size = 18f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkPrimary,
    letterSpacingEm = -0.02f,
)

/** `.sys-card`: superficie con borde 1px, radio 16, padding 14, columna con gap 10. */
@Composable
private fun SystemCardView(card: SystemCard, modifier: Modifier = Modifier) {
    val levelColors = card.level.colors()
    Column(
        modifier = modifier
            .cssBox(RoundedCornerShape(AppRadius.Md), AppColors.Surface, AppColors.Border)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tileShape = RoundedCornerShape(AppRadius.Sm)
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(tileShape)
                    .background(levelColors.container, tileShape)
                    .border(1.dp, levelColors.border, tileShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AppIcons.forSystem(card.id),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = levelColors.content,
                )
            }
            BasicText(
                text = stringResource(card.level.labelRes()),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(levelColors.container)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                style = SysBadgeStyle.copy(color = levelColors.content),
            )
        }
        Column {
            BasicText(text = card.title, style = SysNameStyle)
            BasicText(
                text = card.value,
                modifier = Modifier.padding(top = 2.dp),
                style = if (card.level == HealthLevel.SIN_DATOS) {
                    SysValueStyle.copy(color = AppColors.InkDim)
                } else {
                    SysValueStyle
                },
            )
        }
    }
}

private fun HealthLevel.labelRes(): Int = when (this) {
    HealthLevel.OK -> R.string.resumen_level_ok
    HealthLevel.ATENCION -> R.string.resumen_level_warning
    HealthLevel.FALLO -> R.string.resumen_level_failure
    HealthLevel.SIN_DATOS -> R.string.resumen_level_no_data
}

// ---------------------------------------------------------------------------------------------------------------
// Datos del vehiculo
// ---------------------------------------------------------------------------------------------------------------

private val VehicleKeyStyle = designStyle(
    family = AppFonts.Sans,
    size = 12f,
    weight = FontWeight.Normal,
    color = AppColors.InkMuted,
)

private val VehicleValueStyle = designStyle(
    family = AppFonts.Mono,
    size = 12f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkPrimary,
    letterSpacingEm = 0.03f,
)

/** `.vehicle-card`: borde 1px, radio 16, padding 14/16, filas separadas por un `.divider` de 1px (gap 10). */
@Composable
private fun VehicleCard(vehicle: VehicleData) {
    val unknown = stringResource(R.string.resumen_value_unknown)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cssBox(RoundedCornerShape(AppRadius.Md), AppColors.Surface, AppColors.Border)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        VehicleRow(stringResource(R.string.resumen_vehicle_vin), vehicle.vin ?: unknown)
        Hairline(AppColors.Border)
        VehicleRow(stringResource(R.string.resumen_vehicle_odometer), vehicle.odometer ?: unknown)
    }
}

/** `.vehicle-row`: clave a la izquierda, valor mono a la derecha (gap 12). */
@Composable
private fun VehicleRow(key: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(text = key, style = VehicleKeyStyle)
        BasicText(text = value, modifier = Modifier.padding(start = 12.dp), style = VehicleValueStyle)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Datos de ejemplo (valores exactos del HTML) y vistas previas
// ---------------------------------------------------------------------------------------------------------------

internal val designSampleResumen: ResumenUiState = ResumenUiState(
    score = 94,
    scoreLabel = "Todo en orden",
    scoreLevel = HealthLevel.OK,
    lastScanText = "Último escaneo · hoy 10:24",
    systems = listOf(
        SystemCard(SystemId.BATERIA_HIBRIDA, "Batería híbrida", HealthLevel.OK, "84 %"),
        SystemCard(SystemId.MOTOR, "Motor 1.5", HealthLevel.OK, "88 °C"),
        SystemCard(SystemId.TRANSMISION, "Transmisión eCVT", HealthLevel.OK, "62 °C"),
        SystemCard(SystemId.FRENOS_ABS, "Frenos y ABS", HealthLevel.ATENCION, "1 aviso"),
        SystemCard(SystemId.AIRBAGS_SRS, "Airbags SRS", HealthLevel.OK, "0 fallos"),
        SystemCard(SystemId.EMISIONES, "Emisiones", HealthLevel.SIN_DATOS, "—"),
    ),
    // VIN de ejemplo del diseno (no es de un coche real).
    vehicle = VehicleData(vin = "JTDKB20U807784321", odometer = "64.820 km"),
    scanning = false,
)

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun ResumenScreenPreview() {
    DesignPreviewFrame {
        MainScaffold(
            topBar = designSampleTopBar,
            selectedTab = AppTab.RESUMEN,
            onTabSelected = {},
            onOpenConnection = {},
        ) {
            ResumenScreen(state = designSampleResumen, onStartScan = {})
        }
    }
}
