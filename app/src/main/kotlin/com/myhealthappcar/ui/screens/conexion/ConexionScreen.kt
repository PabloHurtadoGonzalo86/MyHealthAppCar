package com.myhealthappcar.ui.screens.conexion

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.myhealthappcar.R
import com.myhealthappcar.ui.DesignPreviewFrame
import com.myhealthappcar.ui.components.Hairline
import com.myhealthappcar.ui.components.PrimaryButton
import com.myhealthappcar.ui.components.SectionLabel
import com.myhealthappcar.ui.components.cssBox
import com.myhealthappcar.ui.components.cssTween
import com.myhealthappcar.ui.components.designStyle
import com.myhealthappcar.ui.icons.strokeIcon
import com.myhealthappcar.ui.model.AdapterRow
import com.myhealthappcar.ui.model.AdapterTransport
import com.myhealthappcar.ui.model.ConexionUiState
import com.myhealthappcar.ui.model.ConnectionChip
import com.myhealthappcar.ui.model.ConnectionDetail
import com.myhealthappcar.ui.model.ConnectionStatus
import com.myhealthappcar.ui.model.DemoBanner
import com.myhealthappcar.ui.model.TopBarState
import com.myhealthappcar.ui.theme.AppColors
import com.myhealthappcar.ui.theme.AppFonts
import com.myhealthappcar.ui.theme.AppRadius
import com.myhealthappcar.ui.theme.DesignColors

/* `.app { max-width: 390px; margin: 0 auto }`. */
private val AppMaxWidth = 390.dp

/* `.perm-icon { background-color: #3D2F18 }`: literal suelto del CSS que no esta en Tokens.kt ni en DesignColors. */
private val PermIconBackground = Color(0xFF3D2F18)

/*
 * `line-height: normal` de JetBrains Mono a 1x en Chrome: ascent + descent redondeados (10px -> 10 + 3 = 13px;
 * 11px -> 11 + 3 = 14px). Se fija a mano para que la altura de chips y filas no dependa de las metricas de la fuente.
 */
private const val MONO_10_NORMAL_LINE_HEIGHT = 13f / 10f
private const val MONO_11_NORMAL_LINE_HEIGHT = 14f / 11f

/**
 * Pantalla **Conexión** (diseño de Juice, `design_conexion.html`, viewport de referencia 390x844).
 *
 * Es una pantalla completa con su propia barra superior (atrás + título + chip OBD·BT + banner demo): no va dentro del
 * `MainScaffold`. La zona bajo la barra es la única que hace scroll, como el scroll de la ventana en el HTML.
 *
 * Insets: el HTML reserva 54px arriba (`.status-spacer`) como barra de estado simulada. En dispositivo real se usa el
 * inset real (`WindowInsets.statusBars` + recorte de pantalla); en `@Preview` vale 0, de modo que el marco de la vista
 * previa ([DesignPreviewFrame]) pone los 54dp. Abajo, fuera de la zona con scroll, se reserva el hueco de la barra de
 * navegación: así los botones y la nota nunca quedan dibujados debajo de ella.
 *
 * Botones Conectar / Desconectar: el diseño los muestra siempre los dos, con el mismo aspecto; ambos llaman a
 * [onConnectToggle]. «Desconectar» solo responde si [ConexionUiState.status] no es `DESCONECTADO`, y «Conectar» solo si
 * está `DESCONECTADO` y [ConexionUiState.canConnect]. Los avisos del diseño (toasts) los gestiona quien aloja la pantalla.
 */
