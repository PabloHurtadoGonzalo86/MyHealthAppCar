package com.myhealthappcar.obd

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ObdClient against a hand-scripted fake adapter ([ScriptedTransport]). The scripted texts are the datasheet's examples or
 * frames assembled by hand for the byte values written in each test.
 */
class ObdClientTest {

    private val vin = "1D4GP00R55B123456"
    private val connectBitmap = frame("7E8", 0x41, 0x00, 0xBE, 0x1F, 0xA8, 0x13)
    private val connectReply = elmText(connectBitmap)

    private class Rig(val client: ObdClient, val transport: ScriptedTransport, private val before: Int) {
        /** Everything sent after connect(). */
        fun sentSince(): List<String> = transport.sent.drop(before)
    }

    private suspend fun rig(vararg routes: Pair<String, List<String?>>): Rig {
        val transport = ScriptedTransport(*routes)
        val client = ObdClient(transport)
        client.connect()
        return Rig(client, transport, transport.sent.size)
    }

    // ------------------------------------------------------------------ connect

    @Test
    fun connectBringsTheAdapterToAKnownStateAndReportsTheProtocol() = runTest {
        val transport = ScriptedTransport()
        val info = ObdClient(transport).connect()
        assertEquals(AdapterInfo("ELM327 v2.2", "ISO 15765-4 CAN (11 bit ID, 500 kbaud)", "6"), info)
        assertTrue(transport.opened)
        assertEquals(
            listOf("ATZ", "ATE0", "ATL0", "ATS1", "ATH1", "ATCAF1", "ATSP0", "0100", "ATDPN", "ATDP"),
            transport.sent,
        )
    }

    @Test
    fun connectCopesWithAnAdapterThatEchoesEveryCommand() = runTest {
        val transport = ScriptedTransport(
            "ATZ" replies "ATZ\r\r\rELM327 v2.1\r\r",
            "ATE0" replies "ATE0\rOK\r\r",
            "ATDPN" replies "ATDPN\rA6\r\r",
        )
        val info = ObdClient(transport).connect()
        assertEquals("ELM327 v2.1", info.elmVersion)
        assertEquals("6", info.protocolNumber)
    }

    @Test
    fun connectToleratesOptionalCommandsThatTheAdapterDoesNotKnow() = runTest {
        val transport = ScriptedTransport("ATL0" replies "?\r\r", "ATS1" replies "?\r\r", "ATCAF1" replies "?\r\r")
        assertEquals("6", ObdClient(transport).connect().protocolNumber)
    }

    @Test
    fun connectFailsWhenAnEssentialCommandIsRejected() = runTest {
        val transport = ScriptedTransport("ATH1" replies "?\r\r")
        val error = expectThrows<ObdProtocolException> { ObdClient(transport).connect() }
        assertTrue(error.message!!, error.message!!.contains("ATH1"))
    }

    @Test
    fun connectReportsUnableToConnect() = runTest {
        val transport = ScriptedTransport("0100" replies "SEARCHING...\rUNABLE TO CONNECT\r\r")
        val error = expectThrows<ObdProtocolException> { ObdClient(transport).connect() }
        assertTrue(error.message!!, error.message!!.contains("UNABLE TO CONNECT"))
    }

    // With ATS1 a real ELM327 prints a 29-bit header as four separate bytes, before ATDPN has told the id width.
    @Test
    fun connectUnderstandsSpacedTwentyNineBitHeadersDuringTheProtocolSearch() = runTest {
        val transport = ScriptedTransport(
            "ATDPN" replies "A7\r\r",
            "0100" replies "SEARCHING...\r18 DA F1 10 06 41 00 BE 1F A8 13 00\r\r",
        )
        assertEquals("7", ObdClient(transport).connect().protocolNumber)
    }

    @Test
    fun connectFailsWhenTheVehicleStaysSilent() = runTest {
        val transport = ScriptedTransport("0100" replies "SEARCHING...\rNO DATA\r\r")
        expectThrows<ObdProtocolException> { ObdClient(transport).connect() }
    }

    @Test
    fun connectRejectsADeviceThatIsNotAnElm() = runTest {
        val transport = ScriptedTransport("ATZ" replies "?\r\r", "ATI" replies "?\r\r")
        expectThrows<ObdProtocolException> { ObdClient(transport).connect() }
    }

    @Test
    fun connectTimesOutWhenTheAdapterIsSilent() = runTest {
        val transport = ScriptedTransport("ATZ" replies null)
        expectThrows<ObdTimeoutException> { ObdClient(transport).connect() }
    }

    @Test
    fun connectRefusesProtocolsOtherThanIso15765() = runTest {
        val transport = ScriptedTransport("ATDPN" replies "A3\r\r", "ATDP" replies "AUTO, ISO 9141-2\r\r")
        val error = expectThrows<ObdProtocolException> { ObdClient(transport).connect() }
        assertTrue(error.message!!, error.message!!.contains("no soportado"))
    }

    @Test
    fun twentyNineBitCanWorksForLiveData() = runTest {
        val frame29 = "18DAF110 06 41 00 BE 1F A8 13 00"
        val transport = ScriptedTransport(
            "ATDPN" replies "A7\r\r",
            "ATDP" replies "AUTO, ISO 15765-4 CAN (29 bit ID, 500 kbaud)\r\r",
            "0100" replies "SEARCHING...\r$frame29\r\r",
            "010C" replies "18DAF110 04 41 0C 1A F8 00 00 00\r\r",
        )
        val client = ObdClient(transport)
        val info = client.connect()
        assertEquals("7", info.protocolNumber)
        assertEquals(1726.0, client.readPid(0x0C)!!.value, 1e-9)
    }

    private val needsCan = "Esta operación necesita estar conectado a un protocolo ISO 15765-4 CAN (6 a 9)"

    @Test
    fun udsAndScanNeedAConnection() = runTest {
        val client = ObdClient(ScriptedTransport())
        val uds = expectThrows<ObdProtocolException> { client.readUdsDtcs(EcuAddress(0x7E0, 0x7E8)) }
        val scan = expectThrows<ObdProtocolException> { client.scanEcus() }
        assertEquals(needsCan, uds.message)
        assertEquals(needsCan, scan.message)
    }

    @Test
    fun udsAndScanNeedAKnownProtocolNumber() = runTest {
        val rig = rig("ATDPN" replies "?\r\r")
        val uds = expectThrows<ObdProtocolException> { rig.client.readUdsDtcs(ecu1) }
        val scan = expectThrows<ObdProtocolException> { rig.client.scanEcus() }
        assertEquals(needsCan, uds.message)
        assertEquals(needsCan, scan.message)
        assertEquals(emptyList<String>(), rig.sentSince())
    }

    @Test
    fun theAddressingIsForgottenOnClose() = runTest {
        val rig = rig29()
        rig.client.close()
        assertEquals(needsCan, expectThrows<ObdProtocolException> { rig.client.scanEcus() }.message)
    }

    @Test
    fun closeClosesTheTransport() = runTest {
        val rig = rig()
        rig.client.close()
        assertTrue(rig.transport.closed)
    }

    // ------------------------------------------------------------------ supported PIDs

