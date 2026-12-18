package com.myhealthappcar.diag

import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.obd.DtcCategory
import com.myhealthappcar.ui.model.ConnectionChip
import com.myhealthappcar.ui.model.ConnectionStatus
import com.myhealthappcar.ui.model.DemoBanner
import com.myhealthappcar.ui.model.DtcListKind
import com.myhealthappcar.ui.model.DtcRow
import com.myhealthappcar.ui.model.EcuRow
import com.myhealthappcar.ui.model.EcuStatus
import com.myhealthappcar.ui.model.EscaneoUiState
import com.myhealthappcar.ui.model.FallosUiState
import com.myhealthappcar.ui.model.ResumenUiState
import com.myhealthappcar.ui.model.TopBarState
import com.myhealthappcar.ui.model.VehicleData
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Convierte lo leido del coche ([ObdSnapshot], resultado del escaneo) en los estados que pintan las pantallas.
 * Es logica pura (sin Android) para poder probarla con tests unitarios. Los textos salen ya en espanol de Espana.
 */
object UiMapper {
    const val PID_ODOMETER = 0xA6
    const val DEMO_BANNER_TEXT = "MODO DEMO · DATOS SIMULADOS"
    const val VEHICLE_LABEL = "Híbrido 1.5 eCVT"
    private const val CHIP_LABEL = "OBD · BT"
    private val SPAIN: Locale = Locale.forLanguageTag("es-ES")

    /**
     * Sistemas del coche que el OBD-II estandar NO consulta: la app no los verifica y lo dice. Son sistemas que tiene
     * cualquier coche moderno; no se afirma nada sobre sus centralitas concretas (nombres, direcciones, protocolo).
     */
    private val UNVERIFIED_SYSTEMS = listOf(
        "Frenos y ABS",
        "Airbags SRS",
        "Carrocería",
        "Cuadro de instrumentos",
        "Climatización",
        "Asistencia a la conducción",
    )

    fun topBar(status: ConnectionStatus, demoMode: Boolean): TopBarState = TopBarState(
        connection = ConnectionChip(label = CHIP_LABEL, status = status),
        banner = DemoBanner(visible = demoMode, text = DEMO_BANNER_TEXT, vehicleLabel = VEHICLE_LABEL),
    )

    fun resumen(snapshot: ObdSnapshot, lastScanAtMillis: Long?, scanning: Boolean, nowMillis: Long): ResumenUiState {
        val score = HealthModel.score(snapshot)
        val odometer = snapshot.readings[PID_ODOMETER]?.let { "${LiveTracker.format(it.value, 0)} km" }
        return ResumenUiState(
            score = score.score,
            scoreLabel = score.label,
            scoreLevel = score.level,
            lastScanText = lastScanText(lastScanAtMillis, nowMillis),
            systems = HealthModel.systems(snapshot),
            vehicle = VehicleData(vin = snapshot.vin, odometer = odometer),
            scanning = scanning,
        )
    }

    fun lastScanText(lastScanAtMillis: Long?, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (lastScanAtMillis == null) return "Sin escanear todavía"
        val at = Instant.ofEpochMilli(lastScanAtMillis).atZone(zone)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val time = at.format(DateTimeFormatter.ofPattern("HH:mm", SPAIN))
        return when (at.toLocalDate()) {
            today -> "Último escaneo · hoy $time"
            today.minusDays(1) -> "Último escaneo · ayer $time"
            else -> "Último escaneo · ${at.format(DateTimeFormatter.ofPattern("d MMM HH:mm", SPAIN))}"
        }
    }

    fun escaneo(entries: List<EcuScanEntry>?, running: Boolean, progressPercent: Int): EscaneoUiState {
        val title = when {
            running -> "Escaneando centralitas…"
            entries == null -> "Listo para escanear"
            else -> "Auto-escaneo completado"
        }
        val rows = if (entries == null) {
            emptyList()
        } else {
            entries.map { entry ->
                EcuRow(
                    name = ecuName(entry),
                    address = "CAN 0x%03X".format(entry.info.address.requestId),
                    status = EcuStatus.RESPONDIO,
                    faultCount = entry.udsFaultCount,
                )
            } + UNVERIFIED_SYSTEMS.map { name -> EcuRow(name, "—", EcuStatus.NO_VERIFICADO, null) }
        }
        return EscaneoUiState(title = title, progressPercent = progressPercent, running = running, rows = rows)
    }

    private fun ecuName(entry: EcuScanEntry): String = when (val id = entry.info.address.requestId) {
        0x7E0 -> "ECU n.º 1 · Motor (ECM)"
        in 0x7E1..0x7E7 -> "ECU n.º ${id - 0x7E0 + 1} (ISO 15765-4)"
        else -> "Centralita sin identificar"
    }

    fun fallos(snapshot: ObdSnapshot, selected: DtcListKind, loading: Boolean): FallosUiState {
        val list = when (selected) {
            DtcListKind.ALMACENADOS -> snapshot.stored
            DtcListKind.PENDIENTES -> snapshot.pending
            DtcListKind.PERMANENTES -> snapshot.permanent
        }.orEmpty()
        // Regla propia y orientativa (documentada en README): un codigo almacenado o permanente es "critico"
        // (rojo); uno pendiente aun no se ha confirmado y se pinta en ambar.
        val critical = selected != DtcListKind.PENDIENTES
        return FallosUiState(selected = selected, rows = list.map { dtcRow(it, critical) }, loading = loading)
    }

    private fun dtcRow(dtc: Dtc, critical: Boolean): DtcRow = DtcRow(
        code = dtc.code,
        categoryLabel = when (dtc.category) {
            DtcCategory.POWERTRAIN -> "Motor"
            DtcCategory.CHASSIS -> "Chasis"
            DtcCategory.BODY -> "Carrocería"
            DtcCategory.NETWORK -> "Red"
        },
        isGeneric = dtc.isGeneric,
        // Sin tabla verificada de descripciones: la pantalla muestra "Sin descripcion verificada".
        description = null,
        critical = critical,
    )
}
