package com.myhealthappcar.ui.screens.fallos

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myhealthappcar.R
import com.myhealthappcar.ui.components.NoticeCard
import com.myhealthappcar.ui.model.DtcEmptyReason
import com.myhealthappcar.ui.model.DtcListKind
import com.myhealthappcar.ui.model.DtcRow
import com.myhealthappcar.ui.model.FallosUiState
import com.myhealthappcar.ui.theme.AppColors
import com.myhealthappcar.ui.theme.AppFonts
import com.myhealthappcar.ui.theme.AppRadius

/** `html { line-height: 1.45 }`: lo heredan los textos que no fijan el suyo. */
private const val BodyLineHeight = 1.45f

/** CSS `ease` (transition-timing-function por defecto de `transition: ... 150ms ease`). */
private val CssEase = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
private const val ColorTransitionMillis = 150
private const val LoadingBarLoopMillis = 1200
private const val LoadingBarFillFraction = 0.4f

/**
 * Pantalla "Fallos" (`#screen-fallos`): selector segmentado, tarjetas DTC (o estado vacio),
 * boton "Leer de nuevo" y nota de solo lectura.
 *
 * Es el contenido de `.screen` (columna con gap 16). El padding de `.content` (16 / 16 / 96 dp)
 * y el desplazamiento vertical los aporta el contenedor, no esta funcion.
 */
@Composable
fun FallosScreen(
    state: FallosUiState,
    onSelectKind: (DtcListKind) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SegmentedControl(selected = state.selected, onSelectKind = onSelectKind)
        if (state.loading) {
            LoadingBar()
        }
        if (state.rows.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.rows.forEach { row -> DtcCard(row) }
            }
        } else if (!state.loading) {
            EmptyState(kind = state.selected, reason = state.emptyReason)
        }
        state.notice?.let { NoticeCard(it) }
        RetryButton(onClick = onRetry)
        BasicText(
            text = stringResource(R.string.fallos_readonly_note),
            modifier = Modifier.fillMaxWidth(),
            style = fallosTextStyle(
                fontFamily = AppFonts.Mono,
                fontSize = 11f,
                fontWeight = FontWeight.Normal,
                color = AppColors.InkDim,
                textAlign = TextAlign.Center,
            ),
        )
    }
}

// ---------- Selector segmentado (.segmented / .seg-btn) ----------

@Composable
private fun SegmentedControl(
    selected: DtcListKind,
    onSelectKind: (DtcListKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val description = stringResource(R.string.fallos_tablist_description)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = description }
            .selectableGroup()
            .background(AppColors.Surface, shape)
            .border(1.dp, AppColors.Border, shape)
            .padding(1.dp)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DtcListKind.entries.forEach { kind ->
            SegmentButton(
                text = stringResource(kind.labelRes()),
                selected = kind == selected,
                onClick = { onSelectKind(kind) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SegmentButton(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(9.dp)
    // transition: background-color 150ms ease, color 150ms ease (el borde del activo aparece sin transicion)
    val background by animateColorAsState(
        targetValue = if (selected) AppColors.SurfaceRaised else AppColors.SurfaceRaised.copy(alpha = 0f),
        animationSpec = tween(ColorTransitionMillis, easing = CssEase),
        label = "segmentBackground",
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) AppColors.InkPrimary else AppColors.InkMuted,
        animationSpec = tween(ColorTransitionMillis, easing = CssEase),
        label = "segmentText",
    )
    Box(
        modifier = modifier
            .height(38.dp)
            .background(background, shape)
            .then(if (selected) Modifier.border(1.dp, AppColors.BorderStrong, shape) else Modifier)
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            style = fallosTextStyle(
                fontFamily = AppFonts.Sans,
                fontSize = 12f,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                textAlign = TextAlign.Center,
            ),
        )
    }
}

@StringRes
private fun DtcListKind.labelRes(): Int = when (this) {
    DtcListKind.ALMACENADOS -> R.string.fallos_tab_stored
    DtcListKind.PENDIENTES -> R.string.fallos_tab_pending
    DtcListKind.PERMANENTES -> R.string.fallos_tab_permanent
}

// ---------- Tarjeta DTC (.dtc-card) ----------

@Composable
private fun DtcCard(row: DtcRow, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .fallosCard(RoundedCornerShape(AppRadius.Md), AppColors.Surface, AppColors.Border)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // .dtc-top { justify-content: space-between; align-items: center; gap: 8px }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // .dtc-code (ambar) y .dtc-code.critical (rojo).
            BasicText(
                text = row.code,
                style = fallosTextStyle(
                    fontFamily = AppFonts.Mono,
                    fontSize = 24f,
                    fontWeight = FontWeight.Bold,
                    color = if (row.critical) AppColors.Red else AppColors.Amber,
                    letterSpacingEm = 0.02f,
                ),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip(text = row.categoryLabel, origin = false)
                Chip(
                    text = stringResource(
                        if (row.isGeneric) R.string.fallos_chip_generic else R.string.fallos_chip_manufacturer,
                    ),
                    origin = true,
                )
            }
        }
        // .dtc-desc; sin descripcion verificada se muestra la linea atenuada, nunca texto inventado.
        BasicText(
            text = row.description ?: stringResource(R.string.fallos_no_description),
            style = fallosTextStyle(
                fontFamily = AppFonts.Sans,
                fontSize = 14f,
                fontWeight = FontWeight.Medium,
                color = if (row.description != null) AppColors.InkPrimary else AppColors.InkMuted,
                lineHeightMultiplier = 1.4f,
            ),
        )
    }
}