@Composable
fun ConexionScreen(
    state: ConexionUiState,
    onBack: () -> Unit,
    onToggleDemo: (Boolean) -> Unit,
    onSearch: () -> Unit,
    onSelectAdapter: (String) -> Unit,
    onConnectToggle: () -> Unit,
    onGrantPermission: () -> Unit,
    onPasteServer: () -> Unit,
    onFixLocation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .windowInsetsPadding(
                WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal),
            ),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(modifier = Modifier.widthIn(max = AppMaxWidth).fillMaxWidth().fillMaxHeight()) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars.union(WindowInsets.displayCutout)))
            ConexionTopBar(state = state.topBar, onBack = onBack)
            // `.content`: padding 16 / 16 / 32, columna con gap 16.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (state.permissionNeeded) {
                    PermissionCard(onGrant = onGrantPermission)
                }
                DemoModeCard(checked = state.demoMode, onCheckedChange = onToggleDemo)
                SectionLabel(stringResource(R.string.conexion_section_adapter))
                OutlineButton(
                    text = stringResource(
                        if (state.searching) R.string.conexion_searching else R.string.conexion_search,
                    ),
                    icon = SearchIcon,
                    onClick = onSearch,
                    enabled = !state.searching,
                    dimmed = state.searching,
                )
                AdapterList(adapters = state.adapters, searching = state.searching, onSelect = onSelectAdapter)
                SectionLabel(stringResource(R.string.conexion_section_status))
                StatusCard(details = state.details, status = state.status)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlineButton(
                        text = stringResource(R.string.conexion_disconnect),
                        icon = null,
                        onClick = onConnectToggle,
                        enabled = state.status != ConnectionStatus.DESCONECTADO,
                        modifier = Modifier.weight(1f),
                    )
                    PrimaryButton(
                        text = stringResource(R.string.conexion_connect),
                        onClick = onConnectToggle,
                        modifier = Modifier.weight(1f),
                        height = 48.dp,
                        fontSize = 14f,
                        enabled = state.status == ConnectionStatus.DESCONECTADO && state.canConnect,
                    )
                }
                if (state.locationBlocked) {
                    OutlineButton(
                        text = stringResource(R.string.trip_fix_location),
                        icon = null,
                        onClick = onFixLocation,
                    )
                }
                if (state.serverSetup) {
                    OutlineButton(
                        text = stringResource(R.string.trip_paste_server),
                        icon = null,
                        onClick = onPasteServer,
                    )
                }
                BasicText(
                    text = stringResource(R.string.conexion_readonly_note),
                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, end = 8.dp),
                    style = ReadonlyNoteStyle,
                )
            }
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Barra superior
// ---------------------------------------------------------------------------------------------------------------

private val TitleStyle = designStyle(
    family = AppFonts.Sans,
    size = 17f,
    weight = FontWeight.Bold,
    color = AppColors.InkPrimary,
    letterSpacingEm = -0.02f,
)

/** `.topbar`: padding 4/16/12, columna con gap 10, `border-bottom: 1px solid var(--border)`. */
@Composable
private fun ConexionTopBar(state: TopBarState, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(AppColors.Bg)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BackButton(onClick = onBack)
                    BasicText(
                        text = stringResource(R.string.conexion_title),
                        modifier = Modifier.semantics { heading() },
                        style = TitleStyle,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                ObdChip(chip = state.connection)
            }
            if (state.banner.visible) {
                DemoBannerRow(banner = state.banner)
            }
        }
        Hairline(AppColors.Border)
    }
}

/** `.icon-btn`: 44x44, radio 12, `:active` => fondo `surface-pressed` + icono `ink-primary` (150 ms ease). */
@Composable
private fun BackButton(onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val container by animateColorAsState(
        targetValue = if (pressed) AppColors.SurfacePressed else AppColors.Surface,
        animationSpec = cssTween(150),
        label = "backContainer",
    )
    val content by animateColorAsState(
        targetValue = if (pressed) AppColors.InkPrimary else AppColors.InkSecondary,
        animationSpec = cssTween(150),
        label = "backContent",
    )
    Box(
        modifier = Modifier
            .size(44.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .cssBox(RoundedCornerShape(12.dp), container, AppColors.Border),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = ChevronLeftIcon,
            contentDescription = stringResource(R.string.conexion_back_cd),
            modifier = Modifier.size(20.dp),
            tint = content,
        )
    }
}

private val ObdChipTextStyle = designStyle(
    family = AppFonts.Mono,
    size = 11f,
    weight = FontWeight.Medium,
    color = AppColors.InkSecondary,
)

private fun ConnectionStatus.dotColor(): Color = when (this) {
    ConnectionStatus.CONECTADO -> AppColors.Mint
    ConnectionStatus.CONECTANDO -> AppColors.Amber
    ConnectionStatus.DESCONECTADO -> AppColors.InkDim
}

