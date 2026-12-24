package com.myhealthappcar.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Expected values are computed by hand from the SAE J1979 formulas as printed in https://en.wikipedia.org/wiki/OBD-II_PIDs
 * (the arithmetic is written next to each row), never by calling the code under test.
 */
class PidTableTest {

    private class Case(val pid: Int, val data: List<Int>, val expected: Double, val unit: String, val arithmetic: String)

    private val cases = listOf(
        Case(0x04, listOf(0xFF), 100.0, "%", "100/255*255"),
        Case(0x04, listOf(0x00), 0.0, "%", "0"),
        Case(0x04, listOf(0x80), 100.0 * 128.0 / 255.0, "%", "100/255*128 = 50.196..."),
        Case(0x05, listOf(0x7B), 83.0, "°C", "123-40 (ELM327 datasheet example 41 05 7B = 83 C)"),
        Case(0x05, listOf(0x00), -40.0, "°C", "0-40"),
        Case(0x05, listOf(0xFF), 215.0, "°C", "255-40"),
        Case(0x06, listOf(0x80), 0.0, "%", "100/128*128-100"),
        Case(0x06, listOf(0x00), -100.0, "%", "0-100"),
        Case(0x06, listOf(0xFF), 99.21875, "%", "100/128*255-100 = 199.21875-100"),
        Case(0x07, listOf(0x80), 0.0, "%", "100/128*128-100"),
        Case(0x0B, listOf(0x65), 101.0, "kPa", "A = 101"),
        Case(0x0C, listOf(0x1A, 0xF8), 1726.0, "rpm", "(26*256+248)/4 = 6904/4 (datasheet example 41 0C 1A F8)"),
        Case(0x0C, listOf(0x00, 0x00), 0.0, "rpm", "0"),
        Case(0x0C, listOf(0xFF, 0xFF), 16383.75, "rpm", "65535/4"),
        Case(0x0D, listOf(0x3C), 60.0, "km/h", "A = 60"),
        Case(0x0E, listOf(0x00), -64.0, "°", "0/2-64"),
        Case(0x0E, listOf(0x80), 0.0, "°", "128/2-64"),
        Case(0x0E, listOf(0xFF), 63.5, "°", "255/2-64"),
        Case(0x0F, listOf(0x41), 25.0, "°C", "65-40"),
        Case(0x10, listOf(0x01, 0xF4), 5.0, "g/s", "(1*256+244)/100 = 500/100"),
        Case(0x10, listOf(0xFF, 0xFF), 655.35, "g/s", "65535/100"),
        Case(0x11, listOf(0xFF), 100.0, "%", "100/255*255"),
        Case(0x1F, listOf(0x01, 0x00), 256.0, "s", "1*256+0"),
        Case(0x21, listOf(0x00, 0x7B), 123.0, "km", "0*256+123"),
        Case(0x2F, listOf(0x80), 100.0 * 128.0 / 255.0, "%", "100/255*128"),
        Case(0x31, listOf(0xFF, 0xFF), 65535.0, "km", "255*256+255"),
        Case(0x33, listOf(0x65), 101.0, "kPa", "A = 101"),
        Case(0x42, listOf(0x35, 0xE8), 13.8, "V", "(53*256+232)/1000 = 13800/1000"),
        Case(0x45, listOf(0xFF), 100.0, "%", "100/255*255"),
        Case(0x46, listOf(0x3C), 20.0, "°C", "60-40 (ambient air temperature, NOT evap purge)"),
        Case(0x4D, listOf(0x00, 0x0F), 15.0, "min", "0*256+15"),
        Case(0x4E, listOf(0x01, 0x01), 257.0, "min", "1*256+1"),
        Case(0x5A, listOf(0xFF), 100.0, "%", "100/255*255"),
        Case(0x5B, listOf(0xFF), 100.0, "%", "100/255*255"),
        Case(0x5B, listOf(0x00), 0.0, "%", "0"),
        Case(0x5C, listOf(0x7D), 85.0, "°C", "125-40"),
        Case(0x5E, listOf(0x00, 0xC8), 10.0, "L/h", "200/20"),
        Case(0x5E, listOf(0xFF, 0xFF), 3276.75, "L/h", "65535/20 (Wikipedia's max column says 3212.75; the formula wins)"),
        Case(0xA6, listOf(0x00, 0x01, 0xE2, 0x40), 12345.6, "km", "0x0001E240 = 123456, /10"),
        Case(0xA6, listOf(0xFF, 0xFF, 0xFF, 0xFF), 429496729.5, "km", "4294967295/10"),
        Case(0x08, listOf(0xC0), 50.0, "%", "100/128*192-100"),
        Case(0x09, listOf(0x40), -50.0, "%", "100/128*64-100"),
        Case(0x0A, listOf(0x64), 300.0, "kPa", "3*100"),
        Case(0x22, listOf(0x03, 0xE8), 79.0, "kPa", "0.079*1000"),
        Case(0x23, listOf(0x03, 0xE8), 10000.0, "kPa", "10*1000"),
        Case(0x2C, listOf(0x33), 20.0, "%", "100/255*51"),
        Case(0x2D, listOf(0xC0), 50.0, "%", "100/128*192-100"),
        Case(0x2E, listOf(0x33), 20.0, "%", "100/255*51"),
        Case(0x30, listOf(0x11), 17.0, "", "A = 17"),
        Case(0x32, listOf(0xFF, 0xFC), -1.0, "Pa", "signed FFFC = -4, /4"),
        Case(0x3C, listOf(0x11, 0x94), 410.0, "°C", "4500/10-40"),
        Case(0x3D, listOf(0x00, 0x00), -40.0, "°C", "0/10-40"),
        Case(0x3E, listOf(0x11, 0x94), 410.0, "°C", "4500/10-40"),
        Case(0x3F, listOf(0x11, 0x94), 410.0, "°C", "4500/10-40"),
        Case(0x43, listOf(0x00, 0x33), 20.0, "%", "100/255*51"),
        Case(0x44, listOf(0x80, 0x00), 1.0, "λ", "2/65536*32768"),
        Case(0x47, listOf(0x33), 20.0, "%", "100/255*51"),
        Case(0x48, listOf(0x33), 20.0, "%", "100/255*51"),
        Case(0x49, listOf(0x33), 20.0, "%", "100/255*51"),
        Case(0x4A, listOf(0x33), 20.0, "%", "100/255*51"),
        Case(0x4B, listOf(0x33), 20.0, "%", "100/255*51"),
        Case(0x4C, listOf(0x33), 20.0, "%", "100/255*51"),
        Case(0x52, listOf(0x33), 20.0, "%", "100/255*51"),
        Case(0x53, listOf(0x4E, 0x20), 100.0, "kPa", "20000/200"),
        Case(0x54, listOf(0xFF, 0xFE), -2.0, "Pa", "signed FFFE"),
        Case(0x59, listOf(0x03, 0xE8), 10000.0, "kPa", "10*1000"),
        Case(0x5D, listOf(0x69, 0x00), 0.0, "°", "26880/128-210"),
        Case(0x61, listOf(0x7D), 0.0, "%", "125-125"),
        Case(0x62, listOf(0xAF), 50.0, "%", "175-125"),
        Case(0x63, listOf(0x01, 0x03), 259.0, "N·m", "256+3"),
        Case(0x8E, listOf(0x73), -10.0, "%", "115-125"),
        Case(0xA2, listOf(0x02, 0x80), 20.0, "mg/carrera", "640/32"),
    )

