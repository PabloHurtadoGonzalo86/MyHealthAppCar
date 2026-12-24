package com.myhealthappcar.obd

/**
 * Error / alert texts the ELM327 can print instead of (or next to) data.
 *
 * Source: ELM327 datasheet, "Error Messages and Alerts", p. 88-90
 * (https://www.elmelectronics.com/wp-content/uploads/2017/01/ELM327DS.pdf).
 */
internal enum class ElmError(val userMessage: String) {
    /** `NO DATA`: nothing arrived within the AT ST time. For OBD this usually means "unsupported or silent". */
    NO_DATA("sin datos (NO DATA)"),

    /** `UNABLE TO CONNECT`: all protocols were tried; none answered (ignition off? unsupported protocol?). */
    UNABLE_TO_CONNECT("no se pudo conectar con el vehículo (UNABLE TO CONNECT); ¿contacto en ON?"),

    /** `BUS BUSY`. */
    BUS_BUSY("bus ocupado (BUS BUSY)"),

    /** `BUS ERROR`. */
    BUS_ERROR("error de bus (BUS ERROR)"),

    /** `CAN ERROR`. */
    CAN_ERROR("error CAN (CAN ERROR)"),

    /** `BUFFER FULL`: adapter RS232 buffer overflowed, data lost. */
    BUFFER_FULL("búfer del adaptador lleno (BUFFER FULL)"),

    /** `DATA ERROR` / `<DATA ERROR`. */
    DATA_ERROR("datos erróneos (DATA ERROR)"),

    /** `FB ERROR`. */
    FB_ERROR("error de realimentación (FB ERROR)"),

    /** `STOPPED`: the operation was interrupted by a received character. */
    STOPPED("operación interrumpida (STOPPED)"),

    /** `LV RESET`: brown-out reset of the adapter. */
    LV_RESET("reinicio por bajo voltaje del adaptador (LV RESET)"),

    /** `<RX ERROR`. */
    RX_ERROR("error de recepción CAN (<RX ERROR)"),

    /** `BUS INIT: ...ERROR` (ISO 9141 / KWP initiation failed). */
    BUS_INIT_ERROR("falló la inicialización del bus (BUS INIT: ...ERROR)"),

    /** `ERRxx` (internal adapter errors, e.g. ERR94 = fatal CAN error). */
    INTERNAL_ERROR("error interno del adaptador (ERRxx)"),

    /** `?`: the adapter did not understand the command. */
    UNKNOWN_COMMAND("el adaptador no entendió el comando ('?')"),

    /** `ACT ALERT` / `LP ALERT`: the adapter is about to go to low power. */
    ADAPTER_ALERT("el adaptador va a entrar en bajo consumo (ALERT)"),
}

/** One diagnostic message after ISO-TP reassembly. [canId] is null when the adapter was not printing headers. */
internal data class CanMessage(val canId: Int?, val data: List<Int>)

/** Everything extracted from one adapter response block. */
internal data class ParsedReply(
    val messages: List<CanMessage>,
    val errors: List<ElmError>,
    /** Multi-frame messages (or frames) that could not be completed or were malformed. */
    val incompleteMessages: Int,
    /** Non-empty lines that were neither data nor a known error text. */
    val unrecognizedLines: List<String>,
) {
    val firstError: ElmError? get() = errors.firstOrNull()
}

