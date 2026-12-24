package com.myhealthappcar.diag

import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.obd.DtcCategory
import com.myhealthappcar.obd.UdsDtcResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Con la mascara FF la centralita devuelve tambien codigos que no son fallos: solo cuentan 0x01, 0x04 y 0x08. */
class UdsFaultCountTest {
    private fun ok(mask: Int?, vararg statuses: Int) = UdsDtcResult.Ok(
        dtcs = statuses.map { Dtc("P0300", DtcCategory.POWERTRAIN, isGeneric = true, statusByte = it) },
        availabilityMask = mask,
    )

    @Test
    fun testNotCompletedIsNotAFault() {
        assertEquals(0, udsFaultCount(ok(0xFF, 0x10, 0x40, 0x50)))
    }

    @Test
    fun failedPendingAndConfirmedCount() {
        assertEquals(3, udsFaultCount(ok(0xFF, 0x01, 0x04, 0x08, 0x50)))
        assertEquals(1, udsFaultCount(ok(0xFF, 0x58)))
    }

    @Test
    fun otherStatusBitsDoNotCount() {
        assertEquals(0, udsFaultCount(ok(0xFF, 0x02, 0x20, 0x80)))
    }

    @Test
    fun theCountIsUnknownWhenTheEcuReportsNoneOfThoseBits() {
        assertNull(udsFaultCount(ok(0xF2, 0x10)))
        assertNull(udsFaultCount(ok(0x00)))
    }

    @Test
    fun aPartialOrUnknownMaskStillCounts() {
        assertEquals(1, udsFaultCount(ok(0x08, 0x08)))
        assertEquals(1, udsFaultCount(ok(null, 0x09)))
    }
}