    @Test
    fun supportedPidsFollowTheBitmapChain() = runTest {
        val rig = rig(
            "0100" replies "SEARCHING...\r$connectBitmap\r\r",
            "0120" replies elmText(frame("7E8", 0x41, 0x20, 0x80, 0x00, 0x00, 0x01)),
            "0140" replies elmText(frame("7E8", 0x41, 0x40, 0x00, 0x00, 0x00, 0x00)),
        )
        val pids = rig.client.supportedPids()
        assertEquals(
            setOf(
                0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x15, 0x1C, 0x1F, 0x20,
                0x21, 0x40,
            ),
            pids,
        )
        assertEquals(listOf("0100", "0120", "0140"), rig.sentSince())
    }

    @Test
    fun supportedPidsStopWhenTheChainBitIsClear() = runTest {
        val rig = rig("0100" replies elmText(frame("7E8", 0x41, 0x00, 0xC0, 0x00, 0x00, 0x00)))
        assertEquals(setOf(0x01, 0x02), rig.client.supportedPids())
        assertEquals(listOf("0100"), rig.sentSince())
    }

    @Test
    fun supportedPidsAreTheUnionOverAllEcus() = runTest {
        val rig = rig(
            "0100" replies elmText(
                frame("7E8", 0x41, 0x00, 0x80, 0x00, 0x00, 0x00),
                frame("7E9", 0x41, 0x00, 0x40, 0x00, 0x00, 0x00),
            ),
        )
        assertEquals(setOf(0x01, 0x02), rig.client.supportedPids())
    }

    @Test
    fun supportedPidsWithoutAnswerAreEmptyAndAdapterErrorsAreReported() = runTest {
        val silent = rig("0100".repliesInOrder("$connectBitmap\r\r", "NO DATA\r\r"))
        assertEquals(emptySet<Int>(), silent.client.supportedPids())
        val broken = rig("0100".repliesInOrder("$connectBitmap\r\r", "BUS BUSY\r\r"))
        expectThrows<ObdProtocolException> { broken.client.supportedPids() }
    }

    // ------------------------------------------------------------------ live data

    @Test
    fun readPidDecodesTheAnswer() = runTest {
        val rig = rig(
            "010C" replies elmText(frame("7E8", 0x41, 0x0C, 0x1A, 0xF8)),
            "0105" replies elmText(frame("7E8", 0x41, 0x05, 0x7B)),
            "010D" replies elmText(frame("7E8", 0x41, 0x0D, 0x3C)),
            "0142" replies elmText(frame("7E8", 0x41, 0x42, 0x35, 0xE8)),
            "01A6" replies elmText(frame("7E8", 0x41, 0xA6, 0x00, 0x01, 0xE2, 0x40)),
        )
        val rpm = rig.client.readPid(0x0C)!!
        assertEquals(0x0C, rpm.pid)
        assertEquals(1726.0, rpm.value, 1e-9)
        assertEquals("rpm", rpm.unit)
        assertEquals(83.0, rig.client.readPid(0x05)!!.value, 1e-9)
        assertEquals(60.0, rig.client.readPid(0x0D)!!.value, 1e-9)
        assertEquals(13.8, rig.client.readPid(0x42)!!.value, 1e-9)
        assertEquals(12345.6, rig.client.readPid(0xA6)!!.value, 1e-9)
        assertEquals(listOf("010C", "0105", "010D", "0142", "01A6"), rig.sentSince())
    }

    @Test
    fun readPidPicksTheMatchingAnswerAmongSeveralEcus() = runTest {
        val rig = rig("010C" replies elmText(frame("7E9", 0x41, 0x0D, 0x10), frame("7E8", 0x41, 0x0C, 0x1A, 0xF8)))
        assertEquals(1726.0, rig.client.readPid(0x0C)!!.value, 1e-9)
    }

    @Test
    fun readPidReturnsNullWhenThereIsNothingToDecode() = runTest {
        val rig = rig(
            "010C" replies "NO DATA\r\r",
            "0105" replies elmText(frame("7E8", 0x41, 0x0D, 0x3C)), // answer to another PID
            "010D" replies elmText(frame("7E8", 0x41, 0x0D)), // data byte missing
            "010F" replies elmText(frame("7E8", 0x7F, 0x01, 0x12)), // negative response
        )
        for (pid in listOf(0x0C, 0x05, 0x0D, 0x0F)) assertNull("PID ${pid.toHex2()}", rig.client.readPid(pid))
    }

    @Test
    fun readPidNeverSendsAPidItCannotDecode() = runTest {
        val rig = rig()
        assertNull(rig.client.readPid(0x02))
        assertNull(rig.client.readPid(0x99))
        assertEquals(emptyList<String>(), rig.sentSince())
        expectThrows<IllegalArgumentException> { rig.client.readPid(0x100) }
        expectThrows<IllegalArgumentException> { rig.client.readPid(-1) }
    }

    @Test
    fun readPidReportsAdapterErrors() = runTest {
        val rig = rig("010C" replies "BUS ERROR\r\r")
        expectThrows<ObdProtocolException> { rig.client.readPid(0x0C) }
    }

    // ------------------------------------------------------------------ readiness

    @Test
    fun readinessDecodesTheDatasheetExample() = runTest {
        val rig = rig("0101" replies elmText(frame("7E8", 0x41, 0x01, 0x81, 0x07, 0x65, 0x04)))
        val status = rig.client.readiness()
        assertTrue(status.milOn)
        assertEquals(1, status.dtcCount)
        assertEquals(11, status.monitors.size)
        val evap = status.monitors.single { it.name == "Sistema evaporativo" }
        assertTrue(evap.supported)
        assertFalse(evap.complete)
    }

    @Test
    fun readinessFailsWithoutAnAnswer() = runTest {
        val rig = rig("0101" replies "NO DATA\r\r")
        expectThrows<ObdProtocolException> { rig.client.readiness() }
    }

    // ------------------------------------------------------------------ DTCs

    @Test
    fun everyKindOfDtcUsesItsOwnServiceAndResponseId() = runTest {
        val cases = listOf(
            Triple(DtcKind.STORED, "03", 0x43),
            Triple(DtcKind.PENDING, "07", 0x47),
            Triple(DtcKind.PERMANENT, "0A", 0x4A),
        )
        for ((kind, command, sid) in cases) {
            val rig = rig(command replies elmText(frame("7E8", sid, 0x01, 0x01, 0x33, 0x00, 0x00)))
            val dtcs = rig.client.readDtcs(kind)
            assertEquals(kind.toString(), listOf("P0133"), dtcs.map { it.code })
            assertEquals(listOf(command), rig.sentSince())
        }
    }

    @Test
    fun aResponseWithTheWrongServiceIsIgnored() = runTest {
        val rig = rig("07" replies elmText(frame("7E8", 0x43, 0x01, 0x01, 0x33, 0x00, 0x00)))
        assertEquals(emptyList<Dtc>(), rig.client.readDtcs(DtcKind.PENDING))
        assertNull(rig.client.readDtcReport(DtcKind.PENDING))
    }

    @Test
    fun noDtcsIsAnEmptyListNotAnError() = runTest {
        val rig = rig("03" replies elmText(frame("7E8", 0x43, 0x00)))
        assertEquals(emptyList<Dtc>(), rig.client.readDtcs(DtcKind.STORED))
        val report = rig.client.readDtcReport(DtcKind.STORED)!!
        assertEquals(emptyList<Dtc>(), report.dtcs)
        assertEquals(listOf(0x7E8), report.respondingEcuIds)
    }

