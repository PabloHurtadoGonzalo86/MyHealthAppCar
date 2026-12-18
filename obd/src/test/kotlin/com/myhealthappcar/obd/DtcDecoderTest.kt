package com.myhealthappcar.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtcDecoderTest {

    private class Case(val high: Int, val low: Int, val code: String, val category: DtcCategory, val definition: DtcDefinition)

    @Test
    fun structuralDecodingOfTheDocumentedExamples() {
        val cases = listOf(
            Case(0x01, 0x33, "P0133", DtcCategory.POWERTRAIN, DtcDefinition.SAE_DEFINED),
            Case(0x41, 0x00, "C0100", DtcCategory.CHASSIS, DtcDefinition.SAE_DEFINED),
            Case(0x80, 0x00, "B0000", DtcCategory.BODY, DtcDefinition.SAE_DEFINED),
            Case(0xC1, 0x00, "U0100", DtcCategory.NETWORK, DtcDefinition.SAE_DEFINED),
            // ELM327 datasheet p. 35: "D016 -> U1016" and "1131 -> P1131"
            Case(0xD0, 0x16, "U1016", DtcCategory.NETWORK, DtcDefinition.MANUFACTURER_DEFINED),
            Case(0x11, 0x31, "P1131", DtcCategory.POWERTRAIN, DtcDefinition.MANUFACTURER_DEFINED),
            Case(0xC1, 0x58, "U0158", DtcCategory.NETWORK, DtcDefinition.SAE_DEFINED),
        )
        for (case in cases) {
            val dtc = DtcDecoder.decode(case.high, case.low)!!
            assertEquals(case.code, dtc.code)
            assertEquals(case.code, case.category, dtc.category)
            assertEquals(case.code, case.definition, dtc.definition)
            assertEquals(case.code, case.definition == DtcDefinition.SAE_DEFINED, dtc.isGeneric)
            assertNull(dtc.statusByte)
            assertNull(dtc.failureTypeByte)
        }
    }

    @Test
    fun firstDigitTableOfTheDatasheet() {
        // datasheet p. 35: first digit of the 4-digit hex DTC -> prefix and who defines it
        val table = listOf(
            Triple(0x0, "P0", DtcDefinition.SAE_DEFINED),
            Triple(0x1, "P1", DtcDefinition.MANUFACTURER_DEFINED),
            Triple(0x2, "P2", DtcDefinition.SAE_DEFINED),
            Triple(0x3, "P3", DtcDefinition.JOINTLY_DEFINED),
            Triple(0x4, "C0", DtcDefinition.SAE_DEFINED),
            Triple(0x5, "C1", DtcDefinition.MANUFACTURER_DEFINED),
            Triple(0x6, "C2", DtcDefinition.MANUFACTURER_DEFINED),
            Triple(0x7, "C3", DtcDefinition.RESERVED),
            Triple(0x8, "B0", DtcDefinition.SAE_DEFINED),
            Triple(0x9, "B1", DtcDefinition.MANUFACTURER_DEFINED),
            Triple(0xA, "B2", DtcDefinition.MANUFACTURER_DEFINED),
            Triple(0xB, "B3", DtcDefinition.RESERVED),
            Triple(0xC, "U0", DtcDefinition.SAE_DEFINED),
            Triple(0xD, "U1", DtcDefinition.MANUFACTURER_DEFINED),
            Triple(0xE, "U2", DtcDefinition.MANUFACTURER_DEFINED),
            Triple(0xF, "U3", DtcDefinition.RESERVED),
        )
        for ((digit, prefix, definition) in table) {
            val dtc = DtcDecoder.decode(digit shl 4, 0x01)!!
            assertEquals("digit $digit", prefix + "001", dtc.code)
            assertEquals("digit $digit", definition, dtc.definition)
            assertEquals("digit $digit", definition == DtcDefinition.SAE_DEFINED, dtc.isGeneric)
        }
    }

    @Test
    fun allZeroBytesAreNotACode() {
        assertNull(DtcDecoder.decode(0x00, 0x00))
        assertNull(DtcDecoder.decodeUds(0x00, 0x00, 0x00, 0x08))
    }

    @Test
    fun lowDigitsAreThreeHexDigits() {
        assertEquals("P0ABC", DtcDecoder.decode(0x0A, 0xBC)!!.code)
        assertEquals("P0FFF", DtcDecoder.decode(0x0F, 0xFF)!!.code)
        assertEquals("P0300", DtcDecoder.decode(0x03, 0x00)!!.code)
    }

    @Test
    fun udsDtcKeepsTheFailureTypeAndStatus() {
        // uds.readthedocs.io (dtc.html): 0x56789A is C1678-9A
        val dtc = DtcDecoder.decodeUds(0x56, 0x78, 0x9A, 0x09)!!
        assertEquals("C1678", dtc.code)
        assertEquals(0x9A, dtc.failureTypeByte)
        assertEquals(0x09, dtc.statusByte)
        assertEquals(DtcCategory.CHASSIS, dtc.category)
        assertEquals(DtcDefinition.MANUFACTURER_DEFINED, dtc.definition)
        assertFalse(dtc.isGeneric)
        assertEquals(setOf(UdsDtcStatusBit.TEST_FAILED, UdsDtcStatusBit.CONFIRMED_DTC), dtc.statusBits)
    }

    @Test
    fun statusBitsFollowTheIsoBitOrder() {
        fun bits(status: Int) = DtcDecoder.decodeUds(0x03, 0x00, 0x00, status)!!.statusBits
        assertEquals(emptySet<UdsDtcStatusBit>(), bits(0x00))
        assertEquals(setOf(UdsDtcStatusBit.TEST_FAILED), bits(0x01))
        assertEquals(setOf(UdsDtcStatusBit.TEST_FAILED_THIS_OPERATION_CYCLE), bits(0x02))
        assertEquals(setOf(UdsDtcStatusBit.PENDING_DTC), bits(0x04))
        assertEquals(setOf(UdsDtcStatusBit.CONFIRMED_DTC), bits(0x08))
        assertEquals(setOf(UdsDtcStatusBit.TEST_NOT_COMPLETED_SINCE_LAST_CLEAR), bits(0x10))
        assertEquals(setOf(UdsDtcStatusBit.TEST_FAILED_SINCE_LAST_CLEAR), bits(0x20))
        assertEquals(setOf(UdsDtcStatusBit.TEST_NOT_COMPLETED_THIS_OPERATION_CYCLE), bits(0x40))
        assertEquals(setOf(UdsDtcStatusBit.WARNING_INDICATOR_REQUESTED), bits(0x80))
        assertEquals(UdsDtcStatusBit.entries.toSet(), bits(0xFF))
        assertTrue(Dtc("P0133", DtcCategory.POWERTRAIN, true).statusBits.isEmpty())
    }

    @Test
    fun obdPayloadOnCanHasACountByte() {
        // CAN: 43 <count> <DTC pairs>
        val payload = listOf(0x43, 0x01, 0x01, 0x33, 0x00, 0x00, 0x00)
        assertEquals(listOf("P0133"), DtcDecoder.decodeObdPayload(payload).map { it.code })
        // more pairs than the count: the count wins
        val extra = listOf(0x43, 0x01, 0x01, 0x33, 0x02, 0x00)
        assertEquals(listOf("P0133"), DtcDecoder.decodeObdPayload(extra).map { it.code })
        // count larger than what arrived: only what is there
        val missing = listOf(0x43, 0x03, 0x01, 0x33, 0xC1, 0x00)
        assertEquals(listOf("P0133", "U0100"), DtcDecoder.decodeObdPayload(missing).map { it.code })
        // zero padding pairs are not codes
        val padded = listOf(0x43, 0x02, 0x01, 0x33, 0x00, 0x00)
        assertEquals(listOf("P0133"), DtcDecoder.decodeObdPayload(padded).map { it.code })
        assertTrue(DtcDecoder.decodeObdPayload(listOf(0x43, 0x00)).isEmpty())
        assertTrue(DtcDecoder.decodeObdPayload(listOf(0x43)).isEmpty())
        assertTrue(DtcDecoder.decodeObdPayload(emptyList()).isEmpty())
    }

    @Test
    fun obdPayloadWithoutCountByteMatchesTheDatasheetExample() {
        // datasheet p. 35, protocols other than CAN: 43 01 33 00 00 00 00 is P0133 (pairs follow directly, 00 00 = no code)
        val payload = listOf(0x43, 0x01, 0x33, 0x00, 0x00, 0x00, 0x00)
        assertEquals(listOf("P0133"), DtcDecoder.decodeObdPayload(payload, hasCountByte = false).map { it.code })
    }

    @Test
    fun threeDtcsInOneReply() {
        val payload = listOf(0x43, 0x03, 0x03, 0x00, 0x03, 0x01, 0x03, 0x02)
        assertEquals(listOf("P0300", "P0301", "P0302"), DtcDecoder.decodeObdPayload(payload).map { it.code })
    }
}
