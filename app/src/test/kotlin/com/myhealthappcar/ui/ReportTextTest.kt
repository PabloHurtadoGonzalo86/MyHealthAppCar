package com.myhealthappcar.ui

import com.myhealthappcar.diag.CodesGap
import com.myhealthappcar.diag.EcuScanEntry
import com.myhealthappcar.diag.ObdSnapshot
import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.obd.DtcCategory
import com.myhealthappcar.obd.EcuAddress
import com.myhealthappcar.obd.EcuInfo
import com.myhealthappcar.obd.HondaReadResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportTextTest {
    private fun entry(requestId: Int, faults: Int?) = EcuScanEntry(
        EcuInfo(EcuAddress(requestId, requestId + 8), respondedToObd = false, respondedToUds = true, knownName = null),
        faults,
    )

    private val snapshot = ObdSnapshot(
        supportedPids = setOf(0x05),
        stored = listOf(Dtc("P0300", DtcCategory.POWERTRAIN, isGeneric = true)),
        pending = listOf(Dtc("P0420", DtcCategory.POWERTRAIN, isGeneric = true)),
    )

    private fun report(core: AppCore): List<String> = core.reportText(nowMillis = 1_000_000L).lines()

    @Test
    fun codeCountsAreSingularOrPlural() {
        val lines = report(AppCore(scanEntries = listOf(entry(0x7E0, 1), entry(0x7E1, 3), entry(0x7E2, 0))))
        assertTrue(lines.any { it.endsWith("(CAN 0x7E0): respondió, 1 código") })
        assertTrue(lines.any { it.endsWith("(CAN 0x7E1): respondió, 3 códigos") })
        assertTrue(lines.any { it.endsWith("(CAN 0x7E2): respondió, 0 códigos") })
    }

    @Test
    fun thePartNumberIsReportedOnlyWhenItIsText() {
        val e5 = EcuScanEntry(EcuInfo(EcuAddress(0x18DAE5F1, 0x18DAF1E5), false, true, null), udsFaultCount = null)
        fun line(answer: HondaReadResult?) = report(AppCore(scanEntries = listOf(e5.copy(identification = mapOf(0xF181 to answer)))))
            .single { "0x18DAE5F1" in it }
        val state = "respondió, códigos sin leer"
        assertTrue(line(HondaReadResult.Ok("AB-1".map { it.code } + 0)).endsWith("(CAN 0x18DAE5F1, ref. AB-1): $state"))
        assertTrue(line(HondaReadResult.Ok(listOf(1, 2))).endsWith("(CAN 0x18DAE5F1): $state"))
        assertTrue(line(HondaReadResult.Negative(0x11)).endsWith("(CAN 0x18DAE5F1): $state"))
        assertTrue(line(null).endsWith("(CAN 0x18DAE5F1): $state"))
    }

    @Test
    fun theReportSaysWhyAnEcuHasNoCodes() {
        fun line(gap: CodesGap) =
            report(AppCore(scanEntries = listOf(entry(0x18DAE5F1, null).copy(codesGap = gap)))).single { "0x18DAE5F1" in it }
        assertTrue(line(CodesGap.SIN_LEER).endsWith(": respondió, códigos sin leer"))
        assertTrue(line(CodesGap.NO_LOS_DA).endsWith(": respondió, pero no da sus códigos"))
        assertTrue(line(CodesGap.SIN_CODIGOS_OBD).endsWith(": respondió, sin códigos OBD (su lista completa no la da)"))
    }

    @Test
    fun levelsAreWrittenInSpanish() {
        val text = report(AppCore(snapshot = snapshot)).joinToString("\n")
        assertTrue(text, "- Motor 1.5: 1 fallo [fallo]" in text)
        assertTrue(text, "- Emisiones: 1 aviso [atención]" in text)
        assertTrue(text, "- Transmisión eCVT: 0 fallos [correcto]" in text)
        assertTrue(text, "- Airbags SRS: — [sin datos]" in text)
        assertFalse(text, "SIN_DATOS" in text)
    }

    @Test
    fun thePossibleNamesCarryTheirFootnote() {
        val footnote = "Los nombres «Posible…» vienen de otros modelos Honda (proyecto opendbc y catálogos de recambios); " +
            "no están confirmados para este coche."
        assertTrue(footnote in report(AppCore(scanEntries = listOf(entry(0x18DA28F1, 0)))))
        assertFalse(footnote in report(AppCore(scanEntries = listOf(entry(0x7E0, 0)))))
    }

    @Test
    fun aScanWithoutAnyEcuIsReported() {
        assertTrue("Ninguna centralita ha respondido al auto-escaneo." in report(AppCore(scanEntries = emptyList())))
    }

    @Test
    fun aFailedRescanKeepsTheLastCompletedScanInTheReport() {
        val lines = report(AppCore(scanEntries = listOf(entry(0x7E0, 0)), scanError = "fallo"))
        assertTrue(lines.any { it.endsWith("(CAN 0x7E0): respondió, 0 códigos") })
    }
}