    @Test
    fun noAnswerIsAnEmptyListAndANullReport() = runTest {
        val rig = rig("03" replies "NO DATA\r\r")
        assertEquals(emptyList<Dtc>(), rig.client.readDtcs(DtcKind.STORED))
        assertNull(rig.client.readDtcReport(DtcKind.STORED))
    }

    @Test
    fun dtcsFromSeveralEcusAreMergedWithoutDuplicates() = runTest {
        val rig = rig(
            "03" replies elmText(
                frame("7E8", 0x43, 0x01, 0x01, 0x33),
                frame("7E9", 0x43, 0x02, 0x01, 0x33, 0xC1, 0x00),
            ),
        )
        val report = rig.client.readDtcReport(DtcKind.STORED)!!
        assertEquals(listOf("P0133", "U0100"), report.dtcs.map { it.code })
        assertEquals(listOf(0x7E8, 0x7E9), report.respondingEcuIds)
    }

    @Test
    fun multiFrameDtcListIsReassembled() = runTest {
        val payload = listOf(0x43, 0x03, 0x03, 0x00, 0x03, 0x01, 0x03, 0x02)
        val rig = rig("03" replies elmText(*isoTpLines("7E8", payload).toTypedArray()))
        val dtcs = rig.client.readDtcs(DtcKind.STORED)
        assertEquals(listOf("P0300", "P0301", "P0302"), dtcs.map { it.code })
        assertTrue(dtcs.all { it.statusByte == null && it.isGeneric && it.category == DtcCategory.POWERTRAIN })
    }

    @Test
    fun dtcErrorsAreReportedAndTruncatedMultiFrameIsNotGuessed() = runTest {
        val busy = rig("03" replies "BUS BUSY\r\r")
        expectThrows<ObdProtocolException> { busy.client.readDtcs(DtcKind.STORED) }
        val truncated = rig("03" replies elmText("7E8 10 08 43 03 03 00 03 01"))
        expectThrows<ObdProtocolException> { truncated.client.readDtcs(DtcKind.STORED) }
    }

    // ------------------------------------------------------------------ VIN

    @Test
    fun anEmptyListIsNotTrustedWhenAnotherEcuAnswerIsMissing() = runTest {
        val clean = frame("7E8", 0x43, 0x00)
        val inconclusive = listOf(
            elmText(clean, "7E9 10 08 43 03 01 71 01 72"), // the consecutive frame never arrives
            elmText(clean, frame("7E9", 0x7F, 0x03, 0x22)), // conditionsNotCorrect
            elmText(clean, "BUFFER FULL"),
            elmText(frame("7E8", 0x43, 0x02)), // announces two codes, contains none
        )
        for (text in inconclusive) {
            val client = rig("03" replies text).client
            expectThrows<ObdProtocolException> { client.readDtcReport(DtcKind.STORED) }
        }
    }

    @Test
    fun anEmptyListIsTrustedWhenTheOtherEcuDoesNotOfferTheServiceOrAnswersLater() = runTest {
        val clean = frame("7E8", 0x43, 0x00)
        for (text in listOf(
            elmText(clean, frame("7E9", 0x7F, 0x03, 0x11)),
            elmText(frame("7E8", 0x7F, 0x03, 0x78), clean),
        )) {
            val report = rig("03" replies text).client.readDtcReport(DtcKind.STORED)
            assertEquals(emptyList<Dtc>(), checkNotNull(report).dtcs)
        }
    }

    @Test
    fun codesAreStillReportedWhenAnotherAnswerIsIncomplete() = runTest {
        val text = elmText(frame("7E8", 0x43, 0x01, 0x03, 0x00), "7E9 10 08 43 03 01 71 01 72")
        val report = rig("03" replies text).client.readDtcReport(DtcKind.STORED)
        assertEquals(listOf("P0300"), checkNotNull(report).dtcs.map { it.code })
    }

    @Test
    fun aFailedRestorationIsRetriedBeforeTheNextRequest() = runTest {
        val rig = rig("ATSH7DF".repliesInOrder(null, "OK\r\r"), "03" replies elmText(frame("7E8", 0x43, 0x00)))
        rig.client.readUdsDtcs(EcuAddress(0x7E0, 0x7E8))
        val before = rig.transport.sent.size
        assertNotNull(rig.client.readDtcReport(DtcKind.STORED))
        assertEquals(listOf("ATSH7DF", "ATCRA", "ATST00", "03"), rig.transport.sent.drop(before))
    }

    @Test
    fun nothingIsReadFromTheVehicleWhileTheAdapterStillListensToOneEcu() = runTest {
        val rig = rig("ATCRA" replies "STOPPED\r\r", "03" replies elmText(frame("7E8", 0x43, 0x00)))
        rig.client.readUdsDtcs(EcuAddress(0x7E0, 0x7E8))
        expectThrows<ObdProtocolException> { rig.client.readDtcReport(DtcKind.STORED) }
        assertFalse("03" in rig.sentSince())
    }

    @Test
    fun theNormalTimeoutIsTriedOnceMoreAfterAScanAndDoesNotBlock() = runTest {
        val rig = rig29("ATST00" replies "?\r\r", "03" replies elmText(frame("18DAF110", 0x43, 0x00)))
        rig.client.scanEcus(0x18DA10F1..0x18DA10F1)
        val before = rig.transport.sent.size
        repeat(2) { assertNotNull(rig.client.readDtcReport(DtcKind.STORED)) }
        assertEquals(listOf("ATSHDB33F1", "ATCRA", "ATST00", "03", "03"), rig.transport.sent.drop(before))
    }

    @Test
    fun anAdapterWithoutReceiveFiltersStillReadsTheVehicleAfterAScan() = runTest {
        val rig = rig29(
            "ATCRA18DAF1XX" replies "?\r\r",
            "ATCRA" replies "?\r\r",
            "03" replies elmText(frame("18DAF110", 0x43, 0x00)),
        )
        rig.client.scanEcus(0x18DA10F1..0x18DA10F1)
        assertNotNull(rig.client.readDtcReport(DtcKind.STORED))
    }

    private fun vinFrames(payload: List<Int>): String = elmText(*isoTpLines("7E8", payload).toTypedArray())

    @Test
    fun vinIsReassembledFromTheDatasheetFrames() = runTest {
        val raw = elmText("7E8 10 14 49 02 01 31 44 34", "7E8 21 47 50 30 30 52 35 35", "7E8 22 42 31 32 33 34 35 36")
        val rig = rig("0902" replies raw)
        assertEquals(vin, rig.client.readVin())
    }

    @Test
    fun vinSurvivesPaddingAndAMissingCountByte() = runTest {
        val padded = rig("0902" replies vinFrames(listOf(0x49, 0x02, 0x01, 0x00, 0x00) + ascii(vin)))
        assertEquals(vin, padded.client.readVin())
        val noCount = rig("0902" replies vinFrames(listOf(0x49, 0x02) + ascii(vin)))
        assertEquals(vin, noCount.client.readVin())
    }

