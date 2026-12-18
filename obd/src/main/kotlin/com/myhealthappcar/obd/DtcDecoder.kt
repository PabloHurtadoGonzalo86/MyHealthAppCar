package com.myhealthappcar.obd

/**
 * Structural decoding of diagnostic trouble codes. NO description texts are included on purpose: there is no verified
 * source for them in this project.
 *
 * Bit layout of the two DTC bytes A and B (Wikipedia "OBD-II PIDs", "Service 03" section,
 * https://en.wikipedia.org/wiki/OBD-II_PIDs ; ELM327 datasheet "Interpreting Trouble Codes", p. 35,
 * https://www.elmelectronics.com/wp-content/uploads/2017/01/ELM327DS.pdf):
 *  - A7-A6: 00 = P (powertrain), 01 = C (chassis), 10 = B (body), 11 = U (network);
 *  - A5-A4: second character 0..3 (SAE J2012 classes, see below);
 *  - A3-A0 and B7-B0: three hex digits.
 *
 * Second-character classes (ELM327 datasheet table, confirmed by Wikipedia "On-board diagnostics"; the SAE J2012 standard
 * itself is paywalled and was NOT read):
 *  - 0: SAE defined (all categories); 1: manufacturer defined (all categories);
 *  - 2: SAE defined for P, manufacturer defined for C/B/U;
 *  - 3: "jointly defined" for P, "reserved for future" for C/B/U.
 *
 * UDS 3-byte DTCs (ISO 14229-1 service 0x19): the first two bytes are rendered with the same rule and the third byte is
 * the failure type byte. Example from https://uds.readthedocs.io/en/stable/pages/knowledge_base/dtc.html (secondary
 * source): 0x56789A = C1678-9A. Caveat: that rendering is only guaranteed for DTC formats that follow SAE J2012 / ISO 15031-6;
 * the DTCFormatIdentifier of a manufacturer-specific DTC list is not read here.
 */
internal object DtcDecoder {

    /** DTC for the two OBD bytes of services 03/07/0A. Returns null for 0x0000 (padding, "no code"). */
    fun decode(high: Int, low: Int, statusByte: Int? = null, failureTypeByte: Int? = null): Dtc? {
        val a = high and 0xFF
        val b = low and 0xFF
        if (a == 0 && b == 0) return null
        val category = when (a shr 6) {
            0 -> DtcCategory.POWERTRAIN
            1 -> DtcCategory.CHASSIS
            2 -> DtcCategory.BODY
            else -> DtcCategory.NETWORK
        }
        val letter = when (category) {
            DtcCategory.POWERTRAIN -> 'P'
            DtcCategory.CHASSIS -> 'C'
            DtcCategory.BODY -> 'B'
            DtcCategory.NETWORK -> 'U'
        }
        val second = (a shr 4) and 0x03
        val code = buildString {
            append(letter)
            append(second)
            append(HEX[a and 0x0F])
            append(HEX[b shr 4])
            append(HEX[b and 0x0F])
        }
        return Dtc(
            code = code,
            category = category,
            isGeneric = definitionOf(category, second) == DtcDefinition.SAE_DEFINED,
            statusByte = statusByte,
            failureTypeByte = failureTypeByte,
        )
    }

    /** DTC for a 3-byte UDS DTC plus status byte. Returns null when all three DTC bytes are zero. */
    fun decodeUds(high: Int, middle: Int, failureType: Int, status: Int): Dtc? =
        decode(high, middle, statusByte = status and 0xFF, failureTypeByte = failureType and 0xFF)

    /**
     * Decodes the payload of a service 03/07/0A response (starting with the response SID 0x43/0x47/0x4A).
     *
     * @param hasCountByte true for CAN: "the ISO 15765-4 (CAN) protocol ... adds an extra data byte (in the second
     *   position), showing how many data items (DTCs) are to follow" (datasheet p. 35). For the non-CAN protocols the
     *   DTC pairs follow directly, padded with 00 00.
     */
    fun decodeObdPayload(payload: List<Int>, hasCountByte: Boolean = true): List<Dtc> {
        if (payload.size < 2) return emptyList()
        val start = if (hasCountByte) 2 else 1
        val available = (payload.size - start) / 2
        val pairs = if (hasCountByte) minOf(payload[1], available) else available
        return (0 until pairs).mapNotNull { i -> decode(payload[start + 2 * i], payload[start + 2 * i + 1]) }
    }

    fun definitionOf(category: DtcCategory, code: String): DtcDefinition =
        definitionOf(category, code.getOrNull(1)?.digitToIntOrNull() ?: 0)

    fun definitionOf(category: DtcCategory, second: Int): DtcDefinition = when (second) {
        0 -> DtcDefinition.SAE_DEFINED
        1 -> DtcDefinition.MANUFACTURER_DEFINED
        2 -> if (category == DtcCategory.POWERTRAIN) DtcDefinition.SAE_DEFINED else DtcDefinition.MANUFACTURER_DEFINED
        else -> if (category == DtcCategory.POWERTRAIN) DtcDefinition.JOINTLY_DEFINED else DtcDefinition.RESERVED
    }

    private const val HEX = "0123456789ABCDEF"
}
