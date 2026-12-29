package com.myhealthappcar.obd

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Honest OBD-II / ELM327 client over an [ObdTransport]. READ-ONLY by construction: every vehicle request goes through
 * [ReadOnlyGuard], which only lets through `01 xx`, `09 xx`, `03`, `07`, `0A`, `19 02 FF`, `3E 00` and
 * the `22 xx xx` listed in [HondaReads].
 *
 * Primary sources (all read, see the KDoc of each helper for details):
 *  - ELM327 datasheet, https://www.elmelectronics.com/wp-content/uploads/2017/01/ELM327DS.pdf (revision DSK, 95 pages)
 *  - SAE J1979 as summarised in https://en.wikipedia.org/wiki/OBD-II_PIDs
 *  - ISO 15765-4:2005, https://law.resource.org/pub/us/cfr/ibr/inc/iso/iso.15765-4.2005.pdf (CAN identifiers)
 *  - ISO 15765-2 as summarised in https://en.wikipedia.org/wiki/ISO_15765-2
 *  - ISO 14229 (UDS) as summarised in https://en.wikipedia.org/wiki/Unified_Diagnostic_Services and
 *    https://uds.readthedocs.io/en/stable/pages/knowledge_base/service.html (secondary)
 *
 * Only ISO 15765-4 CAN (ELM protocols 6 to 9) is supported, with 11-bit (6, 8) or 29-bit (7, 9) identifiers; how ECUs
 * are addressed one by one follows from the protocol `ATDPN` reports (see [CanAddressing]). All public operations are
 * serialised with a mutex, so a live-data poll and a DTC read can be issued from different coroutines. A long operation
 * ([scanEcus]) holds the mutex until it finishes; cancel its coroutine to stop it. Never call the client from the callback
 * passed to [scanEcus].
 */
public class ObdClient(private val transport: ObdTransport) {

    private val lock = Mutex()
    private var parser = ElmResponseParser(headersOn = true, idBits = null)
    private var addressing: CanAddressing? = null
    private var desynchronized = false

    /** The adapter may still address, or listen to, a single ECU: a plain request would not reach the whole vehicle. */
    private var headerChanged = false
    private var filterChanged = false

    /** The adapter may still have the short timeout of a scan. */
    private var timeoutChanged = false
    private var consecutiveProbeTimeouts = 0

    // ------------------------------------------------------------------------------------------ connection

    /**
     * Opens the transport and brings the adapter to a known state: `ATZ`, `ATE0` (echo off), `ATL0` (no linefeeds),
     * `ATS1` (spaces on, which makes CAN id widths unambiguous), `ATH1` (headers on), `ATCAF1`, `ATSP0` (automatic
     * protocol search) and finally `0100`, which triggers the search (datasheet p. 32 and 37: the adapter prints
     * `SEARCHING...` and then the answer, or `UNABLE TO CONNECT`). Afterwards `ATDPN` / `ATDP` tell which protocol was found.
     *
     * @throws ObdProtocolException when the adapter is not an ELM327, rejects an essential command, cannot find a protocol
     *   (`UNABLE TO CONNECT`), or the vehicle is not on ISO 15765-4 CAN.
     * @throws ObdTimeoutException when the adapter stops answering.
     */
    public suspend fun connect(): AdapterInfo = lock.withLock {
        transport.open()
        desynchronized = false
        addressing = null
        parser = ElmResponseParser(headersOn = true, idBits = null)

        val version = resetAdapter()
        headerChanged = false // ATZ restored the defaults
        filterChanged = false
        timeoutChanged = false
        atOk("ATE0")
        atOk("ATL0", essential = false)
        atOk("ATS1", essential = false)
        atOk("ATH1")
        atOk("ATCAF1", essential = false)
        atOk("ATSP0")

        val search = request(listOf(0x01, 0x00), SEARCH_TIMEOUT_MS)
        search.failIfUnusable("Búsqueda de protocolo")
        if (search.messages.none { it.data.size >= 2 && it.data[0] == 0x41 && it.data[1] == 0x00 }) {
            throw ObdProtocolException("El vehículo no respondió a la petición 0100 (¿contacto en ON?)")
        }

        val number = at("ATDPN").firstNotNullOfOrNull { ElmProtocols.parseDpn(it) }
        val description = at("ATDP")
            .firstOrNull { ElmResponseParser.errorOf(it.uppercase()) == null }
            ?.let { ElmProtocols.parseDp(it) }
            ?.takeIf { it.isNotEmpty() }
        if (number != null && !ElmProtocols.isIso15765(number)) {
            throw ObdProtocolException(
                "Protocolo ${ElmProtocols.nameOf(number) ?: number.toString()} no soportado: solo ISO 15765-4 CAN (protocolos 6 a 9)",
            )
        }
        addressing = number?.let { CanAddressing.of(it) }
        parser = ElmResponseParser(headersOn = true, idBits = addressing?.idBits)
        AdapterInfo(
            elmVersion = version,
            protocolName = description ?: number?.let { ElmProtocols.nameOf(it) } ?: "protocolo desconocido",
            protocolNumber = number?.toString(),
        )
    }

    /** Closes the transport. */
    public suspend fun close() {
        lock.withLock {
            try {
                transport.close()
            } finally {
                addressing = null
                desynchronized = false
            }
        }
    }

