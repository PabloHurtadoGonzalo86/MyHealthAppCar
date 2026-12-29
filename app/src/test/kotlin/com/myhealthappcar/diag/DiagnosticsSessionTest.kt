package com.myhealthappcar.diag

import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.obd.DtcCategory
import com.myhealthappcar.obd.EcuAddress
import com.myhealthappcar.obd.EcuInfo
import com.myhealthappcar.obd.ObdClient
import com.myhealthappcar.obd.ObdTimeoutException
import com.myhealthappcar.obd.ObdTransport
import com.myhealthappcar.obd.PidReading
import com.myhealthappcar.obd.SimulatedElmTransport
import com.myhealthappcar.obd.SimulatedScenario
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsSessionTest {
    /** Adaptador falso: contesta lo que diga [answers] a cada orden y `NO DATA` a todo lo demas; calla si es [SILENCE]. */
    private class FakeTransport(private val answers: Map<String, String>) : ObdTransport {
        private var pending = ""
        val sent = ArrayList<String>()

        override suspend fun open() = Unit

        override suspend fun send(command: String) {
            sent += command
            pending = answers[command] ?: if (command.startsWith("AT")) "OK\r\r" else "NO DATA\r\r"
        }

        override suspend fun readResponse(timeoutMs: Long): String =
            pending.takeIf { it != SILENCE } ?: throw ObdTimeoutException("sin respuesta")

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

    /** Lo que se sabe de una centralita E5 que contesta [answers], y las peticiones que se le han hecho. */
    private suspend fun readE5(vararg answers: Pair<String, String>): Pair<EcuScanEntry, List<String>> {
        val connect = mapOf(
            "ATZ" to "ELM327 v2.3\r\r",
            "0100" to "18 DA F1 10 06 41 00 80 00 00 00 00\r\r",
            "ATDPN" to "A7\r\r",
            "ATDP" to "AUTO, ISO 15765-4 (CAN 29/500)\r\r",
        )
        val transport = FakeTransport(connect + answers)
        val session = DiagnosticsSession(ObdClient(transport))
        session.connect()
        transport.sent.clear()
        val info = EcuInfo(EcuAddress(0x18DAE5F1, 0x18DAF1E5), respondedToObd = false, respondedToUds = true, knownName = null)
        return session.readEcuCodes(info) to transport.sent.filter { !it.startsWith("AT") }
    }

    private fun e5(payload: String) = "18 DA F1 E5 $payload\r\r"

    private val refused = "1902FF" to e5("03 7F 19 11 00 00 00 00") // lo que contesta el coche real

    @Test
    fun onlyAnEcuWithoutTheUdsServiceIsAskedForItsObdLists() = runTest {
        assertEquals(listOf("1902FF", "03", "07"), readE5(refused).second)
        val others = listOf(
            e5("03 7F 19 22 00 00 00 00"), // conditionsNotCorrect
            e5("03 7F 19 7F 00 00 00 00"), // serviceNotSupportedInActiveSession
            "NO DATA\r\r",
            SILENCE,
        )
        for (other in others) {
            val (entry, sent) = readE5("1902FF" to other, "03" to e5("02 43 00"), "07" to e5("02 47 00"))
            assertEquals(listOf("1902FF"), sent)
            assertEquals(CodesGap.SIN_LEER, entry.codesGap)
            assertNull(entry.udsFaultCount)
        }
    }

    @Test
    fun anEcuThatGivesNoListAtAllIsNeverHealthy() = runTest {
        val no03 = "03" to e5("03 7F 03 11 00 00 00 00")
        for (answers in listOf(arrayOf(refused), arrayOf(refused, no03))) {
            val entry = readE5(*answers).first
            assertEquals(CodesGap.NO_LOS_DA, entry.codesGap)
            assertNull(entry.udsFaultCount)
            assertTrue(entry.codesUnread)
        }
    }

    @Test
    fun emptyObdListsAreNotACompleteAnswer() = runTest {
        val entry = readE5(refused, "03" to e5("02 43 00"), "07" to e5("02 47 00")).first
        assertEquals(CodesGap.SIN_CODIGOS_OBD, entry.codesGap)
        assertNull(entry.udsFaultCount)
        val clean = ObdSnapshot(stored = emptyList(), pending = emptyList())
        assertEquals("Sin códigos almacenados", HealthModel.score(clean, listOf(entry)).label)
    }

    @Test
    fun aHalfReadObdAnswerIsUnread() = runTest {
        val empty = "03" to e5("02 43 00")
        val halves = listOf(SILENCE, "NO DATA\r\r", e5("02 47 01"), e5("03 7F 07 22 00 00 00 00"), e5("03 7F 07 11 00 00 00 00"))
        for (pending in halves) assertEquals(pending, CodesGap.SIN_LEER, readE5(refused, empty, "07" to pending).first.codesGap)
    }

    @Test
    fun aCodeInAnObdListIsAFaultEvenIfTheOtherListFails() = runTest {
        val code = "03" to e5("04 43 01 0A 94")
        for (pending in listOf(SILENCE, "NO DATA\r\r", e5("02 47 00"), e5("04 47 01 0A 94"))) {
            val entry = readE5(refused, code, "07" to pending).first
            assertEquals(1, entry.udsFaultCount)
            assertEquals(setOf("P0A94"), entry.udsFaultCodes)
            assertFalse(entry.codesUnread)
            assertEquals(90, HealthModel.score(ObdSnapshot(stored = emptyList()), listOf(entry)).score)
        }
    }

    @Test
    fun theScanCountsOnlyFaultsAndKeepsUnknownAsNull() = runTest {
        val session = DiagnosticsSession(ObdClient(SimulatedElmTransport(SimulatedScenario.WITH_SAMPLE_FAULTS)))
        session.connect()
        val counts = session.scanEcus {}.associate { it.info.address.requestId to it.udsFaultCount }
        assertEquals(mapOf(0x7A0 to 1, 0x7B0 to null, 0x7E0 to 3, 0x7E1 to 1), counts)
    }

    private companion object {
        const val SILENCE = ""
    }
}
