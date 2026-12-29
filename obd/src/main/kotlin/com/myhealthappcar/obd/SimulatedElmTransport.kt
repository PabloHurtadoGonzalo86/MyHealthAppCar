package com.myhealthappcar.obd

import kotlin.math.roundToInt
import kotlin.math.sin

/** Which simulated vehicle [SimulatedElmTransport] pretends to be. */
public enum class SimulatedScenario {
    /** No fault codes, MIL off, all monitors complete. */
    HEALTHY,

    /**
     * SAMPLE (INVENTED) fault codes so that the UI can be demonstrated: stored P0300, P0301, P0302 (engine ECU) and U0100
     * (second ECU), pending P0303, permanent P0300, one UDS-only code B1234. They are NOT real faults of any car.
     */
    WITH_SAMPLE_FAULTS,
}

/** Which CAN identifiers the vehicle of [SimulatedElmTransport] uses. */
public enum class SimulatedAddressing {
    /** ISO 15765-4 CAN with 11-bit ids, 500 kbaud (ELM protocol 6). */
    ELEVEN_BIT,

    /** ISO 15765-4 CAN with 29-bit ids, 500 kbaud (ELM protocol 7). */
    TWENTY_NINE_BIT,
}

/**
 * SIMULATED ELM327 adapter and vehicle, for demo mode and tests. Every value it produces is INVENTED: nothing here
 * describes a real Honda or any other car.
 *
 * It speaks the same TEXT an ELM327 prints (echo, `SEARCHING...`, `NO DATA`, `?`, header/PCI/padding frames, the
 * `014` / `0:` / `1:` multi-line format when headers are off), following the ELM327 datasheet
 * (https://www.elmelectronics.com/wp-content/uploads/2017/01/ELM327DS.pdf), so that [ObdClient] and its real parser are
 * exercised end to end. It keeps the adapter state a real chip keeps (echo, linefeeds, spaces, headers, `ATSH` header,
 * `ATCRA` receive filter, whether the protocol search already ran) and applies the default receive filter 7E8..7EF
 * (datasheet p. 48), or 18 DA F1 xx on 29 bit.
 *
 * Identification: [BANNER] (`ELM327 v2.2 (SIMULADOR)`; the datasheet version history lists v2.2, and says Elm Electronics
 * never made a v1.5 although many clones claim it), VIN [SIMULATED_VIN] (17 characters, NOT a real VIN), protocol 6, or 7
 * with [SimulatedAddressing.TWENTY_NINE_BIT].
 *
 * Simulated ECUs. On 11 bit they are a request id / response id = request + 8. On 29 bit they are an ECU address xx, with
 * request id 18 DA xx F1 and response id 18 DA F1 xx (ISO 15765-4:2005 Tables 4 and 5).
 *  - "engine", 0x7E0 / 0x7E8 or address 10: OBD and UDS, most PIDs. The ids 0x7E0..0x7E7 are the ones ISO 15765-4 defines.
 *  - "second", 0x7E1 / 0x7E9 or address 1E: OBD (only a hybrid-pack PID 5B) and UDS.
 *  - 0x7A0 / 0x7A8 or address 28, SIMULATED ONLY (made up): UDS only; answers ReadDTCInformation with responsePending
 *    (7F 19 78) first and the real answer afterwards.
 *  - 0x7B0 / 0x7B8 or address 53, SIMULATED ONLY (made up): UDS only; answers ReadDTCInformation with a negative response
 *    7F 19 22.
 * The 29-bit addresses are SAMPLE DATA like everything else here: they prove nothing about any real car.
 *
 * Live values vary with the NUMBER OF REQUESTS made (not with wall-clock time), so tests are deterministic and need no
 * delays: request n of a live PID uses `t = n` (n = 0 for the first). Supported commands: ATZ, ATWS, ATD, ATI, ATE0/1,
 * ATL0/1, ATS0/1, ATH0/1, ATCAF0/1, ATSP, ATDP, ATDPN, ATSH hhh, ATCRA [hhh], ATST hh, ATAT0/1/2, ATRV; anything else
 * answers `?` like the real chip. Vehicle requests are answered for services 01, 03, 07, 09, 0A, 3E and 19, and
 * for `22 F1 81` (a made-up part number).
 *
 * On 29 bit `ATSH` also takes 6 or 8 digits and `ATCRA` takes 8 (with `X` wildcards). The header is kept as the chip keeps
 * it: three bytes plus a separate priority byte, 18 by default (datasheet p. 15 and 41), and a 3-digit `ATSH xyz` is stored
 * as `00 0x yz` (p. 25), so `ATSH7DF` really breaks a 29-bit session.
 */
