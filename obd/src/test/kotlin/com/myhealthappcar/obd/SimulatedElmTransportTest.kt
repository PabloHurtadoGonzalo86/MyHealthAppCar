package com.myhealthappcar.obd

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The simulator is checked at TEXT level: what an ELM327 would print for each command. Expected bitmaps and frames are
 * assembled by hand in the comments. Every frame is 8 data bytes: PCI byte, payload, then 00 padding.
 */
class SimulatedElmTransportTest {

    private suspend fun open(scenario: SimulatedScenario = SimulatedScenario.HEALTHY): SimulatedElmTransport =
        SimulatedElmTransport(scenario).also { it.open() }

    private suspend fun SimulatedElmTransport.ask(command: String): String {
        send(command)
        return readResponse(1_000)
    }

    /** Echo off, linefeeds off, headers on, spaces on, and the protocol search already done. */
    private suspend fun configured(scenario: SimulatedScenario = SimulatedScenario.HEALTHY): SimulatedElmTransport {
        val transport = open(scenario)
        for (command in listOf("ATZ", "ATE0", "ATL0", "ATH1", "ATSP0")) transport.ask(command)
        transport.ask("0100")
        return transport
    }

    @Test
    fun theTransportMustBeOpenToTalk() = runTest {
        val transport = SimulatedElmTransport()
        expectThrows<ObdProtocolException> { transport.send("ATZ") }
        expectThrows<ObdProtocolException> { transport.readResponse(10) }
        transport.open()
        expectThrows<ObdTimeoutException> { transport.readResponse(10) }
        transport.send("ATI")
        transport.readResponse(10)
        expectThrows<ObdTimeoutException> { transport.readResponse(10) }
        transport.close()
        expectThrows<ObdProtocolException> { transport.send("ATI") }
    }

    @Test
    fun itAdvertisesItselfAsASimulator() = runTest {
        assertTrue(SimulatedElmTransport.BANNER.contains("(SIMULADOR)"))
        assertEquals("ELM327 v2.2 (SIMULADOR)", SimulatedElmTransport.BANNER)
        assertEquals("SIMULATED0000000X", SimulatedElmTransport.SIMULATED_VIN)
        assertEquals(17, SimulatedElmTransport.SIMULATED_VIN.length)
        assertEquals("ATZ\r\nELM327 v2.2 (SIMULADOR)\r\n\r\n", open().ask("ATZ"))
    }

    @Test
    fun echoAndLinefeedsFollowTheAtCommands() = runTest {
        val transport = open()
        // the command that turns echo off is itself still echoed; the one that turns linefeeds off already ends with CR only
        assertEquals("ATE0\r\nOK\r\n\r\n", transport.ask("ATE0"))
        assertEquals("OK\r\r", transport.ask("ATL0"))
        assertEquals("OK\r\r", transport.ask("ATS1"))
        assertEquals("?\r\r", transport.ask("ATXYZ"))
        assertEquals("A6\r\r", transport.ask("ATDPN"))
        assertEquals("AUTO, ISO 15765-4 CAN (11 bit ID, 500 kbaud)\r\r", transport.ask("ATDP"))
    }

    @Test
    fun theFirstObdCommandPrintsSearchingAndTheBitmapsAreHandComputed() = runTest {
        val transport = open()
        for (command in listOf("ATE0", "ATL0", "ATH1", "ATSP0")) transport.ask(command)
        // engine ECU: PIDs {01,04,05,0B,0C,0D,0F,10,11,1F,20}
        //   byte A: 01 -> 0x80, 04 -> 0x10, 05 -> 0x08                           = 0x98
        //   byte B: 0B -> 0x20, 0C -> 0x10, 0D -> 0x08, 0F -> 0x02, 10 -> 0x01   = 0x3B
        //   byte C: 11 -> 0x80                                                    = 0x80
        //   byte D: 1F -> 0x02, 20 -> 0x01                                        = 0x03
        // second ECU: only PID 20 -> 00 00 00 01
        val answer = "7E8 06 41 00 98 3B 80 03 00\r7E9 06 41 00 00 00 00 01 00\r\r"
        assertEquals("SEARCHING...\r$answer", transport.ask("0100"))
        assertEquals(answer, transport.ask("0100"))
        assertEquals("NO DATA\r\r", transport.ask("0106"))
    }

    @Test
    fun spacesOffAndHeadersOffChangeThePresentation() = runTest {
        val transport = configured()
        assertEquals("OK\r\r", transport.ask("ATS0"))
        assertEquals(
            "7E8 06 41 00 98 3B 80 03 00\r7E9 06 41 00 00 00 00 01 00\r\r".replace(" ", ""),
            transport.ask("0100"),
        )
        assertEquals("OK\r\r", transport.ask("ATS1"))
        assertEquals("OK\r\r", transport.ask("ATH0"))
        // headers off: bare payload; rpm at the first live request: 1000 rpm = 4000 = 0x0FA0
        assertEquals("41 0C 0F A0\r\r", transport.ask("010C"))
    }

