package com.myhealthappcar.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Frames in these tests are the examples printed in the ELM327 datasheet (https://www.elmelectronics.com/wp-content/uploads/2017/01/ELM327DS.pdf)
 * or hand-built variations of them, as the comments say.
 */
class ElmResponseParserTest {

    private val vinText = "1D4GP00R55B123456"
    private val vinPayload = listOf(0x49, 0x02, 0x01) + ascii(vinText)

    private fun parse(raw: String, command: String? = null, headersOn: Boolean = true, idBits: Int? = null) =
        ElmResponseParser(headersOn, idBits).parse(raw, command)

    // ------------------------------------------------------------------ single frames

    @Test
    fun singleFrameWithHeaderAndPadding() {
        // datasheet: AT SH 7E0 then 01 00 prints 7E8 06 41 00 BE 3F B8 13 00
        val reply = parse("7E8 06 41 00 BE 3F B8 13 00\r\r", "0100")
        assertEquals(listOf(CanMessage(0x7E8, listOf(0x41, 0x00, 0xBE, 0x3F, 0xB8, 0x13))), reply.messages)
        assertTrue(reply.errors.isEmpty())
        assertEquals(0, reply.incompleteMessages)
        assertTrue(reply.unrecognizedLines.isEmpty())
    }

    @Test
    fun echoSearchingPromptNulAndBlankLinesAreRemoved() {
        val raw = "\u0000\r01 00\r\nSEARCHING...\r\n7E8 06 41 00 BE 3F B8 13 00\r\n\r\n>"
        val reply = parse(raw, "0100")
        assertEquals(listOf(CanMessage(0x7E8, listOf(0x41, 0x00, 0xBE, 0x3F, 0xB8, 0x13))), reply.messages)
        assertTrue(reply.errors.isEmpty())
        assertTrue(reply.unrecognizedLines.isEmpty())
    }

    @Test
    fun searchingOnTheSameLineAsTheFirstFrame() {
        val reply = parse("SEARCHING...7E8 06 41 00 BE 3F B8 13 00\r\r", "0100")
        assertEquals(1, reply.messages.size)
        assertEquals(0x7E8, reply.messages[0].canId)
    }

    @Test
    fun echoIsRecognisedEvenWhenTheCommandWasSentWithSpaces() {
        val reply = parse("0105\r7E8 03 41 05 7B 00 00 00 00\r\r", "01 05")
        assertEquals(listOf(CanMessage(0x7E8, listOf(0x41, 0x05, 0x7B))), reply.messages)
    }

    @Test
    fun lowerCaseHexIsAccepted() {
        val reply = parse("7e8 06 41 00 be 3f b8 13 00\r\r")
        assertEquals(listOf(CanMessage(0x7E8, listOf(0x41, 0x00, 0xBE, 0x3F, 0xB8, 0x13))), reply.messages)
    }

    @Test
    fun twoEcusAnswerTheSameRequest() {
        val reply = parse("7E8 06 41 00 BE 1F A8 13 00\r7E9 06 41 00 98 18 00 01 00\r\r")
        assertEquals(listOf(0x7E8, 0x7E9), reply.messages.map { it.canId })
        assertEquals(listOf(0x41, 0x00, 0x98, 0x18, 0x00, 0x01), reply.messages[1].data)
    }

    @Test
    fun headersOffPlainLines() {
        val reply = parse("41 00 BE 1F B8 10\r\r", headersOn = false)
        assertEquals(listOf(CanMessage(null, listOf(0x41, 0x00, 0xBE, 0x1F, 0xB8, 0x10))), reply.messages)
    }

    @Test
    fun spacesOffCompactFrames() {
        val eleven = parse("7E8064100BE3FB81300\r\r")
        assertEquals(listOf(CanMessage(0x7E8, listOf(0x41, 0x00, 0xBE, 0x3F, 0xB8, 0x13))), eleven.messages)
        val twentyNine = parse("18DAF110064100BE3FB81300\r\r")
        assertEquals(listOf(CanMessage(0x18DAF110, listOf(0x41, 0x00, 0xBE, 0x3F, 0xB8, 0x13))), twentyNine.messages)
        val bare = parse("4100BE3FB813\r\r", headersOn = false)
        assertEquals(listOf(CanMessage(null, listOf(0x41, 0x00, 0xBE, 0x3F, 0xB8, 0x13))), bare.messages)
    }

    @Test
    fun twentyNineBitIdsWithSpaces() {
        val eightDigits = parse("18DAF110 06 41 00 BE 3F B8 13 00\r\r")
        assertEquals(0x18DAF110, eightDigits.messages.single().canId)
        val fourTokens = parse("18 DA F1 10 06 41 00 BE 3F B8 13 00\r\r", idBits = 29)
        assertEquals(CanMessage(0x18DAF110, listOf(0x41, 0x00, 0xBE, 0x3F, 0xB8, 0x13)), fourTokens.messages.single())
    }

    // ------------------------------------------------------------------ multi-frame VIN in every format

    @Test
    fun vinInRawFramesWithHeaders() {
        val raw = elmText(
            "7E8 10 14 49 02 01 31 44 34",
            "7E8 21 47 50 30 30 52 35 35",
            "7E8 22 42 31 32 33 34 35 36",
        )
        val reply = parse(raw, "0902")
        assertEquals(listOf(CanMessage(0x7E8, vinPayload)), reply.messages)
        assertEquals(0, reply.incompleteMessages)
    }

    @Test
    fun vinInTheDatasheetLengthAndColonFormatWithoutHeaders() {
        // datasheet p. 43: 014 / 0: 49 02 01 31 44 34 / 1: 47 50 30 30 52 35 35 / 2: 42 31 32 33 34 35 36
        val raw = elmText("014", "0: 49 02 01 31 44 34", "1: 47 50 30 30 52 35 35", "2: 42 31 32 33 34 35 36")
        val reply = parse(raw, "0902", headersOn = false)
        assertEquals(listOf(CanMessage(null, vinPayload)), reply.messages)
        assertEquals(0, reply.incompleteMessages)
    }

    @Test
    fun vinInColonFormatWithACanIdOnEachLine() {
        val raw = elmText("014", "7E8 0: 49 02 01 31 44 34", "7E8 1: 47 50 30 30 52 35 35", "7E8 2: 42 31 32 33 34 35 36")
        val reply = parse(raw, "0902")
        assertEquals(listOf(CanMessage(0x7E8, vinPayload)), reply.messages)
    }

    @Test
    fun vinInCompactFramesWithSpacesOff() {
        val raw = elmText(
            "7E8 10 14 49 02 01 31 44 34".replace(" ", ""),
            "7E8 21 47 50 30 30 52 35 35".replace(" ", ""),
            "7E8 22 42 31 32 33 34 35 36".replace(" ", ""),
        )
        val reply = parse(raw, "0902")
        assertEquals(listOf(CanMessage(0x7E8, vinPayload)), reply.messages)
    }

    @Test
    fun vinInCompactColonFormatWithSpacesOff() {
        val raw = elmText("014", "0:490201314434", "1:47503030523535", "2:42313233343536")
        val reply = parse(raw, "0902", headersOn = false)
        assertEquals(listOf(CanMessage(null, vinPayload)), reply.messages)
    }

    @Test
    fun vinWithTwentyNineBitHeaders() {
        val raw = elmText(
            "18DAF110 10 14 49 02 01 31 44 34",
            "18DAF110 21 47 50 30 30 52 35 35",
            "18DAF110 22 42 31 32 33 34 35 36",
        )
        val reply = parse(raw, "0902")
        assertEquals(listOf(CanMessage(0x18DAF110, vinPayload)), reply.messages)
    }

    @Test
    fun consecutiveFramesMayArriveOutOfOrder() {
        val raw = elmText(
            "7E8 10 14 49 02 01 31 44 34",
            "7E8 22 42 31 32 33 34 35 36",
            "7E8 21 47 50 30 30 52 35 35",
        )
        assertEquals(listOf(CanMessage(0x7E8, vinPayload)), parse(raw).messages)
    }

    @Test
    fun padding00AfterTheLengthIsDropped() {
        // length 0x13 = 19 bytes: the last consecutive frame carries 1 byte too many (datasheet p. 44 example)
        val raw = elmText(
            "7E8 10 13 49 04 01 35 36 30",
            "7E8 21 32 38 39 34 39 41 43",
            "7E8 22 00 00 00 00 00 00 31",
        )
        val message = parse(raw).messages.single()
        assertEquals(19, message.data.size)
        assertEquals(listOf(0x49, 0x04, 0x01, 0x35, 0x36, 0x30, 0x32, 0x38, 0x39, 0x34, 0x39, 0x41, 0x43, 0, 0, 0, 0, 0, 0), message.data)
    }

    @Test
    fun interleavedFramesOfTwoEcusAreRegroupedByCanId() {
        // frame order as in the datasheet's 09 04 example (p. 44): the two ECUs' frames are mixed
        val raw = elmText(
            "7E8 10 13 49 04 01 35 36 30",
            "7E8 21 32 38 39 34 39 41 43",
            "7E9 10 13 49 04 01 35 36 30",
            "7E8 22 00 00 00 00 00 00 31",
            "7E9 21 32 38 39 35 34 41 43",
            "7E9 22 00 00 00 00 00 00 31",
        )
        val reply = parse(raw, "0904")
        assertEquals(2, reply.messages.size)
        val byId = reply.messages.associateBy { it.canId }
        assertEquals(listOf(0x49, 0x04, 0x01, 0x35, 0x36, 0x30, 0x32, 0x38, 0x39, 0x34, 0x39, 0x41, 0x43, 0, 0, 0, 0, 0, 0), byId[0x7E8]!!.data)
        assertEquals(listOf(0x49, 0x04, 0x01, 0x35, 0x36, 0x30, 0x32, 0x38, 0x39, 0x35, 0x34, 0x41, 0x43, 0, 0, 0, 0, 0, 0), byId[0x7E9]!!.data)
        assertEquals(0, reply.incompleteMessages)
    }

    @Test
    fun theSequenceCounterWrapsFromFToZero() {
        val payload = List(120) { (it * 7 + 3) and 0xFF }
        val lines = isoTpLines("7E8", payload)
        // 120 bytes: first frame (6) + 17 consecutive frames numbered 1..F, 0, 1
        assertEquals(18, lines.size)
        assertEquals("7E8 20 ", lines[16].take(7))
        val reply = parse(elmText(*lines.toTypedArray()))
        assertEquals(listOf(CanMessage(0x7E8, payload)), reply.messages)
    }

    @Test
    fun flowControlFramesAreNotPayload() {
        val raw = elmText("7E0 30 00 00 00 00 00 00 00", "7E8 06 41 00 BE 3F B8 13 00")
        val reply = parse(raw)
        assertEquals(listOf(0x7E8), reply.messages.map { it.canId })
        assertEquals(0, reply.incompleteMessages)
    }

    // ------------------------------------------------------------------ incomplete and malformed input

    @Test
    fun aFirstFrameWithoutItsConsecutiveFramesIsIncomplete() {
        val reply = parse(elmText("7E8 10 14 49 02 01 31 44 34"))
        assertTrue(reply.messages.isEmpty())
        assertEquals(1, reply.incompleteMessages)
    }

    @Test
    fun aMissingConsecutiveFrameIsIncomplete() {
        val reply = parse(elmText("7E8 10 14 49 02 01 31 44 34", "7E8 22 42 31 32 33 34 35 36"))
        assertTrue(reply.messages.isEmpty())
        assertEquals(1, reply.incompleteMessages)
    }

    @Test
    fun aConsecutiveFrameWithoutAFirstFrameIsIncomplete() {
        val reply = parse(elmText("7E8 21 47 50 30 30 52 35 35"))
        assertTrue(reply.messages.isEmpty())
        assertEquals(1, reply.incompleteMessages)
    }

    @Test
    fun aSingleFrameWithAnImpossibleLengthIsIncomplete() {
        val reply = parse(elmText("7E8 08 41 00 BE 3F B8 13 00", "7E8 06 41 00 BE"))
        assertTrue(reply.messages.isEmpty())
        assertEquals(2, reply.incompleteMessages)
    }

    @Test
    fun colonLinesThatDoNotAddUpAreIncomplete() {
        val reply = parse(elmText("014", "0: 49 02 01 31 44 34", "1: 47 50 30 30 52 35 35"), headersOn = false)
        assertTrue(reply.messages.isEmpty())
        assertEquals(1, reply.incompleteMessages)
    }

    @Test
    fun garbageNeverThrows() {
        val garbage = listOf(
            "@#\$%^&*",
            "ZZ ZZ ZZ",
            "7E8 0G 41",
            "41 0",
            "HELLO WORLD",
            "ÿþ",
            "7E8",
            ":::",
            "0:",
            "7E8 06 41 00 BE 3F B8 13 00 00 00 00 00 00 00 00 00 00 00 00 00",
        )
        for (line in garbage) {
            val reply = parse("$line\r\r")
            assertNotNull(line, reply)
        }
        val reply = parse("@#\$%^&*\r\rHELLO WORLD\r\r")
        assertTrue(reply.messages.isEmpty())
        assertEquals(listOf("@#\$%^&*", "HELLO WORLD"), reply.unrecognizedLines)
    }

    @Test
    fun emptyAndPromptOnlyResponsesGiveNothing() {
        for (raw in listOf("", "\r\r", ">", "\u0000\u0000", "\r\n\r\n>")) {
            val reply = parse(raw)
            assertTrue(reply.messages.isEmpty())
            assertTrue(reply.errors.isEmpty())
            assertEquals(0, reply.incompleteMessages)
            assertTrue(reply.unrecognizedLines.isEmpty())
        }
    }

    // ------------------------------------------------------------------ ELM error strings (datasheet p. 88-90)

    @Test
    fun everyElmErrorTextIsRecognised() {
        val table = listOf(
            "NO DATA" to ElmError.NO_DATA,
            "UNABLE TO CONNECT" to ElmError.UNABLE_TO_CONNECT,
            "BUS BUSY" to ElmError.BUS_BUSY,
            "BUS ERROR" to ElmError.BUS_ERROR,
            "CAN ERROR" to ElmError.CAN_ERROR,
            "BUFFER FULL" to ElmError.BUFFER_FULL,
            "DATA ERROR" to ElmError.DATA_ERROR,
            "<DATA ERROR" to ElmError.DATA_ERROR,
            "FB ERROR" to ElmError.FB_ERROR,
            "STOPPED" to ElmError.STOPPED,
            "LV RESET" to ElmError.LV_RESET,
            "<RX ERROR" to ElmError.RX_ERROR,
            "ERR94" to ElmError.INTERNAL_ERROR,
            "?" to ElmError.UNKNOWN_COMMAND,
            "ACT ALERT" to ElmError.ADAPTER_ALERT,
            "LP ALERT" to ElmError.ADAPTER_ALERT,
            "BUS INIT: ...ERROR" to ElmError.BUS_INIT_ERROR,
            "BUS INIT: ERROR" to ElmError.BUS_INIT_ERROR,
        )
        for ((text, expected) in table) {
            val reply = parse("$text\r\r")
            assertEquals(text, listOf(expected), reply.errors)
            assertEquals(text, expected, reply.firstError)
            assertTrue(text, reply.messages.isEmpty())
            assertTrue(text, reply.unrecognizedLines.isEmpty())
            assertEquals(text, expected, ElmResponseParser.errorOf(text.uppercase()))
        }
    }

    @Test
    fun errorTextsAreCaseInsensitiveInTheParser() {
        assertEquals(listOf(ElmError.NO_DATA), parse("no data\r\r").errors)
    }

    @Test
    fun searchingThenUnableToConnect() {
        val reply = parse("SEARCHING...\rUNABLE TO CONNECT\r\r", "0100")
        assertEquals(listOf(ElmError.UNABLE_TO_CONNECT), reply.errors)
        assertTrue(reply.messages.isEmpty())
    }

    @Test
    fun busInitOkIsNotAnError() {
        val reply = parse("BUS INIT: OK\r7E8 06 41 00 BE 3F B8 13 00\r\r")
        assertTrue(reply.errors.isEmpty())
        assertEquals(1, reply.messages.size)
    }

    @Test
    fun dataAndErrorInTheSameResponse() {
        val reply = parse("7E8 06 41 00 BE 3F B8 13 00\r<DATA ERROR\r\r")
        assertEquals(1, reply.messages.size)
        assertEquals(listOf(ElmError.DATA_ERROR), reply.errors)
    }

    @Test
    fun dataIsNeverMistakenForAnError() {
        for (line in listOf("7E8 06 41 00 BE 3F B8 13 00", "41 00 BE 3F B8 13", "014", "0: 49 02 01 31 44 34", "OK", "ELM327 v2.2")) {
            assertNull(line, ElmResponseParser.errorOf(line.uppercase()))
        }
    }

    // ------------------------------------------------------------------ helpers

    @Test
    fun cleanLinesStripsEverythingThatIsNotPayload() {
        val lines = ElmResponseParser.cleanLines("\u0000ATZ\r\n\r\nELM327 v2.2\r\n\r\n>", "ATZ")
        assertEquals(listOf("ELM327 v2.2"), lines)
        assertEquals(listOf("OK"), ElmResponseParser.cleanLines("AT E0\rOK\r\r>", "ATE0"))
    }

    @Test
    fun hexPairsParsing() {
        assertEquals(listOf(0x41, 0x00), ElmResponseParser.hexPairs("41 00"))
        assertEquals(listOf(0x4A, 0xBC), ElmResponseParser.hexPairs("4aBC"))
        assertEquals(emptyList<Int>(), ElmResponseParser.hexPairs(""))
        assertNull(ElmResponseParser.hexPairs("4"))
        assertNull(ElmResponseParser.hexPairs("ZZ"))
        assertNull(ElmResponseParser.hexPairs("410"))
    }

    // ------------------------------------------------------------------ protocol helpers

    @Test
    fun protocolNumbersAndNames() {
        assertEquals('6', ElmProtocols.parseDpn("A6"))
        assertEquals('6', ElmProtocols.parseDpn("6"))
        assertEquals('A', ElmProtocols.parseDpn("AA"))
        assertEquals('8', ElmProtocols.parseDpn(" a8 "))
        assertNull(ElmProtocols.parseDpn(""))
        assertNull(ElmProtocols.parseDpn("X"))
        assertNull(ElmProtocols.parseDpn("A66"))
        assertNull(ElmProtocols.parseDpn("?"))

        for (number in "6789") assertTrue(ElmProtocols.isIso15765(number))
        for (number in "12345ABC") assertFalse(ElmProtocols.isIso15765(number))
        assertEquals(11, ElmProtocols.idBits('6'))
        assertEquals(29, ElmProtocols.idBits('7'))
        assertEquals(11, ElmProtocols.idBits('8'))
        assertEquals(29, ElmProtocols.idBits('9'))
        assertNull(ElmProtocols.idBits('1'))

        assertEquals("ISO 15765-4 CAN (11 bit ID, 500 kbaud)", ElmProtocols.nameOf('6'))
        assertEquals("SAE J1939 CAN (29 bit ID, 250 kbaud)", ElmProtocols.nameOf('a'))
        assertNull(ElmProtocols.nameOf('0'))
        assertEquals("ISO 15765-4 CAN (11 bit ID, 500 kbaud)", ElmProtocols.parseDp("AUTO, ISO 15765-4 CAN (11 bit ID, 500 kbaud)"))
        assertEquals("SAE J1850 VPW", ElmProtocols.parseDp("SAE J1850 VPW"))
    }

    @Test
    fun hexFormatting() {
        assertEquals("0A", 0x0A.toHex2())
        assertEquals("FF", 0x1FF.toHex2())
        assertEquals("7E8", 0x7E8.toHex3())
        assertEquals("010", 0x10.toHex3())
        // a 29-bit id must never be cut down to 11 bits
        expectThrows<IllegalArgumentException> { 0x18DAF110.toHex3() }
    }
}
