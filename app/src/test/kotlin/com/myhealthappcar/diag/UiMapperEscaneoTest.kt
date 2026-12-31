package com.myhealthappcar.diag

import com.myhealthappcar.obd.EcuAddress
import com.myhealthappcar.obd.EcuInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nombres «Posible…» en CAN de 29 bits (direcciones que opendbc lista para otros Honda) y avisos del auto-escaneo. */
class UiMapperEscaneoTest {
    private fun entry(requestId: Int) =
        EcuScanEntry(EcuInfo(EcuAddress(requestId, requestId + 8), respondedToObd = false, respondedToUds = true, knownName = null), 0)

    private fun honda(address: Int) = entry(0x18DA00F1 or (address shl 8))

    private fun scan(vararg entries: EcuScanEntry) = UiMapper.escaneo(entries.toList(), running = false, progressPercent = 100)

    private val unverified = listOf(
        "Frenos y ABS",
        "Airbags SRS",
        "Carrocería",
        "Cuadro de instrumentos",
        "Climatización",
        "Asistencia a la conducción",
    )

    @Test
    fun everyListedAddressHasAPossibleName() {
        val expected = mapOf(
            0x10 to "Posible: motor (PGM-FI)",
            0x0B to "Posible: selector de marchas",
            0x1E to "Posible: transmisión",
            0x28 to "Posible: frenos (VSA)",
            0x2B to "Posible: servofreno eléctrico",
            0x30 to "Posible: dirección (EPS)",
            0x53 to "Posible: airbags (SRS)",
            0x60 to "Posible: cuadro",
            0x61 to "Posible: head-up display",
            0xB0 to "Posible: radar delantero",
            0xB3 to "Posible: cámara delantera (B3)",
            0xB5 to "Posible: cámara delantera",
            0xE5 to "Posible: convertidor de 12 V",
            0xED to "Posible: pasarela, parte interna",
            0xEF to "Posible: pasarela (gateway)",
        )
        val names = (0..0xFF).mapNotNull { address ->
            HondaEcuNames.forRequestId(0x18DA00F1 or (address shl 8))?.let { address to it.name }
        }
        assertEquals(expected, names.toMap())
    }

    @Test
    fun onlyPhysical29BitRequestIdsGetAName() {
        assertNull(HondaEcuNames.forRequestId(0x7E0))
        assertNull(HondaEcuNames.forRequestId(0x710))
        assertNull(HondaEcuNames.forRequestId(0x18DB10F1))
        assertNull(HondaEcuNames.forRequestId(0x18DAF110))
    }

    @Test
    fun a29BitRowShowsTheFullAddressAndThePossibleName() {
        val state = scan(honda(0x10), honda(0x99))
        assertEquals("CAN 0x18DA10F1", state.rows[0].address)
        assertEquals("Posible: motor (PGM-FI)", state.rows[0].name)
        assertEquals("Centralita sin identificar", state.rows[1].name)
    }

    private fun unverifiedAfter(vararg addresses: Int): List<String> =
        scan(*addresses.map(::honda).toTypedArray()).rows.drop(addresses.size).map { it.name }

    @Test
    fun aPossibleRowReplacesItsUnverifiedRow() {
        assertEquals(unverified - "Frenos y ABS", unverifiedAfter(0x28))
        assertEquals(unverified - "Airbags SRS", unverifiedAfter(0x53))
        assertEquals(unverified - "Cuadro de instrumentos", unverifiedAfter(0x60))
        assertEquals(unverified - "Asistencia a la conducción", unverifiedAfter(0xB0))
        assertEquals(unverified - "Asistencia a la conducción", unverifiedAfter(0xB5))
        assertEquals(unverified, unverifiedAfter(0x2B))
        // La B3 no da sus codigos: que aparezca no verifica la asistencia.
        assertEquals(unverified, unverifiedAfter(0xB3))
    }

    @Test
    fun theFootnoteAppearsOnlyWithPossibleNames() {
        assertEquals(
            "Los nombres «Posible…» vienen de otros modelos Honda (proyecto opendbc y catálogos de recambios); " +
                "no están confirmados para este coche.",
            scan(honda(0x28)).footnote,
        )
        assertNull(scan(entry(0x7E0), honda(0x99)).footnote)
    }

    @Test
    fun aRowCarriesWhyItHasNoCodesOnlyWhenItHasNone() {
        val noCodes = honda(0xE5).copy(udsFaultCount = null, codesGap = CodesGap.NO_LOS_DA)
        val withoutUds = noCodes.copy(info = noCodes.info.copy(respondedToUds = false))
        assertEquals(listOf(CodesGap.NO_LOS_DA, null, null), scan(noCodes, honda(0x28), withoutUds).rows.take(3).map { it.codesGap })
    }

    @Test
    fun aScanWithoutAnyEcuSaysSo() {
        val state = scan()
        assertEquals("Ninguna centralita ha respondido al auto-escaneo.", state.notice)
        assertEquals(unverified, state.rows.map { it.name })
        assertNull(UiMapper.escaneo(null, running = false, progressPercent = 0).notice)
        assertNull(UiMapper.escaneo(emptyList(), running = true, progressPercent = 40).notice)
        assertNull(scan(entry(0x7E0)).notice)
    }

    @Test
    fun aFailedScanIsNeverTitledAsCompleted() {
        val state = UiMapper.escaneo(listOf(entry(0x7E0)), running = false, progressPercent = 40, failed = true)
        assertEquals("Auto-escaneo no completado", state.title)
        assertTrue(state.rows.isEmpty())
        assertNull(state.footnote)
    }
}
