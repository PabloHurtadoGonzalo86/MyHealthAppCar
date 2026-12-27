package com.myhealthappcar.ui

import com.myhealthappcar.diag.ObdSnapshot
import com.myhealthappcar.obd.ObdProtocolException
import com.myhealthappcar.obd.ObdTimeoutException
import com.myhealthappcar.ui.model.AppTab
import com.myhealthappcar.ui.model.ConnectionStatus
import com.myhealthappcar.ui.model.EnVivoUiState
import java.io.IOException

/*
 * Cambios de estado de [AppCore] y textos de error que no dependen de Android: se prueban con tests unitarios.
 */

private const val GENERIC_ERROR = "No se pudo comunicar con el adaptador."
private const val SCAN_INTERRUPTED = "El auto-escaneo se ha interrumpido al desconectar."
private const val FULL_PROGRESS = 100

/** Un auto-escaneo en marcha cuyos resultados aun no se han publicado. */
private val AppCore.scanUnfinished: Boolean get() = scanning && scanProgress < FULL_PROGRESS

/**
 * Solo llegan al usuario los textos de nuestras excepciones (las del modulo `:obd` y las que lanzan nuestros
 * transportes Bluetooth, ya en espanol); cualquier otra cosa se resume.
 */
internal fun userMessage(error: Exception): String = when (error) {
    is ObdProtocolException, is ObdTimeoutException, is IOException, is SecurityException -> error.message ?: GENERIC_ERROR
    else -> GENERIC_ERROR
}

/** Se pidio un auto-escaneo sin estar conectado: se explica en la pestana Escaneo. No es un escaneo fallido. */
internal fun AppCore.scanRejected(showTab: Boolean): AppCore = copy(
    // El motivo de un intento anterior haria pasar por fallido a este, que no ha empezado.
    scanError = null,
    scanHint = if (connection == ConnectionStatus.CONECTANDO) {
        "Espera a que termine la conexión."
    } else {
        "Conecta primero con el coche desde Conexión."
    },
    tab = if (showTab) AppTab.ESCANEO else tab,
)

/** Elegir otro adaptador puede ser cambiar de coche: lo leido con el anterior deja de mostrarse. */
internal fun AppCore.adapterSelected(address: String): AppCore = if (address == selectedAddress || demoMode) {
    copy(selectedAddress = address)
} else {
    copy(
        selectedAddress = address,
        snapshot = ObdSnapshot(),
        scanEntries = null,
        scanProgress = 0,
        autoScan = null,
        lastScanAtMillis = null,
        lastReadAtMillis = null,
        lastContactMillis = null,
        adapterInfo = null,
        readAttempted = false,
        error = null,
        scanError = null,
        scanHint = null,
        rereadNotice = null,
    )
}

/** Como va el auto-escaneo del viaje. Si ha acabado se ve como cualquier otro, salvo que haya uno a mano en marcha. */
internal fun AppCore.autoScanned(status: AutoScanStatus): AppCore = if (status is AutoScanStatus.Done && !scanning) {
    copy(
        autoScan = status,
        scanEntries = status.entries,
        scanProgress = FULL_PROGRESS,
        lastScanAtMillis = status.atMillis,
        scanError = null,
        scanHint = null,
    )
} else {
    copy(autoScan = status)
}

/** La sesion ha terminado por un fallo y el adaptador ya esta liberado. [live] es el estado en vivo ya vaciado. */
internal fun AppCore.sessionFailed(message: String, live: EnVivoUiState): AppCore = copy(
    connection = ConnectionStatus.DESCONECTADO,
    error = message,
    live = live,
    loadingSnapshot = false,
    scanning = false,
    // Un fallo que corta un auto-escaneo es tambien el motivo de que este no haya terminado.
    scanError = if (scanUnfinished) message else scanError,
    scanHint = null,
    rereadNotice = null,
)

/** El usuario cierra la sesion (boton Desconectar u otro adaptador): lo que estuviera en marcha queda interrumpido. */
internal fun AppCore.sessionClosed(live: EnVivoUiState): AppCore = copy(
    connection = ConnectionStatus.DESCONECTADO,
    live = live,
    loadingSnapshot = false,
    scanning = false,
    scanError = if (scanUnfinished) SCAN_INTERRUPTED else scanError,
    scanHint = null,
    rereadNotice = null,
)