/** `.obd-chip`: 36px de alto, padding 0 12, pastilla con borde, punto de 8px + texto mono 11px/500, gap 7. */
@Composable
private fun ObdChip(chip: ConnectionChip) {
    val description = stringResource(R.string.conexion_obd_chip_cd, chip.label)
    Row(
        modifier = Modifier
            .height(36.dp)
            .cssBox(RoundedCornerShape(AppRadius.Pill), AppColors.Surface, AppColors.Border)
            .padding(horizontal = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(chip.status.dotColor(), CircleShape))
        BasicText(text = chip.label, style = ObdChipTextStyle, maxLines = 1)
    }
}

private val DemoTagStyle = designStyle(
    family = AppFonts.Mono,
    size = 10f,
    weight = FontWeight.SemiBold,
    color = AppColors.Amber,
    letterSpacingEm = 0.06f,
)

private val DemoVehicleStyle = designStyle(
    family = AppFonts.Mono,
    size = 10f,
    weight = FontWeight.Normal,
    color = AppColors.InkMuted,
)

/** `.demo-banner`: padding 6/10, radio 8, borde 1px; etiqueta en mayusculas con cuadradito ambar de 6px (radio 2). */
@Composable
private fun DemoBannerRow(banner: DemoBanner) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cssBox(RoundedCornerShape(8.dp), AppColors.Surface, AppColors.Border)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f, fill = false),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).background(AppColors.Amber, RoundedCornerShape(2.dp)))
            BasicText(text = banner.text.uppercase(), style = DemoTagStyle)
        }
        BasicText(text = banner.vehicleLabel, style = DemoVehicleStyle)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Permiso de Bluetooth y modo demo
// ---------------------------------------------------------------------------------------------------------------

private val PermTitleStyle = designStyle(
    family = AppFonts.Sans,
    size = 13f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkPrimary,
    lineHeight = 1.3f,
)

/** `.perm-card`: fondo/borde ambar, radio 16, padding 14/16, icono de 34px + titulo (que puede partirse) + boton. */
@Composable
private fun PermissionCard(onGrant: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cssBox(RoundedCornerShape(AppRadius.Md), AppColors.AmberBg, AppColors.AmberBorder)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .cssBox(RoundedCornerShape(AppRadius.Sm), PermIconBackground, AppColors.AmberBorder),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BluetoothPermissionIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = AppColors.Amber,
                )
            }
            BasicText(text = stringResource(R.string.conexion_perm_title), style = PermTitleStyle)
        }
        AmberButton(text = stringResource(R.string.conexion_perm_button), onClick = onGrant)
    }
}

private val AmberButtonTextStyle = designStyle(
    family = AppFonts.Sans,
    size = 12f,
    weight = FontWeight.Bold,
    color = DesignColors.OnMint,
    lineHeight = null,
)

/** `.btn-amber`: min-height 44, padding 0 14, radio 10, relleno y borde ambar; `:active` => opacidad .88 (150 ms ease). */
@Composable
private fun AmberButton(text: String, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val alpha by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = cssTween(150),
        label = "amberAlpha",
    )
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .graphicsLayer { this.alpha = alpha }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .cssBox(RoundedCornerShape(AppRadius.Sm), AppColors.Amber, AppColors.Amber),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            modifier = Modifier.padding(horizontal = 14.dp),
            style = AmberButtonTextStyle,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private val DemoTitleStyle = designStyle(
    family = AppFonts.Sans,
    size = 14f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkPrimary,
)

private val DemoSubStyle = designStyle(
    family = AppFonts.Sans,
    size = 12f,
    weight = FontWeight.Normal,
    color = AppColors.InkMuted,
)

/** `.demo-card`: fondo `surface`, radio 16, padding 14/16, texto a la izquierda e interruptor a la derecha (gap 14). */
@Composable
private fun DemoModeCard(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cssBox(RoundedCornerShape(AppRadius.Md), AppColors.Surface, AppColors.Border)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(text = stringResource(R.string.conexion_demo_title), style = DemoTitleStyle)
            BasicText(text = stringResource(R.string.conexion_demo_sub), style = DemoSubStyle)
        }
        DemoSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * `.switch-btn` (zona tactil 52x44, pista alineada al final) con `.switch-track` 48x28 y `.switch-thumb` 22px.
 * El pulgar se coloca a `top/left: 2px` del borde interior de la pista y se desplaza 20px al activarse; todas las
 * transiciones duran 180 ms `ease`. Es un interruptor propio (no el `Switch` de Material) para clavar el diseno.
 */