    @Test
    fun withHeadersOffAMultiFrameReplyUsesTheLengthAndColonFormat() = runTest {
        val transport = configured()
        transport.ask("ATH0")
        // 17 characters + 49 02 01 = 20 bytes = 0x014; S I M | U L A T E D 0 | 0 0 0 0 0 0 X
        assertEquals(
            "014\r0: 49 02 01 53 49 4D\r1: 55 4C 41 54 45 44 30\r2: 30 30 30 30 30 30 58\r\r",
            transport.ask("0902"),
        )
        transport.ask("ATS0")
        assertEquals("014\r0:49020153494D\r1:554C4154454430\r2:30303030303058\r\r", transport.ask("0902"))
    }

    @Test
    fun withHeadersOnTheVinIsThreeRawFrames() = runTest {
        val transport = configured()
        assertEquals(
            "7E8 10 14 49 02 01 53 49 4D\r7E8 21 55 4C 41 54 45 44 30\r7E8 22 30 30 30 30 30 30 58\r\r",
            transport.ask("0902"),
        )
    }

    @Test
    fun theSimulatorsOwnOutputIsReadBackByTheRealParser() = runTest {
        val expected = listOf(0x49, 0x02, 0x01) + ascii(SimulatedElmTransport.SIMULATED_VIN)

        val withHeaders = configured()
        val h1 = ElmResponseParser(headersOn = true).parse(withHeaders.ask("0902"), "0902")
        assertEquals(listOf(CanMessage(0x7E8, expected)), h1.messages)

        val withoutHeaders = configured()
        withoutHeaders.ask("ATH0")
        val h0 = ElmResponseParser(headersOn = false).parse(withoutHeaders.ask("0902"), "0902")
        assertEquals(listOf(CanMessage(null, expected)), h0.messages)

        val compact = configured()
        compact.ask("ATS0")
        val s0 = ElmResponseParser(headersOn = true, idBits = 11).parse(compact.ask("0902"), "0902")
        assertEquals(listOf(CanMessage(0x7E8, expected)), s0.messages)

        val compactColon = configured()
        compactColon.ask("ATH0")
        compactColon.ask("ATS0")
        val s0h0 = ElmResponseParser(headersOn = false).parse(compactColon.ask("0902"), "0902")
        assertEquals(listOf(CanMessage(null, expected)), s0h0.messages)
    }

    @Test
    fun liveValuesFollowTheRequestCounterNotTheClock() = runTest {
        val first = configured()
        // t = 0: 1000 rpm = 4000 quarter-rpm = 0x0FA0
        assertEquals("7E8 04 41 0C 0F A0 00 00 00\r\r", first.ask("010C"))
        // t = 1: 1000 + 600 sin(0.3) = 1177.31 rpm = 4709.2 quarter-rpm -> 4709 = 0x1265
        assertEquals("7E8 04 41 0C 12 65 00 00 00\r\r", first.ask("010C"))
        // a second simulator starts again from t = 0
        assertEquals("7E8 04 41 0C 0F A0 00 00 00\r\r", configured().ask("010C"))
        // bitmap requests do not advance the counter
        val third = configured()
        third.ask("0120")
        assertEquals("7E8 04 41 0C 0F A0 00 00 00\r\r", third.ask("010C"))
    }

    @Test
    fun healthyCarHasNoCodes() = runTest {
        val transport = configured()
        for ((command, sid) in listOf("03" to "43", "07" to "47", "0A" to "4A")) {
            assertEquals(
                "7E8 02 $sid 00 00 00 00 00 00\r7E9 02 $sid 00 00 00 00 00 00\r\r",
                transport.ask(command),
            )
        }
        assertEquals("7E8 06 41 01 00 07 65 00 00\r\r", transport.ask("0101"))
    }

    @Test
    fun sampleFaultsAreMultiFrameOnTheEngineEcu() = runTest {
        val transport = configured(SimulatedScenario.WITH_SAMPLE_FAULTS)
        // P0300 P0301 P0302 = 03 00, 03 01, 03 02: payload 43 03 03 00 03 01 03 02 = 8 bytes; second ECU: U0100 = C1 00
        assertEquals(
            "7E8 10 08 43 03 03 00 03 01\r7E8 21 03 02 00 00 00 00 00\r7E9 04 43 01 C1 00 00 00 00\r\r",
            transport.ask("03"),
        )
        // pending P0303
        assertEquals("7E8 04 47 01 03 03 00 00 00\r7E9 02 47 00 00 00 00 00 00\r\r", transport.ask("07"))
        // PID 01: MIL on + 3 codes = 0x83
        assertEquals("7E8 06 41 01 83 07 65 04 00\r\r", transport.ask("0101"))
    }

