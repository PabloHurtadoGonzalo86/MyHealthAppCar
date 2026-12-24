package com.myhealthappcar.ui

import com.myhealthappcar.telemetry.TelemetryStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TripLoopTest {
    @Test
    fun `si la primera conexion falla no se insiste`() = runTest {
        var attempts = 0
        keepConnected(connect = { attempts++; false }, now = { currentTime }, onLost = {})
        assertEquals(1, attempts)
    }

    @Test
    fun `una caida se recupera sola y el plazo vuelve a empezar`() = runTest {
        val results = ArrayDeque(listOf(true, false, false, true))
        var lost = 0
        keepConnected(connect = { results.removeFirstOrNull() ?: false }, now = { currentTime }, onLost = { lost++ })
        // 3 intentos hasta recuperarla y, desde ahi, 10 minutos a uno cada 10 s.
        assertEquals(3 + 60, lost)
        assertEquals(630_000L, currentTime)
    }

    @Test
    fun `una caida tras dos horas de viaje tambien se reintenta`() = runTest {
        var attempts = 0
        val connect = suspend {
            attempts++
            if (attempts <= 2) delay(7_200_000)
            attempts <= 2
        }
        keepConnected(connect = connect, now = { currentTime }, onLost = {})
        // Dos sesiones de dos horas y, tras la segunda, 10 minutos de intentos cada 10 s.
        assertEquals(2 + 60, attempts)
    }

    @Test
    fun `solo se piden de mas los PIDs declarados que no se ven`() {
        assertEquals(listOf(0x01, 0x1F, 0x33), recordOnlyPids(setOf(0x00, 0x20, 0x40, 0x0C, 0x33, 0x1F, 0x01)))
    }

    @Test
    fun `la conexion cuenta el viaje solo con el coche real`() {
        val status = TelemetryStatus(recording = true, events = 12, pendingSegments = 3)
        val demo = AppCore(demoMode = true).conexionState(0, telemetry = status)
        assertFalse(demo.serverSetup)
        assertTrue(demo.details.none { it.label == "Viaje" })
        val real = AppCore(demoMode = false).conexionState(0, telemetry = status)
        assertTrue(real.serverSetup)
        val rows = real.details.associate { it.label to it.value }
        assertEquals("Grabando · 12 datos", rows["Viaje"])
        assertEquals("Sin configurar", rows["Servidor"])
        assertEquals("3 bloques", rows["Pendiente de enviar"])
    }
}
