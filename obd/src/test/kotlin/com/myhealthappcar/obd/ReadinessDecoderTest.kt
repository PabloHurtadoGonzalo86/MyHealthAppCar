package com.myhealthappcar.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadinessDecoderTest {

    private fun triples(status: ReadinessStatus) = status.monitors.map { Triple(it.name, it.supported, it.complete) }

    @Test
    fun datasheetExample410181076504() {
        // 41 01 81 07 65 04 (datasheet p. 35): A=81 MIL on + 1 code; B=07 misfire/fuel/components available and complete;
        // C=65 = 0110 0101 available: catalyst, evap, O2 sensor, O2 heater; D=04: only the evap monitor is incomplete.
        val status = ReadinessDecoder.decode(0x81, 0x07, 0x65, 0x04)
        assertTrue(status.milOn)
        assertEquals(1, status.dtcCount)
        assertFalse(status.compressionIgnition)
        assertEquals(
            listOf(
                Triple("Fallos de encendido (misfire)", true, true),
                Triple("Sistema de combustible", true, true),
                Triple("Componentes", true, true),
                Triple("Catalizador", true, true),
                Triple("Catalizador calefactado", false, false),
                Triple("Sistema evaporativo", true, false),
                Triple("Aire secundario", false, false),
                Triple("Filtro de partículas de gasolina (GPF)", false, false),
                Triple("Sensor de oxígeno", true, true),
                Triple("Calefactor del sensor de oxígeno", true, true),
                Triple("EGR y/o VVT", false, false),
            ),
            triples(status),
        )
    }

    @Test
    fun milOffAndCountMask() {
        val off = ReadinessDecoder.decode(0x00, 0x00, 0x00, 0x00)
        assertFalse(off.milOn)
        assertEquals(0, off.dtcCount)
        val max = ReadinessDecoder.decode(0xFF, 0x00, 0x00, 0x00)
        assertTrue(max.milOn)
        assertEquals(127, max.dtcCount)
        val three = ReadinessDecoder.decode(0x03, 0x00, 0x00, 0x00)
        assertFalse(three.milOn)
        assertEquals(3, three.dtcCount)
    }

    @Test
    fun anUnsupportedMonitorIsNeverComplete() {
        // completeness bits are all 0 ("complete") but nothing is available
        val status = ReadinessDecoder.decode(0x00, 0x00, 0x00, 0x00)
        assertTrue(status.monitors.none { it.supported })
        assertTrue(status.monitors.none { it.complete })
        // completeness bits set for unavailable tests change nothing
        val noisy = ReadinessDecoder.decode(0x00, 0x70, 0x00, 0xFF)
        assertTrue(noisy.monitors.none { it.supported || it.complete })
    }

    @Test
    fun completenessBitsAreInverted() {
        // B: availability bits 0-2 set, completeness bits 4, 5, 6 set = all three incomplete
        val incomplete = ReadinessDecoder.decode(0x00, 0x77, 0x00, 0x00)
        assertEquals(listOf(true, true, true), incomplete.monitors.take(3).map { it.supported })
        assertEquals(listOf(false, false, false), incomplete.monitors.take(3).map { it.complete })
        // each common test has its own completeness bit: 4 misfire, 5 fuel, 6 components
        val onlyFuel = ReadinessDecoder.decode(0x00, 0x27, 0x00, 0x00)
        assertEquals(listOf(true, false, true), onlyFuel.monitors.take(3).map { it.complete })
    }

    @Test
    fun compressionIgnitionUsesTheOtherMapping() {
        // B=1F: availability 0-2, B3=1 diesel, B4 set = misfire incomplete; C=0B: NMHC, NOx/SCR, boost available; D=02: NOx/SCR incomplete
        val status = ReadinessDecoder.decode(0x00, 0x1F, 0x0B, 0x02)
        assertTrue(status.compressionIgnition)
        assertEquals(
            listOf(
                Triple("Fallos de encendido (misfire)", true, false),
                Triple("Sistema de combustible", true, true),
                Triple("Componentes", true, true),
                Triple("Catalizador NMHC", true, true),
                Triple("Monitor NOx/SCR", true, false),
                Triple("Presión de sobrealimentación", true, true),
                Triple("Sensor de gases de escape", false, false),
                Triple("Filtro de partículas (PM)", false, false),
                Triple("EGR y/o VVT", false, false),
            ),
            triples(status),
        )
    }

    @Test
    fun allSparkMonitorsSupportedAndComplete() {
        val status = ReadinessDecoder.decode(0x00, 0x07, 0xFF, 0x00)
        assertEquals(11, status.monitors.size)
        assertTrue(status.monitors.all { it.supported && it.complete })
    }

    @Test
    fun mergingASingleAnswerKeepsIt() {
        val status = ReadinessDecoder.decode(0x81, 0x07, 0x65, 0x04)
        assertEquals(status, ReadinessDecoder.merge(listOf(status)))
    }

    @Test
    fun mergeRaisesTheMilWhenAnyEcuDoesAndAddsUpTheCodes() {
        val off = ReadinessDecoder.decode(0x02, 0x00, 0x00, 0x00)
        val on = ReadinessDecoder.decode(0x81, 0x00, 0x00, 0x00)
        for (answers in listOf(listOf(off, on), listOf(on, off))) {
            val merged = ReadinessDecoder.merge(answers)
            assertTrue(merged.milOn)
            assertEquals(3, merged.dtcCount)
        }
        assertFalse(ReadinessDecoder.merge(listOf(off, off)).milOn)
    }

    @Test
    fun aMergedMonitorIsCompleteOnlyWhenEveryEcuThatSupportsItSaysSo() {
        // first: misfire, fuel, components, catalyst and evaporative system, all complete
        val first = ReadinessDecoder.decode(0x00, 0x07, 0x05, 0x00)
        // other: only misfire (incomplete, B4) and evaporative system (incomplete, D2)
        val other = ReadinessDecoder.decode(0x00, 0x11, 0x04, 0x04)
        for (answers in listOf(listOf(first, other), listOf(other, first))) {
            val merged = ReadinessDecoder.merge(answers).monitors.associate { it.name to (it.supported to it.complete) }
            assertEquals(true to false, merged["Fallos de encendido (misfire)"])
            assertEquals(true to true, merged["Sistema de combustible"])
            assertEquals(true to true, merged["Componentes"])
            assertEquals(true to true, merged["Catalizador"])
            assertEquals(false to false, merged["Catalizador calefactado"])
            assertEquals(true to false, merged["Sistema evaporativo"])
        }
    }

    @Test
    fun mergeKeepsTheOrderOfFirstAppearanceAndTheEngineTypeOfTheFirstAnswer() {
        val spark = ReadinessDecoder.decode(0x00, 0x00, 0x00, 0x00)
        val compression = ReadinessDecoder.decode(0x00, 0x08, 0x00, 0x00)
        val merged = ReadinessDecoder.merge(listOf(spark, compression))
        assertFalse(merged.compressionIgnition)
        assertEquals((spark.monitors + compression.monitors).map { it.name }.distinct(), merged.monitors.map { it.name })
        assertTrue(ReadinessDecoder.merge(listOf(compression, spark)).compressionIgnition)
    }
}
