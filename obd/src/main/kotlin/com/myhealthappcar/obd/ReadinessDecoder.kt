package com.myhealthappcar.obd

/**
 * Decoder for mode 01 PID 01 "Monitor status since DTCs cleared" (4 data bytes A, B, C, D).
 *
 * Source: Wikipedia "OBD-II PIDs", section "Service 01 PID 01"
 * (https://en.wikipedia.org/wiki/OBD-II_PIDs, raw wikitext read on 2026-12-18); the example `41 01 81 07 65 04`
 * (MIL on, one stored code) is also in the ELM327 datasheet, "Interpreting Trouble Codes", p. 35.
 *
 *  - A7 = MIL on; A6-A0 = number of confirmed emissions-related DTCs.
 *  - B3 = engine type: 0 spark ignition, 1 compression ignition.
 *  - Common tests: availability B2 (components), B1 (fuel system), B0 (misfire); completeness B6, B5, B4 respectively.
 *  - Bytes C (availability) and D (completeness) depend on B3, see [SPARK] and [COMPRESSION].
 *  - A test is AVAILABLE when its availability bit is 1, and COMPLETE when its completeness bit is 0 (inverted!).
 *  - Bits that J1979 lists as reserved are not reported.
 */
internal object ReadinessDecoder {

    private class Monitor(val name: String, val availabilityBit: Int, val completenessBit: Int, val inByteCD: Boolean)

    /** Common tests, B byte. */
    private val COMMON = listOf(
        Monitor("Fallos de encendido (misfire)", 0, 4, inByteCD = false),
        Monitor("Sistema de combustible", 1, 5, inByteCD = false),
        Monitor("Componentes", 2, 6, inByteCD = false),
    )

    /** Spark ignition (B3 = 0): bit n of C = availability, bit n of D = completeness. */
    private val SPARK = listOf(
        Monitor("Catalizador", 0, 0, inByteCD = true),
        Monitor("Catalizador calefactado", 1, 1, inByteCD = true),
        Monitor("Sistema evaporativo", 2, 2, inByteCD = true),
        Monitor("Aire secundario", 3, 3, inByteCD = true),
        Monitor("Filtro de partículas de gasolina (GPF)", 4, 4, inByteCD = true),
        Monitor("Sensor de oxígeno", 5, 5, inByteCD = true),
        Monitor("Calefactor del sensor de oxígeno", 6, 6, inByteCD = true),
        Monitor("EGR y/o VVT", 7, 7, inByteCD = true),
    )

    /** Compression ignition (B3 = 1); bits C2 and C4 are reserved and omitted. */
    private val COMPRESSION = listOf(
        Monitor("Catalizador NMHC", 0, 0, inByteCD = true),
        Monitor("Monitor NOx/SCR", 1, 1, inByteCD = true),
        Monitor("Presión de sobrealimentación", 3, 3, inByteCD = true),
        Monitor("Sensor de gases de escape", 5, 5, inByteCD = true),
        Monitor("Filtro de partículas (PM)", 6, 6, inByteCD = true),
        Monitor("EGR y/o VVT", 7, 7, inByteCD = true),
    )

    /**
     * One status for the whole vehicle from the answers of several ECUs to `01 01`: the MIL is on if any ECU says so and
     * the DTC counts add up. Monitors are merged by name, in order of first appearance: supported if any ECU supports it,
     * complete only if every ECU that supports it says complete. [ReadinessStatus.compressionIgnition] is that of the first
     * element, so [statuses] (not empty) must be ordered by CAN id, lowest first.
     */
    fun merge(statuses: List<ReadinessStatus>): ReadinessStatus {
        val monitors = statuses.flatMap { it.monitors }.groupBy { it.name }.map { (name, answers) ->
            val supporting = answers.filter { it.supported }
            val supported = supporting.isNotEmpty()
            MonitorStatus(name, supported, complete = supported && supporting.all { it.complete })
        }
        return ReadinessStatus(
            milOn = statuses.any { it.milOn },
            dtcCount = statuses.sumOf { it.dtcCount },
            monitors = monitors,
            compressionIgnition = statuses.first().compressionIgnition,
        )
    }

    /** [a], [b], [c], [d] are the four data bytes after `41 01`. */
    fun decode(a: Int, b: Int, c: Int, d: Int): ReadinessStatus {
        val compressionIgnition = (b shr 3) and 1 == 1
        val specific = if (compressionIgnition) COMPRESSION else SPARK
        val monitors = (COMMON + specific).map { m ->
            val availability = if (m.inByteCD) c else b
            val completeness = if (m.inByteCD) d else b
            val supported = (availability shr m.availabilityBit) and 1 == 1
            val complete = supported && (completeness shr m.completenessBit) and 1 == 0
            MonitorStatus(m.name, supported, complete)
        }
        return ReadinessStatus(
            milOn = (a shr 7) and 1 == 1,
            dtcCount = a and 0x7F,
            monitors = monitors,
            compressionIgnition = compressionIgnition,
        )
    }
}
