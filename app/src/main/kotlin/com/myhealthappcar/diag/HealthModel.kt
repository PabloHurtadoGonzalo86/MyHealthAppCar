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
    /** Hay algun dato de diagnostico (codigos o estado de monitores) sobre el que calcular salud. */
    val hasDiagnosticData: Boolean
        get() = stored != null || pending != null || permanent != null || readiness != null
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
 * ```
 *
 * Nivel: FALLO si la puntuacion es menor de 60; ATENCION si hay cualquier codigo almacenado/permanente, MIL
 * encendido o codigos pendientes; OK en otro caso. Los sistemas se agrupan por rango SAE J2012 del codigo P0xxx
 * (P04xx emisiones, P07xx-P09xx transmision, P0Axx propulsion hibrida; resto de P = motor), C = chasis (frenos/ABS)
 * y B = carroceria (airbags/SRS). Un sistema sin ningun dato real se muestra "sin datos": nunca se da por sano
 * algo que no se ha podido verificar.
 */
object HealthModel {
    private const val MIL_PENALTY = 25
    private const val STORED_PENALTY = 10
    private const val STORED_CAP = 40
    private const val PENDING_PENALTY = 4
    private const val PENDING_CAP = 12
    private const val PERMANENT_PENALTY = 10
    private const val PERMANENT_CAP = 20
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

    fun score(snapshot: ObdSnapshot): ScoreResult {
        if (!snapshot.hasDiagnosticData) return ScoreResult(null, HealthLevel.SIN_DATOS, "Sin datos")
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
        score = score.coerceAtLeast(0)

        val level = when {
            score < FAILURE_BELOW -> HealthLevel.FALLO
            milOn || storedCount > 0 || permanentCount > 0 || pendingCount > 0 -> HealthLevel.ATENCION
            else -> HealthLevel.OK
        }
        val label = when (level) {
            HealthLevel.OK -> "Todo en orden"
            HealthLevel.ATENCION -> "Requiere atención"
            HealthLevel.FALLO -> "Fallos detectados"
            HealthLevel.SIN_DATOS -> "Sin datos"
        }
        return ScoreResult(score, level, label)
    }

    /** Las seis tarjetas del Resumen. Los valores siempre salen de lecturas reales (o del simulador en modo demo). */
    fun systems(snapshot: ObdSnapshot): List<SystemCard> = listOf(
        batteryCard(snapshot),
        engineCard(snapshot),
        codeCard(SystemId.TRANSMISION, "Transmisión eCVT", snapshot, observed = snapshot.hasDiagnosticData),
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
        return SystemCard(SystemId.BATERIA_HIBRIDA, title, HealthLevel.OK, "${remaining.value.toInt()} %")
    }

    private fun engineCard(snapshot: ObdSnapshot): SystemCard {
        val title = "Motor 1.5"
        val codes = codeCard(SystemId.MOTOR, title, snapshot, observed = false)
        if (codes.level == HealthLevel.FALLO || codes.level == HealthLevel.ATENCION) return codes
        val coolant = snapshot.readings[PID_COOLANT]
        return when {
            coolant != null -> SystemCard(SystemId.MOTOR, title, HealthLevel.OK, "${coolant.value.toInt()} °C")
            snapshot.hasDiagnosticData -> SystemCard(SystemId.MOTOR, title, HealthLevel.OK, faultsText(0))
            else -> codes
        }
    }

    private fun emissionsCard(snapshot: ObdSnapshot): SystemCard {
        val title = "Emisiones"
        val codes = codeCard(SystemId.EMISIONES, title, snapshot, observed = snapshot.hasDiagnosticData)
        if (codes.level == HealthLevel.OK && snapshot.readiness?.milOn == true) {
            return SystemCard(SystemId.EMISIONES, title, HealthLevel.ATENCION, "MIL encendido")
        }
        return codes
    }

    private fun faultsText(count: Int): String = if (count == 1) "1 fallo" else "$count fallos"

    private fun warningsText(count: Int): String = if (count == 1) "1 aviso" else "$count avisos"
}
