package com.myhealthappcar.obd

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * The real ObdClient (and the real parser) against [SimulatedElmTransport], once with 11-bit and once with 29-bit CAN
 * identifiers; all data is simulated sample data.
 */
@RunWith(Parameterized::class)
class ObdClientSimulatorTest(private val addressing: SimulatedAddressing) {

    private val extended = addressing == SimulatedAddressing.TWENTY_NINE_BIT

    private fun transport(scenario: SimulatedScenario = SimulatedScenario.HEALTHY) = SimulatedElmTransport(scenario, addressing)

    private suspend fun client(scenario: SimulatedScenario = SimulatedScenario.HEALTHY): ObdClient =
        ObdClient(transport(scenario)).also { it.connect() }

    /** An 11-bit pair (response id = request id + 8) or, on 29 bit, the pair of the ECU address [ecu]. */
    private fun address(elevenBitRequestId: Int, ecu: Int): EcuAddress =
        if (extended) {
            EcuAddress(0x18DA00F1 or (ecu shl 8), 0x18DAF100 or ecu)
        } else {
            EcuAddress(elevenBitRequestId, elevenBitRequestId + 8)
        }

    private val engine = address(0x7E0, SimulatedElmTransport.ENGINE_ECU_ADDRESS_29_BIT)
    private val second = address(0x7E1, SimulatedElmTransport.SECOND_ECU_ADDRESS_29_BIT)
    private val udsPending =
        address(SimulatedElmTransport.UDS_ONLY_PENDING_REQUEST_ID, SimulatedElmTransport.UDS_ONLY_PENDING_ECU_ADDRESS_29_BIT)
    private val udsNegative =
        address(SimulatedElmTransport.UDS_ONLY_NEGATIVE_REQUEST_ID, SimulatedElmTransport.UDS_ONLY_NEGATIVE_ECU_ADDRESS_29_BIT)
    private val absent = address(0x7C0, 0x40)

    @Test
    fun connectReportsTheSimulatedAdapter() = runTest {
        val info = ObdClient(transport()).connect()
        val expected = if (extended) {
            AdapterInfo("ELM327 v2.2 (SIMULADOR)", "ISO 15765-4 CAN (29 bit ID, 500 kbaud)", "7")
        } else {
            AdapterInfo("ELM327 v2.2 (SIMULADOR)", "ISO 15765-4 CAN (11 bit ID, 500 kbaud)", "6")
        }
        assertEquals(expected, info)
    }

    @Test
    fun supportedPidsAreTheUnionOfBothSimulatedEcus() = runTest {
        // engine ECU {01,04,05,0B,0C,0D,0F,10,11,1F,20,21,2F,33,40,42,46,4D,5C,5E,60,80,A0,A6} + second ECU {20,40,5B}
        val expected = setOf(
            0x01, 0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x1F, 0x20, 0x21, 0x2F, 0x33, 0x40, 0x42, 0x46, 0x4D,
            0x5B, 0x5C, 0x5E, 0x60, 0x80, 0xA0, 0xA6,
        )
        assertEquals(expected, client().supportedPids())
    }

    @Test
    fun liveValuesAreDecodedAndVaryBetweenRequests() = runTest {
        val client = client()
        val first = client.readPid(0x0C)!!
        assertEquals("rpm", first.unit)
        assertEquals(1000.0, first.value, 1e-9) // t = 0: 1000 rpm
        val next = client.readPid(0x0C)!!
        assertEquals(4709 / 4.0, next.value, 1e-9) // t = 1: 4709 quarter-rpm (hand computed in SimulatedElmTransportTest)
        assertTrue(first.value != next.value)
    }

    @Test
    fun theSecondEcuAnswersThePackLifePid() = runTest {
        val reading = client().readPid(0x5B)!!
        // t = 0: 62 % -> byte round(62 * 255 / 100) = 158 -> 158 * 100 / 255 = 61.96 %
        assertEquals(158 * 100.0 / 255.0, reading.value, 1e-9)
        assertEquals("%", reading.unit)
    }

    @Test
    fun everySupportedPidThatCanBeDecodedIsReadable() = runTest {
        val client = client()
        val readable = client.supportedPids().intersect(PidTable.knownPids)
        assertTrue(readable.size > 15)
        for (pid in readable) {
            val reading = client.readPid(pid)
            assertNotNull("PID ${pid.toHex2()}", reading)
            assertTrue("PID ${pid.toHex2()} = ${reading!!.value}", reading.value.isFinite())
        }
    }

