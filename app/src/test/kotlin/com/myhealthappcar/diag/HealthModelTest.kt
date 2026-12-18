package com.myhealthappcar.diag

import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.obd.DtcCategory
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

    @Test
    fun faultsAreSingularOrPlural() {
        val one = HealthModel.systems(ObdSnapshot(stored = listOf(dtc("P0300")))).first { it.id == SystemId.MOTOR }
        assertEquals("1 fallo", one.value)
        assertEquals(HealthLevel.FALLO, one.level)
        val two = HealthModel.systems(ObdSnapshot(stored = listOf(dtc("P0300"), dtc("P0301")))).first { it.id == SystemId.MOTOR }
        assertEquals("2 fallos", two.value)
    }
}
