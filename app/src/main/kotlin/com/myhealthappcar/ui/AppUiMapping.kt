package com.myhealthappcar.ui

import com.myhealthappcar.data.bluetooth.AdapterCandidate
import com.myhealthappcar.data.bluetooth.AdapterKind
import com.myhealthappcar.diag.CodesGap
import com.myhealthappcar.diag.EcuScanEntry
import com.myhealthappcar.diag.UiMapper
import com.myhealthappcar.telemetry.LocationAccess
import com.myhealthappcar.telemetry.TelemetryStatus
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

fun AppCore.escaneoState(nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): EscaneoUiState {
    val finishedAt = lastScanAtMillis?.let { UiMapper.whenText(it, nowMillis, zone) }
    val state = UiMapper.escaneo(scanEntries, scanning, scanProgress, failed = scanError != null, finishedAt = finishedAt)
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
    .fallos(snapshot, dtcKind, loadingSnapshot, readAttempted = readAttempted)
    .copy(notice = rereadNotice ?: error.takeIf { connection == ConnectionStatus.DESCONECTADO })

fun AppCore.conexionState(
    nowMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    telemetry: TelemetryStatus = TelemetryStatus(),
): ConexionUiState {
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
        if (!demoMode) autoScan?.let { add(ConnectionDetail("Auto-escaneo", autoScanText(it, connection))) }
        if (!demoMode) addAll(tripDetails(telemetry, locationAccess, serverLinkRejected, nowMillis, zone))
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
        serverSetup = !demoMode,
        locationBlocked = !demoMode && locationAccess != LocationAccess.PRECISE,
    )
}

private fun autoScanText(status: AutoScanStatus, connection: ConnectionStatus): String = when (status) {
    is AutoScanStatus.Pending -> {
        val state = when {
            connection == ConnectionStatus.DESCONECTADO -> "Sin terminar"
            connection == ConnectionStatus.CONECTANDO -> "En pausa"
            status.waiting -> "En pausa hasta parar"
            else -> "En curso"
        }
        "$state · ${status.percent} %"
    }
    AutoScanStatus.Failed -> "No completado"
    is AutoScanStatus.Done -> scanSummary(status.entries)
}

/** «12 centralitas · sin fallos · 3 no dan códigos»: una sin codigos leidos, por lo que sea, no cuenta como sana. */
private fun scanSummary(entries: List<EcuScanEntry>): String {
    if (entries.isEmpty()) return "Ninguna centralita ha respondido"
    val faults = entries.sumOf { it.udsFaultCount ?: 0 }
    val gaps = entries.filter { it.udsFaultCount == null }.groupingBy { it.codesGap }.eachCount()
    return listOfNotNull(
        if (entries.size == 1) "1 centralita" else "${entries.size} centralitas",
        when (faults) {
            0 -> "sin fallos".takeIf { gaps.values.sum() < entries.size }
            1 -> "1 fallo"
            else -> "$faults fallos"
        },
        gaps[CodesGap.SIN_LEER]?.let { "$it sin leer" },
        gaps[CodesGap.NO_LOS_DA]?.let { if (it == 1) "1 no da códigos" else "$it no dan códigos" },
        gaps[CodesGap.SIN_CODIGOS_OBD]?.let { "$it sin códigos OBD" },
    ).joinToString(" · ")
}

private fun tripDetails(
    telemetry: TelemetryStatus,
    location: LocationAccess,
    linkRejected: Boolean,
    nowMillis: Long,
    zone: ZoneId,
): List<ConnectionDetail> = buildList {
    val state = when {
        telemetry.recording -> "Grabando · ${telemetry.events} datos"
        telemetry.endedAlone -> "Terminado solo · ${telemetry.events} datos"
        telemetry.events > 0 -> "Terminado · ${telemetry.events} datos"
        else -> NO_VALUE
    }
    add(ConnectionDetail("Viaje", state))
    val position = when {
        location == LocationAccess.NO_PERMISSION -> "Sin permiso: no se graba"
        location == LocationAccess.TURNED_OFF -> "Apagada en el móvil"
        location == LocationAccess.APPROXIMATE -> "Solo aproximada"
        telemetry.locations > 0 -> "${telemetry.locations} puntos"
        telemetry.recording -> "Buscando señal…"
        else -> "Lista"
    }
    add(ConnectionDetail("Ubicación", position))
    val server = when {
        linkRejected -> "El enlace pegado no es válido"
        telemetry.serverHost == null -> "Sin configurar"
        else -> telemetry.serverHost
    }
    add(ConnectionDetail("Servidor", server))
    if (telemetry.pendingSegments > 0) {
        add(ConnectionDetail("Pendiente de enviar", "${telemetry.pendingSegments} bloques"))
    }
    telemetry.lastUploadMillis?.let { add(ConnectionDetail("Último envío", UiMapper.whenText(it, nowMillis, zone))) }
    telemetry.problem?.let { add(ConnectionDetail("Aviso", it)) }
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