    @Test
    fun valuesAreInPlausibleRanges() = runTest {
        val client = client()
        val ranges = mapOf(
            0x04 to 0.0..100.0, 0x05 to 0.0..120.0, 0x0B to 0.0..255.0, 0x0C to 0.0..7000.0, 0x0D to 0.0..200.0,
            0x11 to 0.0..100.0, 0x2F to 0.0..100.0, 0x42 to 11.0..15.0, 0x46 to -40.0..60.0, 0x5C to 0.0..150.0,
        )
        repeat(20) {
            for ((pid, range) in ranges) {
                val value = client.readPid(pid)!!.value
                assertTrue("PID ${pid.toHex2()} = $value", value in range)
            }
        }
        assertEquals(12345.6, client.readPid(0xA6)!!.value, 1e-9)
        assertEquals(13.8, client.readPid(0x42)!!.value, 1e-9)
    }

    @Test
    fun aPidTheSimulatorDoesNotHaveIsNull() = runTest {
        assertNull(client().readPid(0x06))
    }

    @Test
    fun aPidWithoutFormulaIsAskedButGivesNoValues() = runTest {
        val client = client()
        assertEquals(emptyList<PidReading>(), client.readAllValues(0x01))
        assertEquals(listOf(0x0B), client.readAllValues(0x0B).map { it.pid })
    }

    @Test
    fun theAdapterMeasuresTheVoltageOfTheConnector() = runTest {
        assertEquals(12.4, client().adapterVoltage()!!, 1e-9)
    }

    @Test
    fun vehicleInfoIsLimitedToWhatTheCarDeclares() = runTest {
        val client = client()
        assertEquals(setOf(0x02), client.supportedVehicleInfo())
        assertTrue(client.probeVehicleInfo(0x02))
        assertFalse(client.probeVehicleInfo(0x04))
    }

    @Test
    fun readinessOfTheHealthyCar() = runTest {
        val status = client().readiness()
        assertFalse(status.milOn)
        assertEquals(0, status.dtcCount)
        assertTrue(status.monitors.filter { it.supported }.all { it.complete })
    }

    @Test
    fun readinessWithSampleFaults() = runTest {
        val status = client(SimulatedScenario.WITH_SAMPLE_FAULTS).readiness()
        assertTrue(status.milOn)
        assertEquals(3, status.dtcCount)
        val evap = status.monitors.single { it.name == "Sistema evaporativo" }
        assertTrue(evap.supported)
        assertFalse(evap.complete)
    }

    @Test
    fun healthyCarHasNoDtcsOfAnyKind() = runTest {
        val client = client()
        for (kind in DtcKind.entries) assertEquals(kind.toString(), emptyList<Dtc>(), client.readDtcs(kind))
        val report = client.readDtcReport(DtcKind.STORED)!!
        assertEquals(listOf(engine.responseId, second.responseId), report.respondingEcuIds)
    }

    @Test
    fun sampleFaultsAreReadForEveryKind() = runTest {
        val client = client(SimulatedScenario.WITH_SAMPLE_FAULTS)
        val stored = client.readDtcs(DtcKind.STORED)
        assertEquals(listOf("P0300", "P0301", "P0302", "U0100"), stored.map { it.code })
        assertEquals(
            listOf(DtcCategory.POWERTRAIN, DtcCategory.POWERTRAIN, DtcCategory.POWERTRAIN, DtcCategory.NETWORK),
            stored.map { it.category },
        )
        assertTrue(stored.all { it.isGeneric })
        assertEquals(listOf("P0303"), client.readDtcs(DtcKind.PENDING).map { it.code })
        assertEquals(listOf("P0300"), client.readDtcs(DtcKind.PERMANENT).map { it.code })
    }

    @Test
    fun vinIsTheSimulatedOne() = runTest {
        assertEquals("SIMULATED0000000X", client().readVin())
        assertEquals(SimulatedElmTransport.SIMULATED_VIN, client(SimulatedScenario.WITH_SAMPLE_FAULTS).readVin())
    }

    // ------------------------------------------------------------------ ECU scan

    private val wideScan: IntProgression = if (extended) 0x18DA00F1..0x18DA60F1 step 0x100 else 0x7A0..0x7E7

    private fun simulatedEcus(): List<EcuInfo> = listOf(
        EcuInfo(engine, respondedToObd = true, respondedToUds = true, knownName = UdsDefinitions.knownEcuName(engine.requestId)),
        EcuInfo(second, respondedToObd = true, respondedToUds = true, knownName = UdsDefinitions.knownEcuName(second.requestId)),
        EcuInfo(udsPending, respondedToObd = false, respondedToUds = true, knownName = null),
        EcuInfo(udsNegative, respondedToObd = false, respondedToUds = true, knownName = null),
    ).sortedBy { it.address.requestId }