    @Test
    fun vinIsNullWhenTheAnswerIsNotAVin() = runTest {
        val cases = listOf(
            "NO DATA\r\r",
            elmText("49 02 01 41 42 43"), // 3 characters
            vinFrames(listOf(0x49, 0x02, 0x01) + ascii(vin.lowercase())),
            vinFrames(listOf(0x49, 0x02, 0x01) + ascii("1D4GP00R55B12345-")),
            vinFrames(listOf(0x49, 0x02, 0x01) + ascii(vin.dropLast(1))),
            elmText(frame("7E8", 0x7F, 0x09, 0x12)),
        )
        for (raw in cases) assertNull(raw, rig("0902" replies raw).client.readVin())
    }

    // ------------------------------------------------------------------ UDS DTCs

    private val ecu1 = EcuAddress(0x7E0, 0x7E8)

    @Test
    fun udsPositiveResponseIsDecodedAndTheAdapterIsRestored() = runTest {
        val rig = rig("1902FF" replies elmText(frame("7E8", 0x59, 0x02, 0xFF, 0x03, 0x00, 0x00, 0x09)))
        val result = rig.client.readUdsDtcs(ecu1)
        assertEquals(UdsDtcResult.Ok(listOf(Dtc("P0300", DtcCategory.POWERTRAIN, true, 0x09, 0x00)), 0xFF), result)
        assertEquals(listOf("ATSH7E0", "ATCRA7E8", "1902FF", "ATSH7DF", "ATCRA"), rig.sentSince())
    }

    @Test
    fun udsWithNoCodesAndTwoCodes() = runTest {
        val none = rig("1902FF" replies elmText(frame("7E8", 0x59, 0x02, 0xFF)))
        assertEquals(UdsDtcResult.Ok(emptyList(), 0xFF), none.client.readUdsDtcs(ecu1))
        val two = rig("1902FF" replies elmText(*isoTpLines("7E8", listOf(0x59, 0x02, 0xFF, 0xC1, 0x00, 0x00, 0x08, 0x56, 0x78, 0x9A, 0x2F)).toTypedArray()))
        val ok = two.client.readUdsDtcs(ecu1) as UdsDtcResult.Ok
        assertEquals(listOf("U0100", "C1678"), ok.dtcs.map { it.code })
        assertEquals(listOf(0x08, 0x2F), ok.dtcs.map { it.statusByte })
        assertEquals(listOf(0x00, 0x9A), ok.dtcs.map { it.failureTypeByte })
        assertEquals(0xFF, ok.availabilityMask)
    }

    @Test
    fun udsNegativeResponsesCarryTheNrcName() = runTest {
        val cases = listOf(
            Triple(0x31, "requestOutOfRange", frame("7E8", 0x7F, 0x19, 0x31)),
            Triple(0x22, "conditionsNotCorrect", frame("7E8", 0x7F, 0x19, 0x22)),
            Triple(0x11, "serviceNotSupported", frame("7E8", 0x7F, 0x19, 0x11)),
            Triple(0x05, null, frame("7E8", 0x7F, 0x19, 0x05)),
        )
        for ((nrc, name, text) in cases) {
            val rig = rig("1902FF" replies elmText(text))
            assertEquals(UdsDtcResult.Negative(0x19, nrc, name), rig.client.readUdsDtcs(ecu1))
        }
    }

    @Test
    fun udsResponsePendingFollowedByTheFinalAnswerInTheSameBlock() = runTest {
        val pendingThenOk = elmText(
            frame("7E8", 0x7F, 0x19, 0x78),
            frame("7E8", 0x59, 0x02, 0xFF, 0x03, 0x00, 0x00, 0x09),
        )
        val ok = rig("1902FF" replies pendingThenOk).client.readUdsDtcs(ecu1)
        assertEquals(listOf("P0300"), (ok as UdsDtcResult.Ok).dtcs.map { it.code })

        val pendingThenNegative = elmText(frame("7E8", 0x7F, 0x19, 0x78), frame("7E8", 0x7F, 0x19, 0x22))
        val negative = rig("1902FF" replies pendingThenNegative).client.readUdsDtcs(ecu1)
        assertEquals(UdsDtcResult.Negative(0x19, 0x22, "conditionsNotCorrect"), negative)
    }

    @Test
    fun udsResponsePendingOnlyIsRetriedAndThenGivenUp() = runTest {
        val pending = elmText(frame("7E8", 0x7F, 0x19, 0x78))
        val final = elmText(frame("7E8", 0x59, 0x02, 0xFF, 0x03, 0x00, 0x00, 0x09))

        val retried = rig("1902FF".repliesInOrder(pending, final))
        val ok = retried.client.readUdsDtcs(ecu1) as UdsDtcResult.Ok
        assertEquals(listOf("P0300"), ok.dtcs.map { it.code })
        assertEquals(2, retried.sentSince().count { it == "1902FF" })

        val forever = rig("1902FF" replies pending)
        val result = forever.client.readUdsDtcs(ecu1)
        assertEquals(UdsDtcResult.Negative(0x19, 0x78, "requestCorrectlyReceived-ResponsePending"), result)
        assertEquals(3, forever.sentSince().count { it == "1902FF" })
    }

    /** Seen on a real 29-bit car with an ELM327 clone: `7F 19 78` and then a 227-byte list that stops half way. */
    @Test
    fun aUdsListCutShortIsAskedAgainOnlyForTheDtcsWithAFault() = runTest {
        val long = listOf(0x59, 0x02, 0xFF) + List(56) { listOf(0x40, it, 0x00, 0x50) }.flatten()
        val cut = elmText(frame("7E8", 0x7F, 0x19, 0x78), *isoTpLines("7E8", long).take(14).toTypedArray())
        val none = rig("1902FF" replies cut, "19020D" replies elmText(frame("7E8", 0x59, 0x02, 0xFF)))
        assertEquals(UdsDtcResult.Ok(emptyList(), 0xFF), none.client.readUdsDtcs(ecu1))
        assertEquals(listOf("ATSH7E0", "ATCRA7E8", "1902FF", "19020D", "ATSH7DF", "ATCRA"), none.sentSince())

        val pending = elmText(frame("7E8", 0x7F, 0x19, 0x78))
        val fault = elmText(frame("7E8", 0x59, 0x02, 0xFF, 0x40, 0x31, 0x62, 0x08))
        val one = rig("1902FF" replies cut, "19020D".repliesInOrder(pending, fault)).client.readUdsDtcs(ecu1)
        assertEquals(listOf("C0031"), (one as UdsDtcResult.Ok).dtcs.map { it.code })

        // If the short list does not arrive whole either, it stays unread: never "no faults".
        val stillCut = elmText(*isoTpLines("7E8", long).take(2).toTypedArray())
        val rig = rig("1902FF" replies cut, "19020D" replies stillCut)
        expectThrows<ObdProtocolException> { rig.client.readUdsDtcs(ecu1) }
        assertEquals(listOf("ATSH7DF", "ATCRA"), rig.sentSince().takeLast(2))
    }

