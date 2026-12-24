package com.myhealthappcar.ui

import androidx.compose.runtime.Composable
import com.myhealthappcar.ui.model.AppTab
import com.myhealthappcar.ui.screens.conexion.ConexionScreen
import com.myhealthappcar.ui.screens.conexion.designSampleConexion
import com.myhealthappcar.ui.screens.envivo.EnVivoScreen
import com.myhealthappcar.ui.screens.envivo.designSampleEnVivo
import com.myhealthappcar.ui.screens.escaneo.EscaneoScreen
import com.myhealthappcar.ui.screens.escaneo.designSampleEscaneo
import com.myhealthappcar.ui.screens.fallos.FallosScreen
import com.myhealthappcar.ui.screens.fallos.designSampleFallos
import com.myhealthappcar.ui.screens.resumen.ResumenScreen
import com.myhealthappcar.ui.screens.resumen.designSampleResumen

/**
 * Vista previa de diseno (solo se llega desde builds depurables, ver `MainActivity`): pinta cada pantalla con los
 * valores EXACTOS del HTML de Juice para compararla pixel a pixel con el navegador. No lee nada del coche.
 */
@Composable
fun DesignPreviewRoot(screen: String) {
    DesignPreviewFrame {
        when (screen) {
            "escaneo" -> Tabbed(AppTab.ESCANEO) { EscaneoScreen(designSampleEscaneo, onReport = {}, onRescan = {}) }
            "envivo" -> Tabbed(AppTab.EN_VIVO) { EnVivoScreen(designSampleEnVivo) }
            "fallos" -> Tabbed(AppTab.FALLOS) {
                FallosScreen(designSampleFallos, onSelectKind = {}, onRetry = {})
            }
            "conexion" -> ConexionScreen(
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
            else -> Tabbed(AppTab.RESUMEN) { ResumenScreen(designSampleResumen, onStartScan = {}) }
        }
    }
}

@Composable
private fun Tabbed(tab: AppTab, content: @Composable () -> Unit) {
    MainScaffold(
        topBar = designSampleTopBar,
        selectedTab = tab,
        onTabSelected = {},
        onOpenConnection = {},
        content = content,
    )
}