/**
 * Parser for the text an ELM327 prints for a CAN (ISO 15765-4) request. It never throws on garbage.
 *
 * Formats supported (all documented in the ELM327 datasheet, https://www.elmelectronics.com/wp-content/uploads/2017/01/ELM327DS.pdf):
 *  1. Headers on (ATH1): raw frames `7E8 06 41 00 BE 3F A8 13 00`, i.e. CAN id, PCI byte and data, padding included.
 *     "turning the display of headers on (with AT H1) will override some of the CAF1 formatting of the received data"
 *     (AT CAF description, p. 14), so multi-frame replies appear as raw first frames `7E8 10 14 49 02 01 ...` and
 *     consecutive frames `7E8 21 ...`; frames are regrouped per CAN id ("Multiline Responses", p. 43-44).
 *  2. Headers off + CAF on (ATH0 / ATCAF1): single frames as bare payload `41 00 BE 3F A8 13`; multi-frame messages as a
 *     length line (`014`, hexadecimal byte count) followed by `0: ...`, `1: ...` lines (p. 43 and 45).
 *     The same `n:` lines are also accepted when preceded by a CAN id.
 *  3. Spaces off (ATS0): the same texts without separators.
 *  4. 11-bit ids (3 hex digits, e.g. 7E8) and 29-bit ids (8 hex digits, e.g. 18DAF110, or four 2-digit tokens when
 *     [idBits] is 29).
 *
 * Also handled: echo of the sent command, `SEARCHING...`, `BUS INIT: OK`, blank lines, `>`, NUL bytes (the datasheet says
 * "ignore incoming bytes that are of value 00", p. 9), upper/lower case hex.
 *
 * Limitation (datasheet p. 44): with headers off, replies of several ECUs to a multi-frame request get interleaved and
 * cannot be told apart; use headers on (the client always does).
 *
 * @param headersOn whether the adapter is printing headers (only needed to read compact, space-less lines).
 * @param idBits 11 or 29 when the CAN id width is known (from `ATDPN`), null when unknown.
 */
