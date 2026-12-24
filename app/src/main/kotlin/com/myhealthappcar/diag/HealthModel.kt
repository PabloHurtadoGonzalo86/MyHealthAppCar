package com.myhealthappcar.diag

import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.obd.DtcCategory
import com.myhealthappcar.obd.PidReading
import com.myhealthappcar.obd.ReadinessStatus
import com.myhealthappcar.ui.model.HealthLevel
import com.myhealthappcar.ui.model.SystemCard
import com.myhealthappcar.ui.model.SystemId

/**
 * Todo lo que la app ha leido del coche en el ultimo ciclo. Un campo `null` significa "ninguna centralita contesto"
 * (distinto de una lista vacia = "contesto y no hay codigos").
 */
data class ObdSnapshot(
    val supportedPids: Set<Int> = emptySet(),
    val readings: Map<Int, PidReading> = emptyMap(),
    val readiness: ReadinessStatus? = null,
    val stored: List<Dtc>? = null,
    val pending: List<Dtc>? = null,
    val permanent: List<Dtc>? = null,
    val vin: String? = null,
) {
    /**
     * Hay datos sobre los que calcular salud: la lista de almacenados o, sin ella, algun problema leido por otra via (MIL
     * encendido, numero de codigos del PID 01, codigo pendiente o permanente). Sin la lista de almacenados, no haber
     * visto ningun problema no prueba que el coche este bien.
     */
    val hasDiagnosticData: Boolean
        get() = stored != null || readiness?.let { it.milOn || it.dtcCount > 0 } == true ||
            !pending.isNullOrEmpty() || !permanent.isNullOrEmpty()

    /** Alguna de las cuatro lecturas de diagnostico contesto, aunque fuera con una lista vacia. */
    val hasDiagnosticAnswer: Boolean
        get() = readiness != null || stored != null || pending != null || permanent != null
}

/** Resultado de la puntuacion orientativa. [score] es null cuando no hay datos que puntuar. */
data class ScoreResult(val score: Int?, val level: HealthLevel, val label: String)

/**
 * Modelo de salud de la app. Es una puntuacion ORIENTATIVA propia, no un dictamen de taller ni del fabricante:
 *
 * ```
 * 100
 *  - 25  si el testigo MIL esta encendido (PID 01)
 *  - 10  por cada codigo almacenado (servicio 03), maximo 40
 *  -  4  por cada codigo pendiente (servicio 07) que no este ya almacenado, maximo 12
 *  - 10  por cada codigo permanente (servicio 0A) que no este ya almacenado, maximo 20
 *  - 10  por cada centralita con algun fallo del auto-escaneo (UDS) que no este en las listas anteriores, maximo 30. Si
 *        el coche dice tener codigos almacenados pero no da la lista, no se puede comparar y esto no resta
 * ```
 *
 * Nivel: FALLO si la puntuacion es menor de 60; ATENCION si hay cualquier codigo almacenado/permanente, MIL
 * encendido o codigos pendientes; OK en otro caso. Los sistemas se agrupan por rango SAE J2012 del codigo P0xxx
 * (P04xx emisiones, P07xx-P09xx transmision, P0Axx propulsion hibrida; resto de P = motor), C = chasis (frenos/ABS)
 * y B = carroceria (airbags/SRS). Un sistema sin ningun dato real se muestra "sin datos": nunca se da por sano
 * algo que no se ha podido verificar.
 *
 * Motor, Transmision, Emisiones y Bateria hibrida solo pueden salir en OK si el coche contesto a la lista de codigos
 * almacenados (servicio 03); sin ella quedan "sin datos", mostrando aun el valor medido (°C, %) si lo hay. La
 * puntuacion solo se calcula cuando [ObdSnapshot.hasDiagnosticData] o el auto-escaneo encontro fallos. "Sin fallos en lo leído"
 * exige ademas que contestara la lista de pendientes y que el auto-escaneo no dejara centralitas con codigos sin leer.
 */
object HealthModel {
    private const val MIL_PENALTY = 25
    private const val STORED_PENALTY = 10
    private const val STORED_CAP = 40
    private const val PENDING_PENALTY = 4
    private const val PENDING_CAP = 12
    private const val PERMANENT_PENALTY = 10
    private const val PERMANENT_CAP = 20
    private const val SCANNED_ECU_PENALTY = 10
    private const val SCANNED_ECU_CAP = 30
    private const val FAILURE_BELOW = 60

