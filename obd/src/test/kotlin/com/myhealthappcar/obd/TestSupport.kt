package com.myhealthappcar.obd

/** Runs [block] and returns the exception of type [T] it throws; fails the test if it throws something else or nothing. */
internal inline fun <reified T : Throwable> expectThrows(block: () -> Unit): T {
    try {
        block()
    } catch (e: Throwable) {
        if (e is T) return e
        throw AssertionError("Se esperaba ${T::class.simpleName} pero se lanzó $e", e)
    }
    throw AssertionError("Se esperaba ${T::class.simpleName} pero no se lanzó nada")
}

/** Joins ELM response lines the way the adapter prints them: lines end with CR and a blank line precedes the prompt. */
internal fun elmText(vararg lines: String): String = lines.joinToString("") { "$it\r" } + "\r"

/** ASCII codes of [text]. */
internal fun ascii(text: String): List<Int> = text.map { it.code }

/**
 * ISO 15765-2 frames of [payload] as printed by an ELM327 with headers on and spaces on: `7E8 06 41 00 ...`.
 * Single frame when it fits in 7 bytes, else first frame (12-bit length) and consecutive frames with the 1..F,0 sequence
 * counter; every frame is padded with 00 to 8 data bytes.
 */
internal fun isoTpLines(canId: String, payload: List<Int>): List<String> {
    fun line(bytes: List<Int>): String = (listOf(canId) + (bytes + List(8 - bytes.size) { 0 }).map { it.toHex2() }).joinToString(" ")
    if (payload.size <= 7) return listOf(line(listOf(payload.size) + payload))
    val lines = ArrayList<String>()
    lines += line(listOf(0x10 or (payload.size shr 8), payload.size and 0xFF) + payload.take(6))
    var offset = 6
    var sequence = 1
    while (offset < payload.size) {
        lines += line(listOf(0x20 or (sequence and 0x0F)) + payload.drop(offset).take(7))
        offset += 7
        sequence++
    }
    return lines
}

/** Single-frame line `7E8 0n ...` (padded) for tests that only need one frame. */
internal fun frame(canId: String, vararg payload: Int): String = isoTpLines(canId, payload.toList()).single()

/** `answers` for one command of a [ScriptedTransport]; a null answer means "the adapter says nothing" (timeout). */
internal infix fun String.replies(answer: String?): Pair<String, List<String?>> = this to listOf(answer)

/** Several consecutive answers for the same command; the last one repeats. */
internal fun String.repliesInOrder(vararg answers: String?): Pair<String, List<String?>> = this to answers.toList()

/**
 * Fake adapter: answers each command (upper case, without spaces) with the next scripted text. Unscripted AT commands
 * answer `OK`; `ATZ`/`ATI` print a banner, `ATDPN` prints `A6` and `ATDP` the protocol name; an unscripted `0100` answers
 * a bitmap (so that `connect()` works) and any other request answers `NO DATA`. Everything sent is kept in [sent].
 *
 * It is NOT a model of a real vehicle: every text in the tests is written by hand from datasheet examples or from the
 * formulas the test spells out.
 */
internal class ScriptedTransport(vararg routes: Pair<String, List<String?>>) : ObdTransport {
    private val scripts: Map<String, List<String?>> = routes.toMap()
    private val counters = HashMap<String, Int>()
    private val queue = ArrayDeque<String>()

    /** Every command sent, normalised to upper case without spaces. */
    val sent = ArrayList<String>()
    var opened = false
        private set
    var closed = false
        private set

    override suspend fun open() {
        opened = true
    }

    override suspend fun send(command: String) {
        val key = command.filter { !it.isWhitespace() }.uppercase()
        sent += key
        val answers = scripts[key]
        val answer: String? = if (answers != null) {
            val index = counters.getOrDefault(key, 0)
            counters[key] = index + 1
            answers[minOf(index, answers.lastIndex)]
        } else {
            default(key)
        }
        if (answer != null) queue.addLast(answer)
    }

    override suspend fun readResponse(timeoutMs: Long): String =
        queue.removeFirstOrNull() ?: throw ObdTimeoutException("sin respuesta (timeout de $timeoutMs ms)")

    override suspend fun close() {
        closed = true
    }

    /** Adds an answer that arrives late, i.e. after a timeout and before the next command. */
    fun deliverLate(text: String) {
        queue.addLast(text)
    }

    private fun default(key: String): String = when {
        key == "ATZ" || key == "ATI" -> "\r\rELM327 v2.2\r\r"
        key == "ATDPN" -> "A6\r\r"
        key == "ATDP" -> "AUTO, ISO 15765-4 CAN (11 bit ID, 500 kbaud)\r\r"
        key.startsWith("AT") -> "OK\r\r"
        key == "0100" -> "SEARCHING...\r${frame("7E8", 0x41, 0x00, 0xBE, 0x1F, 0xA8, 0x13)}\r\r"
        else -> "NO DATA\r\r"
    }
}

/** Wraps another transport and keeps the exact list of commands that were sent through it. */
internal class RecordingTransport(private val inner: ObdTransport) : ObdTransport {
    val log = ArrayList<String>()

    override suspend fun open() = inner.open()

    override suspend fun send(command: String) {
        log += command
        inner.send(command)
    }

    override suspend fun readResponse(timeoutMs: Long): String = inner.readResponse(timeoutMs)

    override suspend fun close() = inner.close()
}

/** The request bytes of a hex command such as `19 02 FF`, or null for AT commands and anything that is not hex. */
internal fun requestBytes(command: String): List<Int>? {
    val compact = command.filter { !it.isWhitespace() }.uppercase()
    if (compact.startsWith("AT")) return null
    return ElmResponseParser.hexPairs(compact)
}