    @Test
    fun udsNoAnswerAndAnswersFromOtherEcus() = runTest {
        assertEquals(UdsDtcResult.NoResponse, rig("1902FF" replies "NO DATA\r\r").client.readUdsDtcs(ecu1))
        val other = elmText(frame("7E9", 0x59, 0x02, 0xFF, 0x03, 0x00, 0x00, 0x09))
        assertEquals(UdsDtcResult.NoResponse, rig("1902FF" replies other).client.readUdsDtcs(ecu1))
    }

    @Test
    fun aTruncatedUdsRecordIsAnErrorAndTheAdapterIsStillRestored() = runTest {
        val rig = rig("1902FF" replies elmText(frame("7E8", 0x59, 0x02, 0xFF, 0x03, 0x00, 0x00)))
        expectThrows<ObdProtocolException> { rig.client.readUdsDtcs(ecu1) }
        assertEquals(listOf("ATSH7DF", "ATCRA"), rig.sentSince().takeLast(2))
    }

    @Test
    fun udsRestoresTheAdapterAlsoWhenTheAdapterTimesOut() = runTest {
        val rig = rig("1902FF" replies null)
        expectThrows<ObdTimeoutException> { rig.client.readUdsDtcs(ecu1) }
        assertEquals(listOf("ATSH7DF", "ATCRA"), rig.sentSince().takeLast(2))
    }

    // ------------------------------------------------------------------ ECU scan with a scripted adapter

    @Test
    fun scanReadsTesterPresentAndObdAnswers() = runTest {
        val positive = elmText(frame("7E8", 0x7E, 0x00))
        val bitmap = elmText(frame("7E8", 0x41, 0x00, 0xBE, 0x1F, 0xA8, 0x13))
        val name = UdsDefinitions.knownEcuName(0x7E0)

        val both = rig("3E00" replies positive, "0100" replies bitmap)
        assertEquals(
            listOf(EcuInfo(EcuAddress(0x7E0, 0x7E8), respondedToObd = true, respondedToUds = true, knownName = name)),
            both.client.scanEcus(0x7E0..0x7E0),
        )
        val udsOnly = rig("3E00" replies positive, "0100".repliesInOrder(connectReply, "NO DATA\r\r"))
        assertEquals(
            listOf(EcuInfo(EcuAddress(0x7E0, 0x7E8), respondedToObd = false, respondedToUds = true, knownName = name)),
            udsOnly.client.scanEcus(0x7E0..0x7E0),
        )
    }

    @Test
    fun scanDecidesWhetherANegativeTesterPresentCountsAsUds() = runTest {
        val notSupported = elmText(frame("7E8", 0x7F, 0x3E, 0x11))
        val subFunctionNotSupported = elmText(frame("7E8", 0x7F, 0x3E, 0x12))
        val bitmap = elmText(frame("7E8", 0x41, 0x00, 0x80, 0x00, 0x00, 0x00))

        val silent = rig("3E00" replies notSupported, "0100".repliesInOrder(connectReply, "NO DATA\r\r"))
        assertEquals(emptyList<EcuInfo>(), silent.client.scanEcus(0x7E0..0x7E0))

        val obdOnly = rig("3E00" replies notSupported, "0100".repliesInOrder(connectReply, bitmap)).client.scanEcus(0x7E0..0x7E0).single()
        assertTrue(obdOnly.respondedToObd)
        assertFalse(obdOnly.respondedToUds)

        val uds = rig("3E00" replies subFunctionNotSupported, "0100".repliesInOrder(connectReply, "NO DATA\r\r")).client.scanEcus(0x7E0..0x7E0).single()
        assertTrue(uds.respondedToUds)
        assertFalse(uds.respondedToObd)
    }

    @Test
    fun scanSetsExactFiltersForIsoIdsAndWildcardsForOthersAndSkipsTheFunctionalId() = runTest {
        val rig = rig()
        rig.client.scanEcus(0x7DE..0x7E0)
        assertEquals(
            listOf(
                "ATST19",
                "ATSH7DE", "ATCRA7XX", "3E00", "0100",
                "ATSH7E0", "ATCRA7E8", "3E00", "0100",
                "ATSH7DF", "ATCRA", "ATST00",
            ),
            rig.sentSince(),
        )
    }

    @Test
    fun scanReportsProgressForEveryCandidate() = runTest {
        val rig = rig("0100".repliesInOrder(connectReply, "NO DATA\r\r"))
        val progress = ArrayList<Pair<Int, Int>>()
        val found = rig.client.scanEcus(0x7E7 downTo 0x7E0) { done, total -> progress += done to total }
        assertEquals(emptyList<EcuInfo>(), found)
        assertEquals((1..8).map { it to 8 }, progress)
    }

    @Test
    fun scanResultIsSortedByRequestId() = runTest {
        // every probe is answered (the fake ignores ATSH/ATCRA), the range is walked downwards
        val rig = rig("3E00" replies elmText(frame("7E8", 0x7E, 0x00)))
        val found = rig.client.scanEcus(0x7E2 downTo 0x7E0)
        assertEquals(listOf(0x7E0, 0x7E1, 0x7E2), found.map { it.address.requestId })
    }

    @Test
    fun scanGivesUpAfterThreeTimeoutsInARowAndRestoresTheAdapter() = runTest {
        val rig = rig(
            "0100".repliesInOrder("$connectBitmap\r\r", null),
            "3E00" replies null,
        )
        expectThrows<ObdTimeoutException> { rig.client.scanEcus(0x7E0..0x7E7) }
        val sent = rig.sentSince()
        assertEquals(3, sent.count { it == "3E00" || it == "0100" })
        assertEquals(listOf("ATSH7DF", "ATCRA", "ATST00"), sent.takeLast(3))
    }

    @Test
    fun theWideScanRangeCoversTheIsoPhysicalIds() {
        assertEquals(0x700, ObdClient.WIDE_SCAN_RANGE.first)
        assertEquals(0x7EF, ObdClient.WIDE_SCAN_RANGE.last)
        assertTrue(0x7E0 in ObdClient.WIDE_SCAN_RANGE && 0x7E7 in ObdClient.WIDE_SCAN_RANGE)
    }

    // ------------------------------------------------------------------ services 03/07/0A to a single ECU

    @Test
    fun anObdListIsAskedOnlyToThatEcuAndTheAdapterIsRestored() = runTest {
        val rig = rig("03" replies elmText(frame("7E8", 0x43, 0x02, 0x03, 0x00, 0xC1, 0x00)))
        val result = rig.client.readObdDtcs(ecu1, DtcKind.STORED)
        val dtcs = listOf(Dtc("P0300", DtcCategory.POWERTRAIN, true), Dtc("U0100", DtcCategory.NETWORK, true))
        assertEquals(UdsDtcResult.Ok(dtcs, availabilityMask = null), result)
        assertEquals(listOf("ATSH7E0", "ATCRA7E8", "03", "ATSH7DF", "ATCRA"), rig.sentSince())
        for ((kind, sent) in listOf(DtcKind.PENDING to "07", DtcKind.PERMANENT to "0A")) {
            val other = rig(sent replies elmText(frame("7E8", sent.toInt(16) + 0x40, 0x00)))
            assertEquals(UdsDtcResult.Ok(emptyList(), null), other.client.readObdDtcs(ecu1, kind))
        }
    }

