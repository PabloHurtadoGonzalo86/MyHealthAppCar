package com.myhealthappcar.ui

import com.myhealthappcar.data.bluetooth.AdapterCandidate
import com.myhealthappcar.data.bluetooth.AdapterKind
import com.myhealthappcar.diag.UiMapper
import com.myhealthappcar.ui.model.AdapterRow
import com.myhealthappcar.ui.model.AdapterTransport
import com.myhealthappcar.ui.model.ConexionUiState
import com.myhealthappcar.ui.model.ConnectionDetail
import com.myhealthappcar.ui.model.ConnectionStatus
import com.myhealthappcar.ui.model.EnVivoUiState
import com.myhealthappcar.ui.model.EscaneoUiState
import com.myhealthappcar.ui.model.FallosUiState
import com.myhealthappcar.ui.model.ResumenUiState
import com.myhealthappcar.ui.model.TopBarState
import java.time.ZoneId

/*
 * Conversion de [AppCore] (estado en bruto del ViewModel) a los estados hoisted de cada pantalla.
 * Sin Android: se puede probar con tests unitarios.
 */

private const val NO_VALUE = "—"
private const val ADDRESS_HEAD = 8
private const val ADDRESS_TAIL = 5

fun AppCore.topBarState(): TopBarState = UiMapper.topBar(connection, demoMode)

fun AppCore.resumenState(nowMillis: Long): ResumenUiState =
    UiMapper.resumen(snapshot, lastScanAtMillis, lastReadAtMillis, scanning, nowMillis, scanEntries)

fun AppCore.escaneoState(): EscaneoUiState {
    val state = UiMapper.escaneo(scanEntries, scanning, scanProgress, failed = scanError != null)
    return state.copy(notice = scanHint ?: scanError ?: state.notice)
}

/** Sin conexion, conectando, durante un auto-escaneo o sin valores no se muestra ninguno: podrian no ser actuales. */
fun AppCore.enVivoState(): EnVivoUiState {
    val notice = when {
        connection == ConnectionStatus.DESCONECTADO -> "Conecta con el coche para ver los datos en vivo."
        connection == ConnectionStatus.CONECTANDO -> "Conectando con el coche…"
        scanning -> "En pausa: el auto-escaneo está usando el adaptador."
        live.rpm == null && live.speedKmh == null && live.readings.isEmpty() -> "El coche no está enviando datos en vivo."
        else -> return live
    }
    return EnVivoUiState(rpm = null, speedKmh = null, readings = emptyList(), notice = notice)
}

fun AppCore.fallosState(): FallosUiState = UiMapper
    .fallos(snapshot, dtcKind, loadingSnapshot, connected = connection == ConnectionStatus.CONECTADO)
    .copy(notice = rereadNotice ?: error.takeIf { connection == ConnectionStatus.DESCONECTADO })

fun AppCore.conexionState(nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): ConexionUiState {
    val statusText = when (connection) {
        ConnectionStatus.CONECTADO -> "Conectado"
        ConnectionStatus.CONECTANDO -> "Conectando…"
        ConnectionStatus.DESCONECTADO -> "Desconectado"
    }
    val details = buildList {
        add(ConnectionDetail("Estado", statusText, isStatus = true))
        add(ConnectionDetail("Protocolo detectado", adapterInfo?.protocolName ?: NO_VALUE))
        add(ConnectionDetail("Versión del adaptador", adapterInfo?.elmVersion ?: NO_VALUE))
        val lastContact = lastContactMillis?.let { UiMapper.whenText(it, nowMillis, zone) }
        add(ConnectionDetail("Último contacto", lastContact ?: NO_VALUE))
        error?.let { add(ConnectionDetail("Último error", it)) }
    }
    return ConexionUiState(
        topBar = topBarState(),
        demoMode = demoMode,
        permissionNeeded = !permissionGranted,
        searching = searching,
        adapters = candidates.map { it.toRow(selectedAddress) },
        status = connection,
        details = details,
        canConnect = connection != ConnectionStatus.DESCONECTADO || demoMode || selectedAddress != null,
    )
}

private fun AdapterCandidate.toRow(selectedAddress: String?): AdapterRow = AdapterRow(
    id = address,
    name = name.ifBlank { "Dispositivo sin nombre" },
    shortAddress = shortAddress(address),
    transport = if (kind == AdapterKind.BLE) AdapterTransport.BLE else AdapterTransport.CLASICO,
    probableObd = likelyObd,
    selected = address == selectedAddress,
)

/** `00:1D:A5:68:98:8B` -> `00:1D:A5…98:8B` (como en el diseno). */
fun shortAddress(address: String): String =
    if (address.length <= ADDRESS_HEAD + ADDRESS_TAIL) {
        address
    } else {
        address.take(ADDRESS_HEAD) + "…" + address.takeLast(ADDRESS_TAIL)
    }
