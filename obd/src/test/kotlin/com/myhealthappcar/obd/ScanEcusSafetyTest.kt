package com.myhealthappcar.obd

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The library must never put anything on the bus that could write, clear, reset or unlock an ECU. These tests record the
 * exact text the client sends through a [RecordingTransport] (wrapped around the simulator) and check it.
 */
class ScanEcusSafetyTest {

    /**
     * Service ids that write, clear, reset, unlock or transfer data: SAE J1979 service 04 (clear emergency-related DTCs)
     * and the UDS services 0x11 ECUReset, 0x14 ClearDiagnosticInformation, 0x27 SecurityAccess, 0x2E WriteDataByIdentifier,
     * 0x2F InputOutputControlByIdentifier, 0x31 RoutineControl and 0x34-0x37 (download / upload / transfer data / exit).
     */
    private val forbiddenServiceIds = setOf(0x04, 0x11, 0x14, 0x27, 0x2E, 0x2F, 0x31, 0x34, 0x35, 0x36, 0x37)

    private val allowedAtPrefixes = listOf("ATSH", "ATCRA", "ATST")

    private suspend fun connected(
        scenario: SimulatedScenario = SimulatedScenario.WITH_SAMPLE_FAULTS,
        addressing: SimulatedAddressing = SimulatedAddressing.ELEVEN_BIT,
    ): Pair<ObdClient, RecordingTransport> {
        val transport = RecordingTransport(SimulatedElmTransport(scenario, addressing))
        val client = ObdClient(transport)
        client.connect()
        return client to transport
    }

    private fun assertOnlyScanCommands(commands: List<String>) {
        assertTrue(commands.isNotEmpty())
        for (command in commands) {
            val request = requestBytes(command)
            if (request == null) {
                assertTrue("not an AT command: $command", command.startsWith("AT"))
                assertTrue("unexpected AT command: $command", allowedAtPrefixes.any { command.startsWith(it) })
            } else {
                assertTrue("not on the read-only allow-list: $command", ReadOnlyGuard.isAllowed(request))
                assertTrue("scan sent $command", command == "3E00" || command == "0100")
                assertFalse("forbidden service in $command", request[0] in forbiddenServiceIds)
            }
        }
    }

    @Test
    fun scanOfTheWholeIsoRangeSendsOnlyTesterPresentAndMode01Pid00() = runTest {
        val (client, transport) = connected()
        val before = transport.log.size
        client.scanEcus(ObdClient.WIDE_SCAN_RANGE)
        val scan = transport.log.drop(before)
        assertOnlyScanCommands(scan)
        // 3E00 and 0100 once per candidate, except the functional id 0x7DF, which lies inside this range and is skipped
        val probed = ObdClient.WIDE_SCAN_RANGE.count() - 1
        assertEquals(probed, scan.count { it == "3E00" })
        assertEquals(probed, scan.count { it == "0100" })
        assertEquals(1, scan.count { it == "ATSH7DF" }) // only the restore at the end, never as a probe
    }

    @Test
    fun scanOfEveryPossible11BitIdStaysReadOnly() = runTest {
        val (client, transport) = connected()
        val before = transport.log.size
        client.scanEcus(0x000..0x7FF)
        val scan = transport.log.drop(before)
        assertOnlyScanCommands(scan)
        // the functional id 0x7DF is never probed: ATSH7DF only appears once, when the adapter is restored at the end
        assertEquals(1, scan.count { it == "ATSH7DF" })
        assertEquals(scan.lastIndex - 2, scan.indexOf("ATSH7DF"))
    }

    @Test
    fun scanOfTheDefaultRangeAndOfADescendingRangeStaysReadOnly() = runTest {
        val (client, transport) = connected()
        val before = transport.log.size
        client.scanEcus()
        client.scanEcus(0x7EF downTo 0x7E0)
        assertOnlyScanCommands(transport.log.drop(before))
    }

    @Test
    fun scanRestoresTheAdapterAtTheEnd() = runTest {
        val (client, transport) = connected()
        client.scanEcus(0x7DE..0x7E1)
        assertEquals(listOf("ATSH7DF", "ATCRA", "ATST00"), transport.log.takeLast(3))
    }

