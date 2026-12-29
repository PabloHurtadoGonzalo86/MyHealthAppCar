package com.myhealthappcar.ui

import com.myhealthappcar.obd.HondaRead
import com.myhealthappcar.obd.HondaReadResult
import com.myhealthappcar.telemetry.LocationAccess
import com.myhealthappcar.telemetry.TelemetryStatus
import com.myhealthappcar.telemetry.endedData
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
    private val fuel = HondaRead(0x60, 0x7029)
    private val brake = HondaRead(0x28, 0x4005)
    private val answer = HondaReadResult.Ok(listOf(1))

    @Test
    fun `en marcha no se estrena ninguna lectura de Honda ni se pregunta a los frenos`() {
        val honda = HondaRecorder(listOf(brake, fuel))
        assertEquals(null, honda.next(stopped = false))
        repeat(2) { honda.onResult(honda.next(stopped = true)!!, answer) }
        repeat(3) {
            assertEquals(fuel, honda.next(stopped = false))
            honda.onResult(fuel, answer)
        }
        assertEquals(brake, honda.next(stopped = true))
    }

    @Test
    fun `lo que falla tres veces no se vuelve a pedir y lo que falla en marcha espera a parar`() {
        val honda = HondaRecorder(listOf(fuel))
        honda.onResult(honda.next(stopped = true)!!, answer)
        honda.onResult(honda.next(stopped = false)!!, null)
        assertEquals(null, honda.next(stopped = false))
        honda.onResult(honda.next(stopped = true)!!, HondaReadResult.NoResponse)
        honda.onResult(honda.next(stopped = true)!!, HondaReadResult.Negative(0x31))
        assertEquals(null, honda.next(stopped = true))
    }

    @Test
    fun `si la primera conexion falla no se insiste`() = runTest {
        var attempts = 0
        assertFalse(keepConnected(connect = { attempts++; false }, contact = CarContact { currentTime }, onLost = {}))
        assertEquals(1, attempts)
    }

    @Test
    fun `una caida se recupera sola y el plazo vuelve a empezar`() = runTest {
        val contact = CarContact { currentTime }
        val results = ArrayDeque(listOf(true, false, false, true))
        var lost = 0
        val connect = suspend { (results.removeFirstOrNull() ?: false).also { if (it) contact.onLive(speed = 50.0) } }
        assertTrue(keepConnected(connect, contact, onLost = { lost++ }))
        // 3 intentos hasta recuperarla y, desde ahi, 10 minutos a uno cada 10 s.
        assertEquals(3 + 60, lost)
        assertEquals(630_000L, currentTime)
    }

    @Test
    fun `una caida tras dos horas de viaje tambien se reintenta`() = runTest {
        val contact = CarContact { currentTime }
        var attempts = 0
        val connect = suspend {
            attempts++
            if (attempts <= 2) {
                delay(7_200_000)
                contact.onLive(speed = 50.0)
            }
            attempts <= 2
        }
        keepConnected(connect, contact, onLost = {})
        // Dos sesiones de dos horas y, tras la segunda, 10 minutos de intentos cada 10 s.
        assertEquals(2 + 60, attempts)
    }

    @Test
    fun `si el movil se duerme y el ultimo dato ya es viejo se reintenta por lo menos una vez`() = runTest {
        val contact = CarContact { currentTime }
        var attempts = 0
        val connect = suspend {
            if (attempts++ == 0) {
                contact.onLive(speed = 0.0)
                delay(1_200_000)
            }
            attempts == 1
        }
        assertTrue(keepConnected(connect, contact, onLost = {}))
        assertEquals(2, attempts)
    }

    @Test
    fun `sin nada que pedir en vivo se distingue el coche callado del que no da esos datos`() {
        val contact = CarContact { 0 }
        assertTrue(contact.wentSilent(emptySet()))
        assertFalse(contact.wentSilent(setOf(0x01, 0x1C)))
        contact.onLive(speed = 0.0)
        assertTrue(contact.wentSilent(setOf(0x01, 0x1C)))
    }

    @Test
    fun `con el coche ya parado el viaje termina solo a los cinco minutos`() = runTest {
        val contact = CarContact { currentTime }
        var first = true
        val connect = suspend {
            if (first) {
                contact.onLive(speed = 0.0)
                // La ultima tanda llega sin velocidad: el coche sigue parado.
                contact.onLive(speed = null)
            }
            first.also { first = false }
        }
        assertTrue(keepConnected(connect, contact, onLost = {}))
        assertEquals(300_000L, currentTime)
    }

    @Test
    fun `que el adaptador conecte con el coche apagado no alarga el viaje`() = runTest {
        val contact = CarContact { currentTime }
        var attempts = 0
        val connect = suspend {
            if (attempts++ == 0) contact.onLive(speed = 0.0)
            true
        }
        assertTrue(keepConnected(connect, contact, onLost = {}))
        assertEquals(300_000L, currentTime)
    }

    @Test
    fun `volver a arrancar a los cuatro minutos sigue siendo el mismo viaje`() = runTest {
        val contact = CarContact { currentTime }
        contact.onLive(speed = 0.0)
        delay(240_000)
        assertFalse(contact.lost())
        contact.onLive(speed = 30.0)
        delay(599_999)
        assertFalse(contact.lost())
        delay(1)
        assertTrue(contact.lost())
        contact.onBusy()
        assertFalse(contact.lost())
    }

    @Test
    fun `el final del viaje dice si ha sido solo`() {
        assertEquals(mapOf("state" to "ended"), endedData(alone = false))
        assertEquals(mapOf("state" to "ended", "reason" to "car_silent"), endedData(alone = true))
        val status = TelemetryStatus(events = 12, endedAlone = true)
        val rows = AppCore(demoMode = false).conexionState(0, telemetry = status).details.associate { it.label to it.value }
        assertEquals("Terminado solo · 12 datos", rows["Viaje"])
        val byHand = AppCore(demoMode = false).conexionState(0, telemetry = status.copy(endedAlone = false)).details
        assertEquals("Terminado · 12 datos", byHand.single { it.label == "Viaje" }.value)
    }

    @Test
    fun `solo se piden de mas los PIDs declarados que no se ven`() {
        val extra = RecordOnlyPids(setOf(0x00, 0x20, 0x40, 0x0C, 0x33, 0x1F, 0x01))
        assertEquals(listOf(0x01, 0x1F), extra.next(2))
        assertEquals(listOf(0x33, 0x01), extra.next(2))
        assertEquals(emptyList<Int>(), RecordOnlyPids(emptySet()).next(2))
    }

    @Test
    fun `lo que mas cambia sale en cada ronda y lo fijo una sola vez`() {
        val extra = RecordOnlyPids(setOf(0x9A, 0x49, 0x1C, 0x33))
        assertEquals(listOf(0x49, 0x1C), extra.next(1))
        assertEquals(listOf(0x9A, 0x33), extra.next(1))
        assertEquals(listOf(0x49, 0x33), extra.next(1))
    }

    @Test
    fun `la fila de ubicacion dice por que no se graba`() {
        fun state(access: LocationAccess, status: TelemetryStatus = TelemetryStatus()) =
            AppCore(demoMode = false, locationAccess = access).conexionState(0, telemetry = status)
        fun row(access: LocationAccess, status: TelemetryStatus = TelemetryStatus()) =
            state(access, status).details.single { it.label == "Ubicación" }.value
        assertEquals("Sin permiso: no se graba", row(LocationAccess.NO_PERMISSION))
        assertEquals("Apagada en el móvil", row(LocationAccess.TURNED_OFF))
        assertEquals("Solo aproximada", row(LocationAccess.APPROXIMATE))
        assertEquals("Lista", row(LocationAccess.PRECISE))
        assertEquals("Buscando señal…", row(LocationAccess.PRECISE, TelemetryStatus(recording = true)))
        assertEquals("7 puntos", row(LocationAccess.PRECISE, TelemetryStatus(recording = true, locations = 7)))
        assertTrue(state(LocationAccess.NO_PERMISSION).locationBlocked)
        assertFalse(state(LocationAccess.PRECISE).locationBlocked)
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