    @Test
    fun everyPidFormulaMatchesTheHandComputedValue() {
        for (case in cases) {
            val reading = PidTable.decode(case.pid, case.data)
            assertNotNull("PID ${case.pid.toHex2()} ${case.arithmetic}", reading)
            assertEquals("PID ${case.pid.toHex2()}: ${case.arithmetic}", case.expected, reading!!.value, 1e-9)
            assertEquals("unit of PID ${case.pid.toHex2()}", case.unit, reading.unit)
            assertEquals(case.pid, reading.pid)
            assertTrue("name of PID ${case.pid.toHex2()}", reading.name.isNotBlank())
        }
    }

    @Test
    fun theTableHoldsExactlyTheVerifiedPids() {
        val expected = setOf(
            0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x1F, 0x21, 0x2F, 0x31, 0x33,
            0x42, 0x45, 0x46, 0x4D, 0x4E, 0x5A, 0x5B, 0x5C, 0x5E, 0xA6,
            0x08, 0x09, 0x0A, 0x22, 0x23, 0x2C, 0x2D, 0x2E, 0x30, 0x32, 0x3C, 0x3D, 0x3E, 0x3F, 0x43, 0x44, 0x47, 0x48,
            0x49, 0x4A, 0x4B, 0x4C, 0x52, 0x53, 0x54, 0x59, 0x5D, 0x61, 0x62, 0x63, 0x8E, 0xA2,
        )
        assertEquals(expected, PidTable.knownPids)
        // every PID of the table is covered by at least one hand-computed row above
        assertEquals(expected, cases.map { it.pid }.toSet())
    }

    @Test
    fun unknownPidsAreNeverDecoded() {
        for (pid in listOf(0x00, 0x01, 0x02, 0x03, 0x1C, 0x51, 0x9A, 0x99, 0xFF)) {
            assertNull("PID ${pid.toHex2()}", PidTable.decode(pid, listOf(1, 2, 3, 4)))
            assertNull(PidTable.definition(pid))
            assertTrue(PidTable.decodeFields(pid, listOf(1, 2, 3, 4, 5, 6)).isEmpty())
        }
    }

    private fun fields(pid: Int, vararg data: Int) = PidTable.decodeFields(pid, data.toList()).associate { it.field to it.value }

