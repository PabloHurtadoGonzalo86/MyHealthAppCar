package com.myhealthappcar.diag

import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.obd.DtcCategory
import com.myhealthappcar.obd.ObdClient
import com.myhealthappcar.obd.ObdTransport
import com.myhealthappcar.obd.PidReading
import com.myhealthappcar.obd.SimulatedElmTransport
import com.myhealthappcar.obd.SimulatedScenario
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiagnosticsSessionTest {
    /** Adaptador falso: contesta lo que diga [answers] a cada orden y `NO DATA` a todo lo demas. */
    private class FakeTransport(private val answers: Map<String, String>) : ObdTransport {
        private var pending = ""

        override suspend fun open() = Unit

        override suspend fun send(command: String) {
            pending = answers[command] ?: "NO DATA\r\r"
        }

        override suspend fun readResponse(timeoutMs: Long): String = pending

        override suspend fun close() = Unit
    }

    private val oldCode = Dtc("P0420", DtcCategory.POWERTRAIN, isGeneric = true)
    private val base = ObdSnapshot(
        supportedPids = setOf(0x05),
        readings = mapOf(0x05 to PidReading(0x05, "Refrigerante", 88.0, "°C")),
        stored = listOf(oldCode),
        pending = listOf(oldCode),
        permanent = listOf(oldCode),
        vin = "SIMULATED0000000X",
    )

    @Test
    fun readCodesIsNullWhenTheCarAnswersNothing() = runTest {
        val session = DiagnosticsSession(ObdClient(FakeTransport(emptyMap())))
        assertNull(session.readCodes(base))
    }

    @Test
    fun aListThatDoesNotAnswerThisTimeIsNotKeptFromBefore() = runTest {
        val session = DiagnosticsSession(ObdClient(FakeTransport(mapOf("03" to "7E8 04 43 01 03 00 00 00 00\r\r"))))
        val fresh = checkNotNull(session.readCodes(base))
        assertEquals(listOf("P0300"), fresh.stored?.map { it.code })
        assertNull(fresh.pending)
        assertNull(fresh.permanent)
        assertNull(fresh.readiness)
        assertEquals(base.readings, fresh.readings)
        assertEquals(base.supportedPids, fresh.supportedPids)
        assertEquals(base.vin, fresh.vin)
    }

    @Test
    fun anEmptyListThatContradictsTheCodeCountIsNotTrusted() = runTest {
        val answers = mapOf(
            "0101" to "7E8 06 41 01 02 07 00 00 00\r\r", // testigo apagado, 2 codigos
            "03" to "7E8 02 43 00 00 00 00 00 00\r\r",
            "07" to "7E8 02 47 00 00 00 00 00 00\r\r",
        )
        val fresh = checkNotNull(DiagnosticsSession(ObdClient(FakeTransport(answers))).readCodes(ObdSnapshot()))
        assertEquals(2, fresh.readiness?.dtcCount)
        assertNull(fresh.stored)
        assertEquals(80, HealthModel.score(fresh).score)
    }

    @Test
    fun readCodesReadsReadinessAndTheThreeLists() = runTest {
        val session = DiagnosticsSession(ObdClient(SimulatedElmTransport(SimulatedScenario.WITH_SAMPLE_FAULTS)))
        session.connect()
        val fresh = checkNotNull(session.readCodes(ObdSnapshot()))
        assertEquals(listOf("P0300", "P0301", "P0302", "U0100"), fresh.stored?.map { it.code })
        assertEquals(listOf("P0303"), fresh.pending?.map { it.code })
        assertEquals(listOf("P0300"), fresh.permanent?.map { it.code })
        assertEquals(true, fresh.readiness?.milOn)
    }

    @Test
    fun theScanCountsOnlyFaultsAndKeepsUnknownAsNull() = runTest {
        val session = DiagnosticsSession(ObdClient(SimulatedElmTransport(SimulatedScenario.WITH_SAMPLE_FAULTS)))
        session.connect()
        val counts = session.scanEcus {}.associate { it.info.address.requestId to it.udsFaultCount }
        assertEquals(mapOf(0x7A0 to 1, 0x7B0 to null, 0x7E0 to 3, 0x7E1 to 1), counts)
    }
}