    // ------------------------------------------------------------------------------------------ mode 01

    /**
     * PIDs the vehicle says it supports, from the chained bitmaps of mode 01 PIDs 00, 20, 40, 60, 80, A0, C0 (the last bit
     * of each bitmap says whether the next bitmap PID exists). The result is the union over all ECUs that answered and
     * includes the bitmap PIDs themselves (e.g. 0x20) when they are flagged.
     */
    public suspend fun supportedPids(): Set<Int> = lock.withLock {
        ensureFunctionalDefaults()
        val supported = LinkedHashSet<Int>()
        var base = 0
        while (base <= LAST_BITMAP_PID) {
            val reply = request(listOf(0x01, base))
            if (base == 0) reply.failIfUnusable("PIDs soportados")
            val bitmaps = reply.messages.filter { it.data.size >= 6 && it.data[0] == 0x41 && it.data[1] == base }
            if (bitmaps.isEmpty()) break
            var chained = false
            for (bitmap in bitmaps) {
                val bits = PidTable.decodeSupportedBitmap(base, bitmap.data.subList(2, 6))
                supported += bits
                if (base + 0x20 in bits) chained = true
            }
            if (!chained) break
            base += 0x20
        }
        supported.toSortedSet()
    }

    /**
     * Reads one live value. Returns null when the vehicle does not answer (NO DATA), answers negatively, or when [pid] is
     * not one of the PIDs whose SAE J1979 formula was verified (see [PidTable]); in the last case nothing is sent.
     * When several ECUs answer, the one with the lowest CAN id is used, so that a live value does not jump from one ECU to
     * another between readings (on 11 bit, ISO 15765-4 Table 3 recommends 7E8 for the engine control module).
     */
    public suspend fun readPid(pid: Int): PidReading? = lock.withLock {
        require(pid in 0..0xFF) { "PID fuera de rango: $pid" }
        val definition = PidTable.definition(pid) ?: return@withLock null
        ensureFunctionalDefaults()
        val reply = request(listOf(0x01, pid))
        reply.failIfUnusable("PID ${pid.toHex2()}")
        val answer = reply.messages
            .filter { it.data.size >= 2 + definition.dataBytes && it.data[0] == 0x41 && it.data[1] == pid }
            .minByOrNull { it.canId ?: Int.MAX_VALUE }
            ?: return@withLock null
        PidTable.decode(pid, answer.data.subList(2, answer.data.size))
    }

    /**
     * Asks for any mode 01 [pid] and returns every value [PidTable] can decode, possibly none: the raw answer still reaches
     * an [ObdTransport] that records the conversation. The ECU with the lowest CAN id is used, as in [readPid].
     */
    public suspend fun readAllValues(pid: Int): List<PidReading> = lock.withLock {
        require(pid in 0..0xFF) { "PID fuera de rango: $pid" }
        ensureFunctionalDefaults()
        val reply = request(listOf(0x01, pid))
        reply.failIfUnusable("PID ${pid.toHex2()}")
        reply.messages
            .filter { it.data.size >= 2 && it.data[0] == 0x41 && it.data[1] == pid }
            .sortedBy { it.canId ?: Int.MAX_VALUE }
            .map { PidTable.decodeFields(pid, it.data.drop(2)) }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
    }

    /**
     * Voltage at the adapter's OBD connector (`AT RV`, "read the input voltage", ELM327 datasheet). It is measured by the
     * adapter: nothing is sent to the vehicle. Null when the adapter does not know the command.
     */
    public suspend fun adapterVoltage(): Double? = lock.withLock {
        at("ATRV").firstNotNullOfOrNull { VOLTAGE.matchEntire(it.trim())?.groupValues?.get(1)?.toDoubleOrNull() }
    }

    /**
     * Mode 01 PID 01: malfunction indicator lamp, DTC count and readiness monitors (bytes A to D), combined over all the
     * ECUs that answer (see [ReadinessDecoder.merge]).
     */
    public suspend fun readiness(): ReadinessStatus = lock.withLock {
        ensureFunctionalDefaults()
        val reply = request(listOf(0x01, 0x01))
        reply.failIfUnusable("Estado de monitores (PID 01)")
        val answers = reply.messages
            .filter { it.data.size >= 6 && it.data[0] == 0x41 && it.data[1] == 0x01 }
            .sortedBy { it.canId ?: Int.MAX_VALUE }
        if (answers.isEmpty()) throw ObdProtocolException("El vehículo no respondió al PID 01")
        ReadinessDecoder.merge(answers.map { ReadinessDecoder.decode(it.data[2], it.data[3], it.data[4], it.data[5]) })
    }

    // ------------------------------------------------------------------------------------------ DTCs (modes 03, 07, 0A)

    /** Like [readDtcReport] but an unanswered request is an empty list. */
    public suspend fun readDtcs(kind: DtcKind): List<Dtc> = readDtcReport(kind)?.dtcs.orEmpty()

