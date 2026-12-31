package com.myhealthappcar.ui

import com.myhealthappcar.diag.CodesGap
import com.myhealthappcar.diag.DiagnosticsSession
import com.myhealthappcar.obd.ObdClient
import com.myhealthappcar.obd.ObdTimeoutException
import com.myhealthappcar.telemetry.scanData
import com.myhealthappcar.ui.model.ConnectionStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.ZoneOffset

class CodesReviewTest {
    private val car = LoggedTransport().apply { still = true }
    private val scan = AutoScan()
    private val review = CodesReview(scan)
    private var clock = 0L

    private val done get() = scan.status as AutoScanStatus.Done

    private suspend fun connected() = DiagnosticsSession(ObdClient(car)).also { it.connect() }

    /** Una sesion con el auto-escaneo ya hecho en el instante 0 y nada apuntado. */
    private suspend fun scanned(): DiagnosticsSession = connected().also { session ->
        repeat(1000) { if (scan.status is AutoScanStatus.Pending) scan.advance(session, stopped = true) { clock } }
        assertTrue(done.entries.size > 2)
        car.sent.clear()
    }

    private suspend fun go(session: DiagnosticsSession, stopped: Boolean = true) = review.advance(session, stopped) { clock }

    /** Turnos hasta que se publica algo. */
    private suspend fun untilPublished(session: DiagnosticsSession): Set<Int> {
        repeat(20) { go(session).let { if (it.isNotEmpty()) return it } }
        error("no se ha publicado nada")
    }

    /** A que centralitas se les ha pedido la lista de codigos, en orden. */
    private fun asked(): List<String> = car.sent.indices.filter { car.sent[it] == "1902FF" }.map(car::target)

    private fun entry(ecu: Int) = done.entries.single { it.info.address.requestId == physicalRequest(ecu) }

    /** Lo que contesta la 28 a la lista de codigos: ninguno o uno inventado, con su estado. */
    private fun brakesAnswer(status: String?) {
        car.reply = { command ->
            when {
                command != "1902FF" || car.target() != "28" -> null
                status == null -> "18 DA F1 28 03 59 02 FF\r\r"
                else -> "18 DA F1 28 07 59 02 FF 52 34 11 $status\r\r"
            }
        }
    }

    @Test
    fun `antes de tiempo o en marcha no se manda nada`() = runTest {
        val session = scanned()
        clock = REVIEW_EVERY_MS - 1
        repeat(5) { assertEquals(emptySet<Int>(), go(session)) }
        clock = REVIEW_EVERY_MS
        repeat(5) { assertEquals(emptySet<Int>(), go(session, stopped = false)) }
        assertEquals(emptyList<String>(), car.sent)
    }

    @Test
    fun `sin el auto-escaneo terminado no hay repaso`() = runTest {
        val session = connected()
        car.sent.clear()
        clock = 2 * REVIEW_EVERY_MS
        repeat(5) { assertEquals(emptySet<Int>(), go(session)) }
        assertEquals(emptyList<String>(), car.sent)
    }

    @Test
    fun `a su hora y parado solo repite la lista de codigos, primero la de frenos y airbags`() = runTest {
        val session = scanned()
        val before = done
        clock = REVIEW_EVERY_MS
        val reread = untilPublished(session)
        assertEquals(before.entries.map { it.info.address.requestId }.toSet() - physicalRequest(0x53), reread)
        assertEquals(listOf("28", "53"), asked().take(2))
        assertEquals(asked().distinct(), asked())
        assertEquals(setOf("1902FF"), car.sent.filterNot { it.startsWith("AT") || it.startsWith("010D") }.toSet())
        assertEquals(before.entries, done.entries)
        // Hasta la siguiente vuelta, nada mas.
        car.sent.clear()
        clock = 2 * REVIEW_EVERY_MS - 1
        repeat(5) { assertEquals(emptySet<Int>(), go(session)) }
        assertEquals(emptyList<String>(), car.sent)
        clock = 2 * REVIEW_EVERY_MS
        untilPublished(session)
        assertEquals("28", asked().first())
    }

