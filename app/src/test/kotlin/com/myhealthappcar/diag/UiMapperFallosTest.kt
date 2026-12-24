package com.myhealthappcar.diag

import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.obd.DtcCategory
import com.myhealthappcar.ui.model.DtcEmptyReason
import com.myhealthappcar.ui.model.DtcListKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regla de severidad de la lista de fallos: almacenados y permanentes en rojo, pendientes en ambar. */
class UiMapperFallosTest {
    private val snapshot = ObdSnapshot(
        stored = listOf(Dtc("P0300", DtcCategory.POWERTRAIN, isGeneric = true)),
        pending = listOf(Dtc("U0100", DtcCategory.NETWORK, isGeneric = true)),
        permanent = listOf(Dtc("P0420", DtcCategory.POWERTRAIN, isGeneric = true)),
    )

    @Test
    fun storedCodesAreCritical() {
        val rows = UiMapper.fallos(snapshot, DtcListKind.ALMACENADOS, loading = false).rows
        assertEquals(listOf("P0300"), rows.map { it.code })
        assertTrue(rows.single().critical)
    }

    @Test
    fun permanentCodesAreCritical() {
        val rows = UiMapper.fallos(snapshot, DtcListKind.PERMANENTES, loading = false).rows
        assertTrue(rows.single().critical)
    }

    @Test
    fun pendingCodesAreNotCritical() {
        val rows = UiMapper.fallos(snapshot, DtcListKind.PENDIENTES, loading = false).rows
        assertFalse(rows.single().critical)
        assertEquals("Red", rows.single().categoryLabel)
    }

    @Test
    fun descriptionsAreNeverInvented() {
        val rows = UiMapper.fallos(snapshot, DtcListKind.ALMACENADOS, loading = false).rows
        assertNull(rows.single().description)
    }

    @Test
    fun noDataGivesAnEmptyList() {
        val rows = UiMapper.fallos(ObdSnapshot(), DtcListKind.ALMACENADOS, loading = false).rows
        assertTrue(rows.isEmpty())
    }

    private fun reason(snapshot: ObdSnapshot, readAttempted: Boolean = false) =
        UiMapper.fallos(snapshot, DtcListKind.ALMACENADOS, loading = false, readAttempted = readAttempted).emptyReason

    @Test
    fun anAnsweredEmptyListMeansNoCodes() {
        assertEquals(DtcEmptyReason.SIN_CODIGOS, reason(ObdSnapshot(stored = emptyList())))
    }

    @Test
    fun aListThatDidNotAnswerIsNotAnEmptyList() {
        assertEquals(DtcEmptyReason.SIN_RESPUESTA, reason(ObdSnapshot(supportedPids = setOf(0x05))))
        assertEquals(DtcEmptyReason.SIN_RESPUESTA, reason(ObdSnapshot(pending = emptyList())))
        assertEquals(DtcEmptyReason.SIN_RESPUESTA, reason(ObdSnapshot(), readAttempted = true))
    }

    @Test
    fun beforeReadingAnythingThereIsNothingToShow() {
        assertEquals(DtcEmptyReason.SIN_LEER, reason(ObdSnapshot()))
    }
}