    /**
     * Reads the DTC list of one kind (service 03 stored, 07 pending, 0A permanent), merging the answers of all ECUs
     * (duplicate codes are reported once) and reassembling multi-frame replies. On CAN every reply is
     * `<SID> <count> <DTC pairs...>` (datasheet p. 35). Returns null when no ECU answered at all, which is different from
     * "answered, no codes".
     *
     * An empty list is only returned when every answer was complete. If no code was read but an answer was cut short, came
     * with an adapter error, announced codes it did not contain, or was negative (other than serviceNotSupported), whether
     * there are codes is unknown and an [ObdProtocolException] is thrown.
     */
    public suspend fun readDtcReport(kind: DtcKind): DtcReport? = lock.withLock {
        val mode = kind.service
        val responseSid = mode + UdsDefinitions.POSITIVE_OFFSET
        ensureFunctionalDefaults()
        val reply = request(listOf(mode))
        reply.failIfUnusable("Lectura de DTC (servicio ${mode.toHex2()})")
        val answers = reply.messages.filter { it.data.size >= 2 && it.data[0] == responseSid }
        if (answers.isEmpty()) return@withLock null
        val merged = LinkedHashMap<String, Dtc>()
        val ecuIds = ArrayList<Int>()
        for (answer in answers) {
            val id = answer.canId
            if (id != null && id !in ecuIds) ecuIds.add(id)
            for (dtc in DtcDecoder.decodeObdPayload(answer.data, hasCountByte = true)) merged.putIfAbsent(dtc.code, dtc)
        }
        if (merged.isEmpty() && !reply.isConclusive(mode, answers)) {
            throw ObdProtocolException("Lectura de DTC (servicio ${mode.toHex2()}): respuesta incompleta")
        }
        DtcReport(merged.values.toList(), ecuIds)
    }

    private val DtcKind.service: Int
        get() = when (this) {
            DtcKind.STORED -> 0x03
            DtcKind.PENDING -> 0x07
            DtcKind.PERMANENT -> 0x0A
        }

    /** Whether the [answers] to a DTC request, none of which has a code, prove that there are none. */
    private fun ParsedReply.isConclusive(mode: Int, answers: List<CanMessage>): Boolean {
        val answered = answers.map { it.canId }.toSet()
        val refused = messages.any {
            it.data.size >= 3 && it.data[0] == UdsDefinitions.NEGATIVE_RESPONSE && it.data[1] == mode &&
                it.data[2] != NRC_SERVICE_NOT_SUPPORTED && it.canId !in answered
        }
        val announcedCodes = answers.any { it.data[1] > 0 }
        return incompleteMessages == 0 && errors.all { it == ElmError.NO_DATA } && !refused && !announcedCodes
    }

    // ------------------------------------------------------------------------------------------ mode 09

    /**
     * Mode 09 PID 02: the 17-character VIN (ISO-TP multi-frame). Returns null when the vehicle does not answer or what it
     * answers is not 17 letters/digits.
     */
    public suspend fun readVin(): String? = lock.withLock {
        ensureFunctionalDefaults()
        val reply = request(listOf(0x09, 0x02))
        reply.failIfUnusable("VIN")
        for (message in reply.messages) {
            if (message.data.size < 3 || message.data[0] != 0x49 || message.data[1] != 0x02) continue
            // 49 02 <number of data items = 01> <17 ASCII bytes>; unused bytes are 00 (Wikipedia, "Service 09").
            var payload = message.data.drop(2).filter { it != 0 }
            if (payload.size == 18 && payload[0] == 1) payload = payload.drop(1)
            val vin = payload.map { it.toChar() }.joinToString("")
            if (vin.length == 17 && vin.all { it in '0'..'9' || it in 'A'..'Z' }) return@withLock vin
        }
        null
    }

    /** Mode 09 information types the vehicle declares (PID 00 bitmap, all ECUs together); empty when it does not answer. */
    public suspend fun supportedVehicleInfo(): Set<Int> = lock.withLock {
        ensureFunctionalDefaults()
        val reply = request(listOf(0x09, 0x00))
        reply.failIfUnusable("Información del vehículo")
        reply.messages
            .filter { it.data.size >= 6 && it.data[0] == 0x49 && it.data[1] == 0x00 }
            .flatMap { PidTable.decodeSupportedBitmap(0, it.data.subList(2, 6)) }
            .toSortedSet()
    }

    /**
     * Asks for one mode 09 [type] (calibration ids, verification numbers, monitor counters...) without interpreting it: the
     * raw answer is for an [ObdTransport] that records the conversation. Returns whether the vehicle answered.
     */
    public suspend fun probeVehicleInfo(type: Int): Boolean = lock.withLock {
        require(type in 0..0xFF) { "Tipo fuera de rango: $type" }
        ensureFunctionalDefaults()
        val reply = request(listOf(0x09, type))
        reply.failIfUnusable("Información del vehículo ${type.toHex2()}")
        reply.messages.any { it.data.size >= 2 && it.data[0] == 0x49 && it.data[1] == type }
    }

    // ------------------------------------------------------------------------------------------ UDS and ECU discovery