    @Test
    fun `el plazo cuenta desde que se leyeron los codigos, no desde que acabo el escaneo`() = runTest {
        val session = connected()
        // La primera centralita se lee al salir; el resto del escaneo se queda esperando a otra parada.
        repeat(2) { scan.advance(session, stopped = true) { 0L } }
        clock = REVIEW_EVERY_MS
        repeat(1000) { if (scan.status is AutoScanStatus.Pending) scan.advance(session, stopped = true) { clock } }
        assertEquals(REVIEW_EVERY_MS, done.atMillis)
        car.sent.clear()
        go(session)
        assertEquals("28", asked().first())
    }

    @Test
    fun `se queda en pausa al arrancar y al parar sigue por donde iba`() = runTest {
        val session = scanned()
        clock = REVIEW_EVERY_MS
        car.still = false // el simulador va en marcha: tras la primera lectura ya no esta parado
        assertEquals(emptySet<Int>(), go(session))
        assertEquals(listOf("28"), asked())
        repeat(5) { assertEquals(emptySet<Int>(), go(session, stopped = false)) }
        assertEquals(listOf("28"), asked())
        car.still = true
        untilPublished(session)
        assertEquals(1, asked().count { it == "28" })
    }

    @Test
    fun `a la que no da codigos no se le vuelve a preguntar`() = runTest {
        car.reply = { command ->
            when {
                car.target() != "28" -> null
                command == "1902FF" -> "18 DA F1 28 03 7F 19 11\r\r"
                command == "03" || command == "07" -> "18 DA F1 28 03 7F $command 11\r\r"
                else -> null
            }
        }
        val session = scanned()
        assertEquals(CodesGap.NO_LOS_DA, entry(0x28).codesGap)
        clock = REVIEW_EVERY_MS
        assertFalse(physicalRequest(0x28) in untilPublished(session))
        assertFalse("28" in asked())
        assertEquals(CodesGap.NO_LOS_DA, entry(0x28).codesGap)
    }

    @Test
    fun `un fallo que aparece despues se publica sin esperar al resto`() = runTest {
        brakesAnswer(null)
        val session = scanned()
        val before = entry(0x28)
        assertEquals(0, before.udsFaultCount)
        // Una comprobacion sin terminar (0x40) no es un fallo.
        brakesAnswer("40")
        clock = REVIEW_EVERY_MS
        untilPublished(session)
        assertEquals(0, entry(0x28).udsFaultCount)
        val cleanAt = done.atMillis

        brakesAnswer("08")
        clock = 2 * REVIEW_EVERY_MS
        car.sent.clear()
        assertEquals(setOf(physicalRequest(0x28)), go(session))
        assertEquals(listOf("28"), asked())
        assertEquals(1, entry(0x28).udsFaultCount)
        assertEquals(before.identification, entry(0x28).identification)
        // Las demas aun no se han vuelto a leer: la hora no cambia hasta que acaba el repaso.
        assertEquals(cleanAt, done.atMillis)
        val core = AppCore(demoMode = false, connection = ConnectionStatus.CONECTADO).autoScanned(done)
        assertEquals(done.entries, core.scanEntries)
        val row = core.conexionState(nowMillis = clock, zone = ZoneOffset.UTC).details.single { it.label == "Auto-escaneo" }.value
        assertTrue(row, "fallo" in row && "sin fallos" !in row)
        // Lo ya publicado no se repite al acabar.
        assertFalse(physicalRequest(0x28) in untilPublished(session))
        assertEquals(1, entry(0x28).udsFaultCount)
    }