    @Test
    fun aLongObdListOfOneEcuIsReassembled() = runTest {
        val payload = listOf(0x43, 0x04, 0x03, 0x00, 0x03, 0x01, 0x03, 0x02, 0x03, 0x03)
        val whole = isoTpLines("7E8", payload)
        val ok = rig("03" replies elmText(*whole.toTypedArray())).client.readObdDtcs(ecu1, DtcKind.STORED) as UdsDtcResult.Ok
        assertEquals(listOf("P0300", "P0301", "P0302", "P0303"), ok.dtcs.map { it.code })
        val cut = rig("03" replies elmText(whole.first()))
        expectThrows<ObdProtocolException> { cut.client.readObdDtcs(ecu1, DtcKind.STORED) }
    }

    @Test
    fun anObdListThatDoesNotMatchItsCountIsNeverNoCodes() = runTest {
        val answers = listOf(
            frame("7E8", 0x43, 0x01), // announces one and brings none
            frame("7E8", 0x43, 0x01, 0x00, 0x00), // announces one and it is padding
            frame("7E8", 0x43, 0x02, 0x03, 0x00), // announces two and brings one
        )
        for (answer in answers) {
            val rig = rig("03" replies elmText(answer))
            expectThrows<ObdProtocolException> { rig.client.readObdDtcs(ecu1, DtcKind.STORED) }
            assertEquals(listOf("ATSH7DF", "ATCRA"), rig.sentSince().takeLast(2))
        }
    }

    @Test
    fun anEcuWithoutObdListsRefusesOrKeepsSilent() = runTest {
        val refused = rig("03" replies elmText(frame("7E8", 0x7F, 0x03, 0x11)))
        assertEquals(UdsDtcResult.Negative(0x03, 0x11, "serviceNotSupported"), refused.client.readObdDtcs(ecu1, DtcKind.STORED))
        assertEquals(UdsDtcResult.NoResponse, rig("03" replies "NO DATA\r\r").client.readObdDtcs(ecu1, DtcKind.STORED))
        // Neither another ECU's list nor the refusal of another service is an answer to this.
        for (other in listOf(frame("7E9", 0x43, 0x00), frame("7E8", 0x7F, 0x19, 0x11), frame("7E8", 0x47, 0x00))) {
            assertEquals(UdsDtcResult.NoResponse, rig("03" replies elmText(other)).client.readObdDtcs(ecu1, DtcKind.STORED))
        }
    }

    @Test
    fun anObdListThatIsPendingIsAskedAgainAndThenGivenUp() = runTest {
        val pending = elmText(frame("7E8", 0x7F, 0x07, 0x78))
        val retried = rig("07".repliesInOrder(pending, elmText(frame("7E8", 0x47, 0x00))))
        assertEquals(UdsDtcResult.Ok(emptyList(), null), retried.client.readObdDtcs(ecu1, DtcKind.PENDING))
        assertEquals(2, retried.sentSince().count { it == "07" })

        val forever = rig("07" replies pending)
        val given = UdsDtcResult.Negative(0x07, 0x78, "requestCorrectlyReceived-ResponsePending")
        assertEquals(given, forever.client.readObdDtcs(ecu1, DtcKind.PENDING))
        assertEquals(3, forever.sentSince().count { it == "07" })
    }

    @Test
    fun aFailedObdListOfOneEcuStillRestoresTheAdapter() = runTest {
        val silent = rig("03" replies null)
        expectThrows<ObdTimeoutException> { silent.client.readObdDtcs(ecu1, DtcKind.STORED) }
        assertEquals(listOf("ATSH7DF", "ATCRA"), silent.sentSince().takeLast(2))
        val rejected = rig("ATCRA7E8" replies "?\r\r")
        expectThrows<ObdProtocolException> { rejected.client.readObdDtcs(ecu1, DtcKind.STORED) }
        assertFalse(rejected.sentSince().contains("03"))
        assertEquals(listOf("ATSH7DF", "ATCRA"), rejected.sentSince().takeLast(2))
    }

    @Test
    fun aRejectedHeaderOrFilterAbortsTheElevenBitScanInsteadOfReportingNoEcu() = runTest {
        for (command in listOf("ATSH7E1", "ATCRA7E9")) {
            val rig = rig(command replies "?\r\r")
            val error = expectThrows<ObdProtocolException> { rig.client.scanEcus(0x7E0..0x7E2) }
            assertTrue(error.message!!, error.message!!.contains(command))
            assertFalse(rig.sentSince().contains("ATSH7E2"))
            assertEquals(listOf("ATSH7DF", "ATCRA", "ATST00"), rig.sentSince().takeLast(3))
        }
    }

    // ------------------------------------------------------------------ 29-bit CAN (protocols 7 and 9)

    private val engine29 = "18 DA F1 10"
    private val other29 = "18 DA F1 11"
    private val connectReply29 = elmText(frame(engine29, 0x41, 0x00, 0xBE, 0x1F, 0xA8, 0x13))
    private val ecu10 = EcuAddress(0x18DA10F1, 0x18DAF110)
    private val only10 = 0x18DA10F1..0x18DA10F1
    private val ecus10and11 = 0x18DA10F1..0x18DA11F1 step 0x100

    /** A rig on ELM protocol 7. A test that scripts `0100` itself must give [connectReply29] as its first answer. */
    private suspend fun rig29(vararg routes: Pair<String, List<String?>>): Rig = rig(
        "ATDPN" replies "A7\r\r",
        "ATDP" replies "AUTO, ISO 15765-4 CAN (29 bit ID, 500 kbaud)\r\r",
        "0100" replies connectReply29,
        *routes,
    )

    @Test
    fun udsOnTwentyNineBitUsesPhysicalAddressingAndRestoresTheFunctionalHeader() = runTest {
        val rig = rig29("1902FF" replies elmText(frame(engine29, 0x59, 0x02, 0xFF, 0x03, 0x00, 0x00, 0x09)))
        val result = rig.client.readUdsDtcs(ecu10)
        assertEquals(UdsDtcResult.Ok(listOf(Dtc("P0300", DtcCategory.POWERTRAIN, true, 0x09, 0x00)), 0xFF), result)
        assertEquals(listOf("ATSHDA10F1", "ATCRA18DAF110", "1902FF", "ATSHDB33F1", "ATCRA"), rig.sentSince())
    }

    @Test
    fun anObdListOnTwentyNineBitUsesPhysicalAddressingAndRefusesOtherAddresses() = runTest {
        val rig = rig29("03" replies elmText(frame(engine29, 0x43, 0x01, 0x03, 0x00)))
        val ok = rig.client.readObdDtcs(ecu10, DtcKind.STORED) as UdsDtcResult.Ok
        assertEquals(listOf("P0300"), ok.dtcs.map { it.code })
        assertEquals(listOf("ATSHDA10F1", "ATCRA18DAF110", "03", "ATSHDB33F1", "ATCRA"), rig.sentSince())
        val functional = EcuAddress(0x18DB33F1, 0x18DAF133)
        expectThrows<IllegalArgumentException> { rig.client.readObdDtcs(functional, DtcKind.STORED) }
    }

