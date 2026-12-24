package com.myhealthappcar.diag

import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.obd.DtcCategory
import com.myhealthappcar.obd.EcuAddress
import com.myhealthappcar.obd.EcuInfo
import com.myhealthappcar.obd.PidReading
import com.myhealthappcar.obd.ReadinessStatus
import com.myhealthappcar.ui.model.HealthLevel
import com.myhealthappcar.ui.model.SystemId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HealthModelTest {
    private fun dtc(code: String, category: DtcCategory = DtcCategory.POWERTRAIN) = Dtc(code, category, isGeneric = true)

    private fun readiness(milOn: Boolean = false) = ReadinessStatus(milOn = milOn, dtcCount = 0, monitors = emptyList())

    @Test
    fun withoutDataThereIsNoScore() {
        val result = HealthModel.score(ObdSnapshot())
        assertNull(result.score)
        assertEquals(HealthLevel.SIN_DATOS, result.level)
    }

    @Test
    fun cleanCarScores100AndIsOk() {
        val snapshot = ObdSnapshot(readiness = readiness(), stored = emptyList(), pending = emptyList())
        val result = HealthModel.score(snapshot)
        assertEquals(100, result.score)
        assertEquals(HealthLevel.OK, result.level)
    }

    @Test
    fun storedCodeCostsTenAndNeedsAttention() {
        val snapshot = ObdSnapshot(readiness = readiness(), stored = listOf(dtc("P0300")))
        val result = HealthModel.score(snapshot)
        assertEquals(90, result.score)
        assertEquals(HealthLevel.ATENCION, result.level)
    }

    @Test
    fun milAndManyCodesBecomeFailure() {
        val stored = listOf(dtc("P0300"), dtc("P0301"), dtc("P0302"), dtc("P0303"), dtc("P0304"))
        val result = HealthModel.score(ObdSnapshot(readiness = readiness(milOn = true), stored = stored))
        // 100 - 25 (MIL) - 40 (cap de almacenados) = 35
        assertEquals(35, result.score)
        assertEquals(HealthLevel.FALLO, result.level)
    }

    @Test
    fun pendingCodeAlreadyStoredIsNotCountedTwice() {
        val snapshot = ObdSnapshot(stored = listOf(dtc("P0300")), pending = listOf(dtc("P0300"), dtc("P0420")))
        // 100 - 10 (P0300 almacenado) - 4 (P0420 pendiente) = 86
        assertEquals(86, HealthModel.score(snapshot).score)
    }

    @Test
    fun codesAreGroupedBySaeRange() {
        assertEquals(SystemId.MOTOR, HealthModel.systemOf(dtc("P0301")))
        assertEquals(SystemId.EMISIONES, HealthModel.systemOf(dtc("P0420")))
        assertEquals(SystemId.TRANSMISION, HealthModel.systemOf(dtc("P0730")))
        assertEquals(SystemId.BATERIA_HIBRIDA, HealthModel.systemOf(dtc("P0A80")))
        assertEquals(SystemId.MOTOR, HealthModel.systemOf(dtc("P1234")))
        assertEquals(SystemId.FRENOS_ABS, HealthModel.systemOf(dtc("C0035", DtcCategory.CHASSIS)))
        assertEquals(SystemId.AIRBAGS_SRS, HealthModel.systemOf(dtc("B0001", DtcCategory.BODY)))
        assertNull(HealthModel.systemOf(dtc("U0100", DtcCategory.NETWORK)))
    }

    @Test
    fun systemsNeverClaimHealthForUnobservedModules() {
        val snapshot = ObdSnapshot(readiness = readiness(), stored = emptyList(), pending = emptyList())
        val cards = HealthModel.systems(snapshot).associateBy { it.id }
        assertEquals(HealthLevel.SIN_DATOS, cards.getValue(SystemId.FRENOS_ABS).level)
        assertEquals(HealthLevel.SIN_DATOS, cards.getValue(SystemId.AIRBAGS_SRS).level)
        assertEquals(HealthLevel.OK, cards.getValue(SystemId.EMISIONES).level)
        assertEquals("0 fallos", cards.getValue(SystemId.TRANSMISION).value)
    }

    @Test
    fun engineCardShowsCoolantTemperatureWhenAvailable() {
        val snapshot = ObdSnapshot(
            readiness = readiness(),
            stored = emptyList(),
            readings = mapOf(0x05 to PidReading(0x05, "Temperatura del refrigerante", 88.0, "°C")),
        )
        val engine = HealthModel.systems(snapshot).first { it.id == SystemId.MOTOR }
        assertEquals("88 °C", engine.value)
        assertEquals(HealthLevel.OK, engine.level)
    }

    private fun cards(snapshot: ObdSnapshot) = HealthModel.systems(snapshot).associateBy { it.id }

    private val measured = mapOf(
        0x05 to PidReading(0x05, "Temperatura del refrigerante", 88.0, "°C"),
        0x5B to PidReading(0x5B, "Batería híbrida", 62.0, "%"),
    )

    @Test
    fun withoutTheStoredListNoCardIsOk() {
        val snapshot = ObdSnapshot(readiness = readiness(), pending = emptyList(), permanent = emptyList())
        val cards = cards(snapshot)
        assertEquals(emptyList<SystemId>(), cards.values.filter { it.level == HealthLevel.OK }.map { it.id })
        assertEquals("—", cards.getValue(SystemId.TRANSMISION).value)
        assertEquals("—", cards.getValue(SystemId.EMISIONES).value)
        assertEquals("—", cards.getValue(SystemId.MOTOR).value)
        assertEquals("—", cards.getValue(SystemId.BATERIA_HIBRIDA).value)
    }

    @Test
    fun measuredValuesAreStillShownWithoutTheStoredList() {
        val cards = cards(ObdSnapshot(readings = measured, readiness = readiness()))
        assertEquals("88 °C", cards.getValue(SystemId.MOTOR).value)
        assertEquals(HealthLevel.SIN_DATOS, cards.getValue(SystemId.MOTOR).level)
        assertEquals("62 %", cards.getValue(SystemId.BATERIA_HIBRIDA).value)
        assertEquals(HealthLevel.SIN_DATOS, cards.getValue(SystemId.BATERIA_HIBRIDA).level)
    }

    @Test
    fun measuredValuesAreOkOnceTheStoredListAnswered() {
        val cards = cards(ObdSnapshot(readings = measured, stored = emptyList()))
        assertEquals(HealthLevel.OK, cards.getValue(SystemId.MOTOR).level)
        assertEquals(HealthLevel.OK, cards.getValue(SystemId.BATERIA_HIBRIDA).level)
        assertEquals(HealthLevel.OK, cards.getValue(SystemId.TRANSMISION).level)
        assertEquals(HealthLevel.OK, cards.getValue(SystemId.EMISIONES).level)
    }

    @Test
    fun hybridBatteryWithoutItsPidStaysWithoutData() {
        val card = cards(ObdSnapshot(stored = emptyList())).getValue(SystemId.BATERIA_HIBRIDA)
        assertEquals(HealthLevel.SIN_DATOS, card.level)
    }

    @Test
    fun milOnIsShownEvenWithoutTheStoredList() {
        val card = cards(ObdSnapshot(readiness = readiness(milOn = true))).getValue(SystemId.EMISIONES)
        assertEquals(HealthLevel.ATENCION, card.level)
        assertEquals("MIL encendido", card.value)
    }

    private val clean = ObdSnapshot(readiness = readiness(), stored = emptyList(), pending = emptyList())

    private fun scanned(faults: Int?, vararg codes: String) = EcuScanEntry(
        EcuInfo(EcuAddress(0x18DA28F1, 0x18DAF128), respondedToObd = false, respondedToUds = true, knownName = null),
        faults,
        codes.toSet(),
    )

    @Test
    fun faultsFoundByTheScanAreNeverAllGood() {
        val result = HealthModel.score(clean, listOf(scanned(2), scanned(0), scanned(null)))
        assertEquals(90, result.score)
        assertEquals(HealthLevel.ATENCION, result.level)
        assertEquals(90, HealthModel.score(ObdSnapshot(), listOf(scanned(1))).score)
    }

    @Test
    fun theLabelSaysWhenTheFaultsComeOnlyFromTheScan() {
        assertEquals("Fallos en el auto-escaneo", HealthModel.score(clean, listOf(scanned(1))).label)
        assertEquals("Requiere atención", HealthModel.score(clean.copy(stored = listOf(dtc("P0300"))), listOf(scanned(1))).label)
    }

    @Test
    fun anEcuWhoseCodesCouldNotBeReadIsNotAllInOrder() {
        assertEquals("Sin fallos en lo leído", HealthModel.score(clean, listOf(scanned(0))).label)
        assertEquals("Sin códigos almacenados", HealthModel.score(clean, listOf(scanned(0), scanned(null))).label)
    }

    @Test
    fun aScanWithoutFaultsChangesNothing() {
        assertEquals(100, HealthModel.score(clean, listOf(scanned(0), scanned(null))).score)
        assertNull(HealthModel.score(ObdSnapshot(), listOf(scanned(0))).score)
    }

    @Test
    fun scannedFaultsDoNotCountTwiceWhenThereAreObdCodes() {
        val snapshot = clean.copy(stored = listOf(dtc("P0300")))
        assertEquals(HealthModel.score(snapshot), HealthModel.score(snapshot, listOf(scanned(1, "P0300"))))
    }

    @Test
    fun scannedFaultsThatObdDidNotGiveCountEvenWithObdCodes() {
        val snapshot = clean.copy(stored = listOf(dtc("P0300")))
        val result = HealthModel.score(snapshot, listOf(scanned(2, "P0300", "C1234"), scanned(1, "B1000")))
        assertEquals(70, result.score)
        assertEquals("Requiere atención", result.label)
    }

    @Test
    fun scannedFaultsAreNotAddedWhenTheStoredListIsMissing() {
        val snapshot = ObdSnapshot(readiness = readiness().copy(dtcCount = 2))
        assertEquals(HealthModel.score(snapshot), HealthModel.score(snapshot, listOf(scanned(1, "P0300"))))
    }

    @Test
    fun withoutThePendingListItIsNotAllInOrder() {
        assertEquals("Sin fallos en lo leído", HealthModel.score(clean).label)
        assertEquals("Sin códigos almacenados", HealthModel.score(clean.copy(pending = null)).label)
    }

    @Test
    fun cleanMonitorsWithoutTheStoredListDoNotScore() {
        val snapshot = ObdSnapshot(readiness = readiness(), pending = emptyList(), permanent = emptyList())
        val result = HealthModel.score(snapshot)
        assertNull(result.score)
        assertEquals(HealthLevel.SIN_DATOS, result.level)
    }

    @Test
    fun milWithoutTheStoredListStillScoresAsAProblem() {
        val result = HealthModel.score(ObdSnapshot(readiness = readiness(milOn = true)))
        assertEquals(75, result.score)
        assertEquals(HealthLevel.ATENCION, result.level)
    }

    @Test
    fun twoEmptySecondaryListsAloneDoNotScore() {
        val result = HealthModel.score(ObdSnapshot(pending = emptyList(), permanent = emptyList()))
        assertNull(result.score)
        assertEquals(HealthLevel.SIN_DATOS, result.level)
    }

    @Test
    fun aCodeInASecondaryListIsEnoughToScore() {
        assertEquals(96, HealthModel.score(ObdSnapshot(pending = listOf(dtc("P0300")))).score)
        assertEquals(90, HealthModel.score(ObdSnapshot(permanent = listOf(dtc("P0300")))).score)
    }

    @Test
    fun faultsAreSingularOrPlural() {
        val one = HealthModel.systems(ObdSnapshot(stored = listOf(dtc("P0300")))).first { it.id == SystemId.MOTOR }
        assertEquals("1 fallo", one.value)
        assertEquals(HealthLevel.FALLO, one.level)
        val two = HealthModel.systems(ObdSnapshot(stored = listOf(dtc("P0300"), dtc("P0301")))).first { it.id == SystemId.MOTOR }
        assertEquals("2 fallos", two.value)
    }
}