    @Test
    fun theHeaderAndTheReceiveFilterSelectWhoAnswers() = runTest {
        val transport = configured()
        val second = "7E9 06 41 00 00 00 00 01 00\r\r"
        assertEquals("OK\r\r", transport.ask("ATSH7E1"))
        assertEquals(second, transport.ask("0100"))
        assertEquals("OK\r\r", transport.ask("ATCRA7E8"))
        assertEquals("NO DATA\r\r", transport.ask("0100")) // the 7E9 answer is filtered out
        assertEquals("OK\r\r", transport.ask("ATCRA"))
        assertEquals(second, transport.ask("0100"))
        assertEquals("OK\r\r", transport.ask("ATSH7DF"))
        assertEquals("OK\r\r", transport.ask("ATCRA7E9"))
        assertEquals(second, transport.ask("0100"))
        assertEquals("OK\r\r", transport.ask("ATCRA7EX"))
        assertEquals("?\r\r", transport.ask("ATSH12"))
        assertEquals("?\r\r", transport.ask("ATCRA12G"))
    }

    @Test
    fun theMadeUpUdsOnlyEcusDoNotAnswerObd() = runTest {
        val transport = configured()
        transport.ask("ATCRA7XX") // let their answers through the receive filter, so that only the ECU can stay silent
        for (id in listOf("7A0", "7B0")) {
            transport.ask("ATSH$id")
            assertEquals("NO DATA\r\r", transport.ask("0100"))
            assertEquals("NO DATA\r\r", transport.ask("0902"))
        }
        transport.ask("ATSH7A0")
        assertEquals("7A8 02 7E 00 00 00 00 00 00\r\r", transport.ask("3E00"))
    }

    @Test
    fun udsReadDtcInformationIncludingPendingAndNegativeAnswers() = runTest {
        val transport = configured(SimulatedScenario.WITH_SAMPLE_FAULTS)
        transport.ask("ATCRA7XX")
        transport.ask("ATSH7A0")
        // 7F 19 78 first, then the real answer 59 02 FF 92 34 00 09 (B1234: 0x92 = 1001 0010 -> B, second digit 1, "2", 0x34)
        assertEquals("7A8 03 7F 19 78 00 00 00 00\r7A8 07 59 02 FF 92 34 00 09\r\r", transport.ask("1902FF"))
        transport.ask("ATSH7B0")
        assertEquals("7B8 03 7F 19 22 00 00 00 00\r\r", transport.ask("1902FF"))
        // a functional request never reaches UDS
        transport.ask("ATSH7DF")
        assertEquals("NO DATA\r\r", transport.ask("1902FF"))
    }

    @Test
    fun differentScenariosDifferInTheirCodes() = runTest {
        val healthy = configured(SimulatedScenario.HEALTHY)
        val faulty = configured(SimulatedScenario.WITH_SAMPLE_FAULTS)
        assertNotEquals(healthy.ask("03"), faulty.ask("03"))
    }

    @Test
    fun theElevenBitModeRejectsTwentyNineBitHeadersAndFilters() = runTest {
        val transport = configured()
        for (command in listOf("ATSHDA10F1", "ATSH18DB33F1", "ATCRA18DAF110")) {
            assertEquals(command, "?\r\r", transport.ask(command))
        }
    }

    // ------------------------------------------------------------------ 29-bit CAN

    /** Like [configured], on a simulated 29-bit (protocol 7) vehicle. */
    private suspend fun configured29(scenario: SimulatedScenario = SimulatedScenario.HEALTHY): SimulatedElmTransport {
        val transport = SimulatedElmTransport(scenario, SimulatedAddressing.TWENTY_NINE_BIT)
        transport.open()
        for (command in listOf("ATZ", "ATE0", "ATL0", "ATH1", "ATSP0")) transport.ask(command)
        transport.ask("0100")
        return transport
    }

    /** The answers to `0100`: engine (address 10) and second ECU (address 1E), bitmaps as hand computed above. */
    private val bitmaps29 = "18 DA F1 10 06 41 00 98 3B 80 03 00\r18 DA F1 1E 06 41 00 00 00 00 01 00\r\r"
    private val second29 = "18 DA F1 1E 06 41 00 00 00 00 01 00\r\r"

    @Test
    fun twentyNineBitReportsProtocol7AndPrintsTheIdAsFourBytes() = runTest {
        val transport = configured29()
        assertEquals("A7\r\r", transport.ask("ATDPN"))
        assertEquals("AUTO, ISO 15765-4 CAN (29 bit ID, 500 kbaud)\r\r", transport.ask("ATDP"))
        assertEquals(bitmaps29, transport.ask("0100"))
        assertEquals("OK\r\r", transport.ask("ATS0"))
        assertEquals("18DAF110064100983B800300\r18DAF11E0641000000000100\r\r", transport.ask("0100"))
    }