    @Test
    fun pidsWithSeveralValuesGiveOneReadingPerField() {
        assertEquals(mapOf(null to 1726.0), fields(0x0C, 0x1A, 0xF8))
        assertEquals(mapOf("voltage" to 0.5, "trim" to 0.0), fields(0x15, 100, 0x80)) // 100/200; 100/128*128-100
        assertEquals(mapOf("voltage" to 0.5), fields(0x15, 100, 0xFF)) // FF: not used in trim calculation
        assertEquals(mapOf("lambda" to 1.0, "voltage" to 4.0), fields(0x24, 0x80, 0x00, 0x80, 0x00)) // 2/65536*32768; 8/65536*32768
        assertEquals(mapOf("lambda" to 1.0, "current" to 0.0), fields(0x34, 0x80, 0x00, 0x80, 0x00)) // 32768/256-128
        assertEquals(mapOf("bank1" to 0.0, "bank3" to 50.0), fields(0x55, 0x80, 0xC0))
        assertEquals(mapOf("bank2" to 0.0, "bank4" to 50.0), fields(0x58, 0x80, 0xC0))
        assertEquals(
            mapOf("idle" to -125.0, "point1" to 0.0, "point2" to 1.0, "point3" to 2.0, "point4" to 3.0),
            fields(0x64, 0, 125, 126, 127, 128),
        )
        assertEquals(mapOf("ratio" to 1.5), fields(0xA4, 0x02, 0x00, 0x05, 0xDC)) // 1500/1000
    }

    @Test
    fun sensorsTheCarFlagsAsAbsentAreLeftOut() {
        assertEquals(mapOf("a" to 10.0), fields(0x66, 0x01, 0x01, 0x40, 0xFF, 0xFF)) // 320/32
        assertEquals(mapOf("a" to 10.0, "b" to 20.0), fields(0x66, 0x03, 0x01, 0x40, 0x02, 0x80)) // 640/32
        assertEquals(mapOf("sensor1" to 50.0), fields(0x67, 0x01, 90, 0))
        assertEquals(mapOf("sensor1" to 50.0, "sensor2" to 20.0), fields(0x68, 0x03, 90, 60))
        assertTrue(fields(0xA4, 0x01, 0x00, 0x05, 0xDC).isEmpty())
    }

    @Test
    fun shortAnswersOfSeveralValuesAreRejectedToo() {
        for (pid in listOf(0x15, 0x24, 0x34, 0x55, 0x64, 0x66, 0x67, 0x68, 0xA4)) {
            assertTrue("PID ${pid.toHex2()}", fields(pid, 0x03).isEmpty())
            assertTrue("PID ${pid.toHex2()}", fields(pid).isEmpty())
        }
    }

    @Test
    fun tooShortDataIsRejectedInsteadOfGuessing() {
        for (pid in PidTable.knownPids) {
            val needed = PidTable.definition(pid)!!.dataBytes
            assertNull("PID ${pid.toHex2()}", PidTable.decode(pid, List(needed - 1) { 0x10 }))
            assertNotNull("PID ${pid.toHex2()}", PidTable.decode(pid, List(needed) { 0x10 }))
        }
    }

    @Test
    fun extraTrailingBytesAreIgnored() {
        // CAN pads the frame with 00; only the bytes the formula needs are read.
        assertEquals(83.0, PidTable.decode(0x05, listOf(0x7B, 0x00, 0x00, 0x00))!!.value, 1e-9)
    }

    @Test
    fun supportedBitmapFromTheDatasheetExamples() {
        // 41 00 BE 1F B8 10 (datasheet)
        assertEquals(
            setOf(0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x14, 0x15, 0x1C),
            PidTable.decodeSupportedBitmap(0x00, listOf(0xBE, 0x1F, 0xB8, 0x10)),
        )
        // 41 00 BE 3F B8 13 (datasheet): the last bit (0x20) says the next bitmap PID exists
        assertEquals(
            setOf(0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x14, 0x15, 0x1C, 0x1F, 0x20),
            PidTable.decodeSupportedBitmap(0x00, listOf(0xBE, 0x3F, 0xB8, 0x13)),
        )
        // BE 1F A8 13, hand decoded byte by byte: BE=1011 1110 (01,03,04,05,06,07) 1F=0001 1111 (0C..10)
        // A8=1010 1000 (11,13,15) 13=0001 0011 (1C,1F,20)
        assertEquals(
            setOf(0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x15, 0x1C, 0x1F, 0x20),
            PidTable.decodeSupportedBitmap(0x00, listOf(0xBE, 0x1F, 0xA8, 0x13)),
        )
    }

    @Test
    fun supportedBitmapEdgesAndOtherBases() {
        assertEquals(emptySet<Int>(), PidTable.decodeSupportedBitmap(0x00, listOf(0, 0, 0, 0)))
        assertEquals((0x01..0x20).toSet(), PidTable.decodeSupportedBitmap(0x00, listOf(0xFF, 0xFF, 0xFF, 0xFF)))
        assertEquals(setOf(0x21), PidTable.decodeSupportedBitmap(0x20, listOf(0x80, 0, 0, 0)))
        assertEquals(setOf(0x40), PidTable.decodeSupportedBitmap(0x20, listOf(0, 0, 0, 0x01)))
        assertEquals(setOf(0xA1, 0xC0), PidTable.decodeSupportedBitmap(0xA0, listOf(0x80, 0, 0, 0x01)))
        assertEquals(emptySet<Int>(), PidTable.decodeSupportedBitmap(0x00, listOf(0xFF, 0xFF, 0xFF)))
    }
}