    @Test
    fun udsOnTwentyNineBitIgnoresTheAnswerOfAnotherEcu() = runTest {
        val rig = rig29("1902FF" replies elmText(frame(other29, 0x59, 0x02, 0xFF, 0x03, 0x00, 0x00, 0x09)))
        assertEquals(UdsDtcResult.NoResponse, rig.client.readUdsDtcs(ecu10))
    }

    @Test
    fun udsOnTwentyNineBitRestoresTheAdapterAfterATimeout() = runTest {
        val rig = rig29("1902FF" replies null)
        expectThrows<ObdTimeoutException> { rig.client.readUdsDtcs(ecu10) }
        assertEquals(listOf("ATSHDB33F1", "ATCRA"), rig.sentSince().takeLast(2))
    }

    @Test
    fun udsRefusesAnAddressThatDoesNotFitTheProtocolBeforeSendingAnything() = runTest {
        val extended = rig29()
        val invalid = listOf(
            EcuAddress(0x7E0, 0x7E8), // an 11-bit pair
            EcuAddress(0x18DA10F1, 0x18DAF111), // the response id of another ECU
            EcuAddress(0x18DAF1F1, 0x18DAF1F1), // the tester itself
            EcuAddress(0x18DB33F1, 0x18DAF133), // the functional id
            EcuAddress(0x18DA10F2, 0x18DAF110), // the source is not the tester
        )
        for (address in invalid) expectThrows<IllegalArgumentException> { extended.client.readUdsDtcs(address) }
        assertEquals(emptyList<String>(), extended.sentSince())

        val standard = rig()
        expectThrows<IllegalArgumentException> { standard.client.readUdsDtcs(ecu10) }
        assertEquals(emptyList<String>(), standard.sentSince())
    }

    @Test
    fun protocolsEightAndNineAddressLikeSixAndSeven() = runTest {
        val eight = rig("ATDPN" replies "A8\r\r")
        eight.client.readUdsDtcs(ecu1)
        assertEquals("ATSH7E0", eight.sentSince().first())
        val nine = rig29("ATDPN" replies "A9\r\r")
        nine.client.readUdsDtcs(ecu10)
        assertEquals("ATSHDA10F1", nine.sentSince().first())
    }

    @Test
    fun aRejectedHeaderOrFilterStopsTheUdsReadAndRestoresTheAdapter() = runTest {
        for (command in listOf("ATSHDA10F1", "ATCRA18DAF110")) {
            val rig = rig29(command replies "?\r\r")
            val error = expectThrows<ObdProtocolException> { rig.client.readUdsDtcs(ecu10) }
            assertTrue(error.message!!, error.message!!.contains(command))
            assertFalse(rig.sentSince().contains("1902FF"))
            assertEquals(listOf("ATSHDB33F1", "ATCRA"), rig.sentSince().takeLast(2))
        }
    }

    @Test
    fun scanOnTwentyNineBitSendsOneFunctional0100AndThenOnlyTesterPresentPerCandidate() = runTest {
        val rig = rig29("3E00".repliesInOrder("NO DATA\r\r", elmText(frame(other29, 0x7E, 0x00))))
        val found = rig.client.scanEcus(ecus10and11)
        assertEquals(
            listOf(
                "0100", "ATST19", "ATCRA18DAF1XX",
                "ATSHDA10F1", "3E00",
                "ATSHDA11F1", "3E00",
                "ATSHDB33F1", "ATCRA", "ATST00",
            ),
            rig.sentSince(),
        )
        assertEquals(
            listOf(
                EcuInfo(ecu10, respondedToObd = true, respondedToUds = false, knownName = null),
                EcuInfo(EcuAddress(0x18DA11F1, 0x18DAF111), respondedToObd = false, respondedToUds = true, knownName = null),
            ),
            found,
        )
    }

    @Test
    fun scanOnTwentyNineBitNeverAttributesALateAnswerToTheNextEcu() = runTest {
        val lateFrom10 = frame(engine29, 0x7E, 0x00)
        val alone = rig29(
            "0100".repliesInOrder(connectReply29, "NO DATA\r\r"),
            "3E00".repliesInOrder("NO DATA\r\r", elmText(lateFrom10)),
        )
        assertEquals(emptyList<EcuInfo>(), alone.client.scanEcus(ecus10and11))

        val followed = rig29(
            "0100".repliesInOrder(connectReply29, "NO DATA\r\r"),
            "3E00".repliesInOrder("NO DATA\r\r", elmText(lateFrom10, frame(other29, 0x7E, 0x00))),
        )
        assertEquals(listOf(0x18DA11F1), followed.client.scanEcus(ecus10and11).map { it.address.requestId })
    }

    @Test
    fun scanOnTwentyNineBitSkipsTheTesterAddressAndIdsThatAreNotPhysicalRequestIds() = runTest {
        val rig = rig29("0100".repliesInOrder(connectReply29, "NO DATA\r\r"))
        val progress = ArrayList<Pair<Int, Int>>()
        rig.client.scanEcus(0x18DAF0F1..0x18DAF2F1 step 0x100) { done, total -> progress += done to total }
        assertEquals((1..3).map { it to 3 }, progress)
        assertEquals(
            listOf("0100", "ATST19", "ATCRA18DAF1XX", "ATSHDAF0F1", "3E00", "ATSHDAF2F1", "3E00", "ATSHDB33F1", "ATCRA", "ATST00"),
            rig.sentSince(),
        )

        val elevenBitIds = rig29()
        assertEquals(emptyList<EcuInfo>(), elevenBitIds.client.scanEcus(0x7E0..0x7E1))
        assertEquals(listOf("0100", "ATST19", "ATCRA18DAF1XX", "ATSHDB33F1", "ATCRA", "ATST00"), elevenBitIds.sentSince())
    }

    @Test
    fun scanOnTwentyNineBitReportsAFunctionalResponderThatDoesNotAnswerTesterPresent() = runTest {
        for (testerPresent in listOf("NO DATA\r\r", elmText(frame(engine29, 0x7F, 0x3E, 0x11)), null)) {
            val rig = rig29("3E00" replies testerPresent)
            assertEquals(
                listOf(EcuInfo(ecu10, respondedToObd = true, respondedToUds = false, knownName = null)),
                rig.client.scanEcus(only10),
            )
        }
    }

    @Test
    fun scanOnTwentyNineBitCountsANegativeTesterPresentOtherThanNotSupported() = runTest {
        val rig = rig29("3E00" replies elmText(frame(engine29, 0x7F, 0x3E, 0x12)))
        assertTrue(rig.client.scanEcus(only10).single().respondedToUds)
    }

    @Test
    fun scanOnTwentyNineBitDoesNotReportAFunctionalResponderThatIsNotACandidate() = runTest {
        val rig = rig29()
        assertEquals(emptyList<EcuInfo>(), rig.client.scanEcus(0x18DA11F1..0x18DA11F1))
    }

    @Test
    fun scanOnTwentyNineBitGoesOnWhenTheFunctionalRequestFails() = runTest {
        for (failure in listOf("NO DATA\r\r", "CAN ERROR\r\r", null)) {
            val rig = rig29(
                "0100".repliesInOrder(connectReply29, failure),
                "3E00" replies elmText(frame(engine29, 0x7E, 0x00)),
            )
            assertEquals(
                listOf(EcuInfo(ecu10, respondedToObd = false, respondedToUds = true, knownName = null)),
                rig.client.scanEcus(only10),
            )
        }
    }