    @Test
    fun theRealParserReadsTheTwentyNineBitTextWithAndWithoutSpaces() = runTest {
        val expected = listOf(CanMessage(0x18DAF110, listOf(0x49, 0x02, 0x01) + ascii(SimulatedElmTransport.SIMULATED_VIN)))
        val spaced = configured29()
        val text = spaced.ask("0902")
        assertEquals(
            "18 DA F1 10 10 14 49 02 01 53 49 4D\r18 DA F1 10 21 55 4C 41 54 45 44 30\r" +
                "18 DA F1 10 22 30 30 30 30 30 30 58\r\r",
            text,
        )
        assertEquals(expected, ElmResponseParser(headersOn = true, idBits = 29).parse(text, "0902").messages)
        assertEquals(expected, ElmResponseParser(headersOn = true, idBits = null).parse(text, "0902").messages)
        spaced.ask("ATS0")
        assertEquals(expected, ElmResponseParser(headersOn = true, idBits = 29).parse(spaced.ask("0902"), "0902").messages)
    }

    @Test
    fun inTwentyNineBitAThreeDigitHeaderIsStoredAs000xyzAndBreaksTheSession() = runTest {
        val transport = configured29()
        for (command in listOf("ATSH7DF", "ATSH7E0")) {
            assertEquals("OK\r\r", transport.ask(command))
            assertEquals(command, "NO DATA\r\r", transport.ask("0100"))
        }
        assertEquals("OK\r\r", transport.ask("ATSHDB33F1"))
        assertEquals(bitmaps29, transport.ask("0100"))
        // the priority byte is separate: the 8-digit form sets it, the 6-digit form leaves it alone
        assertEquals("OK\r\r", transport.ask("ATSH17DB33F1"))
        assertEquals("OK\r\r", transport.ask("ATSHDB33F1"))
        assertEquals("NO DATA\r\r", transport.ask("0100"))
        assertEquals("OK\r\r", transport.ask("ATSH18DB33F1"))
        assertEquals(bitmaps29, transport.ask("0100"))
    }

    @Test
    fun resettingRestoresTheTwentyNineBitDefaults() = runTest {
        val transport = configured29()
        transport.ask("ATSH17DB33F1")
        transport.ask("ATCRA18DAF11E")
        for (command in listOf("ATZ", "ATE0", "ATL0", "ATH1")) transport.ask(command)
        assertEquals("SEARCHING...\r$bitmaps29", transport.ask("0100"))
    }

    @Test
    fun theTwentyNineBitHeaderAndReceiveFilterSelectWhoAnswers() = runTest {
        val transport = configured29()
        assertEquals("OK\r\r", transport.ask("ATSHDA1EF1"))
        assertEquals(second29, transport.ask("0100"))
        assertEquals("OK\r\r", transport.ask("ATCRA18DAF110"))
        assertEquals("NO DATA\r\r", transport.ask("0100"))
        assertEquals("OK\r\r", transport.ask("ATCRA"))
        assertEquals(second29, transport.ask("0100"))
        assertEquals("OK\r\r", transport.ask("ATSHDB33F1"))
        assertEquals("OK\r\r", transport.ask("ATCRA18DAF11E"))
        assertEquals(second29, transport.ask("0100"))
        assertEquals("OK\r\r", transport.ask("ATCRA18DAF1XX"))
        assertEquals(bitmaps29, transport.ask("0100"))
        for (command in listOf("ATSH12", "ATSHDA1E", "ATCRA7E8", "ATCRA18DAF1", "ATCRA18DAF1XG")) {
            assertEquals(command, "?\r\r", transport.ask(command))
        }
    }

    @Test
    fun theTwentyNineBitUdsOnlyEcusAnswerTesterPresentButNotObd() = runTest {
        val transport = configured29()
        for ((address, name) in listOf(SimulatedElmTransport.UDS_ONLY_PENDING_ECU_ADDRESS_29_BIT to "28", SimulatedElmTransport.UDS_ONLY_NEGATIVE_ECU_ADDRESS_29_BIT to "53")) {
            assertEquals(name, address.toHex2())
            transport.ask("ATSHDA${name}F1")
            assertEquals("NO DATA\r\r", transport.ask("0100"))
            assertEquals("18 DA F1 $name 02 7E 00 00 00 00 00 00\r\r", transport.ask("3E00"))
        }
        assertEquals(0x10, SimulatedElmTransport.ENGINE_ECU_ADDRESS_29_BIT)
        assertEquals(0x1E, SimulatedElmTransport.SECOND_ECU_ADDRESS_29_BIT)
    }
}
