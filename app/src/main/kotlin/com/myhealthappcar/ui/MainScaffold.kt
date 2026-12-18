package com.myhealthappcar.ui

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.myhealthappcar.R
import com.myhealthappcar.ui.components.Hairline
import com.myhealthappcar.ui.components.cssBox
import com.myhealthappcar.ui.components.cssTween
import com.myhealthappcar.ui.components.designStyle
import com.myhealthappcar.ui.icons.AppIcons
import com.myhealthappcar.ui.icons.Brand
import com.myhealthappcar.ui.icons.Settings
import com.myhealthappcar.ui.icons.TabEnVivo
import com.myhealthappcar.ui.icons.TabEscaneo
import com.myhealthappcar.ui.icons.TabFallos
import com.myhealthappcar.ui.icons.TabResumen
import com.myhealthappcar.ui.model.AppTab
import com.myhealthappcar.ui.model.ConnectionChip
import com.myhealthappcar.ui.model.ConnectionStatus
import com.myhealthappcar.ui.model.DemoBanner
import com.myhealthappcar.ui.model.TopBarState
import com.myhealthappcar.ui.theme.AppColors
import com.myhealthappcar.ui.theme.AppFonts
import com.myhealthappcar.ui.theme.AppRadius
import com.myhealthappcar.ui.theme.DesignColors
import com.myhealthappcar.ui.theme.MyHealthTheme
import kotlinx.coroutines.launch

/* `.app { max-width: 412px; margin: 0 auto }`. */
private val AppMaxWidth = 412.dp

/*
 * Estructura del diseno (390 x 844):
 *   .status-spacer 54px  -> inset real de la barra de estado (el diseno solo reserva hueco para ella)
 *   .topbar (sticky)     -> fija arriba, no se desplaza
 *   .content             -> unica zona con scroll: padding 16 / 16 / 96 (el 96 deja 20px libres sobre la .tabbar de 76px)
 *   .tabbar (fixed)      -> 76px = 6 + 55 + 14 (padding inferior = hueco del indicador de inicio) + 1 de borde
 */

/**
 * Marco de la app: barra superior, zona con scroll y barra de pestanas. La zona de contenido hace el scroll vertical
 * (como el scroll de la ventana en el HTML); las pantallas NO deben desplazarse por su cuenta.
 * Al cambiar de pestana el scroll vuelve arriba (`window.scrollTo({ top: 0 })`).
 */
@Composable
fun MainScaffold(
    topBar: TopBarState,
    selectedTab: AppTab,
    onTabSelected: (AppTab) -> Unit,
    onOpenConnection: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scrollState = rememberSaveable(selectedTab, saver = ScrollState.Saver) { ScrollState(0) }
    val scope = rememberCoroutineScope()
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
            DesignTopBar(state = topBar, onOpenConnection = onOpenConnection)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 20.dp),
            ) {
                content()
            }
            DesignTabBar(
                selected = selectedTab,
                onSelect = { tab ->
                    onTabSelected(tab)
                    scope.launch { scrollState.scrollTo(0) }
                },
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Barra superior
// ---------------------------------------------------------------------------------------------------------------

/** `.topbar`: padding 4/16/12, columna con gap 10, `border-bottom: 1px solid var(--border)`. */
@Composable
private fun DesignTopBar(state: TopBarState, onOpenConnection: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(AppColors.Bg)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BrandRow(Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ConnectionChipButton(chip = state.connection, onClick = onOpenConnection)
                    SettingsButton(onClick = onOpenConnection)
                }
            }
            if (state.banner.visible) {
                DemoBannerRow(state.banner)
            }
        }
        Hairline(AppColors.Border)
    }
}

private val BrandNameStyle = designStyle(
    family = AppFonts.Sans,
    size = 15f,
    weight = FontWeight.Bold,
    color = AppColors.InkPrimary,
    letterSpacingEm = -0.02f,
)

/** `.brand`: marca de 32px (`aria-hidden`) + nombre 15px/700. */
@Composable
private fun BrandRow(modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        val shape = RoundedCornerShape(AppRadius.Sm)
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(shape)
                .background(AppColors.SurfaceRaised, shape)
                .border(1.dp, AppColors.BorderStrong, shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = AppIcons.Brand, contentDescription = null, modifier = Modifier.size(18.dp), tint = AppColors.Blue)
        }
        BasicText(text = stringResource(R.string.foundation_brand_name), style = BrandNameStyle, maxLines = 1)
    }
}

private val ConnectionChipTextStyle = designStyle(
    family = AppFonts.Mono,
    size = 11f,
    weight = FontWeight.Medium,
    color = AppColors.InkSecondary,
    lineHeight = null,
)

private fun ConnectionStatus.dotColor(): Color = when (this) {
    ConnectionStatus.CONECTADO -> AppColors.Mint
    ConnectionStatus.CONECTANDO -> AppColors.Amber
    ConnectionStatus.DESCONECTADO -> AppColors.InkDim
}

/**
 * `.obd-chip`: 36px de alto, padding 0 12, pastilla con borde, punto de 8px + texto mono 11px/500, gap 7.
 * La zona tactil mide 44px (alto de la fila) sin mover nada: el aspecto sigue siendo de 36px.
 */
