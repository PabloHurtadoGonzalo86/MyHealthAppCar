package com.myhealthappcar.diag

import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.obd.DtcCategory
import com.myhealthappcar.ui.model.ConnectionChip
import com.myhealthappcar.ui.model.ConnectionStatus
import com.myhealthappcar.ui.model.DemoBanner
import com.myhealthappcar.ui.model.DtcEmptyReason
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

    private const val NO_ECU_NOTICE = "Ninguna centralita ha respondido al auto-escaneo."
    private const val POSSIBLE_NAMES_FOOTNOTE =
        "Los nombres «Posible…» vienen de otros modelos Honda (proyecto opendbc y catálogos de recambios); " +
            "no están confirmados para este coche."

    fun topBar(status: ConnectionStatus, demoMode: Boolean): TopBarState = TopBarState(
        connection = ConnectionChip(label = CHIP_LABEL, status = status),
        banner = DemoBanner(visible = demoMode, text = DEMO_BANNER_TEXT, vehicleLabel = VEHICLE_LABEL),
    )

    fun resumen(
        snapshot: ObdSnapshot,
        lastScanAtMillis: Long?,
        lastReadAtMillis: Long?,
        scanning: Boolean,
        nowMillis: Long,
        scanEntries: List<EcuScanEntry>? = null,
    ): ResumenUiState {
        val score = HealthModel.score(snapshot, scanEntries)
        val odometer = snapshot.readings[PID_ODOMETER]?.let { "${LiveTracker.format(it.value, 0)} km" }
        return ResumenUiState(
            score = score.score,
            scoreLabel = score.label,
            scoreLevel = score.level,
            lastScanText = lastScanText(lastScanAtMillis, lastReadAtMillis, nowMillis),
            systems = HealthModel.systems(snapshot),
            vehicle = VehicleData(vin = snapshot.vin, odometer = odometer),
            scanning = scanning,
        )
    }

    /**
     * De cuando son los datos del Resumen. Si el auto-escaneo termino releyendo el coche hay una sola hora; si no, se
     * dan las dos, porque la puntuacion junta la ultima lectura con los fallos de ese escaneo.
     */
    fun lastScanText(
        lastScanAtMillis: Long?,
        lastReadAtMillis: Long?,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = when {
        lastScanAtMillis != null && (lastReadAtMillis == null || lastScanAtMillis == lastReadAtMillis) ->
            "Último escaneo · ${whenText(lastScanAtMillis, nowMillis, zone)}"
        lastScanAtMillis != null && lastReadAtMillis != null ->
            "Última lectura · ${whenText(lastReadAtMillis, nowMillis, zone)} · " +
                "escaneo ${whenText(lastScanAtMillis, nowMillis, zone)}"
        lastReadAtMillis != null -> "Última lectura · ${whenText(lastReadAtMillis, nowMillis, zone)}"
        else -> "Sin escanear todavía"
    }

    /** «hoy 14:26», «ayer 14:26» o el dia y la hora. */
    fun whenText(millis: Long, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val at = Instant.ofEpochMilli(millis).atZone(zone)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val time = at.format(DateTimeFormatter.ofPattern("HH:mm", SPAIN))
        return when (at.toLocalDate()) {
            today -> "hoy $time"
            today.minusDays(1) -> "ayer $time"
            else -> at.format(DateTimeFormatter.ofPattern("d MMM HH:mm", SPAIN))
        }
    }

    /**
     * [failed]: el ultimo intento de auto-escaneo no termino. Las filas de un escaneo anterior no se muestran bajo ese
     * titulo, porque parecerian un resultado parcial; mientras corre uno nuevo, tampoco. [finishedAt] es la hora ya
     * escrita del escaneo al que pertenecen las filas.
     */
    fun escaneo(
        entries: List<EcuScanEntry>?,
        running: Boolean,
        progressPercent: Int,
        failed: Boolean = false,
        finishedAt: String? = null,
    ): EscaneoUiState {
        val title = when {
            running -> "Escaneando centralitas…"
            failed -> "Auto-escaneo no completado"
            entries == null -> "Listo para escanear"
            else -> "Auto-escaneo completado"
        }
        val shown = entries.takeUnless { failed || running }
        val guesses = shown.orEmpty().map { HondaEcuNames.forRequestId(it.info.address.requestId) }
        val rows = if (shown == null) {
            emptyList()
        } else {
            val replaced = guesses.mapNotNullTo(HashSet()) { it?.replaces }
            shown.zip(guesses) { entry, guess ->
                EcuRow(
                    name = guess?.name ?: ecuName(entry),
                    address = "CAN 0x%03X".format(entry.info.address.requestId),
                    status = EcuStatus.RESPONDIO,
                    faultCount = entry.udsFaultCount,
                    codesGap = entry.codesGap.takeIf { entry.codesUnread },
                    reference = entry.reference,
                )
            } + UnverifiedSystem.entries.filter { it !in replaced }
                .map { EcuRow(it.label, "—", EcuStatus.NO_VERIFICADO, null) }
        }
        return EscaneoUiState(
            title = title,
            progressPercent = progressPercent,
            running = running,
            rows = rows,
            notice = NO_ECU_NOTICE.takeIf { !running && shown != null && shown.isEmpty() },
            footnote = listOfNotNull(
                finishedAt?.takeIf { shown != null }?.let { "Escaneo terminado $it." },
                POSSIBLE_NAMES_FOOTNOTE.takeIf { guesses.any { it != null } },
            ).joinToString(" ").ifEmpty { null },
        )
    }

    private fun ecuName(entry: EcuScanEntry): String = when (val id = entry.info.address.requestId) {
        0x7E0 -> "ECU n.º 1 · Motor (ECM)"
        in 0x7E1..0x7E7 -> "ECU n.º ${id - 0x7E0 + 1} (ISO 15765-4)"
        else -> "Centralita sin identificar"
    }

    /** [readAttempted]: ya se ha intentado leer, asi que una lista ausente es una lectura sin respuesta, no "sin leer". */
    fun fallos(
        snapshot: ObdSnapshot,
        selected: DtcListKind,
        loading: Boolean,
        readAttempted: Boolean = false,
    ): FallosUiState {
        val list = when (selected) {
            DtcListKind.ALMACENADOS -> snapshot.stored
            DtcListKind.PENDIENTES -> snapshot.pending
            DtcListKind.PERMANENTES -> snapshot.permanent
        }
        val emptyReason = when {
            list != null -> DtcEmptyReason.SIN_CODIGOS
            readAttempted || snapshot.supportedPids.isNotEmpty() || snapshot.hasDiagnosticAnswer -> DtcEmptyReason.SIN_RESPUESTA
            else -> DtcEmptyReason.SIN_LEER
        }
        // Regla propia y orientativa (documentada en README): un codigo almacenado o permanente es "critico"
        // (rojo); uno pendiente aun no se ha confirmado y se pinta en ambar.
        val critical = selected != DtcListKind.PENDIENTES
        return FallosUiState(
            selected = selected,
            rows = list.orEmpty().map { dtcRow(it, critical) },
            loading = loading,
            emptyReason = emptyReason,
        )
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