    /**
     * UDS ReadDTCInformation, sub-function 0x02 reportDTCByStatusMask with mask 0xFF, sent to the physical address [ecu]:
     * `ATSH <request id>` and `ATCRA <response id>` on 11-bit CAN, `ATSH DA <ecu> F1` and `ATCRA 18 DA F1 <ecu>` on 29-bit
     * CAN (see [CanAddressing]). Parses the positive reply `59 02 <availabilityMask>` followed by records of 3 DTC bytes and
     * 1 status byte, or a negative reply `7F 19 <NRC>`. A `7F 19 78` (responsePending) is not a result: if the same block
     * also holds the final answer that one is used, otherwise the (read-only) request is sent again, at most twice, and
     * then reported as `Negative(0x19, 0x78, ...)`.
     *
     * The adapter header and receive filter are restored to the functional defaults (`ATSH 7DF` or `ATSH DB 33 F1`, then
     * `ATCRA`) afterwards.
     *
     * UNVERIFIED: whether the adapter's automatic flow control (needed for multi-frame replies) answers on the right CAN
     * id for 11-bit ECUs outside the ISO 15765-4 pairs 7E0..7E7 / 7E8..7EF, or for any 29-bit address. With automatic flow
     * control the adapter provides the id and the data itself (datasheet p. 61), and the datasheet does not say which id it
     * uses for a 29-bit answer. Single-frame replies work regardless.
     *
     * @throws ObdProtocolException when not connected to a CAN protocol, the adapter rejects the header or the filter, or
     *   the reply is malformed.
     * @throws IllegalArgumentException when [ecu] does not fit the protocol in use: two 11-bit ids, or `18 DA <ecu> F1`
     *   with `18 DA F1 <ecu>` on 29 bit.
     */
    public suspend fun readUdsDtcs(ecu: EcuAddress): UdsDtcResult = lock.withLock {
        val can = requireCanAddressing()
        can.requireValid(ecu)
        askingOnly(can, ecu) { readUdsDtcsSelected(ecu) }
    }

    /**
     * Service 03, 07 or 0A sent to the physical address [ecu] instead of to every OBD ECU, for one that refuses
     * [readUdsDtcs] with serviceNotSupported. The answer is `<SID> <count> <DTC pairs...>`, as in [readDtcReport]; a list
     * that is not exactly as long as it announces is an error, never "no codes". Refusals, silence, responsePending and the
     * restored adapter are as in [readUdsDtcs].
     *
     * An empty list says less than an empty [readUdsDtcs]: these services only cover the codes OBD asks for.
     *
     * @throws ObdProtocolException when not connected to a CAN protocol, the adapter rejects the header or the filter, or
     *   the reply is malformed.
     * @throws IllegalArgumentException when [ecu] does not fit the protocol in use.
     */
    public suspend fun readObdDtcs(ecu: EcuAddress, kind: DtcKind): UdsDtcResult = lock.withLock {
        val can = requireCanAddressing()
        can.requireValid(ecu)
        askingOnly(can, ecu) { readObdDtcsSelected(ecu, kind.service) }
    }

    /** Runs [block] with the adapter talking only to [ecu], and goes back to asking every ECU whatever happens. */
    private suspend fun <T> askingOnly(can: CanAddressing, ecu: EcuAddress, block: suspend () -> T): T = try {
        selectHeader(can.headerCommand(ecu.requestId))
        selectFilter(can.receiveFilterCommand(ecu.responseId))
        block()
    } finally {
        withContext(NonCancellable) { restoreFunctionalDefaults(can, restoreTimeout = false) }
    }

    /**
     * UDS ReadDataByIdentifier `22 <did>` to the one ECU of [read], which must be in [HondaReads.ALL]; 29-bit CAN only. A
     * positive reply is `62 <did> <data>`, a negative one `7F 22 <NRC>` (Wikipedia "Unified Diagnostic Services"). The
     * adapter's header and filter are restored afterwards. Same caveat about flow control as [readUdsDtcs].
     *
     * @throws ObdProtocolException when the connection is not 29-bit CAN or the answer is incomplete.
     */
    public suspend fun readHonda(read: HondaRead): HondaReadResult = lock.withLock {
        require(read in HondaReads.ALL) { "Lectura de Honda fuera de la lista" }
        val can = requireCanAddressing()
        if (can != CanAddressing.TWENTY_NINE_BIT) {
            throw ObdProtocolException("Las lecturas de Honda necesitan CAN de 29 bits")
        }
        val requestId = 0x18DA00F1 or (read.ecu shl 8)
        readIdentifier(can, EcuAddress(requestId, CanAddressing.responseIdFor29Bit(requestId)), read.did, maxResends = 0)
    }

    /**
     * Asks [ecu] for one of [EcuIdentification.DIDS]: which part it is. 29-bit CAN only, answers as in [readHonda]. A `7F 22 78`
     * (responsePending) is not a result: the request is sent again, at most twice, as in [readUdsDtcs].
     *
     * @throws ObdProtocolException when the connection is not 29-bit CAN or the answer is incomplete.
     */
    public suspend fun readIdentification(ecu: EcuAddress, did: Int): HondaReadResult = lock.withLock {
        require(did in EcuIdentification.DIDS) { "Identificador fuera de la lista" }
        val can = requireCanAddressing()
        if (can != CanAddressing.TWENTY_NINE_BIT) {
            throw ObdProtocolException("La identificación de centralitas necesita CAN de 29 bits")
        }
        can.requireValid(ecu)
        readIdentifier(can, ecu, did, MAX_PENDING_RESENDS)
    }