public class SimulatedElmTransport(
    private val scenario: SimulatedScenario = SimulatedScenario.HEALTHY,
    addressing: SimulatedAddressing = SimulatedAddressing.ELEVEN_BIT,
) : ObdTransport {

    /** The part an ECU plays in the simulation. The sample data is keyed by it, so it serves both addressings. */
    private enum class Role(val requestId11Bit: Int, val address29Bit: Int) {
        ENGINE(0x7E0, ENGINE_ECU_ADDRESS_29_BIT),
        SECOND(0x7E1, SECOND_ECU_ADDRESS_29_BIT),
        UDS_ONLY_PENDING(UDS_ONLY_PENDING_REQUEST_ID, UDS_ONLY_PENDING_ECU_ADDRESS_29_BIT),
        UDS_ONLY_NEGATIVE(UDS_ONLY_NEGATIVE_REQUEST_ID, UDS_ONLY_NEGATIVE_ECU_ADDRESS_29_BIT),
    }

    private class SimulatedEcu(val role: Role, val answersObd: Boolean, val supportedPids: Set<Int>)

    private val ecus: List<SimulatedEcu> = listOf(
        SimulatedEcu(
            role = Role.ENGINE,
            answersObd = true,
            supportedPids = setOf(
                0x01, 0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x1F, 0x20,
                0x21, 0x2F, 0x33, 0x40,
                0x42, 0x46, 0x4D, 0x5C, 0x5E, 0x60,
                0x80, 0xA0, 0xA6,
            ),
        ),
        SimulatedEcu(role = Role.SECOND, answersObd = true, supportedPids = setOf(0x20, 0x40, 0x5B)),
        SimulatedEcu(role = Role.UDS_ONLY_PENDING, answersObd = false, supportedPids = emptySet()),
        SimulatedEcu(role = Role.UDS_ONLY_NEGATIVE, answersObd = false, supportedPids = emptySet()),
    )

    private val extended = addressing == SimulatedAddressing.TWENTY_NINE_BIT
    private val protocolNumber = if (extended) '7' else '6'
    private val defaultHeader = if (extended) FUNCTIONAL_HEADER_29_BIT else FUNCTIONAL_REQUEST_ID
    private val functionalId = if (extended) (DEFAULT_PRIORITY shl 24) or FUNCTIONAL_HEADER_29_BIT else FUNCTIONAL_REQUEST_ID

    private var isOpen = false
    private var pending: String? = null

    // Adapter state (defaults per datasheet: echo on, linefeeds on, spaces on, headers off, CAF on, functional header).
    private var echo = true
    private var linefeeds = true
    private var spaces = true
    private var headers = false
    private var autoFormat = true
    private var header = defaultHeader
    private var priority = DEFAULT_PRIORITY
    private var receiveFilter: String? = null
    private var searched = false
    private var tick = 0

    override suspend fun open() {
        isOpen = true
        pending = null
    }

    override suspend fun send(command: String) {
        if (!isOpen) throw ObdProtocolException("SimulatedElmTransport: el transporte no está abierto")
        pending = process(command)
    }

    override suspend fun readResponse(timeoutMs: Long): String {
        if (!isOpen) throw ObdProtocolException("SimulatedElmTransport: el transporte no está abierto")
        val response = pending ?: throw ObdTimeoutException("SimulatedElmTransport: no hay respuesta pendiente (timeout de $timeoutMs ms)")
        pending = null
        return response
    }

    override suspend fun close() {
        isOpen = false
        pending = null
    }

    // ------------------------------------------------------------------------------------------ command handling

    private fun process(command: String): String {
        val echoed = echo
        val compact = command.filter { !it.isWhitespace() }.uppercase()
        val lines: List<String> = when {
            compact.isEmpty() -> emptyList()
            compact.startsWith("AT") -> atCommand(compact.substring(2))
            else -> obdCommand(compact)
        }
        val eol = if (linefeeds) "\r\n" else "\r"
        return buildString {
            if (echoed) append(command).append(eol)
            for (line in lines) append(line).append(eol)
            append(eol) // blank line before the prompt
        }
    }

    private fun resetState() {
        echo = true
        linefeeds = true
        spaces = true
        headers = false
        autoFormat = true
        header = defaultHeader
        priority = DEFAULT_PRIORITY
        receiveFilter = null
        searched = false
    }

    private fun atCommand(rest: String): List<String> {
        val ok = listOf("OK")
        return when {
            rest == "Z" || rest == "WS" -> {
                resetState()
                listOf(BANNER)
            }
            rest == "D" -> {
                resetState()
                ok
            }
            rest == "I" -> listOf(BANNER)
            rest == "E0" -> ok.also { echo = false }
            rest == "E1" -> ok.also { echo = true }
            rest == "L0" -> ok.also { linefeeds = false }
            rest == "L1" -> ok.also { linefeeds = true }
            rest == "S0" -> ok.also { spaces = false }
            rest == "S1" -> ok.also { spaces = true }
            rest == "H0" -> ok.also { headers = false }
            rest == "H1" -> ok.also { headers = true }
            rest == "CAF0" -> ok.also { autoFormat = false }
            rest == "CAF1" -> ok.also { autoFormat = true }
            rest == "DPN" -> listOf("A$protocolNumber")
            rest == "DP" -> listOf("AUTO, ${ElmProtocols.nameOf(protocolNumber)}")
            rest.startsWith("SP") || rest.startsWith("TP") -> ok.also { searched = false }
            rest.startsWith("SH") -> setHeader(rest.substring(2))
            rest == "CRA" -> ok.also { receiveFilter = null }
            rest.startsWith("CRA") -> setReceiveFilter(rest.substring(3))
            rest.startsWith("ST") && rest.length == 4 && rest.substring(2).all { it in HEX_DIGITS } -> ok
            rest == "AT0" || rest == "AT1" || rest == "AT2" -> ok
            rest == "RV" -> listOf("12.4V")
            else -> listOf("?")
        }
    }

    private fun setHeader(digits: String): List<String> {
        val lengths = if (extended) HEADER_LENGTHS_29_BIT else HEADER_LENGTHS_11_BIT
        if (digits.length !in lengths || !digits.all { it in HEX_DIGITS }) return listOf("?")
        if (digits.length == 8) priority = digits.take(2).toInt(16)
        val value = digits.takeLast(6).toInt(16) // three digits end up as 00 0x yz
        header = if (extended) value else value and 0x7FF
        return listOf("OK")
    }

    private fun setReceiveFilter(pattern: String): List<String> {
        val length = if (extended) 8 else 3
        if (pattern.length != length || !pattern.all { it in HEX_DIGITS || it == 'X' }) return listOf("?")
        receiveFilter = pattern
        return listOf("OK")
    }

    private fun passesReceiveFilter(id: Int): Boolean {
        val pattern = receiveFilter ?: return if (extended) (id ushr 8) == 0x18DAF1 else id in 0x7E8..0x7EF
        val text = idTokens(id).joinToString("")
        return text.indices.all { pattern[it] == 'X' || pattern[it] == text[it] }
    }

    private fun requestIdOf(role: Role): Int = if (extended) 0x18DA00F1 or (role.address29Bit shl 8) else role.requestId11Bit

    private fun responseIdOf(role: Role): Int = if (extended) 0x18DAF100 or role.address29Bit else role.requestId11Bit + 8

    /** A CAN id as the adapter prints it in front of a frame: 3 digits, or four separate bytes on 29 bit. */
    private fun idTokens(id: Int): List<String> = if (extended) (24 downTo 0 step 8).map { (id shr it).toHex2() } else listOf(id.toHex3())

    // ------------------------------------------------------------------------------------------ vehicle requests

    private fun obdCommand(compact: String): List<String> {
        if (!compact.all { it in HEX_DIGITS }) return listOf("?")
        // An odd number of digits means a trailing "number of responses" digit (datasheet p. 33).
        val digits = if (compact.length % 2 == 1) compact.dropLast(1) else compact
        val request = ElmResponseParser.hexPairs(digits)?.takeIf { it.isNotEmpty() } ?: return listOf("?")

        val out = ArrayList<String>()
        if (!searched) {
            out += "SEARCHING..."
            searched = true
        }
        val t = tick
        if (request[0] == 0x01 && request.size == 2 && request[1] % 0x20 != 0) tick++

        val requestId = if (extended) (priority shl 24) or header else header
        val isFunctional = requestId == functionalId
        val targets = if (isFunctional) ecus.filter { it.answersObd } else ecus.filter { requestIdOf(it.role) == requestId }
        var printed = 0
        for (ecu in targets) {
            val responseId = responseIdOf(ecu.role)
            for (message in answer(ecu, request, t, isFunctional)) {
                if (!passesReceiveFilter(responseId)) continue
                out += render(responseId, message)
                printed++
            }
        }
        if (printed == 0) out += "NO DATA"
        return out
    }

    /** The diagnostic messages one simulated ECU sends back for [request]; empty = silence. */
    private fun answer(ecu: SimulatedEcu, request: List<Int>, t: Int, isFunctional: Boolean): List<List<Int>> {
        val faults = scenario == SimulatedScenario.WITH_SAMPLE_FAULTS
        return when (request[0]) {
            0x01 -> if (ecu.answersObd && request.size == 2) mode01(ecu, request[1], t, faults) else emptyList()
            0x03 -> if (ecu.answersObd) dtcList(ecu, 0x43, faults, STORED_FAULTS) else emptyList()
            0x07 -> if (ecu.answersObd) dtcList(ecu, 0x47, faults, PENDING_FAULTS) else emptyList()
            0x0A -> if (ecu.answersObd) dtcList(ecu, 0x4A, faults, PERMANENT_FAULTS) else emptyList()
            0x09 -> if (request.size == 2) mode09(ecu, request[1]) else emptyList()
            0x3E -> if (!isFunctional && request == listOf(0x3E, 0x00)) listOf(listOf(0x7E, 0x00)) else emptyList()
            // Every simulated DTC has a fault status, so both read requests get the same list.
            0x19 -> if (!isFunctional && ReadOnlyGuard.isAllowed(request)) udsDtcInformation(ecu, faults) else emptyList()
            0x22 -> if (!isFunctional && request == listOf(0x22, 0xF1, 0x81)) identification(ecu) else emptyList()
            else -> emptyList()
        }
    }

    /** SIMULATED ONLY: a made-up part number, except for the ECU that refuses everything (`7F 22 31`, requestOutOfRange). */
    private fun identification(ecu: SimulatedEcu): List<List<Int>> = if (ecu.role == Role.UDS_ONLY_NEGATIVE) {
        listOf(listOf(0x7F, 0x22, 0x31))
    } else {
        listOf(listOf(0x62, 0xF1, 0x81) + SIMULATED_PART_NUMBER.map { it.code } + listOf(0, 0))
    }

    private fun mode01(ecu: SimulatedEcu, pid: Int, t: Int, faults: Boolean): List<List<Int>> {
        if (pid % 0x20 == 0) {
            if (pid != 0 && pid !in ecu.supportedPids) return emptyList()
            val mask = IntArray(4)
            for (supported in ecu.supportedPids) {
                val offset = supported - pid - 1
                if (offset in 0 until 32) mask[offset / 8] = mask[offset / 8] or (0x80 shr (offset % 8))
            }
            return listOf(listOf(0x41, pid) + mask.toList())
        }
        if (pid !in ecu.supportedPids) return emptyList()
        return listOf(listOf(0x41, pid) + pidData(pid, t, faults))
    }

    private fun pidData(pid: Int, t: Int, faults: Boolean): List<Int> {
        fun wave(base: Double, amplitude: Double, speed: Double) = base + amplitude * sin(speed * t)
        fun byte(value: Double) = listOf(value.roundToInt().coerceIn(0, 255))
        fun word(value: Int) = listOf((value shr 8) and 0xFF, value and 0xFF)
        fun percent(value: Double) = byte(value * 255.0 / 100.0)
        return when (pid) {
            // monitor status: MIL on and 3 codes in the fault scenario; evaporative monitor incomplete (D2 = 1)
            0x01 -> if (faults) listOf(0x80 or 3, 0x07, 0x65, 0x04) else listOf(0x00, 0x07, 0x65, 0x00)
            0x04 -> percent(wave(35.0, 10.0, 0.25))
            0x05 -> byte(wave(80.0, 2.0, 0.1) + 40.0)
            0x0B -> byte(wave(40.0, 20.0, 0.2))
            0x0C -> word((wave(1000.0, 600.0, 0.3) * 4.0).roundToInt())
            0x0D -> byte(wave(40.0, 30.0, 0.2))
            0x0F -> byte(30.0 + 40.0)
            0x10 -> word((wave(4.0, 2.0, 0.3) * 100.0).roundToInt())
            0x11 -> percent(wave(20.0, 10.0, 0.25))
            0x1F -> word(120 + 2 * t)
            0x21 -> word(if (faults) 123 else 0)
            0x2F -> percent(55.0)
            0x33 -> byte(101.0)
            0x42 -> word(13_800)
            0x46 -> byte(22.0 + 40.0)
            0x4D -> word(if (faults) 15 else 0)
            0x5B -> percent(wave(62.0, 5.0, 0.15))
            0x5C -> byte(85.0 + 40.0)
            0x5E -> word((wave(1.5, 0.5, 0.3) * 20.0).roundToInt())
            0xA6 -> listOf(0x00, 0x01, 0xE2, 0x40) // 123456 / 10 = 12345.6 km
            else -> emptyList()
        }
    }

    private fun dtcList(ecu: SimulatedEcu, responseSid: Int, faults: Boolean, table: Map<Role, List<Int>>): List<List<Int>> {
        val codes = if (faults) table[ecu.role].orEmpty() else emptyList()
        val payload = ArrayList<Int>()
        payload += responseSid
        payload += codes.size
        payload += codes.flatMap { listOf((it shr 8) and 0xFF, it and 0xFF) }
        return listOf(payload)
    }

    private fun mode09(ecu: SimulatedEcu, pid: Int): List<List<Int>> {
        if (ecu.role != Role.ENGINE) return emptyList()
        return when (pid) {
            0x00 -> listOf(listOf(0x49, 0x00, 0x40, 0x00, 0x00, 0x00)) // only PID 02 (VIN)
            0x02 -> listOf(listOf(0x49, 0x02, 0x01) + SIMULATED_VIN.map { it.code })
            else -> emptyList()
        }
    }

    private fun udsDtcInformation(ecu: SimulatedEcu, faults: Boolean): List<List<Int>> {
        fun positive(records: List<List<Int>>): List<Int> = listOf(0x59, 0x02, 0xFF) + records.flatten()
        val none = emptyList<List<Int>>()
        return when (ecu.role) {
            Role.ENGINE -> listOf(
                positive(
                    if (faults) {
                        listOf(
                            listOf(0x03, 0x00, 0x00, 0x09), // P0300, testFailed + confirmedDTC
                            listOf(0x03, 0x01, 0x00, 0x09), // P0301
                            listOf(0x03, 0x02, 0x00, 0x08), // P0302, confirmedDTC only
                        )
                    } else {
                        none
                    },
                ),
            )
            Role.SECOND -> listOf(positive(if (faults) listOf(listOf(0xC1, 0x00, 0x00, 0x08)) else none)) // U0100
            Role.UDS_ONLY_PENDING -> listOf(
                listOf(0x7F, 0x19, 0x78),
                positive(if (faults) listOf(listOf(0x92, 0x34, 0x00, 0x09)) else none), // B1234
            )
            Role.UDS_ONLY_NEGATIVE -> listOf(listOf(0x7F, 0x19, 0x22)) // conditionsNotCorrect
        }
    }

    // ------------------------------------------------------------------------------------------ text rendering

    /** Lines the adapter prints for one diagnostic message, honouring the H / S / CAF settings. */
    private fun render(responseId: Int, payload: List<Int>): List<String> {
        val raw = headers || !autoFormat
        val frames = isoTpFrames(payload)
        if (raw) {
            return frames.map { frame ->
                val tokens = (if (headers) idTokens(responseId) else emptyList()) + frame.map { it.toHex2() }
                tokens.joinToString(if (spaces) " " else "")
            }
        }
        // Headers off, CAF on: single frames as bare payload, multi-frame as "length" + "n: bytes" lines.
        val separator = if (spaces) " " else ""
        if (frames.size == 1) return listOf(payload.joinToString(separator) { it.toHex2() })
        val lines = ArrayList<String>()
        lines += payload.size.toString(16).uppercase().padStart(3, '0')
        var offset = 0
        for (index in frames.indices) {
            val take = if (index == 0) 6 else 7
            val chunk = payload.drop(offset).take(take)
            offset += chunk.size
            lines += "${(index and 0x0F).toString(16).uppercase()}:" + (if (spaces) " " else "") + chunk.joinToString(separator) { it.toHex2() }
        }
        return lines
    }

    /** ISO 15765-2 frames with PCI, padded to 8 data bytes with 00 (as the datasheet's examples show). */
    private fun isoTpFrames(payload: List<Int>): List<List<Int>> {
        if (payload.size <= 7) return listOf(pad(listOf(payload.size) + payload))
        val frames = ArrayList<List<Int>>()
        frames += pad(listOf(0x10 or (payload.size shr 8), payload.size and 0xFF) + payload.take(6))
        var offset = 6
        var sequence = 1
        while (offset < payload.size) {
            frames += pad(listOf(0x20 or (sequence and 0x0F)) + payload.drop(offset).take(7))
            offset += 7
            sequence++
        }
        return frames
    }

    private fun pad(bytes: List<Int>): List<Int> = bytes + List(8 - bytes.size) { 0x00 }

    public companion object {
        /** Text printed at reset and by `ATI`. */
        public const val BANNER: String = "ELM327 v2.2 (SIMULADOR)"

        /** The simulated VIN: 17 characters, NOT a real VIN. */
        public const val SIMULATED_VIN: String = "SIMULATED0000000X"

        /** What every simulated ECU says it is; NOT a real part number. */
        public const val SIMULATED_PART_NUMBER: String = "00000-SIM-0000"

        /** SIMULATED ONLY: made-up request id of a UDS-only ECU that answers 7F 19 78 (responsePending) before its real answer. */
        public const val UDS_ONLY_PENDING_REQUEST_ID: Int = 0x7A0

        /** SIMULATED ONLY: made-up request id of a UDS-only ECU that answers 7F 19 22 (conditionsNotCorrect). */
        public const val UDS_ONLY_NEGATIVE_REQUEST_ID: Int = 0x7B0

        /** SIMULATED ONLY, 29 bit: sample address of the "engine" ECU (request 18 DA 10 F1, response 18 DA F1 10). */
        public const val ENGINE_ECU_ADDRESS_29_BIT: Int = 0x10

        /** SIMULATED ONLY, 29 bit: sample address of the "second" ECU. */
        public const val SECOND_ECU_ADDRESS_29_BIT: Int = 0x1E

        /** SIMULATED ONLY, 29 bit: made-up address of the UDS-only ECU that answers responsePending first. */
        public const val UDS_ONLY_PENDING_ECU_ADDRESS_29_BIT: Int = 0x28

        /** SIMULATED ONLY, 29 bit: made-up address of the UDS-only ECU that answers negatively. */
        public const val UDS_ONLY_NEGATIVE_ECU_ADDRESS_29_BIT: Int = 0x53

        private const val FUNCTIONAL_REQUEST_ID = 0x7DF

        /** The three header bytes `DB 33 F1` of the 29-bit functional id; the priority byte 18 goes in front. */
        private const val FUNCTIONAL_HEADER_29_BIT = 0xDB33F1
        private const val DEFAULT_PRIORITY = 0x18
        private const val HEX_DIGITS = "0123456789ABCDEF"
        private val HEADER_LENGTHS_11_BIT = setOf(3)
        private val HEADER_LENGTHS_29_BIT = setOf(3, 6, 8)

        // OBD DTC words (two bytes each) per simulated ECU; SAMPLE DATA ONLY.
        private val STORED_FAULTS: Map<Role, List<Int>> =
            mapOf(Role.ENGINE to listOf(0x0300, 0x0301, 0x0302), Role.SECOND to listOf(0xC100))
        private val PENDING_FAULTS: Map<Role, List<Int>> = mapOf(Role.ENGINE to listOf(0x0303))
        private val PERMANENT_FAULTS: Map<Role, List<Int>> = mapOf(Role.ENGINE to listOf(0x0300))
    }
}
