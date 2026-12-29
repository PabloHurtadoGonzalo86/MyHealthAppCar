package com.myhealthappcar.diag

import com.myhealthappcar.obd.AdapterInfo
import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.obd.DtcKind
import com.myhealthappcar.obd.EcuIdentification
import com.myhealthappcar.obd.EcuInfo
import com.myhealthappcar.obd.HondaRead
import com.myhealthappcar.obd.HondaReadResult
import com.myhealthappcar.obd.ObdClient
import com.myhealthappcar.obd.ObdProtocolException
import com.myhealthappcar.obd.ObdTimeoutException
import com.myhealthappcar.obd.PidReading
import com.myhealthappcar.obd.UdsDtcResult
import com.myhealthappcar.obd.UdsDtcStatusBit

/** Por que no se sabe si una centralita tiene fallos. Ninguno de los tres casos cuenta como sana. */
enum class CodesGap {
    /** La lectura fallo, o la centralita no contesta a UDS: otra vez puede salir. */
    SIN_LEER,

    /** Contesta que no tiene el servicio de codigos de UDS, y tampoco los da por los de OBD. */
    NO_LOS_DA,

    /** No tiene el servicio de UDS; por los de OBD dice que no hay ninguno, y esos solo cubren una parte. */
    SIN_CODIGOS_OBD,
}

/** Una centralita encontrada por el auto-escaneo y, si contesto a UDS, cuantos codigos almacena. */
data class EcuScanEntry(
    val info: EcuInfo,
    val udsFaultCount: Int?,
    /** Los codigos de esos fallos: permiten no contar dos veces uno que OBD tambien da. */
    val udsFaultCodes: Set<String> = emptySet(),
    /** Que contesto a cada identificador de [EcuIdentification.DIDS] que se le pidio; null si la lectura fallo. */
    val identification: Map<Int, HondaReadResult?> = emptyMap(),
    /** Por que falta [udsFaultCount]; sin sentido si no falta. */
    val codesGap: CodesGap = CodesGap.SIN_LEER,
) {
    /** La referencia de pieza que da la propia centralita; null si no la da o no es texto. */
    val reference: String?
        get() = identification.values.firstNotNullOfOrNull { (it as? HondaReadResult.Ok)?.let { ok -> EcuIdentification.text(ok.data) } }

    /** Contesta a UDS, pero su lista de codigos no se pudo leer o interpretar: no se sabe si tiene fallos. */
    val codesUnread: Boolean get() = info.respondedToUds && udsFaultCount == null
}

/** Bits del byte de estado UDS que significan que hay un fallo. */
private val FAULT_STATUS_MASK =
    UdsDtcStatusBit.TEST_FAILED.mask or UdsDtcStatusBit.PENDING_DTC.mask or UdsDtcStatusBit.CONFIRMED_DTC.mask

/**
 * Cuantos de los codigos de una respuesta `19 02 FF` son fallos (testFailed, pendingDTC o confirmedDTC). La mascara FF
 * devuelve tambien codigos cuyo unico estado es "prueba no completada", que no son fallos. Null (no se sabe) si la
 * centralita declara que no informa ninguno de esos tres bits.
 */
internal fun udsFaultCount(result: UdsDtcResult.Ok): Int? = udsFaults(result)?.size

private fun udsFaults(result: UdsDtcResult.Ok): List<Dtc>? {
    val available = result.availabilityMask
    if (available != null && available and FAULT_STATUS_MASK == 0) return null
    return result.dtcs.filter { (it.statusByte ?: 0) and FAULT_STATUS_MASK != 0 }
}

/**
 * Envoltorio de solo lectura sobre [ObdClient]: ordena las lecturas que hace la app (foto completa, valores en vivo,
 * auto-escaneo de centralitas). No escribe nada en el coche: el cliente OBD solo deja pasar solicitudes de lectura.
 *
 * Un fallo "el coche no contesta a esto" (timeout / NO DATA / respuesta inutil) es un dato (null), no una excepcion;
 * solo se propagan los fallos del adaptador al conectar y la cancelacion de corrutinas.
 */
class DiagnosticsSession(private val client: ObdClient) {

    suspend fun connect(): AdapterInfo = client.connect()

    suspend fun close() = client.close()