internal class ElmResponseParser(
    private val headersOn: Boolean = true,
    private val idBits: Int? = null,
) {

    fun parse(raw: String, sentCommand: String? = null): ParsedReply {
        val errors = ArrayList<ElmError>()
        val unrecognized = ArrayList<String>()
        val assembler = Assembler()
        for (line in cleanLines(raw, sentCommand)) {
            val upper = line.uppercase()
            val error = errorOf(upper)
            if (error != null) {
                errors += error
                continue
            }
            val item = classify(upper)
            if (item == null) unrecognized += line else assembler.accept(item)
        }
        assembler.finish()
        return ParsedReply(assembler.messages, errors, assembler.incomplete, unrecognized)
    }

    // ---------------------------------------------------------------- line classification

    private sealed interface Item {
        class Frame(val canId: Int, val bytes: List<Int>) : Item
        class Plain(val bytes: List<Int>) : Item
        class Length(val total: Int) : Item
        class Colon(val canId: Int?, val index: Int, val bytes: List<Int>) : Item
    }

    private fun classify(u: String): Item? {
        val colonMatch = COLON_LINE.matchEntire(u)
        if (colonMatch != null) {
            val header = colonMatch.groupValues[1].takeIf { it.isNotEmpty() }?.toInt(16)
            val bytes = hexPairs(colonMatch.groupValues[3]) ?: return null
            return Item.Colon(header, colonMatch.groupValues[2].toInt(16), bytes)
        }
        val compact = u.filter { !it.isWhitespace() }
        if (compact.length == 3 && compact.all { it in HEX_DIGITS }) return Item.Length(compact.toInt(16))
        if (!HEX_LINE.matches(u)) return null

        val tokens = u.trim().split(WHITESPACE)
        if (tokens.size == 1) return classifyCompact(tokens[0])

        val first = tokens[0]
        return when {
            first.length == 3 || first.length == 8 -> {
                val rest = tokens.drop(1)
                if (rest.any { it.length != 2 }) null else Item.Frame(first.toInt(16), rest.map { it.toInt(16) })
            }
            tokens.any { it.length != 2 } -> null
            headersOn && tokens.size >= 5 && (idBits == 29 || (idBits == null && isObd29BitHeader(tokens))) ->
                Item.Frame(tokens.take(4).joinToString("").toInt(16), tokens.drop(4).map { it.toInt(16) })
            else -> Item.Plain(tokens.map { it.toInt(16) })
        }
    }

    /**
     * During the protocol search the id width is still unknown, but the ISO 15765-4 29-bit ids always start with
     * `18 DA` (physical) or `18 DB` (functional), printed as separate bytes when spaces are on.
     */
    private fun isObd29BitHeader(tokens: List<String>): Boolean =
        tokens[0] == "18" && (tokens[1] == "DA" || tokens[1] == "DB")

    /** A line without separators (ATS0). */
    private fun classifyCompact(t: String): Item? {
        if (t.length < 2) return null
        if (!headersOn) return hexPairs(t)?.let { Item.Plain(it) }
        // 11-bit id = 3 digits + data bytes (odd total length); 29-bit id = 8 digits + data bytes (even total length).
        val headerLength = when {
            idBits == 29 -> 8
            idBits == 11 -> 3
            t.length % 2 == 1 -> 3
            else -> 8
        }
        if (t.length <= headerLength) return null
        val bytes = hexPairs(t.substring(headerLength)) ?: return null
        return Item.Frame(t.substring(0, headerLength).toInt(16), bytes)
    }

    // ---------------------------------------------------------------- reassembly

    private class IsoTpState(val total: Int, val first: List<Int>) {
        val consecutive = ArrayList<Pair<Int, List<Int>>>()
        var collected: Int = first.size
    }

    private class ColonState(var total: Int?, var canId: Int?) {
        val lines = ArrayList<Pair<Int, List<Int>>>()
    }

    private class Assembler {
        val messages = ArrayList<CanMessage>()
        var incomplete = 0
        private val isoTp = LinkedHashMap<Int, IsoTpState>()
        private var colon: ColonState? = null

        fun accept(item: Item) {
            when (item) {
                is Item.Frame -> frame(item)
                is Item.Plain -> messages += CanMessage(null, item.bytes)
                is Item.Length -> {
                    flushColon()
                    colon = ColonState(item.total, null)
                }
                is Item.Colon -> colonLine(item)
            }
        }

        fun finish() {
            flushColon()
            incomplete += isoTp.size
            isoTp.clear()
        }

        private fun frame(f: Item.Frame) {
            val b = f.bytes
            if (b.isEmpty()) {
                incomplete++
                return
            }
            val pci = b[0]
            when (pci shr 4) {
                0 -> {
                    val length = pci and 0x0F
                    if (length in 1..7 && b.size - 1 >= length) {
                        messages += CanMessage(f.canId, b.subList(1, 1 + length).toList())
                    } else {
                        incomplete++
                    }
                }
                1 -> {
                    if (b.size < 2) {
                        incomplete++
                        return
                    }
                    if (isoTp.remove(f.canId) != null) incomplete++
                    val state = IsoTpState(total = ((pci and 0x0F) shl 8) or b[1], first = b.drop(2))
                    isoTp[f.canId] = state
                    completeIfFull(f.canId, state)
                }
                2 -> {
                    val state = isoTp[f.canId]
                    if (state == null) {
                        incomplete++
                        return
                    }
                    val data = b.drop(1)
                    state.consecutive += (pci and 0x0F) to data
                    state.collected += data.size
                    completeIfFull(f.canId, state)
                }
                else -> Unit // 3 = flow control (not part of a reply payload), anything else is not ISO-TP
            }
        }

        private fun completeIfFull(canId: Int, state: IsoTpState) {
            if (state.collected < state.total) return
            isoTp.remove(canId)
            val payload = orderedPayload(state)
            if (payload == null || payload.size < state.total) {
                incomplete++
            } else {
                messages += CanMessage(canId, payload.take(state.total))
            }
        }

        /**
         * First-frame bytes followed by the consecutive frames in sequence order. The sequence number is one hex digit
         * (1, 2, ... F, 0, 1 ...; datasheet p. 45 and ISO 15765-2). Frames are accepted slightly out of order
         * (datasheet p. 44) and exact duplicates are ignored. Returns null when a frame is missing.
         */
        private fun orderedPayload(state: IsoTpState): List<Int>? {
            val byIndex = java.util.TreeMap<Int, List<Int>>()
            var highest = 0
            for ((sequence, data) in state.consecutive) {
                val delta = (sequence - highest) and 0x0F
                val index = if (delta <= 8) highest + delta else highest + delta - 16
                if (index < 1) return null
                byIndex.putIfAbsent(index, data)
                if (index > highest) highest = index
            }
            if (byIndex.keys.toList() != (1..byIndex.size).toList()) return null
            return state.first + byIndex.values.flatten()
        }

        private fun colonLine(item: Item.Colon) {
            var state = colon
            if (state != null && state.lines.isNotEmpty() &&
                (item.canId != state.canId || (item.index == 0 && state.total == null))
            ) {
                flushColon()
                state = null
            }
            if (state == null) {
                state = ColonState(null, item.canId)
                colon = state
            }
            if (state.lines.isEmpty()) state.canId = item.canId
            state.lines += item.index to item.bytes
        }

        private fun flushColon() {
            val state = colon ?: return
            colon = null
            if (state.lines.isEmpty()) return
            val inOrder = state.lines.withIndex().all { (position, line) -> line.first == (position and 0x0F) }
            val data = state.lines.flatMap { it.second }
            val total = state.total
            when {
                !inOrder -> incomplete++
                total == null -> if (data.isNotEmpty()) messages += CanMessage(state.canId, data)
                data.size < total -> incomplete++
                else -> messages += CanMessage(state.canId, data.take(total))
            }
        }
    }

    companion object {
        private val HEX_DIGITS = "0123456789ABCDEF".toSet()
        private val WHITESPACE = Regex("\\s+")
        private val HEX_LINE = Regex("^[0-9A-F\\s]+$")
        private val COLON_LINE = Regex("^(?:([0-9A-F]{3}|[0-9A-F]{8})\\s+)?([0-9A-F]):\\s*([0-9A-F\\s]*)$")
        private val SEARCHING_PREFIX = Regex("^SEARCHING\\.*\\s*", RegexOption.IGNORE_CASE)
        private val BUS_INIT_OK = Regex("^BUS INIT:\\s*\\.*\\s*OK$", RegexOption.IGNORE_CASE)
        private val BUS_INIT_ERROR = Regex("^BUS INIT:.*ERROR$", RegexOption.IGNORE_CASE)
        private val ERR_CODE = Regex("^ERR\\d{2}$")

        /** Text lines of [raw] without NUL bytes, prompt, blank lines, `SEARCHING...`, `BUS INIT: OK` and the echo of [sentCommand]. */
        fun cleanLines(raw: String, sentCommand: String?): List<String> {
            val echo = sentCommand?.let { compact(it) }
            val out = ArrayList<String>()
            for (rawLine in raw.split('\r', '\n')) {
                var line = rawLine.filter { it != '\u0000' && it != '>' }.trim()
                if (line.isEmpty()) continue
                line = SEARCHING_PREFIX.replaceFirst(line, "").trim()
                if (line.isEmpty()) continue
                if (echo != null && compact(line) == echo) continue
                if (BUS_INIT_OK.matches(line)) continue
                out += line
            }
            return out
        }

        /** The ELM error or alert a (cleaned, upper-case) line stands for, or null. */
        fun errorOf(u: String): ElmError? {
            if (u == "?") return ElmError.UNKNOWN_COMMAND
            if (ERR_CODE.matches(u)) return ElmError.INTERNAL_ERROR
            if (BUS_INIT_ERROR.matches(u)) return ElmError.BUS_INIT_ERROR
            return when {
                u.contains("NO DATA") -> ElmError.NO_DATA
                u.contains("UNABLE TO CONNECT") -> ElmError.UNABLE_TO_CONNECT
                u.contains("BUS BUSY") -> ElmError.BUS_BUSY
                u.contains("BUS ERROR") -> ElmError.BUS_ERROR
                u.contains("CAN ERROR") -> ElmError.CAN_ERROR
                u.contains("BUFFER FULL") -> ElmError.BUFFER_FULL
                u.contains("DATA ERROR") -> ElmError.DATA_ERROR
                u.contains("FB ERROR") -> ElmError.FB_ERROR
                u.contains("STOPPED") -> ElmError.STOPPED
                u.contains("LV RESET") -> ElmError.LV_RESET
                u.contains("RX ERROR") -> ElmError.RX_ERROR
                u.contains("ACT ALERT") || u.contains("LP ALERT") -> ElmError.ADAPTER_ALERT
                else -> null
            }
        }

        /** Hex text (spaces allowed) as bytes, or null when it has an odd number of digits or a non-hex character. */
        fun hexPairs(s: String): List<Int>? {
            val c = s.filter { !it.isWhitespace() }
            if (c.length % 2 != 0 || !c.all { it in HEX_DIGITS || it in 'a'..'f' }) return null
            return (c.indices step 2).map { c.substring(it, it + 2).toInt(16) }
        }

        private fun compact(s: String): String = s.filter { !it.isWhitespace() }.uppercase()
    }
}
