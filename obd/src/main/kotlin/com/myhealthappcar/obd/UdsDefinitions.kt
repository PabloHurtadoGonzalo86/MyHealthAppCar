package com.myhealthappcar.obd

/**
 * UDS (ISO 14229) and ISO 15765 constants that were read in public sources.
 *
 * Sources:
 *  - Wikipedia "Unified Diagnostic Services" (https://en.wikipedia.org/wiki/Unified_Diagnostic_Services, raw wikitext read
 *    on 2026-12-18): service ids and response ids (response = request + 0x40), the negative response format
 *    `7F <SID> <NRC>`, and the table of negative response codes.
 *  - https://uds.readthedocs.io/en/stable/pages/knowledge_base/service.html (secondary source cited by Wikipedia):
 *    ReadDTCInformation 0x19, sub-function 0x02 reportDTCByStatusMask, request `19 02 <DTCStatusMask>`, positive response
 *    `59 02 <DTCStatusAvailabilityMask>` followed by repeated records of a 3-byte DTC and a 1-byte status; TesterPresent
 *    0x3E with zeroSubFunction 0x00, positive response `7E 00`.
 *  - ELM327 datasheet "Response Pending Messages" (p. 46): a pending reply has the form `7F xx 78`, the J1979 standard
 *    says the scan tool should wait up to 5 seconds more, and again for every further pending message.
 */
internal object UdsDefinitions {
    const val SID_READ_DTC_INFORMATION = 0x19
    const val SID_READ_DATA_BY_IDENTIFIER = 0x22
    const val SID_TESTER_PRESENT = 0x3E
    const val POSITIVE_OFFSET = 0x40
    const val NEGATIVE_RESPONSE = 0x7F
    const val SUB_REPORT_DTC_BY_STATUS_MASK = 0x02
    const val NRC_RESPONSE_PENDING = 0x78

    /** `19 02 FF`: reportDTCByStatusMask with every status bit selected. */
    val REQUEST_DTC_BY_STATUS_MASK_FF: List<Int> = listOf(SID_READ_DTC_INFORMATION, SUB_REPORT_DTC_BY_STATUS_MASK, 0xFF)

    /** testFailed, pendingDTC and confirmedDTC: the status bits that mean there is a fault. */
    const val FAULT_STATUS_BITS = 0x0D

    /** `19 02 0D`: the same read, only for the DTCs with one of [FAULT_STATUS_BITS]. */
    val REQUEST_DTC_WITH_FAULT_STATUS: List<Int> =
        listOf(SID_READ_DTC_INFORMATION, SUB_REPORT_DTC_BY_STATUS_MASK, FAULT_STATUS_BITS)

    /** `3E 00`: TesterPresent, zeroSubFunction, positive response required. */
    val REQUEST_TESTER_PRESENT: List<Int> = listOf(SID_TESTER_PRESENT, 0x00)

    /** Negative response code names exactly as listed on Wikipedia (spelling kept). */
    private val NRC_NAMES: Map<Int, String> = mapOf(
        0x10 to "generalReject",
        0x11 to "serviceNotSupported",
        0x12 to "SubFunctionNotSupported",
        0x13 to "incorrectMessageLengthOrInvalidFormat",
        0x14 to "responseTooLong",
        0x21 to "busyRepeatRequest",
        0x22 to "conditionsNotCorrect",
        0x24 to "requestSequenceError",
        0x25 to "noResponseFromSubnetComponent",
        0x26 to "FailurePreventsExecutionOfRequestedAction",
        0x31 to "requestOutOfRange",
        0x33 to "securityAccessDenied",
        0x34 to "authenticationRequired",
        0x35 to "invalidKey",
        0x36 to "exceedNumberOfAttempts",
        0x37 to "requiredTimeDelayNotExpired",
        0x38 to "secureDataTransmissionRequired",
        0x39 to "secureDataTransmissionNotAllowed",
        0x3A to "secureDataVerificationFailed",
        0x50 to "Certificate verification failed, Invalid Time Period",
        0x51 to "Certificate verification failed, Invalid Signature",
        0x52 to "Certificate verification failed, Invalid Chain of Trust",
        0x53 to "Certificate verification failed, Invalid Type",
        0x54 to "Certificate verification failed, Invalid Format",
        0x55 to "Certificate verification failed, Invalid Content",
        0x56 to "Certificate verification failed, Invalid Scope",
        0x57 to "Certificate verification failed, Invalid Certificate (revoked)",
        0x58 to "Ownership verification failed",
        0x59 to "Challenge calculation failed",
        0x5A to "Setting Access Rights failed",
        0x5B to "Session key creation/derivation failed",
        0x5C to "Configuration data usage failed",
        0x5D to "DeAuthentication failed",
        0x70 to "uploadDownloadNotAccepted",
        0x71 to "transferDataSuspended",
        0x72 to "generalProgrammingFailure",
        0x73 to "wrongBlockSequenceCounter",
        0x78 to "requestCorrectlyReceived-ResponsePending",
        0x7E to "SubFunctionNotSupportedInActiveSession",
        0x7F to "serviceNotSupportedInActiveSession",
        0x81 to "rpmTooHigh",
        0x82 to "rpmTooLow",
        0x83 to "engineIsRunning",
        0x84 to "engineIsNotRunning",
        0x85 to "engineRunTimeTooLow",
        0x86 to "temperatureTooHigh",
        0x87 to "temperatureTooLow",
        0x88 to "vehicleSpeedTooHigh",
        0x89 to "vehicleSpeedTooLow",
        0x8A to "throttle/PedalTooHigh",
        0x8B to "throttle/PedalTooLow",
        0x8C to "transmissionRangeNotInNeutral",
        0x8D to "transmissionRangeNotInGear",
        0x8F to "brakeSwitch(es)NotClosed (Brake Pedal not pressed or not applied)",
        0x90 to "shifterLeverNotInPark",
        0x91 to "torqueConverterClutchLocked",
        0x92 to "voltageTooHigh",
        0x93 to "voltageTooLow",
        0x94 to "ResourceTemporarilyNotAvailable",
    )