/** `.chip` (neutro) y `.chip.origin` (azul). */
@Composable
private fun Chip(text: String, origin: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .fallosCard(
                shape = shape,
                containerColor = if (origin) AppColors.BlueBg else AppColors.SurfaceRaised,
                borderColor = if (origin) AppColors.BlueBorder else AppColors.BorderStrong,
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        BasicText(
            text = text,
            style = fallosTextStyle(
                fontFamily = AppFonts.Mono,
                fontSize = 10f,
                fontWeight = FontWeight.SemiBold,
                color = if (origin) AppColors.Blue else AppColors.InkSecondary,
            ),
        )
    }
}

// ---------- Estado vacio (.empty-state) ----------

/** El tic verde solo cuando el coche ha contestado que no hay codigos; sin respuesta o sin leer, en gris neutro. */
@Composable
private fun EmptyState(kind: DtcListKind, reason: DtcEmptyReason, modifier: Modifier = Modifier) {
    val noCodes = reason == DtcEmptyReason.SIN_CODIGOS
    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .fallosCard(RoundedCornerShape(AppRadius.Lg), AppColors.Surface, AppColors.Border)
            .padding(horizontal = 20.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .background(if (noCodes) AppColors.MintBg else AppColors.SurfaceRaised, CircleShape)
                .border(1.dp, if (noCodes) AppColors.MintBorder else AppColors.BorderStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (noCodes) {
                Image(imageVector = FallosIcons.Check, contentDescription = null, modifier = Modifier.size(26.dp))
            } else {
                BasicText(
                    text = stringResource(R.string.fallos_no_data_symbol),
                    modifier = Modifier.clearAndSetSemantics {},
                    style = fallosTextStyle(
                        fontFamily = AppFonts.Mono,
                        fontSize = 22f,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.InkMuted,
                    ),
                )
            }
        }
        BasicText(
            text = stringResource(if (noCodes) R.string.fallos_empty_title else R.string.fallos_no_data_title),
            style = fallosTextStyle(
                fontFamily = AppFonts.Mono,
                fontSize = 22f,
                fontWeight = FontWeight.Bold,
                color = AppColors.InkPrimary,
                textAlign = TextAlign.Center,
            ),
        )
        BasicText(
            text = stringResource(
                when (reason) {
                    DtcEmptyReason.SIN_CODIGOS -> kind.emptyDescriptionRes()
                    DtcEmptyReason.SIN_RESPUESTA -> R.string.fallos_no_answer
                    DtcEmptyReason.SIN_LEER -> R.string.fallos_not_read
                },
            ),
            modifier = Modifier.widthIn(max = 240.dp),
            style = fallosTextStyle(
                fontFamily = AppFonts.Sans,
                fontSize = 13f,
                fontWeight = FontWeight.Normal,
                color = AppColors.InkMuted,
                textAlign = TextAlign.Center,
            ),
        )
    }
}