    private suspend fun readIdentifier(can: CanAddressing, ecu: EcuAddress, did: Int, maxResends: Int): HondaReadResult =
        askingOnly(can, ecu) {
            var result = requestIdentifier(ecu, did)
            var resends = 0
            while (result == HondaReadResult.Negative(UdsDefinitions.NRC_RESPONSE_PENDING) && resends < maxResends) {
                resends++
                delay(PENDING_RESEND_DELAY_MS)
                result = requestIdentifier(ecu, did)
            }
            result
        }

    private suspend fun requestIdentifier(ecu: EcuAddress, did: Int): HondaReadResult {
        val sid = UdsDefinitions.SID_READ_DATA_BY_IDENTIFIER
        val reply = request(listOf(sid, did shr 8, did and 0xFF))
        reply.failIfUnusable("Lectura del identificador ${did.toString(16).uppercase()}")
        val mine = reply.messages.filter { it.canId == ecu.responseId }.map { it.data }
        val positive = mine.firstOrNull {
            it.size > 3 && it[0] == sid + UdsDefinitions.POSITIVE_OFFSET && ((it[1] shl 8) or it[2]) == did
        }
        val negative = mine.lastOrNull { it.size >= 3 && it[0] == UdsDefinitions.NEGATIVE_RESPONSE && it[1] == sid }
        return when {
            positive != null -> HondaReadResult.Ok(positive.drop(3))
            negative != null -> HondaReadResult.Negative(negative[2])
            else -> HondaReadResult.NoResponse
        }
    }

    /**
     * ECU discovery, read-only. The candidates are physical request ids; [candidateRequestIds] null means every candidate
     * of the protocol in use: [WIDE_SCAN_RANGE] on 11 bit, [WIDE_SCAN_RANGE_29_BIT] on 29 bit. An id that is not a physical
     * request id of that protocol is skipped (it still counts in the progress), and so are the functional id 7DF and, on 29
     * bit, the address F1 (the tester itself). Nothing but a UDS TesterPresent (`3E 00`) and an OBD `01 00` is ever sent
     * (see [ReadOnlyGuard]); the per-probe timeout is `ATST 19` (100 ms).
     *
     * 11 bit (protocols 6 and 8): for each candidate the header is set (`ATSH`), the receive filter is set (`ATCRA`), and
     * `3E 00` and `01 00` are sent. ISO 15765-4:2005 Table 3 defines 7E0..7E7 as physical request ids whose answers use
     * id + 8 (7E8..7EF); for those ids the receive filter is that exact response id. For every other id NO source says which
     * id the ECU answers with, so the filter is the wildcard `ATCRA <first digit>XX` (datasheet p. 16, 'X' = any digit) and
     * the response id is whatever the ECU is observed to use.
     *
     * 29 bit (protocols 7 and 9): the response id of every ECU is known (`18 DA F1 <ecu>`, ISO 15765-4 Tables 4 and 5), so,
     * to halve the time and the bus traffic, `01 00` is sent ONCE, functionally, before the candidates; the receive filter
     * is set once (`ATCRA 18 DA F1 XX`, datasheet p. 47, or the default filter if the adapter rejects it) and for each
     * candidate only `ATSH DA <ecu> F1` and `3E 00` are sent. Only an answer with exactly the candidate's response id
     * counts, so a late answer of the previous ECU is not attributed to it. A candidate is reported when it answered `3E 00`
     * or had answered the functional `01 00`. No source names 29-bit addresses for this car: [EcuInfo.knownName] is null.
     *
     * Answers are only accepted when their content is a proper reply (`41 00 ...`, `7E ...` or `7F 3E nn`), so unrelated
     * traffic is ignored. "respondedToUds" is true for `7E 00` and for `7F 3E nn` with nn other than 0x11
     * (serviceNotSupported).
     *
     * The adapter is restored afterwards (`ATSH 7DF` or `ATSH DB 33 F1`, `ATCRA`, `ATST 00` = default timeout, datasheet
     * p. 27).
     *
     * @param onProgress called after each candidate with (candidates done, candidates total); do not call this client from it.
     * @throws ObdProtocolException when not connected to a CAN protocol, or when the adapter rejects the header (on 11 bit,
     *   also the receive filter) of a candidate: going on would report as missing an ECU that was never asked.
     * @throws ObdTimeoutException after three consecutive probes without any adapter answer.
     */
    public suspend fun scanEcus(
        candidateRequestIds: Iterable<Int>? = null,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): List<EcuInfo> = lock.withLock {
        val can = requireCanAddressing()
        val candidates = (candidateRequestIds ?: can.defaultScanCandidates).toList()
        val found = ArrayList<EcuInfo>()
        ensureFunctionalDefaults()
        consecutiveProbeTimeouts = 0
        try {
            val obdResponders = when (can) {
                CanAddressing.ELEVEN_BIT -> {
                    selectScanTimeout()
                    emptySet<Int?>()
                }
                CanAddressing.TWENTY_NINE_BIT -> prepareTwentyNineBitScan()
            }
            for ((index, id) in candidates.withIndex()) {
                if (can.isPhysicalRequestId(id)) {
                    val info = when (can) {
                        CanAddressing.ELEVEN_BIT -> probeElevenBitEcu(id)
                        CanAddressing.TWENTY_NINE_BIT -> probeTwentyNineBitEcu(id, obdResponders)
                    }
                    info?.let { found.add(it) }
                }
                onProgress(index + 1, candidates.size)
            }
        } finally {
            withContext(NonCancellable) { restoreFunctionalDefaults(can, restoreTimeout = true) }
        }
        found.sortedBy { it.address.requestId }
    }