    /** Foto completa: PIDs soportados, monitores, las tres listas de codigos, VIN y valores de los PIDs vivos. */
    suspend fun readSnapshot(): ObdSnapshot {
        val supported = client.supportedPids()
        val codes = withFreshCodes(ObdSnapshot(supportedPids = supported))
        val vin = attempt { client.readVin() }
        return codes.copy(readings = readPids(snapshotPids(supported)), vin = vin)
    }

    /**
     * Relee la foto entera. De [base] solo se conserva lo que no cambia en una sesion (PIDs soportados y VIN) si esta
     * vez no contesta; codigos y valores quedan a null o fuera, para no pasar por actuales. Devuelve null si no contesta
     * ninguna lectura de diagnostico: entonces vale mas la foto anterior.
     */
    suspend fun refresh(base: ObdSnapshot): ObdSnapshot? {
        val codes = withFreshCodes(base)
        if (!codes.hasDiagnosticAnswer) return null
        val supported = attempt { client.supportedPids() }?.takeIf { it.isNotEmpty() } ?: base.supportedPids
        val vin = attempt { client.readVin() } ?: base.vin
        return codes.copy(supportedPids = supported, readings = readPids(snapshotPids(supported)), vin = vin)
    }

    private fun snapshotPids(supported: Set<Int>): List<Int> =
        (LiveSpecs.all.map { it.pid } + UiMapper.PID_ODOMETER).filter { it in supported }

    private suspend fun withFreshCodes(base: ObdSnapshot): ObdSnapshot {
        val readiness = attempt { client.readiness() }
        // Una lista vacia que contradice el numero de codigos del PID 01 no es fiable: se trata como no leida.
        val stored = attempt { client.readDtcReport(DtcKind.STORED) }?.dtcs
            ?.takeUnless { it.isEmpty() && (readiness?.dtcCount ?: 0) > 0 }
        val pending = attempt { client.readDtcReport(DtcKind.PENDING) }?.dtcs
        val permanent = attempt { client.readDtcReport(DtcKind.PERMANENT) }?.dtcs
        return base.copy(readiness = readiness, stored = stored, pending = pending, permanent = permanent)
    }

    /** Lee [pids] en orden; los que el coche no contesta se omiten. */
    suspend fun readPids(pids: List<Int>): Map<Int, PidReading> {
        val result = LinkedHashMap<Int, PidReading>()
        for (pid in pids) attempt { client.readPid(pid) }?.let { result[pid] = it }
        return result
    }

    /** Todos los valores de [pid] que se saben traducir; la respuesta en bruto queda en el registro del viaje. */
    suspend fun readAllValues(pid: Int): List<PidReading> = attempt { client.readAllValues(pid) }.orEmpty()

    /** Una lectura propia de Honda, sin traducir. Null si no hubo respuesta util. */
    suspend fun readHonda(read: HondaRead): HondaReadResult? = attempt { client.readHonda(read) }

    /** Tension que mide el adaptador en la toma OBD; no pregunta nada al coche. */
    suspend fun adapterVoltage(): Double? = attempt { client.adapterVoltage() }

    /**
     * Pide toda la informacion del vehiculo (servicio 09) que declara: calibraciones, contadores de monitores... Solo para
     * que quede en el registro del viaje; el VIN ya lo lee [readSnapshot].
     */
    suspend fun probeVehicleInfo() {
        for (type in attempt { client.supportedVehicleInfo() }.orEmpty()) {
            if (type != VIN_INFO_TYPE) attempt { client.probeVehicleInfo(type) }
        }
    }

    /**
     * Auto-escaneo: sondea las direcciones candidatas del protocolo CAN en uso (11 bits: rango ancho 0x700..0x7EF;
     * 29 bits: todas las 18DAxxF1 salvo F1, que es el propio equipo de diagnostico) y, a las centralitas que contestan a
     * UDS, les pide la lista de codigos (servicio 0x19 / 02, solo lectura) y su referencia de pieza ([identify]).
     *
     * @param onProgress porcentaje 0..100 del sondeo.
     */
    suspend fun scanEcus(onProgress: (Int) -> Unit): List<EcuScanEntry> {
        val found = client.scanEcus { done, total ->
            onProgress(if (total == 0) PROBE_SHARE else done * PROBE_SHARE / total)
        }
        val entries = ArrayList<EcuScanEntry>(found.size)
        for ((index, info) in found.withIndex()) {
            entries += identify(readEcuCodes(info))
            onProgress(PROBE_SHARE + (100 - PROBE_SHARE) * (index + 1) / found.size)
        }
        onProgress(100)
        return entries
    }