@Composable
private fun DemoSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val description = stringResource(R.string.conexion_demo_switch_cd)
    val trackColor by animateColorAsState(
        targetValue = if (checked) AppColors.MintBg else AppColors.SurfaceRaised,
        animationSpec = cssTween(180),
        label = "switchTrack",
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) AppColors.Mint else AppColors.BorderStrong,
        animationSpec = cssTween(180),
        label = "switchBorder",
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) AppColors.Mint else AppColors.InkSecondary,
        animationSpec = cssTween(180),
        label = "switchThumb",
    )
    val thumbX by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = cssTween(180),
        label = "switchThumbX",
    )
    Box(
        modifier = Modifier
            .size(width = 52.dp, height = 44.dp)
            .toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 28.dp)
                .cssBox(CircleShape, trackColor, borderColor),
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbX.roundToPx(), 2.dp.roundToPx()) }
                    .size(22.dp)
                    .background(thumbColor, CircleShape),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Adaptadores
// ---------------------------------------------------------------------------------------------------------------

private val OutlineButtonTextStyle = designStyle(
    family = AppFonts.Sans,
    size = 14f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkPrimary,
    lineHeight = null,
)

/**
 * `.btn-secondary`: alto 48, radio 14, borde 1px `border-strong`, fondo `surface` (`:active` => `surface-pressed`,
 * 150 ms ease), texto Inter 600 14px con icono opcional (gap 8).
 *
 * [enabled] = false solo anula el clic y marca el boton como desactivado para accesibilidad: el diseno no define aspecto
 * deshabilitado. [dimmed] atenua el boton (estado «buscando», que el diseno no contempla).
 */
@Composable
private fun OutlineButton(
    text: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    dimmed: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val container by animateColorAsState(
        targetValue = if (pressed) AppColors.SurfacePressed else AppColors.Surface,
        animationSpec = cssTween(150),
        label = "outlineContainer",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .alpha(if (dimmed) DIMMED_ALPHA else 1f)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .cssBox(RoundedCornerShape(14.dp), container, AppColors.BorderStrong),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(17.dp), tint = AppColors.InkPrimary)
        }
        BasicText(text = text, style = OutlineButtonTextStyle, maxLines = 1)
    }
}

private const val DIMMED_ALPHA = 0.6f

/** `.device-list`: fondo `surface`, borde 1px, radio 16, `overflow: hidden` y `role="radiogroup"`. */
@Composable
private fun AdapterList(adapters: List<AdapterRow>, searching: Boolean, onSelect: (String) -> Unit) {
    val groupDescription = stringResource(R.string.conexion_adapters_cd)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cssBox(RoundedCornerShape(AppRadius.Md), AppColors.Surface, AppColors.Border)
            .clip(RoundedCornerShape(AppRadius.Md - 1.dp))
            .selectableGroup()
            .semantics { contentDescription = groupDescription },
    ) {
        if (adapters.isEmpty()) {
            EmptyAdapters(searching = searching)
        } else {
            adapters.forEachIndexed { index, adapter ->
                AdapterItem(
                    adapter = adapter,
                    isLast = index == adapters.lastIndex,
                    onClick = { onSelect(adapter.id) },
                )
            }
        }
    }
}

private val EmptyTextStyle = designStyle(
    family = AppFonts.Sans,
    size = 13f,
    weight = FontWeight.Medium,
    color = AppColors.InkMuted,
    textAlign = TextAlign.Center,
)

/**
 * `.empty-devices`: padding 28/16, columna centrada con gap 8; icono de 40px (radio 12) + texto 13px/500.
 * Con [searching] el diseno no tiene estado propio: se reutiliza esta caja con el texto «Buscando adaptadores…».
 */
@Composable
private fun EmptyAdapters(searching: Boolean) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .cssBox(RoundedCornerShape(12.dp), AppColors.SurfaceRaised, AppColors.BorderStrong),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = BluetoothEmptyIcon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = AppColors.InkDim,
            )
        }
        BasicText(
            text = stringResource(
                if (searching) R.string.conexion_empty_searching else R.string.conexion_empty_adapters,
            ),
            style = EmptyTextStyle,
        )
    }
}

private val DeviceNameStyle = designStyle(
    family = AppFonts.Sans,
    size = 14f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkPrimary,
    lineHeight = null,
)