    /** What a restore with the wrong header or receive filter would break. */
    private suspend fun assertStillUsable(client: ObdClient) {
        assertEquals("SIMULATED0000000X", client.readVin())
        assertEquals(listOf(engine.responseId, second.responseId), client.readDtcReport(DtcKind.STORED)!!.respondingEcuIds)
        assertNotNull(client.readPid(0x0C))
        assertNotNull(client.readPid(0x5B))
    }

    @Test
    fun scanFindsTheFourSimulatedEcus() = runTest {
        assertEquals(simulatedEcus(), client().scanEcus(wideScan))
    }

    @Test
    fun scanReportsProgress() = runTest {
        val progress = ArrayList<Pair<Int, Int>>()
        client().scanEcus(wideScan) { done, total -> progress += done to total }
        val total = wideScan.count()
        assertEquals(total, progress.size)
        assertEquals((1..total).toList(), progress.map { it.first })
        assertTrue(progress.all { it.second == total })
    }

    @Test
    fun theDefaultCandidatesCoverEverySimulatedEcu() = runTest {
        assertEquals(simulatedEcus(), client().scanEcus())
    }

    @Test
    fun theWideRangeOfTheProtocolFindsThemToo() = runTest {
        val range = if (extended) ObdClient.WIDE_SCAN_RANGE_29_BIT else ObdClient.WIDE_SCAN_RANGE
        assertEquals(simulatedEcus(), client().scanEcus(range))
    }

    @Test
    fun theAdapterIsUsableAgainAfterAScan() = runTest {
        val client = client()
        client.scanEcus(wideScan)
        assertStillUsable(client)
    }

    // ------------------------------------------------------------------ UDS

    @Test
    fun theAdapterIsUsableAgainAfterAUdsRead() = runTest {
        val client = client()
        client.readUdsDtcs(second)
        assertStillUsable(client)
    }

    @Test
    fun udsOnTheEngineEcuHealthy() = runTest {
        assertEquals(UdsDtcResult.Ok(emptyList(), 0xFF), client().readUdsDtcs(engine))
    }

    @Test
    fun udsOnTheEngineEcuWithSampleFaults() = runTest {
        val result = client(SimulatedScenario.WITH_SAMPLE_FAULTS).readUdsDtcs(engine) as UdsDtcResult.Ok
        assertEquals(listOf("P0300", "P0301", "P0302"), result.dtcs.map { it.code })
        assertEquals(listOf(0x09, 0x09, 0x08), result.dtcs.map { it.statusByte })
        assertEquals(setOf(UdsDtcStatusBit.TEST_FAILED, UdsDtcStatusBit.CONFIRMED_DTC), result.dtcs[0].statusBits)
        assertEquals(setOf(UdsDtcStatusBit.CONFIRMED_DTC), result.dtcs[2].statusBits)
        assertEquals(0xFF, result.availabilityMask)
    }

    @Test
    fun udsOnTheSecondEcu() = runTest {
        val result = client(SimulatedScenario.WITH_SAMPLE_FAULTS).readUdsDtcs(second) as UdsDtcResult.Ok
        assertEquals(listOf("U0100"), result.dtcs.map { it.code })
    }

    @Test
    fun udsResponsePendingIsHandledOnTheMadeUpEcu() = runTest {
        val faulty = client(SimulatedScenario.WITH_SAMPLE_FAULTS).readUdsDtcs(udsPending) as UdsDtcResult.Ok
        assertEquals(listOf("B1234"), faulty.dtcs.map { it.code })
        assertEquals(DtcCategory.BODY, faulty.dtcs.single().category)
        assertEquals(UdsDtcResult.Ok(emptyList(), 0xFF), client().readUdsDtcs(udsPending))
    }

    @Test
    fun udsNegativeResponseOnTheOtherMadeUpEcu() = runTest {
        val result = client().readUdsDtcs(udsNegative)
        assertEquals(UdsDtcResult.Negative(0x19, 0x22, "conditionsNotCorrect"), result)
    }

    @Test
    fun udsOnAnEcuThatDoesNotExistIsNoResponse() = runTest {
        assertEquals(UdsDtcResult.NoResponse, client().readUdsDtcs(absent))
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun addressings(): List<SimulatedAddressing> = SimulatedAddressing.entries
    }
}