    private suspend fun probeElevenBitEcu(requestId: Int): EcuInfo? {
        val filter = UdsDefinitions.expectedResponseId(requestId)?.toHex3() ?: "${requestId.toHex3()[0]}XX"
        selectHeader(CanAddressing.ELEVEN_BIT.headerCommand(requestId))
        selectFilter("ATCRA$filter")

        val udsAnswer = probe(UdsDefinitions.REQUEST_TESTER_PRESENT)?.messages?.firstOrNull { isTesterPresentAnswer(it) }
        val obdAnswer = probe(listOf(0x01, 0x00))?.messages?.firstOrNull { isSupportedPidsAnswer(it) }
        val responseId = udsAnswer?.canId ?: obdAnswer?.canId ?: return null
        return EcuInfo(
            address = EcuAddress(requestId, responseId),
            respondedToObd = obdAnswer != null,
            respondedToUds = udsAnswer != null,
            knownName = UdsDefinitions.knownEcuName(requestId),
        )
    }

    /**
     * Start of a 29-bit scan: one functional `01 00` with the normal header and timeout, then the scan timeout and a receive
     * filter that lets every ECU through. Returns the response ids of the ECUs that answered `01 00`.
     */
    private suspend fun prepareTwentyNineBitScan(): Set<Int?> {
        val responders: Set<Int?> = try {
            request(listOf(0x01, 0x00)).messages.filter { isSupportedPidsAnswer(it) }.map { it.canId }.toSet()
        } catch (ignored: ObdTimeoutException) {
            emptySet() // No functional responder; the candidates are still asked one by one.
        }
        selectScanTimeout()
        // If the adapter rejects the wildcard its default filter does; either way each answer's id is checked.
        if (!selectFilter("ATCRA18DAF1XX", essential = false)) atOk("ATCRA", essential = false)
        return responders
    }

    private suspend fun probeTwentyNineBitEcu(requestId: Int, obdResponders: Set<Int?>): EcuInfo? {
        val responseId = CanAddressing.responseIdFor29Bit(requestId)
        selectHeader(CanAddressing.TWENTY_NINE_BIT.headerCommand(requestId))

        val respondedToUds = probe(UdsDefinitions.REQUEST_TESTER_PRESENT)?.messages
            ?.any { it.canId == responseId && isTesterPresentAnswer(it) } == true
        val respondedToObd = responseId in obdResponders
        if (!respondedToUds && !respondedToObd) return null
        return EcuInfo(EcuAddress(requestId, responseId), respondedToObd, respondedToUds, knownName = null)
    }

    /** A positive answer to `01 00`. */
    private fun isSupportedPidsAnswer(message: CanMessage): Boolean =
        message.data.size >= 2 && message.data[0] == 0x41 && message.data[1] == 0x00

    private fun isTesterPresentAnswer(message: CanMessage): Boolean {
        val data = message.data
        if (message.canId == null || data.isEmpty()) return false
        val positive = data[0] == UdsDefinitions.SID_TESTER_PRESENT + UdsDefinitions.POSITIVE_OFFSET
        val negative = data.size >= 3 && data[0] == UdsDefinitions.NEGATIVE_RESPONSE &&
            data[1] == UdsDefinitions.SID_TESTER_PRESENT && data[2] != NRC_SERVICE_NOT_SUPPORTED
        return positive || negative
    }

    /** One scan probe. Adapter-level failures count as "no answer"; three timeouts in a row abort the scan. */
    private suspend fun probe(bytes: List<Int>): ParsedReply? {
        try {
            val reply = request(bytes, SCAN_PROBE_TIMEOUT_MS)
            consecutiveProbeTimeouts = 0
            return reply
        } catch (timeout: ObdTimeoutException) {
            consecutiveProbeTimeouts++
            if (consecutiveProbeTimeouts >= MAX_CONSECUTIVE_PROBE_TIMEOUTS) throw timeout
            return null
        }
    }

    /**
     * Asks for every DTC. If that list arrives cut short (an ELM327 clone lost the middle of a 227-byte one), asks once more
     * for the DTCs with a fault only: that list is short, and it is the one that tells whether something is wrong.
     */
    private suspend fun readUdsDtcsSelected(ecu: EcuAddress): UdsDtcResult {
        var query = UdsDefinitions.REQUEST_DTC_BY_STATUS_MASK_FF
        var resends = 0
        while (true) {
            val reply = request(query, UDS_TIMEOUT_MS)
            if (reply.incompleteMessages > 0 && query == UdsDefinitions.REQUEST_DTC_BY_STATUS_MASK_FF) {
                query = UdsDefinitions.REQUEST_DTC_WITH_FAULT_STATUS
                delay(CUT_LIST_DELAY_MS)
                continue
            }
            reply.failIfUnusable("UDS 0x19")
            val mine = reply.messages.filter { it.canId == null || it.canId == ecu.responseId }
            val sid = UdsDefinitions.SID_READ_DTC_INFORMATION
            val positive = mine.firstOrNull {
                it.data.size >= 3 && it.data[0] == sid + UdsDefinitions.POSITIVE_OFFSET &&
                    it.data[1] == UdsDefinitions.SUB_REPORT_DTC_BY_STATUS_MASK
            }
            if (positive != null) return parseUdsPositive(positive.data)
            withoutAnswer(sid, mine, mayWait = resends < MAX_PENDING_RESENDS)?.let { return it }
            resends++
            delay(PENDING_RESEND_DELAY_MS)
        }
    }