private val DeviceMacStyle = designStyle(
    family = AppFonts.Mono,
    size = 11f,
    weight = FontWeight.Normal,
    color = AppColors.InkDim,
    lineHeight = MONO_11_NORMAL_LINE_HEIGHT,
)

/**
 * `.device-row` (un `button` con `role="radio"`): min-height 64 (incluye su `border-bottom: 1px`, que la ultima fila no
 * tiene), padding 12/14, gap 10. Seleccionada => fondo `surface-raised`; `:active` => `surface-pressed`
 * (`.selected` va despues en el CSS y gana).
 */
@Composable
private fun AdapterItem(adapter: AdapterRow, isLast: Boolean, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val container by animateColorAsState(
        targetValue = when {
            adapter.selected -> AppColors.SurfaceRaised
            pressed -> AppColors.SurfacePressed
            else -> AppColors.Surface
        },
        animationSpec = cssTween(150),
        label = "adapterContainer",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .selectable(
                selected = adapter.selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .background(container),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = if (isLast) 12.dp else 13.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        text = adapter.name,
                        style = DeviceNameStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (adapter.probableObd) {
                        Chip(
                            text = stringResource(R.string.conexion_chip_probable_obd),
                            content = AppColors.Mint,
                            container = AppColors.MintBg,
                            border = AppColors.MintBorder,
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(text = adapter.shortAddress, style = DeviceMacStyle)
                    TransportChip(adapter.transport)
                }
            }
            CheckSlot(selected = adapter.selected)
        }
        if (!isLast) {
            Hairline(AppColors.Border, Modifier.align(Alignment.BottomCenter))
        }
    }
}

private val ChipTextStyle = designStyle(
    family = AppFonts.Mono,
    size = 10f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkSecondary,
    lineHeight = MONO_10_NORMAL_LINE_HEIGHT,
)

/** `.chip`: mono 10px/600, padding 2/7, radio 6, borde 1px. */
@Composable
private fun Chip(text: String, content: Color, container: Color, border: Color) {
    BasicText(
        text = text,
        modifier = Modifier
            .cssBox(RoundedCornerShape(6.dp), container, border)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        style = ChipTextStyle.copy(color = content),
        maxLines = 1,
    )
}

/** `.chip.ble` (azul) o `.chip` neutro para el transporte clasico. */
@Composable
private fun TransportChip(transport: AdapterTransport) {
    when (transport) {
        AdapterTransport.BLE -> Chip(
            text = stringResource(R.string.conexion_transport_ble),
            content = AppColors.Blue,
            container = AppColors.BlueBg,
            border = AppColors.BlueBorder,
        )
        AdapterTransport.CLASICO -> Chip(
            text = stringResource(R.string.conexion_transport_classic),
            content = AppColors.InkSecondary,
            container = AppColors.SurfaceRaised,
            border = AppColors.BorderStrong,
        )
    }
}

/** `.check-slot`: 24px; seleccionado => menta con check de 14px; sin seleccionar => aro `border-strong` vacio. */
@Composable
private fun CheckSlot(selected: Boolean) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .cssBox(
                CircleShape,
                if (selected) AppColors.MintBg else Color.Transparent,
                if (selected) AppColors.MintBorder else AppColors.BorderStrong,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(imageVector = CheckBoldIcon, contentDescription = null, modifier = Modifier.size(14.dp), tint = AppColors.Mint)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Estado de la conexion
// ---------------------------------------------------------------------------------------------------------------

private val StatusKeyStyle = designStyle(
    family = AppFonts.Sans,
    size = 12f,
    weight = FontWeight.Normal,
    color = AppColors.InkMuted,
)

private val StatusValueStyle = designStyle(
    family = AppFonts.Mono,
    size = 12f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkPrimary,
    textAlign = TextAlign.End,
)

/** Color de `.status-val`: `ok` (menta) / `muted` (gris) o el blanco por defecto; ambar para «conectando». */
private fun detailColor(detail: ConnectionDetail, status: ConnectionStatus): Color = when {
    detail.isStatus -> when (status) {
        ConnectionStatus.CONECTADO -> AppColors.Mint
        ConnectionStatus.CONECTANDO -> AppColors.Amber
        ConnectionStatus.DESCONECTADO -> AppColors.InkDim
    }
    status == ConnectionStatus.CONECTADO -> AppColors.InkPrimary
    else -> AppColors.InkDim
}

/** `.status-card`: fondo `surface`, radio 16, padding 14/16, filas separadas por `.divider` de 1px (gap 10). */
@Composable
private fun StatusCard(details: List<ConnectionDetail>, status: ConnectionStatus) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cssBox(RoundedCornerShape(AppRadius.Md), AppColors.Surface, AppColors.Border)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        details.forEachIndexed { index, detail ->
            if (index > 0) {
                Hairline(AppColors.Border)
            }
            Row(
                modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // La etiqueta mantiene su ancho natural y el valor ocupa el resto, alineado a la derecha: un valor
                // largo (p. ej. el protocolo detectado) se parte en varias lineas sin aplastar la etiqueta.
                BasicText(text = detail.label, style = StatusKeyStyle)
                BasicText(
                    text = detail.value,
                    modifier = Modifier.weight(1f),
                    style = StatusValueStyle.copy(color = detailColor(detail, status), textAlign = TextAlign.End),
                )
            }
        }
    }
}

