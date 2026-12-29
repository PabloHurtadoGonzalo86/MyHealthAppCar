package com.myhealthappcar.obd

/** Result of [ObdClient.connect]: what the adapter reported about itself and the protocol it settled on. */
public data class AdapterInfo(
    /** Text printed by the adapter at reset, e.g. `ELM327 v2.2` (ELM327 datasheet, "Communicating with the ELM327"). */
    public val elmVersion: String,
    /** Protocol description (`ATDP`, without the leading `AUTO, `), or the datasheet name for [protocolNumber]. */
    public val protocolName: String,
    /** Protocol number (`ATDPN`, without the leading `A`), e.g. `"6"` = ISO 15765-4 CAN 11 bit 500 kbaud. Null if unknown. */
    public val protocolNumber: String?,
)

/** Which diagnostic-trouble-code list is requested (SAE J1979 services, see Wikipedia "OBD-II PIDs"). */
public enum class DtcKind {
    /** Service 03: stored (confirmed) DTCs. */
    STORED,

    /** Service 07: pending DTCs (detected during the current or last driving cycle). */
    PENDING,

    /** Service 0A: permanent DTCs. */
    PERMANENT,
}

/** DTC category from the two most significant bits of the first DTC byte (A7-A6). */
public enum class DtcCategory { POWERTRAIN, CHASSIS, BODY, NETWORK }

/**
 * Who defines a DTC, from the two bits following the category bits (A5-A4), as tabulated in the ELM327 datasheet
 * "Interpreting Trouble Codes" (p. 35) and in Wikipedia "On-board diagnostics".
 */
public enum class DtcDefinition {
    /** Second character 0 (any category) or 2 (powertrain only): SAE defined. */
    SAE_DEFINED,

    /** Second character 1 (any category) or 2 (chassis, body, network): manufacturer defined. */
    MANUFACTURER_DEFINED,

    /** Powertrain codes with second character 3: "jointly defined". */
    JOINTLY_DEFINED,

    /** Chassis, body and network codes with second character 3: reserved for future use. */
    RESERVED,
}

/**
 * Bits of the UDS DTC status byte (ISO 14229-1), as listed by https://uds.readthedocs.io/en/stable/pages/knowledge_base/dtc.html
 * (secondary source). Names are the ISO names.
 */
public enum class UdsDtcStatusBit(public val mask: Int, public val isoName: String) {
    TEST_FAILED(0x01, "testFailed"),
    TEST_FAILED_THIS_OPERATION_CYCLE(0x02, "testFailedThisOperationCycle"),
    PENDING_DTC(0x04, "pendingDTC"),
    CONFIRMED_DTC(0x08, "confirmedDTC"),
    TEST_NOT_COMPLETED_SINCE_LAST_CLEAR(0x10, "testNotCompletedSinceLastClear"),
    TEST_FAILED_SINCE_LAST_CLEAR(0x20, "testFailedSinceLastClear"),
    TEST_NOT_COMPLETED_THIS_OPERATION_CYCLE(0x40, "testNotCompletedThisOperationCycle"),
    WARNING_INDICATOR_REQUESTED(0x80, "warningIndicatorRequested"),
}

/**
 * A diagnostic trouble code, decoded STRUCTURALLY only (no description text: there is no verified source for it).
 *
 * @property code five characters, e.g. `P0301`: letter from bits A7-A6 (00 P, 01 C, 10 B, 11 U), second character from
 *   bits A5-A4, then three hex digits.
 * @property isGeneric true when the code is SAE defined ([DtcDefinition.SAE_DEFINED]). Codes that are manufacturer
 *   defined, "jointly defined" (P3xxx) or reserved (C3/B3/U3xxx) are false; see [definition] for the exact class.
 * @property statusByte UDS status byte when the code came from service 0x19; null for OBD services 03/07/0A.
 * @property failureTypeByte third DTC byte (failure type) when the code came from a 3-byte UDS DTC; null otherwise.
 */
public data class Dtc(
    public val code: String,
    public val category: DtcCategory,
    public val isGeneric: Boolean,
    public val statusByte: Int? = null,
    public val failureTypeByte: Int? = null,
) {
    /** Exact class of the code (SAE / manufacturer / jointly defined / reserved). */
    public val definition: DtcDefinition
        get() = DtcDecoder.definitionOf(category, code)

    /** UDS status bits that are set in [statusByte] (empty when [statusByte] is null). */
    public val statusBits: Set<UdsDtcStatusBit>
        get() {
            val status = statusByte ?: return emptySet()
            return UdsDtcStatusBit.entries.filterTo(LinkedHashSet()) { status and it.mask != 0 }
        }
}

/**
 * A decoded live-data value. [name] is a Spanish label. [field] tells apart the values of a PID that carries several
 * (voltage and trim of an oxygen sensor, say); null when the PID has a single value.
 */
public data class PidReading(
    public val pid: Int,
    public val name: String,
    public val value: Double,
    public val unit: String,
    public val field: String? = null,
)

/**
 * Decoded mode 01 PID 01 ("Monitor status since DTCs cleared").
 *
 * @property dtcCount number of confirmed emissions-related DTCs (bits A6-A0).
 * @property compressionIgnition true when bit B3 says compression ignition (diesel), which changes the meaning of C/D.
 */
public data class ReadinessStatus(
    public val milOn: Boolean,
    public val dtcCount: Int,
    public val monitors: List<MonitorStatus>,
    public val compressionIgnition: Boolean = false,
)

/** One on-board monitor. [complete] is only meaningful when [supported]; unsupported monitors are never "complete". */
public data class MonitorStatus(
    public val name: String,
    public val supported: Boolean,
    public val complete: Boolean,
)

/**
 * The pair of CAN identifiers of ISO 15765-4 physical addressing: tester-to-ECU and ECU-to-tester. Either 11-bit (e.g.
 * 0x7E0 and 0x7E8) or 29-bit (`18 DA <ecu> F1` and `18 DA F1 <ecu>`), as the protocol in use requires.
 */
public data class EcuAddress(public val requestId: Int, public val responseId: Int)

/**
 * Outcome of probing one request identifier in [ObdClient.scanEcus].
 *
 * @property knownName only for identifiers that ISO 15765-4:2005 Table 3 defines (11-bit 7E0..7E7); null otherwise, so
 *   always null on 29-bit CAN.
 */
public data class EcuInfo(
    public val address: EcuAddress,
    public val respondedToObd: Boolean,
    public val respondedToUds: Boolean,
    public val knownName: String?,
)

/** The DTCs of one ECU: result of a UDS ReadDTCInformation (0x19) request, or of an OBD service 03/07/0A sent only to it. */
public sealed interface UdsDtcResult {
    /** Positive response. [availabilityMask] is the DTCStatusAvailabilityMask byte of 0x59 0x02; null for services 03/07/0A. */
    public data class Ok(public val dtcs: List<Dtc>, public val availabilityMask: Int?) : UdsDtcResult

    /** Negative response 0x7F [serviceId] [nrc]; [nrcName] comes from the ISO 14229 table (null if not in it). */
    public data class Negative(public val serviceId: Int, public val nrc: Int, public val nrcName: String?) : UdsDtcResult

    /** The ECU did not answer. */
    public data object NoResponse : UdsDtcResult
}

/** DTCs read with a mode 03/07/0A request, merged over all ECUs that answered. */
public data class DtcReport(
    public val dtcs: List<Dtc>,
    /** CAN identifiers (e.g. 0x7E8) of the ECUs that answered the request. */
    public val respondingEcuIds: List<Int>,
)
