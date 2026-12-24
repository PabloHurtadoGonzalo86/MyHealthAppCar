package com.myhealthappcar.diag

import com.myhealthappcar.obd.AdapterInfo
import com.myhealthappcar.obd.DtcKind
import com.myhealthappcar.obd.EcuInfo
import com.myhealthappcar.obd.ObdClient
import com.myhealthappcar.obd.ObdProtocolException
import com.myhealthappcar.obd.ObdTimeoutException
import com.myhealthappcar.obd.PidReading
import com.myhealthappcar.obd.UdsDtcResult

/** Una centralita encontrada por el auto-escaneo y, si contesto a UDS, cuantos codigos almacena. */
data class EcuScanEntry(val info: EcuInfo, val udsFaultCount: Int?)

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
        val readiness = attempt { client.readiness() }
        val stored = attempt { client.readDtcReport(DtcKind.STORED) }?.dtcs
        val pending = attempt { client.readDtcReport(DtcKind.PENDING) }?.dtcs
        val permanent = attempt { client.readDtcReport(DtcKind.PERMANENT) }?.dtcs
        val vin = attempt { client.readVin() }
        return ObdSnapshot(
            supportedPids = supported,
            readings = readPids((LiveSpecs.all.map { it.pid } + UiMapper.PID_ODOMETER).filter { it in supported }),
            readiness = readiness,
            stored = stored,
            pending = pending,
            permanent = permanent,
            vin = vin,
        )
    }

    /** Lee [pids] en orden; los que el coche no contesta se omiten. */
    suspend fun readPids(pids: List<Int>): Map<Int, PidReading> {
        val result = LinkedHashMap<Int, PidReading>()
        for (pid in pids) attempt { client.readPid(pid) }?.let { result[pid] = it }
        return result
    }

    /**
     * Auto-escaneo: sondea las direcciones candidatas del protocolo CAN en uso (11 bits: rango ancho 0x700..0x7EF;
     * 29 bits: todas las 18DAxxF1 salvo F1, que es el propio equipo de diagnostico) y, a las centralitas que contestan a
     * UDS, les pide la lista de codigos (servicio 0x19 / 02, solo lectura).
     *
     * @param onProgress porcentaje 0..100 del sondeo.
     */
    suspend fun scanEcus(onProgress: (Int) -> Unit): List<EcuScanEntry> {
        val found = client.scanEcus { done, total ->
            onProgress(if (total == 0) PROBE_SHARE else done * PROBE_SHARE / total)
        }
        val entries = ArrayList<EcuScanEntry>(found.size)
        for ((index, info) in found.withIndex()) {
            val faults = if (info.respondedToUds) {
                when (val result = attempt { client.readUdsDtcs(info.address) }) {
                    is UdsDtcResult.Ok -> result.dtcs.size
                    else -> null
                }
            } else {
                null
            }
            entries += EcuScanEntry(info, faults)
            onProgress(PROBE_SHARE + (100 - PROBE_SHARE) * (index + 1) / found.size)
        }
        onProgress(100)
        return entries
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
    }
}