    private suspend fun readObdDtcsSelected(ecu: EcuAddress, mode: Int): UdsDtcResult {
        var resends = 0
        while (true) {
            val reply = request(listOf(mode), UDS_TIMEOUT_MS)
            reply.failIfUnusable("Servicio ${mode.toHex2()} a una centralita")
            val mine = reply.messages.filter { it.canId == null || it.canId == ecu.responseId }
            val positive = mine.firstOrNull { it.data.size >= 2 && it.data[0] == mode + UdsDefinitions.POSITIVE_OFFSET }?.data
            if (positive != null) {
                val dtcs = DtcDecoder.decodeObdPayload(positive)
                if (dtcs.size != positive[1]) {
                    throw ObdProtocolException("Servicio ${mode.toHex2()}: anuncia ${positive[1]} códigos y llegan ${dtcs.size}")
                }
                return UdsDtcResult.Ok(dtcs, availabilityMask = null)
            }
            withoutAnswer(mode, mine, mayWait = resends < MAX_PENDING_RESENDS)?.let { return it }
            resends++
            delay(PENDING_RESEND_DELAY_MS)
        }
    }

    /**
     * What the ECU says in [mine] when it has not answered [sid]: its refusal, or silence. Null when it only asks for more
     * time (`7F <sid> 78`, responsePending) and the request can be sent again ([mayWait]).
     */
    private fun withoutAnswer(sid: Int, mine: List<CanMessage>, mayWait: Boolean): UdsDtcResult? {
        val refusals = mine.map { it.data }
            .filter { it.size >= 3 && it[0] == UdsDefinitions.NEGATIVE_RESPONSE && it[1] == sid }
            .map { it[2] }
        if (refusals.isEmpty()) return UdsDtcResult.NoResponse
        val nrc = refusals.firstOrNull { it != UdsDefinitions.NRC_RESPONSE_PENDING }
        if (nrc == null && mayWait) return null
        val given = nrc ?: UdsDefinitions.NRC_RESPONSE_PENDING
        return UdsDtcResult.Negative(sid, given, UdsDefinitions.nrcName(given))
    }

    private fun parseUdsPositive(data: List<Int>): UdsDtcResult.Ok {
        val records = data.drop(3)
        if (records.size % 4 != 0) {
            throw ObdProtocolException("Respuesta UDS 0x59 truncada: ${records.size} bytes de registros no es múltiplo de 4")
        }
        val dtcs = records.chunked(4).mapNotNull { DtcDecoder.decodeUds(it[0], it[1], it[2], it[3]) }
        return UdsDtcResult.Ok(dtcs, availabilityMask = data[2])
    }

    // ------------------------------------------------------------------------------------------ plumbing

    private fun requireCanAddressing(): CanAddressing = addressing
        ?: throw ObdProtocolException("Esta operación necesita estar conectado a un protocolo ISO 15765-4 CAN (6 a 9)")

    /**
     * The functional request id again (`ATSH 7DF` or `ATSH DB 33 F1`, ISO 15765-4 Tables 3 to 5), the default receive
     * filter (bare `ATCRA`, datasheet p. 15) and optionally `ATST 00`.
     */
    private suspend fun restoreFunctionalDefaults(can: CanAddressing, restoreTimeout: Boolean) {
        try {
            if (atOk(can.functionalHeaderCommand, essential = false)) headerChanged = false
            if (atOk("ATCRA", essential = false)) filterChanged = false
            if (restoreTimeout && atOk("ATST00", essential = false)) timeoutChanged = false
        } catch (ignored: ObdTimeoutException) {
            // The adapter is not answering; ensureFunctionalDefaults tries again before the next request.
        } catch (ignored: ObdProtocolException) {
            // Best effort.
        }
    }

    private suspend fun selectHeader(command: String) {
        headerChanged = true
        atOk(command)
    }

    private suspend fun selectScanTimeout() {
        timeoutChanged = true
        atOk("ATST$SCAN_TIMEOUT_ST")
    }

    /** Sets a receive filter; when the adapter rejects it, the previous one is still in place. */
    private suspend fun selectFilter(command: String, essential: Boolean = true): Boolean {
        val before = filterChanged
        filterChanged = true
        val accepted = try {
            atOk(command, essential)
        } catch (rejected: ObdProtocolException) {
            filterChanged = before
            throw rejected
        }
        if (!accepted) filterChanged = before
        return accepted
    }

    /**
     * Before a functional request: if the restoration after a scan or a UDS read failed, tries it again, and refuses to go on
     * without it. Otherwise the "no codes" of a single ECU would pass for that of the whole vehicle. The timeout is tried
     * once more too, but a short one only leaves values unread, so it does not block.
     */
    private suspend fun ensureFunctionalDefaults() {
        if (!headerChanged && !filterChanged && !timeoutChanged) return
        addressing?.let { restoreFunctionalDefaults(it, restoreTimeout = true) }
        timeoutChanged = false
        if (headerChanged || filterChanged) {
            throw ObdProtocolException("El adaptador no ha vuelto a su configuración normal. Desconecta y vuelve a conectar.")
        }
    }