    private const val PID_COOLANT = 0x05
    private const val PID_HYBRID_BATTERY = 0x5B

    const val NO_VALUE: String = "—"

    /** Sistema al que pertenece un codigo, o null si no tiene tarjeta propia (red U). */
    fun systemOf(dtc: Dtc): SystemId? = when (dtc.category) {
        DtcCategory.POWERTRAIN -> powertrainSystem(dtc.code)
        DtcCategory.CHASSIS -> SystemId.FRENOS_ABS
        DtcCategory.BODY -> SystemId.AIRBAGS_SRS
        DtcCategory.NETWORK -> null
    }

    private fun powertrainSystem(code: String): SystemId {
        // Solo los P0xxx definidos por SAE tienen rangos por sistema; P1/P2/P3 (fabricante, etc.) van a Motor.
        if (code.length != 5 || code[1] != '0') return SystemId.MOTOR
        return when (code[2].uppercaseChar()) {
            '4' -> SystemId.EMISIONES
            '7', '8', '9' -> SystemId.TRANSMISION
            'A' -> SystemId.BATERIA_HIBRIDA
            else -> SystemId.MOTOR
        }
    }

    /** [scanEntries]: resultado del ultimo auto-escaneo, si lo hay. */
    fun score(snapshot: ObdSnapshot, scanEntries: List<EcuScanEntry>? = null): ScoreResult {
        val faultyEcus = newFaultyEcus(snapshot, scanEntries.orEmpty())
        if (!snapshot.hasDiagnosticData && faultyEcus == 0) return ScoreResult(null, HealthLevel.SIN_DATOS, "Sin datos")
        val stored = snapshot.stored.orEmpty()
        val storedCodes = stored.mapTo(HashSet()) { it.code }
        val storedCount = if (snapshot.stored == null) snapshot.readiness?.dtcCount ?: 0 else stored.size
        val pendingCount = snapshot.pending.orEmpty().count { it.code !in storedCodes }
        val permanentCount = snapshot.permanent.orEmpty().count { it.code !in storedCodes }
        val milOn = snapshot.readiness?.milOn == true

        var score = 100
        if (milOn) score -= MIL_PENALTY
        score -= minOf(storedCount * STORED_PENALTY, STORED_CAP)
        score -= minOf(pendingCount * PENDING_PENALTY, PENDING_CAP)
        score -= minOf(permanentCount * PERMANENT_PENALTY, PERMANENT_CAP)
        val onlyScannedFaults = score == 100 && faultyEcus > 0
        score -= minOf(faultyEcus * SCANNED_ECU_PENALTY, SCANNED_ECU_CAP)
        score = score.coerceAtLeast(0)

        val level = when {
            score < FAILURE_BELOW -> HealthLevel.FALLO
            score < 100 -> HealthLevel.ATENCION
            else -> HealthLevel.OK
        }
        val unread = scanEntries.orEmpty().any { it.codesUnread }
        val label = when (level) {
            HealthLevel.OK -> if (snapshot.pending != null && !unread) "Sin fallos en lo leído" else "Sin códigos almacenados"
            HealthLevel.ATENCION -> if (onlyScannedFaults) "Fallos en el auto-escaneo" else "Requiere atención"
            HealthLevel.FALLO -> "Fallos detectados"
            HealthLevel.SIN_DATOS -> "Sin datos"
        }
        return ScoreResult(score, level, label)
    }

    /** Centralitas del auto-escaneo con algun fallo que OBD no ha dado ya. */
    private fun newFaultyEcus(snapshot: ObdSnapshot, entries: List<EcuScanEntry>): Int {
        if (snapshot.stored == null && (snapshot.readiness?.dtcCount ?: 0) > 0) return 0
        val known = (snapshot.stored.orEmpty() + snapshot.pending.orEmpty() + snapshot.permanent.orEmpty())
            .mapTo(HashSet()) { it.code }
        return entries.count { entry ->
            (entry.udsFaultCount ?: 0) > 0 && (entry.udsFaultCodes.isEmpty() || entry.udsFaultCodes.any { it !in known })
        }
    }

