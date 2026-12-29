package com.myhealthappcar.obd

/** One Honda-specific value: the 29-bit address of the ECU that holds it and its two-byte data identifier. */
public data class HondaRead(val ecu: Int, val did: Int)

/** What an ECU said to a [HondaRead] or to one of [EcuIdentification.DIDS]. */
public sealed interface HondaReadResult {
    /** The bytes that follow the identifier, exactly as received. Their meaning is not verified for this vehicle. */
    public data class Ok(val data: List<Int>) : HondaReadResult

    /** `7F 22 <NRC>`: the ECU is there but refuses this identifier. */
    public data class Negative(val nrc: Int) : HondaReadResult

    public data object NoResponse : HondaReadResult
}

/**
 * The UDS ReadDataByIdentifier (service 0x22, read-only) requests with live values. The library may send no others, apart
 * from the two of [EcuIdentification].
 *
 * Source: the community signal sets of OBDb, read on 2026-12-24. Identifiers of ECUs 60, 28 and 0E come from
 * https://github.com/OBDb/Honda-Jazz; 2A and 01 from https://github.com/OBDb/Honda-CR-V-Hybrid. Only 60 and 28 have
 * recorded answers of a Jazz there (2021 and 2024). None is verified on a 2026 Jazz, so nothing here is translated: the
 * application stores the raw bytes.
 */
public object HondaReads {
    /** Brake ECUs (28 and 2A): the application only asks them while the car is standing still. */
    public val BRAKE_ECUS: Set<Int> = setOf(0x28, 0x2A)

    public val ALL: List<HondaRead> = listOf(
        // Outside temperature, fuel litres, odometer, range, maintenance.
        0x60 to listOf(0x7028, 0x7029, 0x7022, 0x702A, 0x7060),
        // Hybrid battery: cell voltages, charge and current, temperatures.
        0x01 to listOf(0x202A, 0x2028, 0x202C),
        // Engine: generator, mixture, gear, air conditioning, knock, misfires, oil temperature.
        0x0E to listOf(
            0x2610, 0x2611, 0x2612, 0x2613, 0x2615, 0x2660, 0x2661, 0x2662, 0x2663, 0x2666, 0x266C, 0x266D, 0x2240,
        ),
        // Brakes: switch and pressure; pedal stroke.
        0x28 to listOf(0x4004, 0x4005),
        0x2A to listOf(0x4201),
    ).flatMap { (ecu, dids) -> dids.map { HondaRead(ecu, it) } }

    private val DIDS: Set<Int> = ALL.mapTo(HashSet()) { it.did }

    internal fun isListed(did: Int): Boolean = did in DIDS
}
