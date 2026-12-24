package com.myhealthappcar.obd

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HondaReadTest {
    private val fuel = HondaRead(0x60, 0x7029)

    /** Recorded answer of a 2024 Jazz published by OBDb (Honda-Jazz, DA60.60.227029), as an ELM327 prints it. */
    private val recorded = elmText(
        "18 DA F1 60 10 39 62 70 29 8F FC 00", "18 DA F1 60 21 00 00 00 01 00 00 00",
        "18 DA F1 60 22 0E 74 0E 74 0E 74 00", "18 DA F1 60 23 00 00 32 00 00 00 00",
        "18 DA F1 60 24 00 00 00 00 00 00 00", "18 DA F1 60 25 00 00 00 00 00 00 00",
        "18 DA F1 60 26 00 00 00 00 00 00 00", "18 DA F1 60 27 00 00 00 00 00 00 00",
        "18 DA F1 60 28 00 00 55 55 55 55 55",
    )

    private suspend fun connected(answer: String?, protocol: String = "A7"): Pair<ObdClient, ScriptedTransport> {
        val bitmap = if (protocol == "A7") "18 DA F1 0E 06 41 00 BE 1F A8 13" else "7E8 06 41 00 BE 1F A8 13"
        val transport = ScriptedTransport(
            "ATDPN" replies "$protocol\r\r",
            "0100" replies elmText(bitmap),
            "227029" replies answer,
        )
        return ObdClient(transport).also { it.connect() } to transport
    }

    @Test
    fun aMultiFrameAnswerIsReturnedRawAndTheAdapterGoesBackToTheWholeVehicle() = runTest {
        val (client, transport) = connected(recorded)
        val before = transport.sent.size
        val result = client.readHonda(fuel) as HondaReadResult.Ok
        assertEquals(54, result.data.size)
        assertEquals(listOf(0x0E, 0x74), result.data.subList(12, 14))
        assertEquals(listOf("ATSHDA60F1", "ATCRA18DAF160", "227029", "ATSHDB33F1", "ATCRA"), transport.sent.drop(before))
    }

    @Test
    fun refusalAndSilenceAreToldApart() = runTest {
        assertEquals(HondaReadResult.Negative(0x31), connected(elmText("18 DA F1 60 03 7F 22 31")).first.readHonda(fuel))
        assertEquals(HondaReadResult.NoResponse, connected(elmText("NO DATA")).first.readHonda(fuel))
    }

    @Test
    fun aLostFrameIsAnErrorNotData() = runTest {
        val cut = elmText("18 DA F1 60 10 39 62 70 29 8F FC 00", "18 DA F1 60 22 0E 74 0E 74 0E 74 00")
        expectThrows<ObdProtocolException> { connected(cut).first.readHonda(fuel) }
    }

    @Test
    fun nothingIsSentOutsideTheListOrOnElevenBitCan() = runTest {
        val (client, transport) = connected(recorded)
        val before = transport.sent.size
        expectThrows<IllegalArgumentException> { client.readHonda(HondaRead(0x60, 0xF190)) }
        expectThrows<IllegalArgumentException> { client.readHonda(HondaRead(0x28, 0x7029)) }
        assertEquals(before, transport.sent.size)
        val (other, wire) = connected(recorded, protocol = "A6")
        expectThrows<ObdProtocolException> { other.readHonda(fuel) }
        assertTrue(wire.sent.none { it.startsWith("22") })
    }
}