    @Test
    fun `si una no se puede releer se queda lo de antes, y la hora tampoco avanza`() = runTest {
        val session = scanned()
        val before = entry(0x28)
        assertTrue((before.udsFaultCount ?: 0) > 0)
        car.broken = { if (it == "1902FF" && car.target() == "28") ObdTimeoutException("sin respuesta") else null }
        clock = REVIEW_EVERY_MS
        val reread = untilPublished(session)
        assertFalse(physicalRequest(0x28) in reread)
        assertEquals(before, entry(0x28))
        assertEquals(0L, done.atMillis)
        car.broken = { null }
        clock = 2 * REVIEW_EVERY_MS
        assertTrue(physicalRequest(0x28) in untilPublished(session))
    }

    @Test
    fun `la hora avanza cuando se han vuelto a leer todas`() = runTest {
        brakesAnswer(null)
        val session = scanned()
        car.reply = { command -> if (command == "1902FF") "18 DA F1 ${car.target()} 03 59 02 FF\r\r" else null }
        clock = REVIEW_EVERY_MS
        untilPublished(session)
        assertEquals(REVIEW_EVERY_MS, done.atMillis)
        assertTrue(done.entries.all { it.udsFaultCount == 0 })
    }

    @Test
    fun `con el contacto quitado no se borra nada y a la tercera se deja para mas tarde`() = runTest {
        val session = scanned()
        val before = done
        clock = REVIEW_EVERY_MS
        car.ignitionOff = true
        car.still = false
        repeat(5) { assertEquals(emptySet<Int>(), go(session)) }
        assertEquals(listOf("28", "28", "28"), asked())
        assertSame(before, scan.status)
        car.ignitionOff = false
        car.still = true
        clock = 2 * REVIEW_EVERY_MS
        assertTrue(physicalRequest(0x28) in untilPublished(session))
        assertEquals(before.entries, done.entries)
    }

    @Test
    fun `una conexion perdida se propaga y tras reconectar sigue por donde iba`() = runTest {
        val first = scanned()
        val before = done.entries
        clock = REVIEW_EVERY_MS
        car.broken = { if (it == "1902FF" && car.target() == "53") IOException("enlace perdido") else null }
        var lost = false
        try {
            go(first)
        } catch (_: IOException) {
            lost = true
        }
        assertTrue(lost)
        assertEquals(listOf("28", "53"), asked())
        car.broken = { null }
        val second = connected()
        car.sent.clear()
        assertTrue(physicalRequest(0x28) in untilPublished(second))
        assertEquals("53", asked().first())
        assertEquals(before, done.entries)
    }

    @Test
    fun `uno a mano que termina a mitad de un repaso no se pisa, y el plazo vuelve a empezar`() = runTest {
        val session = scanned()
        val manual = done.entries.drop(1)
        clock = REVIEW_EVERY_MS
        car.broken = { if (it == "1902FF") scan.replaceWith(manual, clock); null }
        assertEquals(emptySet<Int>(), go(session))
        assertEquals(AutoScanStatus.Done(manual, REVIEW_EVERY_MS), scan.status)
        car.broken = { null }
        car.sent.clear()
        clock = 2 * REVIEW_EVERY_MS - 1
        repeat(5) { assertEquals(emptySet<Int>(), go(session)) }
        assertEquals(emptyList<String>(), car.sent)
        clock = 2 * REVIEW_EVERY_MS
        untilPublished(session)
        assertEquals(manual, done.entries)
    }

    @Test
    fun `sin ninguna centralita que repasar no se manda nada`() = runTest {
        val session = connected()
        car.sent.clear()
        scan.replaceWith(emptyList(), 0L)
        clock = 5 * REVIEW_EVERY_MS
        repeat(3) { assertEquals(emptySet<Int>(), go(session)) }
        assertEquals(emptyList<String>(), car.sent)
    }

    @Test
    fun `en el registro van todas y se dice cuales se han releido`() = runTest {
        scanned()
        val reviewed = scanData(done.entries, setOf(physicalRequest(0x28)))
        assertEquals(done.entries.size, (reviewed["ecus"] as List<*>).size)
        assertEquals(listOf("18DA28F1"), reviewed["reread"])
        assertFalse("reread" in scanData(done.entries))
    }
}
