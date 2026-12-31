package com.myhealthappcar.telemetry

import com.myhealthappcar.diag.EcuScanEntry
import com.myhealthappcar.diag.ObdSnapshot
import com.myhealthappcar.obd.AdapterInfo
import com.myhealthappcar.obd.EcuIdentification
import com.myhealthappcar.obd.HondaRead
import com.myhealthappcar.obd.HondaReadResult
import com.myhealthappcar.obd.PidReading

/* Traduccion de lo que lee la app a los `data` de cada tipo de evento del contrato. */

internal fun pidHex(pid: Int): String = pid.toString(16).uppercase().padStart(2, '0')

/** Un PID con varios valores da un evento por valor, distinguidos por `field`. */
internal fun pidData(reading: PidReading): Map<String, Any?> =
    linkedMapOf<String, Any?>("pid" to pidHex(reading.pid), "value" to reading.value, "unit" to reading.unit)
        .also { data -> reading.field?.let { data["field"] = it } }

/** Los bytes tal cual: su significado no esta verificado en este coche. */
internal fun hondaData(read: HondaRead, data: List<Int>): Map<String, Any?> = linkedMapOf(
    "ecu" to pidHex(read.ecu),
    "did" to pidHex(read.did),
    "data" to data.joinToString("") { pidHex(it) },
)

internal fun connectedData(info: AdapterInfo, snapshot: ObdSnapshot): Map<String, Any?> = linkedMapOf(
    "state" to "connected",
    "protocol" to info.protocolNumber,
    "protocol_name" to info.protocolName,
    "adapter" to info.elmVersion,
    "supported_pids" to snapshot.supportedPids.map(::pidHex),
)

internal fun endedData(alone: Boolean): Map<String, Any?> =
    if (alone) linkedMapOf("state" to "ended", "reason" to "car_silent") else mapOf("state" to "ended")

/** Una lista que el coche no contesto va como null, no como vacia. */
internal fun codesData(snapshot: ObdSnapshot): Map<String, Any?> = linkedMapOf(
    "mil" to snapshot.readiness?.milOn,
    "count" to snapshot.readiness?.dtcCount,
    "stored" to snapshot.stored?.map { it.code },
    "pending" to snapshot.pending?.map { it.code },
    "permanent" to snapshot.permanent?.map { it.code },
)

/** Todas las centralitas; en un repaso, [reread] son las que se han vuelto a leer: las demas siguen como estaban. */
internal fun scanData(entries: List<EcuScanEntry>, reread: Set<Int> = emptySet()): Map<String, Any?> = linkedMapOf<String, Any?>(
    "ecus" to entries.map { entry ->
        linkedMapOf(
            "request_id" to pidHex(entry.info.address.requestId),
            "name" to entry.info.knownName,
            "obd" to entry.info.respondedToObd,
            "uds" to entry.info.respondedToUds,
            "fault_count" to entry.udsFaultCount,
            "codes_gap" to entry.codesGap.name.lowercase().takeIf { entry.udsFaultCount == null },
            "identification" to entry.identification.entries.associate { (did, answer) -> pidHex(did) to identificationData(answer) },
        )
    },
).also { data -> if (reread.isNotEmpty()) data["reread"] = reread.map(::pidHex) }

/** Los bytes, y el texto si lo son; `nrc` si la centralita se niega. Null si no contesta o la lectura fallo. */
private fun identificationData(answer: HondaReadResult?): Map<String, Any?>? = when (answer) {
    is HondaReadResult.Ok -> linkedMapOf(
        "data" to answer.data.joinToString("") { pidHex(it) },
        "text" to EcuIdentification.text(answer.data),
    )
    is HondaReadResult.Negative -> mapOf("nrc" to pidHex(answer.nrc))
    HondaReadResult.NoResponse, null -> null
}