@Composable
private fun ConnectionChipButton(chip: ConnectionChip, onClick: () -> Unit) {
    val description = stringResource(R.string.foundation_connection_chip_description)
    val shape = RoundedCornerShape(AppRadius.Pill)
    Box(
        modifier = Modifier
            .height(44.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .height(36.dp)
                .clip(shape)
                .background(AppColors.Surface, shape)
                .border(1.dp, AppColors.Border, shape)
                .padding(horizontal = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(chip.status.dotColor(), CircleShape))
            BasicText(text = chip.label, style = ConnectionChipTextStyle, maxLines = 1)
        }
    }
}

/** `.icon-btn`: 44x44, radio 12, `:active` => fondo `surface-pressed` + icono `ink-primary` (150 ms ease). */
@Composable
private fun SettingsButton(onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val container by animateColorAsState(
        targetValue = if (pressed) AppColors.SurfacePressed else AppColors.Surface,
        animationSpec = cssTween(150),
        label = "settingsContainer",
    )
    val content by animateColorAsState(
        targetValue = if (pressed) AppColors.InkPrimary else AppColors.InkSecondary,
        animationSpec = cssTween(150),
        label = "settingsContent",
    )
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(shape)
            .background(container, shape)
            .border(1.dp, AppColors.Border, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = AppIcons.Settings,
            contentDescription = stringResource(R.string.foundation_settings_description),
            modifier = Modifier.size(20.dp),
            tint = content,
        )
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
// Barra de pestanas
// ---------------------------------------------------------------------------------------------------------------

private class TabSpec(val tab: AppTab, @StringRes val label: Int, val icon: ImageVector)

private val TabBarSidePadding = 8.dp
private val TabBarTopPadding = 6.dp
private val TabBarMinBottomPadding = 14.dp
private val TabButtonHeight = 55.dp // 76 - 6 - 14 - 1 (borde superior)

/**
 * `.tabbar`: fondo `#12161C`, borde superior 1px, 4 columnas iguales, padding 6/8/14. Los 14px de abajo son el hueco
 * del indicador de inicio del diseno; con barra de navegacion real se usa el inset si es mayor.
 */
@Composable
private fun DesignTabBar(selected: AppTab, onSelect: (AppTab) -> Unit) {
    val tabs = listOf(
        TabSpec(AppTab.RESUMEN, R.string.foundation_tab_resumen, AppIcons.TabResumen),
        TabSpec(AppTab.ESCANEO, R.string.foundation_tab_escaneo, AppIcons.TabEscaneo),
        TabSpec(AppTab.EN_VIVO, R.string.foundation_tab_en_vivo, AppIcons.TabEnVivo),
        TabSpec(AppTab.FALLOS, R.string.foundation_tab_fallos, AppIcons.TabFallos),
    )
    val bottomPadding = maxOf(TabBarMinBottomPadding, WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
    val navigationDescription = stringResource(R.string.foundation_nav_description)
    Column(Modifier.fillMaxWidth().background(DesignColors.TabBar)) {
        Hairline(AppColors.Border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = TabBarSidePadding, top = TabBarTopPadding, end = TabBarSidePadding, bottom = bottomPadding)
                .height(TabButtonHeight)
                .selectableGroup()
                .semantics { contentDescription = navigationDescription },
        ) {
            for (spec in tabs) {
                TabButton(
                    label = stringResource(spec.label),
                    icon = spec.icon,
                    selected = spec.tab == selected,
                    onClick = { onSelect(spec.tab) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }
}

/* `.tab-label { font-size: 11px; font-weight: 600 }`; el `button` del navegador deja `line-height: normal`. */
private val TabLabelStyle = designStyle(
    family = AppFonts.Sans,
    size = 11f,
    weight = FontWeight.SemiBold,
    color = AppColors.InkDim,
    lineHeight = null,
)

/** `.tab-btn`: columna centrada, gap 4, icono 22px + etiqueta; color `ink-dim` -> `mint` si activo (150 ms ease). */
@Composable
private fun TabButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color by animateColorAsState(
        targetValue = if (selected) AppColors.Mint else AppColors.InkDim,
        animationSpec = cssTween(150),
        label = "tabColor",
    )
    Column(
        modifier = modifier.selectable(
            selected = selected,
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            role = Role.Tab,
            onClick = onClick,
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(22.dp), tint = color)
        BasicText(text = label, style = TabLabelStyle.copy(color = color), maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Datos de ejemplo y marco de vista previa
// ---------------------------------------------------------------------------------------------------------------

/** Barra superior tal como sale en el HTML: "OBD · BT" conectado + franja "MODO DEMO · datos simulados". */
internal val designSampleTopBar: TopBarState = TopBarState(
    connection = ConnectionChip(label = "OBD · BT", status = ConnectionStatus.CONECTADO),
    banner = DemoBanner(visible = true, text = "MODO DEMO · datos simulados", vehicleLabel = "Híbrido 1.5 eCVT"),
)

/**
 * Marco de 390x844 de las vistas previas: 54dp de hueco de barra de estado (el `status-spacer` del diseno) sobre el
 * [MainScaffold], que en vista previa no recibe insets del sistema.
 */
@Composable
internal fun DesignPreviewFrame(content: @Composable () -> Unit) {
    MyHealthTheme {
        Column(Modifier.fillMaxSize().background(AppColors.Bg)) {
            Spacer(Modifier.height(54.dp))
            Box(Modifier.weight(1f)) { content() }
        }
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun MainScaffoldPreview() {
    DesignPreviewFrame {
        MainScaffold(
            topBar = designSampleTopBar,
            selectedTab = AppTab.RESUMEN,
            onTabSelected = {},
            onOpenConnection = {},
        ) {}
    }
}