    /** `ATZ`, then `ATI` if needed; returns the adapter's identification text. */
    private suspend fun resetAdapter(): String {
        var lines = at("ATZ", RESET_TIMEOUT_MS)
        var version = identification(lines)
        if (version == null) {
            lines = at("ATI")
            version = identification(lines)
        }
        return version ?: throw ObdProtocolException("El dispositivo no respondió como un adaptador ELM327 (ATZ/ATI sin texto)")
    }

    private fun identification(lines: List<String>): String? =
        lines.firstOrNull { it.contains("ELM", ignoreCase = true) }
            ?: lines.firstOrNull { ElmResponseParser.errorOf(it.uppercase()) == null && !it.equals("OK", ignoreCase = true) }

    private suspend fun at(command: String, timeoutMs: Long = AT_TIMEOUT_MS): List<String> =
        ElmResponseParser.cleanLines(roundTrip(command, timeoutMs), command)

    /** Sends an AT command; true when the adapter said `OK`. Throws when [essential] and it did not. */
    private suspend fun atOk(command: String, essential: Boolean = true): Boolean {
        val lines = at(command)
        if (lines.any { it.equals("OK", ignoreCase = true) }) return true
        if (essential) {
            val error = lines.firstNotNullOfOrNull { ElmResponseParser.errorOf(it.uppercase()) }
            val detail = error?.userMessage ?: lines.joinToString(" / ").ifEmpty { "sin respuesta" }
            throw ObdProtocolException("El adaptador no ha aceptado un ajuste necesario ($command: $detail)")
        }
        return false
    }

    /** One vehicle request: allow-list check, send, read, parse. */
    private suspend fun request(bytes: List<Int>, timeoutMs: Long = REQUEST_TIMEOUT_MS): ParsedReply {
        ReadOnlyGuard.enforce(bytes)
        val command = bytes.joinToString("") { it.toHex2() }
        return parser.parse(roundTrip(command, timeoutMs), command)
    }

    private suspend fun roundTrip(command: String, timeoutMs: Long): String {
        if (desynchronized) drainStaleOutput()
        var completed = false
        try {
            transport.send(command)
            val raw = transport.readResponse(timeoutMs)
            completed = true
            return raw
        } finally {
            if (!completed) desynchronized = true
        }
    }

    /** After a timeout or cancellation a late answer to the previous command may still arrive; swallow it. */
    private suspend fun drainStaleOutput() {
        desynchronized = false
        try {
            transport.readResponse(DRAIN_TIMEOUT_MS)
        } catch (ignored: ObdTimeoutException) {
            // Nothing stale was pending.
        }
    }

    private fun ParsedReply.failIfUnusable(what: String) {
        if (messages.isNotEmpty()) return
        val error = errors.firstOrNull { it != ElmError.NO_DATA }
        if (error != null) throw ObdProtocolException("$what: ${error.userMessage}")
        if (incompleteMessages > 0) throw ObdProtocolException("$what: respuesta incompleta o malformada")
    }

    public companion object {
        /**
         * Candidate request ids 0x700..0x7EF: also covers the ISO 15765-4 physical ids 0x7E0..0x7E7. What [scanEcus] probes
         * by default on 11-bit CAN.
         */
        public val WIDE_SCAN_RANGE: IntProgression = 0x700..0x7EF

        /**
         * Every 29-bit physical request id `18 DA <ecu> F1` with ecu 00..FF (ISO 15765-4 Tables 4 and 5); the scan skips
         * ecu F1, the tester itself. What [scanEcus] probes by default on 29-bit CAN.
         */
        public val WIDE_SCAN_RANGE_29_BIT: IntProgression = 0x18DA00F1..0x18DAFFF1 step 0x100

        private val VOLTAGE = Regex("""(\d{1,2}(?:\.\d+)?)\s*V?""", RegexOption.IGNORE_CASE)
        private const val LAST_BITMAP_PID = 0xC0
        private const val NRC_SERVICE_NOT_SUPPORTED = 0x11

        /** `AT ST hh` is in units of 4 ms with the default `AT CTM1` (datasheet p. 16 and 27): 0x19 = 25 x 4 ms = 100 ms. */
        private const val SCAN_TIMEOUT_ST = "19"
        private const val AT_TIMEOUT_MS = 3_000L
        private const val RESET_TIMEOUT_MS = 6_000L
        private const val REQUEST_TIMEOUT_MS = 5_000L
        private const val UDS_TIMEOUT_MS = 8_000L
        private const val SEARCH_TIMEOUT_MS = 30_000L
        private const val SCAN_PROBE_TIMEOUT_MS = 1_500L
        private const val DRAIN_TIMEOUT_MS = 500L
        private const val MAX_CONSECUTIVE_PROBE_TIMEOUTS = 3
        private const val MAX_PENDING_RESENDS = 2
        private const val PENDING_RESEND_DELAY_MS = 250L

        /** Time for the ECU to finish sending the list that was cut short; its frames would mix with the next answer. */
        private const val CUT_LIST_DELAY_MS = 1_000L
    }
}
