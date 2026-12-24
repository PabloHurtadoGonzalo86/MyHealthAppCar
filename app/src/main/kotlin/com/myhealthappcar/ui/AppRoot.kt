package com.myhealthappcar.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myhealthappcar.data.bluetooth.requiredBluetoothPermissions
import com.myhealthappcar.ui.model.AppTab
import com.myhealthappcar.ui.screens.conexion.ConexionScreen
import com.myhealthappcar.ui.screens.envivo.EnVivoScreen
import com.myhealthappcar.ui.screens.escaneo.EscaneoScreen
import com.myhealthappcar.ui.screens.fallos.FallosScreen
import com.myhealthappcar.ui.screens.resumen.ResumenScreen
import com.myhealthappcar.ui.theme.MyHealthTheme

/** Raiz de la app: marco con pestanas + pantalla Conexion (a la que se llega desde el chip OBD de la barra superior). */
@Composable
fun AppRoot(viewModel: HealthViewModel) {
    val core by viewModel.core.collectAsStateWithLifecycle()
    var showConnection by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    // Si el permiso se concede o revoca desde Ajustes del sistema, se lee de nuevo al volver a la app.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshPermission() }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.refreshPermission()
        viewModel.searchAdapters()
    }
    val requestPermissions = { permissionLauncher.launch(requiredBluetoothPermissions().toTypedArray()) }

    // Un auto-escaneo tarda alrededor de un minuto: si la pantalla se apaga, Android puede congelar la app.
    val view = LocalView.current
    if (core.scanning) {
        DisposableEffect(view) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }
    }

    MyHealthTheme {
        if (showConnection) {
            BackHandler { showConnection = false }
            ConexionScreen(
                state = core.conexionState(System.currentTimeMillis()),
                onBack = { showConnection = false },
                onToggleDemo = viewModel::setDemoMode,
                onSearch = { if (core.permissionGranted) viewModel.searchAdapters() else requestPermissions() },
                onSelectAdapter = viewModel::selectAdapter,
                onConnectToggle = viewModel::connectToggle,
                onGrantPermission = { requestPermissions() },
            )
        } else {
            val now = System.currentTimeMillis()
            MainScaffold(
                topBar = core.topBarState(),
                selectedTab = core.tab,
                onTabSelected = viewModel::selectTab,
                onOpenConnection = { showConnection = true },
            ) {
                when (core.tab) {
                    AppTab.RESUMEN -> ResumenScreen(
                        state = core.resumenState(now),
                        onStartScan = { viewModel.startScan() },
                    )
                    AppTab.ESCANEO -> EscaneoScreen(
                        state = core.escaneoState(),
                        onReport = { shareReport(context, core.reportText(now)) },
                        onRescan = { viewModel.startScan() },
                    )
                    AppTab.EN_VIVO -> EnVivoScreen(state = core.enVivoState())
                    AppTab.FALLOS -> FallosScreen(
                        state = core.fallosState(),
                        onSelectKind = viewModel::selectDtcKind,
                        onRetry = viewModel::rereadCodes,
                    )
                }
            }
        }
    }
}

private fun shareReport(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, null))
}