private val ReadonlyNoteStyle = designStyle(
    family = AppFonts.Mono,
    size = 11f,
    weight = FontWeight.Normal,
    color = AppColors.InkDim,
    lineHeight = 1.5f,
    textAlign = TextAlign.Center,
)

// ---------------------------------------------------------------------------------------------------------------
// Iconos (SVG del HTML; viewBox 24, trazo redondeado). El color lo pone `Icon(tint = ...)`.
// ---------------------------------------------------------------------------------------------------------------

/* `<polyline points="6.5 6.5 17.5 17.5 12 23 12 1 17.5 6.5 6.5 17.5">`: simbolo de Bluetooth. */
private const val BLUETOOTH_PATH = "M6.5 6.5L17.5 17.5L12 23L12 1L17.5 6.5L6.5 17.5"

/** Atras: `<polyline points="15 18 9 12 15 6">`, trazo 2. */
private val ChevronLeftIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon("ChevronLeft", 2f, "M15 18L9 12L15 6")
}

/** Bluetooth de `.perm-icon`, trazo 1.9. */
private val BluetoothPermissionIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon("BluetoothPermission", 1.9f, BLUETOOTH_PATH)
}

/** Bluetooth de `.empty-devices-icon`, trazo 1.75. */
private val BluetoothEmptyIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon("BluetoothEmpty", 1.75f, BLUETOOTH_PATH)
}

/** Buscar: `<circle cx="11" cy="11" r="8">` + `<line x1="21" y1="21" x2="16.65" y2="16.65">`, trazo 2. */
private val SearchIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon("Search", 2f, "M3 11a8 8 0 1 0 16 0a8 8 0 1 0 -16 0", "M21 21L16.65 16.65")
}

/** Check de `.check-slot`: `<polyline points="20 6 9 17 4 12">`, trazo 2.5. */
private val CheckBoldIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon("CheckBold", 2.5f, "M20 6L9 17L4 12")
}

// ---------------------------------------------------------------------------------------------------------------
// Vista previa
// ---------------------------------------------------------------------------------------------------------------

@Preview(widthDp = 390, heightDp = 844, showBackground = true, backgroundColor = 0xFF0E1116)
@Composable
private fun ConexionScreenPreview() {
    DesignPreviewFrame {
        ConexionScreen(
            state = designSampleConexion(),
            onBack = {},
            onToggleDemo = {},
            onSearch = {},
            onSelectAdapter = {},
            onConnectToggle = {},
            onGrantPermission = {},
            onPasteServer = {},
            onFixLocation = {},
        )
    }
}

/* Estado «desconectado» del script del HTML (`updateStatusUI` con `isConnected = false`, modo demo apagado). */
@Preview(widthDp = 390, heightDp = 844, showBackground = true, backgroundColor = 0xFF0E1116)
@Composable
private fun ConexionScreenDisconnectedPreview() {
    DesignPreviewFrame {
        ConexionScreen(
            state = designSampleConexionDesconectado(),
            onBack = {},
            onToggleDemo = {},
            onSearch = {},
            onSelectAdapter = {},
            onConnectToggle = {},
            onGrantPermission = {},
            onPasteServer = {},
            onFixLocation = {},
        )
    }
}