@StringRes
private fun DtcListKind.emptyDescriptionRes(): Int = when (this) {
    DtcListKind.ALMACENADOS -> R.string.fallos_empty_stored
    DtcListKind.PENDIENTES -> R.string.fallos_empty_pending
    DtcListKind.PERMANENTES -> R.string.fallos_empty_permanent
}

// ---------- Boton "Leer de nuevo" (.btn-secondary) ----------

@Composable
private fun RetryButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    // transition: background-color 150ms ease; :active -> surface-pressed
    val background by animateColorAsState(
        targetValue = if (pressed) AppColors.SurfacePressed else AppColors.Surface,
        animationSpec = tween(ColorTransitionMillis, easing = CssEase),
        label = "retryBackground",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(background, shape)
            .border(1.dp, AppColors.BorderStrong, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(imageVector = FallosIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
        BasicText(
            text = stringResource(R.string.fallos_retry),
            style = fallosTextStyle(
                fontFamily = AppFonts.Sans,
                fontSize = 14f,
                fontWeight = FontWeight.SemiBold,
                color = AppColors.InkPrimary,
            ),
        )
    }
}

// ---------- Carga (el HTML no tiene estado de carga: .progress-track de Escaneo, indeterminado) ----------

@Composable
private fun LoadingBar(modifier: Modifier = Modifier) {
    val description = stringResource(R.string.fallos_loading_description)
    val transition = rememberInfiniteTransition(label = "dtcLoading")
    val progress = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = LoadingBarLoopMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "dtcLoadingProgress",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(AppRadius.Pill))
            .background(AppColors.SurfaceRaised)
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            }
            .drawBehind {
                val fillWidth = size.width * LoadingBarFillFraction
                val startX = -fillWidth + (size.width + fillWidth) * progress.value
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(AppColors.Mint, AppColors.Blue),
                        startX = startX,
                        endX = startX + fillWidth,
                    ),
                    topLeft = Offset(startX, 0f),
                    size = Size(fillWidth, size.height),
                    cornerRadius = CornerRadius(size.height / 2f),
                )
            },
    )
}

// ---------- Utilidades ----------

private fun fallosTextStyle(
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

/** Fondo + borde de 1 dp que ocupa espacio (box-sizing: border-box). */
private fun Modifier.fallosCard(shape: Shape, containerColor: Color, borderColor: Color): Modifier =
    this
        .background(containerColor, shape)
        .border(1.dp, borderColor, shape)
        .padding(1.dp)

// ---------- Datos de ejemplo identicos al HTML + previews ----------

internal val designSampleFallos: FallosUiState = FallosUiState(
    selected = DtcListKind.ALMACENADOS,
    rows = listOf(
        DtcRow(
            code = "P0300",
            categoryLabel = "Motor",
            isGeneric = true,
            description = "Fallo de encendido aleatorio o múltiple detectado en cilindros.",
            critical = true,
        ),
        DtcRow(
            code = "U0100",
            categoryLabel = "Red",
            isGeneric = false,
            description = "Pérdida de comunicación con el módulo de control del motor (ECM).",
        ),
    ),
    loading = false,
)

@Composable
private fun FallosPreviewFrame(state: FallosUiState) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
    ) {
        FallosScreen(state = state, onSelectKind = {}, onRetry = {})
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun FallosScreenPreview() {
    FallosPreviewFrame(designSampleFallos)
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun FallosScreenEmptyPreview() {
    FallosPreviewFrame(
        FallosUiState(
            selected = DtcListKind.PERMANENTES,
            rows = emptyList(),
            loading = false,
            emptyReason = DtcEmptyReason.SIN_CODIGOS,
        ),
    )
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun FallosScreenLoadingPreview() {
    FallosPreviewFrame(designSampleFallos.copy(loading = true))
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun FallosScreenNoDescriptionPreview() {
    FallosPreviewFrame(
        designSampleFallos.copy(rows = designSampleFallos.rows.map { it.copy(description = null) }),
    )
}
