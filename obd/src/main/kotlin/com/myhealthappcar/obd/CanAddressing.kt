package com.myhealthappcar.obd

/**
 * The two ways ISO 15765-4 addresses an ECU on CAN, with 11-bit identifiers (ELM protocols 6 and 8) or 29-bit identifiers
 * (7 and 9), and the ELM327 commands that select each one.
 *
 * Sources:
 *  - ISO 15765-4:2005, https://law.resource.org/pub/us/cfr/ibr/inc/iso/iso.15765-4.2005.pdf. 11 bit: Table 3 (functional
 *    request 7DF; physical requests 7E0..7E7, answered on 7E8..7EF). 29 bit: Tables 4 and 5 (functional request
 *    18 DB 33 F1, physical request 18 DA <ecu> F1, physical response 18 DA F1 <ecu>; F1 is the tester's address).
 *  - ELM327 datasheet, https://www.elmelectronics.com/wp-content/uploads/2017/01/ELM327DS.pdf: `AT SH xx yy zz` sets the
 *    three header bytes (p. 25) and the priority byte is separate, 18 by default (p. 15 and 41), so `ATSHDA<ecu>F1`
 *    selects a physical request id. `AT SH xyz` (3 digits) is stored as `00 0x yz` (p. 25): on a 29-bit protocol
 *    `ATSH7DF` would send the id 18 00 07 DF, so it must NEVER be used to restore a 29-bit session.
 *    `AT CRA 18 DA F1 10` is the receive filter for one ECU (p. 47).
 */
internal enum class CanAddressing(
    val idBits: Int,
    /** The command that selects the functional request id again. */
    val functionalHeaderCommand: String,
    /** What [ObdClient.scanEcus] probes when the caller gives no ids. */
    val defaultScanCandidates: IntProgression,
) {
    ELEVEN_BIT(idBits = 11, functionalHeaderCommand = "ATSH7DF", defaultScanCandidates = ObdClient.WIDE_SCAN_RANGE) {
        override fun isPhysicalRequestId(id: Int): Boolean = id in 0..0x7FF && id != FUNCTIONAL_REQUEST_ID

        override fun requireValid(ecu: EcuAddress) {
            require(ecu.requestId in 0..0x7FF && ecu.responseId in 0..0x7FF) {
                "Los identificadores CAN de 11 bits van de 0 a 0x7FF"
            }
        }

        override fun headerCommand(requestId: Int): String = "ATSH${requestId.toHex3()}"

        override fun receiveFilterCommand(responseId: Int): String = "ATCRA${responseId.toHex3()}"
    },

    TWENTY_NINE_BIT(
        idBits = 29,
        functionalHeaderCommand = "ATSHDB33F1",
        defaultScanCandidates = ObdClient.WIDE_SCAN_RANGE_29_BIT,
    ) {
        override fun isPhysicalRequestId(id: Int): Boolean =
            (id ushr 16) == 0x18DA && (id and 0xFF) == TESTER_ADDRESS && targetOf(id) != TESTER_ADDRESS

        override fun requireValid(ecu: EcuAddress) {
            require(isPhysicalRequestId(ecu.requestId) && ecu.responseId == responseIdFor29Bit(ecu.requestId)) {
                "En CAN de 29 bits la petición es 18DAxxF1 y la respuesta 18DAF1xx, con la misma xx, distinta de F1"
            }
        }

        override fun headerCommand(requestId: Int): String = "ATSHDA${targetOf(requestId).toHex2()}F1"

        override fun receiveFilterCommand(responseId: Int): String = "ATCRA18DAF1${responseId.toHex2()}"
    };

    /** Whether [id] addresses one ECU: not the functional id and, on 29 bit, not the tester itself. */
    abstract fun isPhysicalRequestId(id: Int): Boolean

    /** Throws [IllegalArgumentException] unless [ecu] is a pair of identifiers that fits this addressing. */
    abstract fun requireValid(ecu: EcuAddress)

    /** The command that makes [requestId] the header of the next requests. */
    abstract fun headerCommand(requestId: Int): String

    /** The command that lets only the frames of [responseId] through. */
    abstract fun receiveFilterCommand(responseId: Int): String

    companion object {
        private const val FUNCTIONAL_REQUEST_ID = 0x7DF
        private const val TESTER_ADDRESS = 0xF1

        /** The ECU address xx of the 29-bit physical request id `18 DA xx F1`. */
        private fun targetOf(requestId: Int): Int = (requestId shr 8) and 0xFF

        /** `18 DA F1 xx`, the response id of the 29-bit physical request id `18 DA xx F1`. */
        fun responseIdFor29Bit(requestId: Int): Int = 0x18DAF100 or targetOf(requestId)

        /** The addressing of an ELM protocol number (`ATDPN`), or null when it is not one of 6 to 9. */
        fun of(protocol: Char): CanAddressing? = when (ElmProtocols.idBits(protocol)) {
            11 -> ELEVEN_BIT
            29 -> TWENTY_NINE_BIT
            else -> null
        }
    }
}
