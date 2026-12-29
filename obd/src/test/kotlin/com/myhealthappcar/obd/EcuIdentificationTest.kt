package com.myhealthappcar.obd

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EcuIdentificationTest {
    private val ecu = EcuAddress(0x18DAE5F1, 0x18DAF1E5)

    /** `57114-T5R-L020` plus two 00, an answer listed in opendbc for another Honda, split as ISO 15765-2 does. */
    private val answer = elmText(
        "18 DA F1 E5 10 13 62 F1 81 35 37 31", "18 DA F1 E5 21 31 34 2D 54 35 52 2D", "18 DA F1 E5 22 4C 30 32 30 00 00 00",
    )

    private suspend fun connected(vararg replies: String?, protocol: String = "A7"): Pair<ObdClient, ScriptedTransport> {
        val bitmap = if (protocol == "A7") "18 DA F1 0E 06 41 00 BE 1F A8 13" else "7E8 06 41 00 BE 1F A8 13"
        val transport = ScriptedTransport("ATDPN" replies "$protocol\r\r", "0100" replies elmText(bitmap), "22F181".repliesInOrder(*replies))
        return ObdClient(transport).also { it.connect() } to transport
    }

    @Test
    fun thePartNumberIsReadAndTheAdapterGoesBackToTheWholeVehicle() = runTest {
        val (client, transport) = connected(answer)
        val before = transport.sent.size
        val result = client.readIdentification(ecu, 0xF181) as HondaReadResult.Ok
        assertEquals("57114-T5R-L020", EcuIdentification.text(result.data))
        assertEquals(listOf("ATSHDAE5F1", "ATCRA18DAF1E5", "22F181", "ATSHDB33F1", "ATCRA"), transport.sent.drop(before))
    }

    @Test
    fun aPendingAnswerIsAskedForAgainAtMostTwice() = runTest {
        val pending = elmText("18 DA F1 E5 03 7F 22 78")
        val (client, transport) = connected(pending, answer)
        assertTrue(client.readIdentification(ecu, 0xF181) is HondaReadResult.Ok)
        assertEquals(2, transport.sent.count { it == "22F181" })
        val (stuck, wire) = connected(pending, pending, pending)
        assertEquals(HondaReadResult.Negative(0x78), stuck.readIdentification(ecu, 0xF181))
        assertEquals(3, wire.sent.count { it == "22F181" })
    }

    @Test
    fun refusalAndSilenceAreToldApart() = runTest {
        val refused = connected(elmText("18 DA F1 E5 03 7F 22 11")).first
        assertEquals(HondaReadResult.Negative(0x11), refused.readIdentification(ecu, 0xF181))
        assertEquals(HondaReadResult.NoResponse, connected(elmText("NO DATA")).first.readIdentification(ecu, 0xF181))
        // Another ECU's answer is not this one's.
        val other = connected(elmText("18 DA F1 B0 05 62 F1 81 41 42")).first
        assertEquals(HondaReadResult.NoResponse, other.readIdentification(ecu, 0xF181))
    }

    @Test
    fun nothingIsSentForTheVinNorOnElevenBitCan() = runTest {
        val (client, transport) = connected(answer)
        val before = transport.sent.size
        expectThrows<IllegalArgumentException> { client.readIdentification(ecu, 0xF190) }
        expectThrows<IllegalArgumentException> { client.readIdentification(ecu, 0x7029) }
        expectThrows<IllegalArgumentException> { client.readIdentification(EcuAddress(0x18DAE5F1, 0x18DAF1B3), 0xF181) }
        assertEquals(before, transport.sent.size)
        val (eleven, wire) = connected(answer, protocol = "A6")
        expectThrows<ObdProtocolException> { eleven.readIdentification(EcuAddress(0x7E0, 0x7E8), 0xF181) }
        assertTrue(wire.sent.none { it.startsWith("22") })
    }

    @Test
    fun onlyPlainTextIsShown() {
        assertEquals("AB-1", EcuIdentification.text("AB-1".map { it.code } + listOf(0, 0)))
        assertNull(EcuIdentification.text(listOf(0x01, 0x41, 0x42)))
        assertNull(EcuIdentification.text(listOf(0x41, 0xFF)))
        assertNull(EcuIdentification.text(listOf(0, 0)))
        assertNull(EcuIdentification.text(listOf(0x20, 0x20)))
        assertNull(EcuIdentification.text(emptyList()))
    }
}
