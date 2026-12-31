package com.myhealthappcar.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UdsDefinitionsTest {

    @Test
    fun negativeResponseCodeNamesComeFromTheIsoTable() {
        val table = mapOf(
            0x10 to "generalReject",
            0x11 to "serviceNotSupported",
            0x12 to "SubFunctionNotSupported",
            0x13 to "incorrectMessageLengthOrInvalidFormat",
            0x22 to "conditionsNotCorrect",
            0x31 to "requestOutOfRange",
            0x33 to "securityAccessDenied",
            0x78 to "requestCorrectlyReceived-ResponsePending",
            0x7F to "serviceNotSupportedInActiveSession",
            0x92 to "voltageTooHigh",
            0x93 to "voltageTooLow",
        )
        for ((nrc, name) in table) assertEquals("NRC ${nrc.toHex2()}", name, UdsDefinitions.nrcName(nrc))
    }

    @Test
    fun codesThatAreNotInTheTableHaveNoName() {
        for (nrc in listOf(0x00, 0x01, 0x0F, 0x15, 0x23, 0x40, 0x60, 0x80, 0x95, 0xA0, 0xEF, 0xFF)) {
            assertNull("NRC ${nrc.toHex2()}", UdsDefinitions.nrcName(nrc))
        }
    }

    @Test
    fun theIsoPhysicalIdsAreNamedAndNothingElseIs() {
        assertTrue(UdsDefinitions.knownEcuName(0x7E0)!!.contains("ECM"))
        assertTrue(UdsDefinitions.knownEcuName(0x7E1)!!.contains("TCM"))
        assertEquals("ECU n.º 3 (ISO 15765-4)", UdsDefinitions.knownEcuName(0x7E2))
        assertEquals("ECU n.º 8 (ISO 15765-4)", UdsDefinitions.knownEcuName(0x7E7))
        for (id in listOf(0x700, 0x7A0, 0x7B0, 0x7DF, 0x7E8, 0x7EF, 0x7FF)) {
            assertNull("id ${id.toHex3()}", UdsDefinitions.knownEcuName(id))
        }
    }

    @Test
    fun theResponseIdIsOnlyKnownForTheIsoPairs() {
        for (id in 0x7E0..0x7E7) assertEquals(id + 8, UdsDefinitions.expectedResponseId(id))
        for (id in listOf(0x7DF, 0x7E8, 0x7A0, 0x700, 0x7B0)) assertNull(UdsDefinitions.expectedResponseId(id))
    }

    @Test
    fun theTwoUdsRequestsAreExactlyWhatTheSourcesShow() {
        assertEquals(listOf(0x19, 0x02, 0xFF), UdsDefinitions.REQUEST_DTC_BY_STATUS_MASK_FF)
        assertEquals(listOf(0x19, 0x02, 0x0D), UdsDefinitions.REQUEST_DTC_WITH_FAULT_STATUS)
        assertEquals(listOf(0x3E, 0x00), UdsDefinitions.REQUEST_TESTER_PRESENT)
        assertEquals(0x59, UdsDefinitions.SID_READ_DTC_INFORMATION + UdsDefinitions.POSITIVE_OFFSET)
        assertEquals(0x7E, UdsDefinitions.SID_TESTER_PRESENT + UdsDefinitions.POSITIVE_OFFSET)
    }

    // ------------------------------------------------------------------ read-only guard

    @Test
    fun theAllowListHoldsOnlyReadRequests() {
        val allowed = listOf(
            listOf(0x01, 0x00), listOf(0x01, 0x0C), listOf(0x01, 0xFF),
            listOf(0x09, 0x02), listOf(0x09, 0x00),
            listOf(0x03), listOf(0x07), listOf(0x0A),
            listOf(0x19, 0x02, 0xFF),
            listOf(0x19, 0x02, 0x0D),
            listOf(0x3E, 0x00),
            listOf(0x22, 0x70, 0x29),
            listOf(0x22, 0xF1, 0x81), listOf(0x22, 0xF1, 0x12),
        )
        for (request in allowed) assertTrue(request.toString(), ReadOnlyGuard.isAllowed(request))
    }

    @Test
    fun writeClearResetAndSecurityRequestsAreRejected() {
        val forbidden = listOf(
            listOf(0x04), // clear DTCs
            listOf(0x04, 0x00),
            listOf(0x08, 0x00), // control of on-board system
            listOf(0x10, 0x03), // diagnostic session control
            listOf(0x11, 0x01), // ECU reset
            listOf(0x14, 0xFF, 0xFF, 0xFF), // clear diagnostic information
            listOf(0x22, 0xF1, 0x90), // read data by identifier: the VIN (not on the allow-list)
            listOf(0x22, 0xF1, 0x8C), // the serial number of the ECU
            listOf(0x22, 0x70), listOf(0x22, 0x70, 0x29, 0x00), listOf(0x22, 0x70, 0x29, 0x70, 0x22),
            listOf(0x2E, 0x70, 0x29), listOf(0x2F, 0x70, 0x29),
            listOf(0x27, 0x01), // security access
            listOf(0x28, 0x00, 0x01),
            listOf(0x2E, 0xF1, 0x90, 0x00), // write data by identifier
            listOf(0x2F, 0x01, 0x00, 0x03), // input output control
            listOf(0x31, 0x01, 0xFF, 0x00), // routine control
            listOf(0x34, 0x00, 0x44), // request download
            listOf(0x35, 0x00, 0x44),
            listOf(0x36, 0x01),
            listOf(0x37),
            listOf(0x3D, 0x00),
            listOf(0x85, 0x02), // control DTC setting
            listOf(0x19, 0x01, 0xFF), // other 0x19 sub-functions
            listOf(0x19, 0x02, 0x08),
            listOf(0x19, 0x02),
            listOf(0x19, 0x02, 0xFF, 0x00),
            listOf(0x3E, 0x80),
            listOf(0x3E),
            listOf(0x01),
            listOf(0x01, 0x00, 0x00),
            listOf(0x03, 0x00),
            listOf(0x09),
            listOf(0x100),
            listOf(-1),
            emptyList<Int>(),
        )
        for (request in forbidden) assertFalse(request.toString(), ReadOnlyGuard.isAllowed(request))
    }

    @Test
    fun exhaustiveSweepOfEveryServiceIdAcceptsOnlyTheWhitelistedShapes() {
        val allowedShapes = setOf(1 to 2, 9 to 2, 3 to 1, 7 to 1, 0x0A to 1, 0x3E to 2)
        for (sid in 0..0xFF) {
            for (size in 1..5) {
                val request = listOf(sid) + List(size - 1) { 0x00 }
                val expected = (sid to size) in allowedShapes
                assertEquals("sid ${sid.toHex2()} size $size", expected, ReadOnlyGuard.isAllowed(request))
            }
        }
    }

    @Test
    fun readDataByIdentifierAcceptsExactlyTheListedIdentifiers() {
        val accepted = (0..0xFFFF).filter { ReadOnlyGuard.isAllowed(listOf(0x22, it shr 8, it and 0xFF)) }
        assertEquals(24, HondaReads.ALL.size)
        assertEquals(listOf(0xF181, 0xF112), EcuIdentification.DIDS)
        assertEquals((HondaReads.ALL.map { it.did } + EcuIdentification.DIDS).sorted(), accepted)
    }

    @Test
    fun enforceThrowsAProtocolExceptionWithoutSendingAnything() {
        val error = expectThrows<ObdProtocolException> { ReadOnlyGuard.enforce(listOf(0x04)) }
        assertNotNull(error.message)
        ReadOnlyGuard.enforce(listOf(0x01, 0x0C))
    }
}
