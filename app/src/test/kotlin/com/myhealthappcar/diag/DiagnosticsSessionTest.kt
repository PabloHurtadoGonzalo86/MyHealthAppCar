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
            pending = answers[command] ?: if (command.startsWith("AT")) "OK\r\r" else "NO DATA\r\r"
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
    fun refreshIsNullWhenTheCarAnswersNothing() = runTest {
        val session = DiagnosticsSession(ObdClient(FakeTransport(emptyMap())))
        assertNull(session.refresh(base))
    }

    @Test
    fun aListThatDoesNotAnswerThisTimeIsNotKeptFromBefore() = runTest {
        val session = DiagnosticsSession(ObdClient(FakeTransport(mapOf("03" to "7E8 04 43 01 03 00 00 00 00\r\r"))))
        val fresh = checkNotNull(session.refresh(base))
        assertEquals(listOf("P0300"), fresh.stored?.map { it.code })
        assertNull(fresh.pending)
        assertNull(fresh.permanent)
        assertNull(fresh.readiness)
        // El refrigerante no ha contestado esta vez: el valor viejo no se queda con la hora nueva.
        assertEquals(emptyMap<Int, PidReading>(), fresh.readings)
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
        val fresh = checkNotNull(DiagnosticsSession(ObdClient(FakeTransport(answers))).refresh(ObdSnapshot()))
        assertEquals(2, fresh.readiness?.dtcCount)
        assertNull(fresh.stored)
        assertEquals(80, HealthModel.score(fresh).score)
    }

    @Test
    fun refreshReadsReadinessAndTheThreeLists() = runTest {
        val session = DiagnosticsSession(ObdClient(SimulatedElmTransport(SimulatedScenario.WITH_SAMPLE_FAULTS)))
        session.connect()
        val fresh = checkNotNull(session.refresh(ObdSnapshot()))
        assertEquals(listOf("P0300", "P0301", "P0302", "U0100"), fresh.stored?.map { it.code })
        assertEquals(listOf("P0303"), fresh.pending?.map { it.code })
        assertEquals(listOf("P0300"), fresh.permanent?.map { it.code })
        assertEquals(true, fresh.readiness?.milOn)
    }

    /** Una lista larga (varias tramas) que se queda a medias no puede pasar por una centralita sin fallos. */
    @Test
    fun aTruncatedUdsListOnTwentyNineBitIsUnreadAndNeverAllInOrder() = runTest {
        val answers = mapOf(
            "ATZ" to "ELM327 v2.3\r\r",
            "0100" to "18 DA F1 10 06 41 00 80 00 00 00 00\r\r",
            "ATDPN" to "A7\r\r",
            "ATDP" to "AUTO, ISO 15765-4 (CAN 29/500)\r\r",
            "3E00" to "18 DA F1 28 02 7E 00 00 00 00 00 00\r\r",
            "1902FF" to "18 DA F1 28 10 0B 59 02 FF 92 34 00\r\r", // falta la trama siguiente
            "03" to "18 DA F1 10 02 43 00 00 00 00 00 00\r\r",
            "07" to "18 DA F1 10 02 47 00 00 00 00 00 00\r\r",
        )
        val session = DiagnosticsSession(ObdClient(FakeTransport(answers)))
        session.connect()
        val entries = session.scanEcus {}
        assertEquals(listOf(0x18DA10F1 to false, 0x18DA28F1 to true), entries.map { it.info.address.requestId to it.codesUnread })
        val snapshot = checkNotNull(session.refresh(ObdSnapshot()))
        assertEquals("Sin códigos almacenados", HealthModel.score(snapshot, entries).label)
    }

    @Test
    fun theScanCountsOnlyFaultsAndKeepsUnknownAsNull() = runTest {
        val session = DiagnosticsSession(ObdClient(SimulatedElmTransport(SimulatedScenario.WITH_SAMPLE_FAULTS)))
        session.connect()
        val counts = session.scanEcus {}.associate { it.info.address.requestId to it.udsFaultCount }
        assertEquals(mapOf(0x7A0 to 1, 0x7B0 to null, 0x7E0 to 3, 0x7E1 to 1), counts)
    }
}
