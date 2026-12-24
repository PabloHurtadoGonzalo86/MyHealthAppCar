package com.myhealthappcar.telemetry

import com.myhealthappcar.obd.ObdClient
import com.myhealthappcar.obd.ObdTimeoutException
import com.myhealthappcar.obd.ObdTransport
import com.myhealthappcar.obd.SimulatedAddressing
import com.myhealthappcar.obd.SimulatedElmTransport
import com.myhealthappcar.obd.SimulatedScenario
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RecordingTransportTest {
    private val recorded = ArrayList<Pair<String, Map<String, Any?>>>()
    private val record = { kind: String, data: Map<String, Any?> -> recorded += kind to data }

    @Test
    fun `queda registrada cada peticion con su respuesta en crudo`() = runTest {
        val simulator = SimulatedElmTransport(SimulatedScenario.WITH_SAMPLE_FAULTS, SimulatedAddressing.TWENTY_NINE_BIT)
        val client = ObdClient(RecordingTransport(simulator, record))
        client.connect()
        recorded.clear()
        checkNotNull(client.readPid(0x0C))
        val (kind, data) = recorded.single { it.second["tx"] == "010C" }
        assertEquals("raw", kind)
        assertTrue(data["rx"].toString().replace(" ", "").contains("410C"))
    }

    @Test
    fun `un PID sin formula tambien llega al registro`() = runTest {
        val simulator = SimulatedElmTransport(SimulatedScenario.WITH_SAMPLE_FAULTS, SimulatedAddressing.TWENTY_NINE_BIT)
        val client = ObdClient(RecordingTransport(simulator, record))
        client.connect()
        assertEquals(emptyList<Any>(), client.readAllValues(0x01))
        assertTrue(recorded.any { it.second["tx"] == "0101" && it.second["rx"] != null })
    }

    @Test
    fun `un silencio se registra y sigue siendo un error`() = runTest {
        val mute = object : ObdTransport {
            override suspend fun open() = Unit
            override suspend fun send(command: String) = Unit
            override suspend fun readResponse(timeoutMs: Long): String = throw ObdTimeoutException("silencio")
            override suspend fun close() = Unit
        }
        val transport = RecordingTransport(mute, record)
        transport.send("010C")
        try {
            transport.readResponse(1)
            fail("Debia propagar el silencio")
        } catch (_: ObdTimeoutException) {
            assertEquals(mapOf("tx" to "010C", "rx" to null, "error" to "timeout"), recorded.single().second)
        }
    }
}
