package com.myhealthappcar.ui

import com.myhealthappcar.diag.EcuScanEntry
import com.myhealthappcar.diag.ObdSnapshot
import com.myhealthappcar.obd.EcuAddress
import com.myhealthappcar.obd.EcuInfo
import com.myhealthappcar.obd.ObdProtocolException
import com.myhealthappcar.obd.ObdTimeoutException
import com.myhealthappcar.ui.model.AppTab
import com.myhealthappcar.ui.model.ConnectionStatus
import com.myhealthappcar.ui.model.DtcEmptyReason
import com.myhealthappcar.ui.model.EnVivoUiState
import com.myhealthappcar.ui.model.LiveReading
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUiMappingTest {
    private val zone = ZoneId.of("Europe/Madrid")

    private fun at(day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private val values = EnVivoUiState(
        rpm = 1420,
        speedKmh = 54,
        readings = listOf(LiveReading("Refrigerante", "88", "°C", emptyList())),
    )
    private val connected = AppCore(connection = ConnectionStatus.CONECTADO, live = values)
    private val connecting = AppCore(connection = ConnectionStatus.CONECTANDO, live = values)
    private val disconnected = AppCore(connection = ConnectionStatus.DESCONECTADO, live = values)

    // ------------------------------------------------------------------------------------------ En vivo

    private fun assertBlank(state: EnVivoUiState, notice: String) {
        assertNull(state.rpm)
        assertNull(state.speedKmh)
        assertTrue(state.readings.isEmpty())
        assertEquals(notice, state.notice)
    }

    @Test
    fun liveValuesAreShownOnlyWhenTheyCanBeCurrent() {
        assertEquals(values, connected.enVivoState())
        assertBlank(disconnected.enVivoState(), "Conecta con el coche para ver los datos en vivo.")
        assertBlank(connecting.enVivoState(), "Conectando con el coche…")
        assertBlank(
            connected.copy(scanning = true).enVivoState(),
            "En pausa: el auto-escaneo está usando el adaptador.",
        )
        assertBlank(
            connected.copy(live = EnVivoUiState(null, null, emptyList())).enVivoState(),
            "El coche no está enviando datos en vivo.",
        )
    }

    // ------------------------------------------------------------------------------------------ Conexion

    private fun lastContact(millis: Long): String =
        AppCore(lastContactMillis = millis).conexionState(at(24, 15, 0), zone).details
            .first { it.label == "Último contacto" }.value

    @Test
    fun theLastContactSaysWhichDayItWas() {
        assertEquals("hoy 14:26", lastContact(at(24, 14, 26)))
        assertEquals("ayer 23:50", lastContact(at(23, 23, 50)))
        val older = lastContact(at(20, 9, 5))
        assertTrue(older, older.startsWith("20 ") && older.endsWith(" 09:05"))
    }

    // ------------------------------------------------------------------------------------------ Escaneo y Fallos

    private val scanned = connected.copy(
        scanEntries = listOf(
            EcuScanEntry(EcuInfo(EcuAddress(0x7E0, 0x7E8), respondedToObd = true, respondedToUds = true, knownName = null), 0),
        ),
        snapshot = ObdSnapshot(stored = emptyList()),
        lastScanAtMillis = at(24, 14, 4),
        lastReadAtMillis = at(24, 14, 4),
        readAttempted = true,
        selectedAddress = "A",
        demoMode = false,
    )

    @Test
    fun scanRowsCarryTheirOwnDateAndHideDuringANewScan() {
        val done = scanned.escaneoState(at(24, 15, 0), zone)
        assertTrue(done.rows.isNotEmpty())
        assertTrue(done.footnote.orEmpty().startsWith("Escaneo terminado hoy 14:04."))
        val running = scanned.copy(scanning = true).escaneoState(at(24, 15, 0), zone)
        assertTrue(running.rows.isEmpty())
        assertNull(running.footnote)
    }

    @Test
    fun aRejectedScanForgetsThePreviousFailure() {
        assertEquals("Listo para escanear", disconnected.copy(scanError = "fallo").scanRejected(true).escaneoState(0).title)
    }

    @Test
    fun anotherAdapterDoesNotShowThePreviousCar() {
        val other = scanned.adapterSelected("B")
        assertEquals("B", other.selectedAddress)
        assertNull(other.scanEntries)
        assertNull(other.lastReadAtMillis)
        assertEquals(ObdSnapshot(), other.snapshot)
        assertEquals(DtcEmptyReason.SIN_LEER, other.fallosState().emptyReason)
        assertEquals(scanned, scanned.adapterSelected("A"))
        assertEquals(scanned.snapshot, scanned.copy(demoMode = true).adapterSelected("B").snapshot)
    }

    @Test
    fun aReadWithoutAnswerIsStillAReadAfterDisconnecting() {
        val silent = connected.copy(readAttempted = true).sessionClosed(values)
        assertEquals(DtcEmptyReason.SIN_RESPUESTA, silent.fallosState().emptyReason)
        assertEquals(DtcEmptyReason.SIN_LEER, disconnected.fallosState().emptyReason)
    }

    @Test
    fun aRejectedScanGoesToTheScanTabAndExplainsWhy() {
        val rejected = disconnected.scanRejected(showTab = true)
        assertEquals(AppTab.ESCANEO, rejected.tab)
        assertEquals("Conecta primero con el coche desde Conexión.", rejected.escaneoState(0).notice)
        assertEquals("Listo para escanear", rejected.escaneoState(0).title)
        assertFalse(rejected.scanning)
        assertEquals("Espera a que termine la conexión.", connecting.scanRejected(showTab = true).escaneoState(0).notice)
        assertEquals(AppTab.RESUMEN, disconnected.scanRejected(showTab = false).tab)
    }

    @Test
    fun aFailedScanIsShownOnTheScanScreen() {
        val state = connected.copy(scanError = "Se ha perdido la conexión con el adaptador.").escaneoState(0)
        assertEquals("Auto-escaneo no completado", state.title)
        assertEquals("Se ha perdido la conexión con el adaptador.", state.notice)
    }

    @Test
    fun fallosShowsTheRereadNoticeOrTheErrorWhenDisconnected() {
        assertEquals("aviso", connected.copy(rereadNotice = "aviso", error = "viejo").fallosState().notice)
        assertEquals("fallo", disconnected.copy(error = "fallo").fallosState().notice)
        assertNull(connected.copy(error = "viejo").fallosState().notice)
        assertNull(connecting.copy(error = "viejo").fallosState().notice)
    }

    @Test
    fun aSessionFailureNeverLeavesAnythingRunning() {
        val failed = connected.copy(scanning = true, loadingSnapshot = true, rereadNotice = "aviso")
            .sessionFailed("Se ha perdido la conexión con el adaptador.", EnVivoUiState(null, null, emptyList()))
        assertEquals(ConnectionStatus.DESCONECTADO, failed.connection)
        assertFalse(failed.scanning)
        assertFalse(failed.loadingSnapshot)
        assertNull(failed.rereadNotice)
        assertEquals("Se ha perdido la conexión con el adaptador.", failed.error)
        assertEquals("Se ha perdido la conexión con el adaptador.", failed.scanError)
        assertNull(failed.live.rpm)
    }

    @Test
    fun aFailureOutsideAScanIsNotAScanFailure() {
        val failed = connecting.scanRejected(showTab = true).sessionFailed("fallo", values)
        assertNull(failed.scanError)
        assertNull(failed.scanHint)
    }

    @Test
    fun disconnectingDuringAScanNeverReadsAsCompleted() {
        val closed = connected.copy(scanning = true, scanProgress = 37, scanEntries = emptyList())
            .sessionClosed(EnVivoUiState(null, null, emptyList()))
        val state = closed.escaneoState(0)
        assertEquals("Auto-escaneo no completado", state.title)
        assertEquals("El auto-escaneo se ha interrumpido al desconectar.", state.notice)
        assertTrue(state.rows.isEmpty())
        assertFalse(closed.scanning)
        assertEquals(ConnectionStatus.DESCONECTADO, closed.connection)
    }

    @Test
    fun disconnectingClearsPreconditionHintsAndKeepsAFinishedScan() {
        val closed = connecting.scanRejected(showTab = true).sessionClosed(values)
        assertNull(closed.scanHint)
        assertNull(closed.scanError)
        // Resultados ya publicados (progreso 100): solo faltaba la relectura posterior.
        assertNull(connected.copy(scanning = true, scanProgress = 100).sessionClosed(values).scanError)
    }

    // ------------------------------------------------------------------------------------------ errores

    @Test
    fun onlyOurOwnExceptionTextsReachTheUser() {
        assertEquals("protocolo", userMessage(ObdProtocolException("protocolo")))
        assertEquals("plazo", userMessage(ObdTimeoutException("plazo")))
        assertEquals("enlace", userMessage(IOException("enlace")))
        assertEquals("permiso", userMessage(SecurityException("permiso")))
        assertEquals("No se pudo comunicar con el adaptador.", userMessage(IllegalStateException("raw system text")))
        assertEquals("No se pudo comunicar con el adaptador.", userMessage(IOException()))
    }
}