    /** Name of the negative response code, or null when it is not in the table (including 0x00-0x0F and 0xA0-0xEF). */
    fun nrcName(nrc: Int): String? = NRC_NAMES[nrc]

    /**
     * Name of an ISO 15765-4:2005 Table 3 request identifier (https://law.resource.org/pub/us/cfr/ibr/inc/iso/iso.15765-4.2005.pdf,
     * clause 6.3.2.2). The table defines 7E0..7E7 as the physical request ids of "ECU #1".."ECU #8" and says that the
     * assignment 7E0/7E8 = ECM (engine control module) and 7E1/7E9 = TCM (transmission control module) is
     * "strongly recommended" for new implementations; it is NOT guaranteed for a given vehicle. Anything else is null.
     */
    fun knownEcuName(requestId: Int): String? = when (requestId) {
        0x7E0 -> "ECU n.º 1 (ISO 15765-4; recomendado: ECM, módulo de control del motor)"
        0x7E1 -> "ECU n.º 2 (ISO 15765-4; recomendado: TCM, módulo de control de la transmisión)"
        in 0x7E2..0x7E7 -> "ECU n.º ${requestId - 0x7E0 + 1} (ISO 15765-4)"
        else -> null
    }

    /**
     * Expected response id of a physical request, ONLY where a source defines it: request + 8 for 0x7E0..0x7E7
     * (ISO 15765-4:2005 Table 3, Wikipedia "OBD-II PIDs" section "CAN (11-bit) bus format"). Null for every other id: no
     * source says what a manufacturer-specific ECU answers with.
     */
    fun expectedResponseId(requestId: Int): Int? = if (requestId in 0x7E0..0x7E7) requestId + 8 else null
}

/**
 * Allow-list of the only requests this library will ever put on the bus, so that no code path can write, clear, reset or
 * otherwise change anything in a vehicle. Anything not listed here is rejected before it reaches the transport.
 *
 *  - `01 xx` (read current data) and `09 xx` (read vehicle information): 2 bytes
 *  - `03`, `07`, `0A` (read stored / pending / permanent DTCs): 1 byte
 *  - `19 02 FF` and `19 02 0D` (UDS ReadDTCInformation, reportDTCByStatusMask: every DTC, or only those with a fault)
 *  - `3E 00` (UDS TesterPresent)
 *  - `22 xx xx` (UDS ReadDataByIdentifier), only for the identifiers in [HondaReads] and [EcuIdentification]
 *
 * In particular this excludes service 04 (clear DTCs), 08, 10, 11, 14, 27, 28, 2E, 2F, 31, 34 to 38, 3D, 85 and so on.
 * AT commands configure the adapter (never an ECU) and are not subject to this list.
 */
internal object ReadOnlyGuard {
    fun isAllowed(request: List<Int>): Boolean {
        if (request.isEmpty() || request.any { it !in 0..0xFF }) return false
        return when (request[0]) {
            0x01, 0x09 -> request.size == 2
            0x03, 0x07, 0x0A -> request.size == 1
            UdsDefinitions.SID_READ_DTC_INFORMATION ->
                request == UdsDefinitions.REQUEST_DTC_BY_STATUS_MASK_FF || request == UdsDefinitions.REQUEST_DTC_WITH_FAULT_STATUS
            UdsDefinitions.SID_TESTER_PRESENT -> request == UdsDefinitions.REQUEST_TESTER_PRESENT
            UdsDefinitions.SID_READ_DATA_BY_IDENTIFIER ->
                request.size == 3 && ((request[1] shl 8) or request[2]).let { did ->
                    HondaReads.isListed(did) || did in EcuIdentification.DIDS
                }
            else -> false
        }
    }

    /** Throws [ObdProtocolException] unless [request] is on the allow-list. */
    fun enforce(request: List<Int>) {
        if (!isAllowed(request)) {
            val sid = request.firstOrNull()?.toHex2() ?: "(vacío)"
            throw ObdProtocolException("Petición no permitida (servicio $sid): esta librería solo hace lecturas")
        }
    }
}
