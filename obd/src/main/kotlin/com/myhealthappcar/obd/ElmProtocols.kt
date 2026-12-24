package com.myhealthappcar.obd

/**
 * ELM327 protocol numbers and names.
 *
 * Source: ELM327 datasheet, "AT SP h" description (p. 26) and Figure 2 "ELM327 Protocol Numbers" (p. 37)
 * (https://www.elmelectronics.com/wp-content/uploads/2017/01/ELM327DS.pdf). `AT DPN` prints this number, preceded by `A`
 * when automatic search is enabled; `AT DP` prints the name, preceded by `AUTO, ` in that case (datasheet p. 17 and 37).
 *
 * The exact text that `AT DP` prints for each protocol is NOT given by the datasheet (only "SAE J1850 VPW" appears in
 * an example), so the names below are the datasheet's own descriptions of each protocol number.
 */
internal object ElmProtocols {
    private val names: Map<Char, String> = mapOf(
        '1' to "SAE J1850 PWM (41.6 kbaud)",
        '2' to "SAE J1850 VPW (10.4 kbaud)",
        '3' to "ISO 9141-2 (5 baud init, 10.4 kbaud)",
        '4' to "ISO 14230-4 KWP (5 baud init, 10.4 kbaud)",
        '5' to "ISO 14230-4 KWP (fast init, 10.4 kbaud)",
        '6' to "ISO 15765-4 CAN (11 bit ID, 500 kbaud)",
        '7' to "ISO 15765-4 CAN (29 bit ID, 500 kbaud)",
        '8' to "ISO 15765-4 CAN (11 bit ID, 250 kbaud)",
        '9' to "ISO 15765-4 CAN (29 bit ID, 250 kbaud)",
        'A' to "SAE J1939 CAN (29 bit ID, 250 kbaud)",
        'B' to "USER1 CAN (11 bit ID, 125 kbaud)",
        'C' to "USER2 CAN (11 bit ID, 50 kbaud)",
    )

    fun nameOf(number: Char): String? = names[number.uppercaseChar()]

    /** True for the ISO 15765-4 protocols this library can parse (6, 7, 8, 9). */
    fun isIso15765(number: Char): Boolean = number in '6'..'9'

    /** CAN id width in bits for ISO 15765-4 protocols (11 for 6 and 8, 29 for 7 and 9); null otherwise. */
    fun idBits(number: Char): Int? = when (number) {
        '6', '8' -> 11
        '7', '9' -> 29
        else -> null
    }

    /** The protocol number from an `AT DPN` answer such as `A6` or `6`, or null when it is not a valid number. */
    fun parseDpn(line: String): Char? {
        val c = line.trim().uppercase()
        val number = when (c.length) {
            1 -> c[0]
            2 -> if (c[0] == 'A') c[1] else return null
            else -> return null
        }
        return number.takeIf { it in '0'..'9' || it in 'A'..'C' }
    }

    /** The protocol description from an `AT DP` answer, without the `AUTO, ` prefix. */
    fun parseDp(line: String): String = line.trim().removePrefix("AUTO,").trim()
}

internal fun Int.toHex2(): String = (this and 0xFF).toString(16).uppercase().padStart(2, '0')

/** An 11-bit CAN id as three hex digits. A wider (29-bit) id is a programming error: it is never cut down. */
internal fun Int.toHex3(): String {
    require(this in 0..0x7FF) { "No es un identificador CAN de 11 bits: $this" }
    return toString(16).uppercase().padStart(3, '0')
}