    @Test
    fun fullTwentyNineBitScanSendsOnlyTesterPresentAndOneFunctionalMode01Pid00() = runTest {
        val (client, transport) = connected(addressing = SimulatedAddressing.TWENTY_NINE_BIT)
        val before = transport.log.size
        client.scanEcus()
        val scan = transport.log.drop(before)
        assertOnlyScanCommands(scan)
        // the 256 addresses 00..FF without F1, which is the tester itself
        assertEquals(255, scan.count { it == "3E00" })
        assertEquals(1, scan.count { it == "0100" })
        assertFalse("ATSHDAF1F1" in scan)
        assertFalse("ATSH7DF" in scan)
        assertEquals(1, scan.count { it == "ATSHDB33F1" })
        assertEquals(listOf("ATSHDB33F1", "ATCRA", "ATST00"), scan.takeLast(3))
    }

    @Test
    fun everyCommandOfEveryPublicOperationIsAllowedByTheGuard() = runTest {
        val elevenBit = listOf(EcuAddress(0x7E0, 0x7E8), EcuAddress(0x7E1, 0x7E9), EcuAddress(0x7A0, 0x7A8), EcuAddress(0x7B0, 0x7B8))
        val twentyNineBit = listOf(0x10, 0x1E, 0x28, 0x53).map { EcuAddress(0x18DA00F1 or (it shl 8), 0x18DAF100 or it) }
        for (addressing in SimulatedAddressing.entries) {
            for (scenario in SimulatedScenario.entries) {
                val (client, transport) = connected(scenario, addressing)
                client.supportedPids()
                for (pid in 0..0xFF) client.readPid(pid)
                client.readiness()
                for (kind in DtcKind.entries) {
                    client.readDtcs(kind)
                    client.readDtcReport(kind)
                }
                client.readVin()
                val addresses = if (addressing == SimulatedAddressing.ELEVEN_BIT) elevenBit else twentyNineBit
                for (address in addresses) client.readUdsDtcs(address)
                client.scanEcus()
                client.close()

                val vehicleRequests = transport.log.mapNotNull { requestBytes(it) }
                assertTrue(vehicleRequests.size > 100)
                for (request in vehicleRequests) {
                    assertTrue("$addressing $scenario: $request", ReadOnlyGuard.isAllowed(request))
                    assertFalse("$addressing $scenario: $request", request[0] in forbiddenServiceIds)
                }
                // only these shapes: 01 xx, 09 xx, 03, 07, 0A, 19 02 FF, 3E 00
                val serviceIds = vehicleRequests.map { it[0] }.toSet()
                assertEquals(setOf(0x01, 0x09, 0x03, 0x07, 0x0A, 0x19, 0x3E), serviceIds)
                assertTrue(transport.log.none { it.uppercase().startsWith("04") })
            }
        }
    }

    @Test
    fun theClientOffersNoWayToSendRawText() {
        // every public member of ObdClient takes typed arguments: no String command can be passed in
        for (method in ObdClient::class.java.methods.filter { !it.isSynthetic }) {
            val parameters = method.parameterTypes.filter { it != kotlin.coroutines.Continuation::class.java }
            assertFalse("${method.name} takes a String", parameters.any { it == String::class.java })
        }
    }

    @Test
    fun theGuardRejectsWhatTheScanMustNeverSend() = runTest {
        for (sid in forbiddenServiceIds) {
            assertFalse("sid ${sid.toHex2()}", ReadOnlyGuard.isAllowed(listOf(sid)))
            assertFalse("sid ${sid.toHex2()}", ReadOnlyGuard.isAllowed(listOf(sid, 0x00)))
            assertFalse("sid ${sid.toHex2()}", ReadOnlyGuard.isAllowed(listOf(sid, 0x01, 0xFF, 0x00)))
            expectThrows<ObdProtocolException> { ReadOnlyGuard.enforce(listOf(sid, 0x00)) }
        }
    }
}