    /** Las seis tarjetas del Resumen. Los valores siempre salen de lecturas reales (o del simulador en modo demo). */
    fun systems(snapshot: ObdSnapshot): List<SystemCard> = listOf(
        batteryCard(snapshot),
        engineCard(snapshot),
        codeCard(SystemId.TRANSMISION, "Transmisión eCVT", snapshot, observed = snapshot.stored != null),
        codeCard(SystemId.FRENOS_ABS, "Frenos y ABS", snapshot, observed = false),
        codeCard(SystemId.AIRBAGS_SRS, "Airbags SRS", snapshot, observed = false),
        emissionsCard(snapshot),
    )

    private fun allCodes(snapshot: ObdSnapshot): List<Dtc> =
        (snapshot.stored.orEmpty() + snapshot.permanent.orEmpty()).distinctBy { it.code }

    private fun pendingOnly(snapshot: ObdSnapshot): List<Dtc> {
        val storedCodes = allCodes(snapshot).mapTo(HashSet()) { it.code }
        return snapshot.pending.orEmpty().filter { it.code !in storedCodes }
    }

    /**
     * Tarjeta basada en codigos de un sistema. [observed] indica si OBD estandar llega a ese sistema: para Frenos/ABS y
     * Airbags el OBD generico NO consulta esas centralitas, asi que sin codigos de su familia se muestra "sin datos".
     */
    private fun codeCard(id: SystemId, title: String, snapshot: ObdSnapshot, observed: Boolean): SystemCard {
        val faults = allCodes(snapshot).count { systemOf(it) == id }
        val warnings = pendingOnly(snapshot).count { systemOf(it) == id }
        return when {
            faults > 0 -> SystemCard(id, title, HealthLevel.FALLO, faultsText(faults))
            warnings > 0 -> SystemCard(id, title, HealthLevel.ATENCION, warningsText(warnings))
            observed -> SystemCard(id, title, HealthLevel.OK, faultsText(0))
            else -> SystemCard(id, title, HealthLevel.SIN_DATOS, NO_VALUE)
        }
    }

    private fun batteryCard(snapshot: ObdSnapshot): SystemCard {
        val title = "Batería híbrida"
        val codes = codeCard(SystemId.BATERIA_HIBRIDA, title, snapshot, observed = false)
        if (codes.level == HealthLevel.FALLO || codes.level == HealthLevel.ATENCION) return codes
        val remaining = snapshot.readings[PID_HYBRID_BATTERY] ?: return codes
        return SystemCard(SystemId.BATERIA_HIBRIDA, title, levelWithoutFaults(snapshot), "${remaining.value.toInt()} %")
    }

    /** Sin fallos conocidos solo se puede decir OK si el coche contesto a la lista de codigos almacenados. */
    private fun levelWithoutFaults(snapshot: ObdSnapshot): HealthLevel =
        if (snapshot.stored != null) HealthLevel.OK else HealthLevel.SIN_DATOS

    private fun engineCard(snapshot: ObdSnapshot): SystemCard {
        val title = "Motor 1.5"
        val codes = codeCard(SystemId.MOTOR, title, snapshot, observed = false)
        if (codes.level == HealthLevel.FALLO || codes.level == HealthLevel.ATENCION) return codes
        val coolant = snapshot.readings[PID_COOLANT]
        return when {
            coolant != null ->
                SystemCard(SystemId.MOTOR, title, levelWithoutFaults(snapshot), "${coolant.value.toInt()} °C")
            snapshot.stored != null -> SystemCard(SystemId.MOTOR, title, HealthLevel.OK, faultsText(0))
            else -> codes
        }
    }

    private fun emissionsCard(snapshot: ObdSnapshot): SystemCard {
        val title = "Emisiones"
        val codes = codeCard(SystemId.EMISIONES, title, snapshot, observed = snapshot.stored != null)
        // El testigo MIL encendido es un dato leido: se muestra aunque la lista de almacenados no haya contestado.
        val withoutCodes = codes.level == HealthLevel.OK || codes.level == HealthLevel.SIN_DATOS
        if (withoutCodes && snapshot.readiness?.milOn == true) {
            return SystemCard(SystemId.EMISIONES, title, HealthLevel.ATENCION, "MIL encendido")
        }
        return codes
    }

    private fun faultsText(count: Int): String = if (count == 1) "1 fallo" else "$count fallos"

    private fun warningsText(count: Int): String = if (count == 1) "1 aviso" else "$count avisos"
}