    /**
     * Un trozo del sondeo de [scanEcus]: solo [requestIds]. Null si el adaptador fallo a la mitad, que no es lo mismo que
     * una lista vacia (nadie contesta en esas direcciones).
     */
    suspend fun probeEcus(requestIds: List<Int>): List<EcuInfo>? = attempt { client.scanEcus(requestIds) }

    /**
     * La lista de codigos de una centralita ya encontrada; sin contar si no contesta a UDS o no se pudo leer. A la que dice
     * que no tiene ese servicio se le piden sus codigos por los de OBD ([readCodesByObd]).
     */
    suspend fun readEcuCodes(info: EcuInfo): EcuScanEntry {
        if (!info.respondedToUds) return EcuScanEntry(info, udsFaultCount = null)
        val result = attempt { client.readUdsDtcs(info.address) }
        if (result.isServiceNotSupported()) return readCodesByObd(info)
        val faults = (result as? UdsDtcResult.Ok)?.let(::udsFaults)
        return EcuScanEntry(info, faults?.size, faults.orEmpty().mapTo(LinkedHashSet()) { it.code })
    }

    /**
     * Los codigos almacenados y pendientes (03 y 07) pedidos solo a esa centralita. Los permanentes (0A) no: el coche real no
     * los da ni cuando se preguntan a todas. Un codigo es un fallo, pero que no haya ninguno no la da por sana: ver
     * [CodesGap.SIN_CODIGOS_OBD].
     */
    private suspend fun readCodesByObd(info: EcuInfo): EcuScanEntry {
        val answers = listOf(DtcKind.STORED, DtcKind.PENDING).map { kind -> attempt { client.readObdDtcs(info.address, kind) } }
        val codes = answers.filterIsInstance<UdsDtcResult.Ok>().flatMap { it.dtcs }.mapTo(LinkedHashSet()) { it.code }
        val gap = when {
            answers.all { it is UdsDtcResult.Ok } -> CodesGap.SIN_CODIGOS_OBD
            answers.all { it == UdsDtcResult.NoResponse || it.isServiceNotSupported() } -> CodesGap.NO_LOS_DA
            else -> CodesGap.SIN_LEER
        }
        return EcuScanEntry(info, codes.size.takeIf { it > 0 }, codes, codesGap = gap)
    }

    private fun UdsDtcResult?.isServiceNotSupported(): Boolean =
        this is UdsDtcResult.Negative && nrc == NRC_SERVICE_NOT_SUPPORTED

    /**
     * Completa [entry] con lo que la centralita dice que es; solo lectura y solo en CAN de 29 bits (el protocolo de los Honda
     * de los que salen esos identificadores). Que se niegue o calle no cambia nada de lo que se sabe de sus codigos.
     */
    suspend fun identify(entry: EcuScanEntry): EcuScanEntry {
        val address = entry.info.address
        if (!entry.info.respondedToUds || address.requestId <= MAX_ELEVEN_BIT_ID) return entry
        val answers = LinkedHashMap<Int, HondaReadResult?>()
        for (did in EcuIdentification.DIDS) {
            val answer = attempt { client.readIdentification(address, did) }
            answers[did] = answer
            if (answer is HondaReadResult.Ok && EcuIdentification.text(answer.data) != null) break
        }
        return entry.copy(identification = answers)
    }

    private suspend inline fun <T> attempt(block: () -> T): T? = try {
        block()
    } catch (_: ObdTimeoutException) {
        null
    } catch (_: ObdProtocolException) {
        null
    }

    private companion object {
        /** Parte del progreso total que ocupa el sondeo de identificadores (el resto, la lectura de codigos UDS). */
        const val PROBE_SHARE = 90
        const val VIN_INFO_TYPE = 0x02
        const val MAX_ELEVEN_BIT_ID = 0x7FF

        /** serviceNotSupported: distinto de 7F, que seria «no en esta sesion». */
        const val NRC_SERVICE_NOT_SUPPORTED = 0x11
    }
}