    @Test
    fun aTimeoutOfTheFunctionalRequestDoesNotCountTowardsTheThreeThatAbortTheScan() = runTest {
        val rig = rig29(
            "0100".repliesInOrder(connectReply29, null),
            "3E00".repliesInOrder(null, null, elmText(frame("18 DA F1 12", 0x7E, 0x00))),
        )
        val found = rig.client.scanEcus(0x18DA10F1..0x18DA12F1 step 0x100)
        assertEquals(listOf(0x18DA12F1), found.map { it.address.requestId })
    }

    @Test
    fun scanOnTwentyNineBitFallsBackToTheDefaultFilterWhenTheWildcardIsRejected() = runTest {
        val rig = rig29("ATCRA18DAF1XX" replies "?\r\r", "3E00" replies elmText(frame(engine29, 0x7E, 0x00)))
        assertTrue(rig.client.scanEcus(only10).single().respondedToUds)
        assertEquals(
            listOf("0100", "ATST19", "ATCRA18DAF1XX", "ATCRA", "ATSHDA10F1", "3E00", "ATSHDB33F1", "ATCRA", "ATST00"),
            rig.sentSince(),
        )
    }

    @Test
    fun aRejectedHeaderAbortsTheTwentyNineBitScanAndRestoresTheAdapter() = runTest {
        val rig = rig29("ATSHDA11F1" replies "?\r\r")
        val error = expectThrows<ObdProtocolException> { rig.client.scanEcus(ecus10and11) }
        assertTrue(error.message!!, error.message!!.contains("ATSHDA11F1"))
        assertEquals(listOf("ATSHDA11F1", "ATSHDB33F1", "ATCRA", "ATST00"), rig.sentSince().takeLast(4))
    }

    @Test
    fun scanOnTwentyNineBitGivesUpAfterThreeTimeoutsInARowAndRestoresTheAdapter() = runTest {
        val rig = rig29("3E00" replies null)
        expectThrows<ObdTimeoutException> { rig.client.scanEcus() }
        assertEquals(3, rig.sentSince().count { it == "3E00" })
        assertEquals(listOf("ATSHDB33F1", "ATCRA", "ATST00"), rig.sentSince().takeLast(3))
    }

    // ------------------------------------------------------------------ several ECUs, one value

    @Test
    fun readPidTakesTheLowestCanIdThatCanBeDecodedWhenSeveralEcusAnswer() = runTest {
        val rig = rig("010D" replies elmText(frame("7E9", 0x41, 0x0D, 0x10), frame("7E8", 0x41, 0x0D, 0x3C)))
        assertEquals(60.0, rig.client.readPid(0x0D)!!.value, 1e-9)
        val truncated = rig("010D" replies elmText(frame("7E9", 0x41, 0x0D, 0x10), frame("7E8", 0x41, 0x0D)))
        assertEquals(16.0, truncated.client.readPid(0x0D)!!.value, 1e-9)
        val extended = rig29("010D" replies elmText(frame("18 DA F1 1E", 0x41, 0x0D, 0x10), frame(engine29, 0x41, 0x0D, 0x3C)))
        assertEquals(60.0, extended.client.readPid(0x0D)!!.value, 1e-9)
    }

    @Test
    fun readinessCombinesEveryEcuThatAnswers() = runTest {
        // 7E9 arrives first: MIL on, 2 codes, compression ignition (B3), components incomplete (B6).
        // 7E8: MIL off, 1 code, spark ignition, the datasheet's monitor bytes.
        val rig = rig(
            "0101" replies elmText(
                frame("7E9", 0x41, 0x01, 0x82, 0x4C, 0x00, 0x00),
                frame("7E8", 0x41, 0x01, 0x01, 0x07, 0x65, 0x04),
            ),
        )
        val status = rig.client.readiness()
        assertTrue(status.milOn)
        assertEquals(3, status.dtcCount)
        assertFalse(status.compressionIgnition) // that of 7E8, the lowest id
        assertEquals("Fallos de encendido (misfire)", status.monitors.first().name)
        assertEquals(16, status.monitors.size) // 3 common + 8 spark + 5 compression ("EGR y/o VVT" is in both)
        val components = status.monitors.single { it.name == "Componentes" }
        assertTrue(components.supported)
        assertFalse(components.complete)
    }

    // ------------------------------------------------------------------ robustness

    @Test
    fun aLateAnswerAfterATimeoutDoesNotPoisonTheNextRequest() = runTest {
        val rig = rig(
            "0105" replies null,
            "010C" replies elmText(frame("7E8", 0x41, 0x0C, 0x1A, 0xF8)),
        )
        expectThrows<ObdTimeoutException> { rig.client.readPid(0x05) }
        rig.transport.deliverLate(elmText(frame("7E8", 0x41, 0x05, 0x7B)))
        val rpm = rig.client.readPid(0x0C)
        assertNotNull(rpm)
        assertEquals(1726.0, rpm!!.value, 1e-9)
    }

    /** Lets other coroutines run between send and read, to prove that requests never overlap. */
    private class SlowTransport(private val inner: ScriptedTransport) : ObdTransport {
        var inFlight = 0
        var maxInFlight = 0

        override suspend fun open() = inner.open()

        override suspend fun send(command: String) {
            inFlight++
            maxInFlight = maxOf(maxInFlight, inFlight)
            inner.send(command)
        }

        override suspend fun readResponse(timeoutMs: Long): String {
            delay(10)
            val text = inner.readResponse(timeoutMs)
            inFlight--
            return text
        }

        override suspend fun close() = inner.close()
    }

    @Test
    fun concurrentCallsAreSerialised() = runTest {
        val slow = SlowTransport(
            ScriptedTransport(
                "010C" replies elmText(frame("7E8", 0x41, 0x0C, 0x1A, 0xF8)),
                "0105" replies elmText(frame("7E8", 0x41, 0x05, 0x7B)),
                "03" replies elmText(frame("7E8", 0x43, 0x00)),
            ),
        )
        val client = ObdClient(slow)
        client.connect()
        val results = listOf(
            async { client.readPid(0x0C)?.value },
            async { client.readPid(0x05)?.value },
            async { client.readDtcs(DtcKind.STORED).size.toDouble() },
            async { client.readPid(0x0C)?.value },
        ).awaitAll()
        assertEquals(listOf(1726.0, 83.0, 0.0, 1726.0), results)
        assertEquals(1, slow.maxInFlight)
    }

    @Test
    fun everyVehicleRequestTheClientSendsIsOnTheReadOnlyAllowList() = runTest {
        val rig = rig()
        rig.client.supportedPids()
        for (pid in PidTable.knownPids) rig.client.readPid(pid)
        expectThrows<ObdProtocolException> { rig.client.readiness() }
        for (kind in DtcKind.entries) rig.client.readDtcs(kind)
        rig.client.readVin()
        rig.client.readUdsDtcs(ecu1)
        rig.client.scanEcus(0x7DE..0x7E2)
        val requests = rig.transport.sent.mapNotNull { requestBytes(it) }
        assertTrue(requests.isNotEmpty())
        for (request in requests) assertTrue(request.toString(), ReadOnlyGuard.isAllowed(request))
    }
}
