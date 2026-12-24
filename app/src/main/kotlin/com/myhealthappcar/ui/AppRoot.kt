package com.myhealthappcar.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import com.myhealthappcar.data.bluetooth.missingTripPermissions
import com.myhealthappcar.data.bluetooth.requiredBluetoothPermissions
import com.myhealthappcar.telemetry.LocationAccess
import com.myhealthappcar.telemetry.locationAccess
import com.myhealthappcar.ui.model.AppTab
import com.myhealthappcar.ui.model.ConnectionStatus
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

    // Al conectar con el coche real se piden una vez los permisos opcionales del viaje; se conecta aunque se nieguen.
    var tripPermissionsAsked by rememberSaveable { mutableStateOf(false) }
    val tripPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.refreshPermission()
        viewModel.connect()
    }
    // Si Android ya no muestra la pregunta (se nego dos veces), queda la ficha de la app en Ajustes.
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.refreshPermission()
        val access = context.locationAccess()
        if (access == LocationAccess.NO_PERMISSION || access == LocationAccess.APPROXIMATE) {
            val appPage = Uri.fromParts("package", context.packageName, null)
            context.openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appPage))
        }
    }
    val fixLocation = {
        if (context.locationAccess() == LocationAccess.TURNED_OFF) {
            context.openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        } else {
            locationLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }
    val connectToggle = {
        val connecting = !core.demoMode && core.permissionGranted && core.connection == ConnectionStatus.DESCONECTADO
        val missing = if (connecting && !tripPermissionsAsked) context.missingTripPermissions() else emptyList()
        if (missing.isEmpty()) {
            viewModel.connectToggle()
        } else {
            tripPermissionsAsked = true
            tripPermissionLauncher.launch(missing.toTypedArray())
        }
    }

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
            val telemetry by viewModel.telemetryStatus.collectAsStateWithLifecycle()
            ConexionScreen(
                state = core.conexionState(System.currentTimeMillis(), telemetry = telemetry),
                onBack = { showConnection = false },
                onToggleDemo = viewModel::setDemoMode,
                onSearch = { if (core.permissionGranted) viewModel.searchAdapters() else requestPermissions() },
                onSelectAdapter = viewModel::selectAdapter,
                onConnectToggle = connectToggle,
                onGrantPermission = { requestPermissions() },
                onPasteServer = { viewModel.setTelemetryServer(clipboardText(context)) },
                onFixLocation = fixLocation,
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
                        state = core.escaneoState(now),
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

private fun clipboardText(context: Context): String {
    val clip = context.getSystemService(ClipboardManager::class.java).primaryClip ?: return ""
    return if (clip.itemCount > 0) clip.getItemAt(0).coerceToText(context).toString() else ""
}

private fun shareReport(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, null))
}

private fun Context.openSettings(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // Este movil no tiene esa pantalla de ajustes.
    }
}
