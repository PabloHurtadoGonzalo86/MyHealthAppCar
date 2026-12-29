package com.myhealthappcar.ui

import com.myhealthappcar.diag.CodesGap
import com.myhealthappcar.diag.DiagnosticsSession
import com.myhealthappcar.diag.EcuScanEntry
import com.myhealthappcar.obd.EcuAddress
import com.myhealthappcar.obd.EcuInfo
import com.myhealthappcar.obd.HondaReadResult
import com.myhealthappcar.obd.ObdClient
import com.myhealthappcar.obd.ObdTimeoutException
import com.myhealthappcar.obd.ObdTransport
import com.myhealthappcar.obd.SimulatedAddressing
import com.myhealthappcar.obd.SimulatedElmTransport
import com.myhealthappcar.obd.SimulatedScenario
import com.myhealthappcar.telemetry.scanData
import com.myhealthappcar.ui.model.ConnectionStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.ZoneOffset

class AutoScanTest {
    /** El simulador de 29 bits con lo que se le manda apuntado; [broken] puede fallar en vez de contestar a una orden. */
    private class LoggedTransport : ObdTransport {
        private val car = SimulatedElmTransport(SimulatedScenario.WITH_SAMPLE_FAULTS, SimulatedAddressing.TWENTY_NINE_BIT)
        val sent = ArrayList<String>()
        var broken: (String) -> Exception? = { null }

        /** Lo que contesta el coche en vez del simulador; null para dejarlo como esta. */
        var reply: (String) -> String? = { null }

        /** Contacto quitado: el adaptador sigue ahi y el coche no contesta a nada. */
        var ignitionOff = false

        /** El simulador nunca esta parado: con esto, contesta 0 km/h. */
        var still = false

        override suspend fun open() = car.open()

        override suspend fun send(command: String) {
            sent += command
            car.send(command)
        }

        override suspend fun readResponse(timeoutMs: Long): String {
            val answer = car.readResponse(timeoutMs)
            broken(sent.last())?.let { throw it }
            reply(sent.last())?.let { return it }
            if (still && sent.last().startsWith("010D")) return "18 DA F1 10 03 41 0D 00\r\r"
            return if (ignitionOff && !sent.last().startsWith("AT")) "NO DATA\r\r" else answer
        }

        override suspend fun close() = car.close()

        /** Las direcciones sondeadas, en orden. */
        fun probed(): List<String> = sent.zipWithNext().filter { it.second == "3E00" }.map { it.first.removePrefix("ATSH") }
    }

    private val car = LoggedTransport()

    private suspend fun connected() = DiagnosticsSession(ObdClient(car)).also {
        it.connect()
        car.sent.clear()
    }

    private suspend fun AutoScan.go(session: DiagnosticsSession, stopped: Boolean = true) = advance(session, stopped) { 7L }

    private suspend fun AutoScan.finish(session: DiagnosticsSession): AutoScanStatus {
        repeat(1000) { if (status is AutoScanStatus.Pending) go(session) }
        return status
    }

    @Test
    fun `en marcha no se manda nada`() = runTest {
        val session = connected()
        val scan = AutoScan()
        repeat(5) { scan.go(session, stopped = false) }
        assertEquals(emptyList<String>(), car.sent)
        assertEquals(AutoScanStatus.Pending(percent = 0, waiting = true), scan.status)
    }

    @Test
    fun `da lo mismo que el auto-escaneo a mano`() = runTest {
        val session = connected()
        val manual = session.scanEcus {}
        assertTrue(manual.any { (it.udsFaultCount ?: 0) > 0 })
        assertEquals(AutoScanStatus.Done(manual, 7L), AutoScan().finish(session))
    }

    @Test
    fun `empieza por frenos, direccion y airbags y lee sus codigos antes de seguir`() = runTest {
        val session = connected()
        val scan = AutoScan()
        scan.go(session)
        assertEquals(listOf("DA28F1", "DA2AF1", "DA2BF1", "DA30F1", "DA53F1"), car.probed().take(5))
        // En el simulador contestan 28 y 53: antes del siguiente lote se piden sus codigos.
        val probedFirst = car.probed().size
        repeat(2) { scan.go(session) }
        assertEquals(probedFirst, car.probed().size)
        assertEquals(2, car.sent.count { it == "1902FF" })
    }

    @Test
    fun `se queda en pausa al arrancar y al parar sigue sin repetir ninguna direccion`() = runTest {
        val session = connected()
        val scan = AutoScan()
        repeat(6) { scan.go(session) }
        val before = car.sent.size
        val percent = (scan.status as AutoScanStatus.Pending).percent
        assertTrue(percent > 0)
        repeat(10) { scan.go(session, stopped = false) }
        assertEquals(before, car.sent.size)
        assertEquals(AutoScanStatus.Pending(percent, waiting = true), scan.status)
        scan.finish(session)
        // Todas menos F1, que es el propio equipo de diagnostico.
        assertEquals(255, car.probed().size)
        assertEquals(255, car.probed().toSet().size)
    }

    @Test
    fun `parado da varios pasos seguidos y en cuanto arranca deja de darlos`() = runTest {
        val session = connected()
        val scan = AutoScan()
        scan.go(session) // al acabar el primer paso ya va en marcha
        assertEquals(8, car.probed().size)
        assertEquals(0, car.sent.count { it == "1902FF" })
        car.still = true
        val manual = session.scanEcus {}
        car.sent.clear()
        scan.go(session)
        assertEquals(3, car.sent.count { it.startsWith("010D") })
        assertEquals(AutoScanStatus.Done(manual, 7L), scan.finish(session))
    }

    @Test
    fun `tras tres pasos fallidos se deja, sin tumbar el viaje`() = runTest {
        val session = connected()
        car.broken = { if (it == "3E00") ObdTimeoutException("sin respuesta") else null }
        val scan = AutoScan()
        assertEquals(AutoScanStatus.Failed, scan.finish(session))
        // Cada paso se corta solo al tercer silencio seguido.
        assertEquals(9, car.probed().size)
        car.broken = { null }
        scan.go(session)
        assertEquals(9, car.probed().size)
        assertEquals(setOf(0x0D), session.readPids(listOf(0x0D)).keys)
    }

    @Test
    fun `un lote que falla se repite entero`() = runTest {
        val session = connected()
        val manual = session.scanEcus {}
        val scan = AutoScan()
        car.broken = { if (it == "3E00") ObdTimeoutException("sin respuesta") else null }
        repeat(2) { scan.go(session) }
        car.broken = { null }
        assertEquals(AutoScanStatus.Done(manual, 7L), scan.finish(session))
    }

    @Test
    fun `lo sondeado con el contacto ya quitado no cuenta`() = runTest {
        val session = connected()
        val manual = session.scanEcus {}
        val scan = AutoScan()
        car.ignitionOff = true
        scan.go(session)
        assertEquals(AutoScanStatus.Pending(percent = 0, waiting = false), scan.status)
        car.ignitionOff = false
        scan.go(session)
        car.ignitionOff = true
        scan.go(session) // la primera centralita encontrada no puede dar sus codigos
        car.ignitionOff = false
        assertEquals(AutoScanStatus.Done(manual, 7L), scan.finish(session))
    }

    @Test
    fun `una conexion perdida se propaga y tras reconectar sigue por donde iba`() = runTest {
        val manual = connected().scanEcus {}
        val scan = AutoScan()
        val first = connected()
        repeat(6) { scan.go(first) }
        car.broken = { if (it == "3E00") IOException("enlace perdido") else null }
        var lost = false
        try {
            // Puede quedar alguna centralita por identificar antes del siguiente sondeo.
            repeat(10) { scan.go(first) }
        } catch (_: IOException) {
            lost = true
        }
        assertTrue(lost)
        car.broken = { null }
        car.sent.clear()
        assertEquals(AutoScanStatus.Done(manual, 7L), scan.finish(connected()))
        assertFalse("DA28F1" in car.probed())
    }

    @Test
    fun `pregunta que pieza es a cada centralita, y nunca en marcha`() = runTest {
        val session = connected()
        val scan = AutoScan()
        repeat(3) { scan.go(session) }
        assertEquals(0, car.sent.count { it.startsWith("22") })
        repeat(5) { scan.go(session, stopped = false) }
        assertEquals(0, car.sent.count { it.startsWith("22") })
        val done = scan.finish(session) as AutoScanStatus.Done
        assertEquals(setOf("22F181", "22F112"), car.sent.filter { it.startsWith("22") }.toSet())
        // La que se niega conserva su resultado y las dos respuestas; a las demas les basta la primera pregunta.
        val refused = done.entries.single { it.reference == null }
        assertEquals(mapOf(0xF181 to HondaReadResult.Negative(0x31), 0xF112 to HondaReadResult.NoResponse), refused.identification)
        assertTrue(done.entries.size > 1)
        assertTrue((done.entries - refused).all { it.reference == SimulatedElmTransport.SIMULATED_PART_NUMBER })
        val recorded = (scanData(listOf(refused))["ecus"] as List<*>).single() as Map<*, *>
        assertEquals(mapOf("F181" to mapOf("nrc" to "31"), "F112" to null), recorded["identification"])
    }

    @Test
    fun `a la que rechaza el servicio de codigos se los pide una vez por OBD, solo a ella y parado`() = runTest {
        val session = connected()
        car.reply = { command ->
            when {
                command == "1902FF" && target() == "28" -> "18 DA F1 28 03 7F 19 11 00 00 00 00\r\r"
                command == "03" || command == "07" -> "18 DA F1 28 03 7F $command 11 00 00 00 00\r\r"
                else -> null
            }
        }
        val scan = AutoScan()
        repeat(3) { scan.go(session) }
        val parked = car.sent.size
        repeat(5) { scan.go(session, stopped = false) }
        assertEquals(parked, car.sent.size)
        val done = scan.finish(session) as AutoScanStatus.Done
        for (service in listOf("1902FF", "03", "07")) {
            assertEquals(1, car.sent.indices.count { car.sent[it] == service && target(it) == "28" })
        }
        assertEquals(2, car.sent.count { it == "03" || it == "07" })
        val refused = done.entries.single { it.info.address.requestId == 0x18DA28F1 }
        assertEquals(CodesGap.NO_LOS_DA, refused.codesGap)
        assertEquals(SimulatedElmTransport.SIMULATED_PART_NUMBER, refused.reference)
        // En el registro del viaje solo lleva motivo la que no tiene cuenta de fallos.
        val recorded = (scanData(done.entries)["ecus"] as List<*>).map { it as Map<*, *> }
        assertEquals("no_los_da", recorded.single { it["request_id"] == "18DA28F1" }["codes_gap"])
        assertTrue(recorded.all { (it["fault_count"] == null) == (it["codes_gap"] != null) })
    }

    /** A que centralita va la peticion [index] (la ultima si no se dice): la ultima cabecera puesta antes de ella. */
    private fun target(index: Int = car.sent.lastIndex): String =
        car.sent.take(index).last { it.startsWith("ATSH") }.removePrefix("ATSHDA").take(2)

    @Test
    fun `que falle la pregunta de la pieza no estropea el escaneo`() = runTest {
        val session = connected()
        val codes = session.scanEcus {}.map { it.info to it.udsFaultCount }
        car.broken = { if (it.startsWith("22")) ObdTimeoutException("sin respuesta") else null }
        val done = AutoScan().finish(session) as AutoScanStatus.Done
        assertEquals(codes, done.entries.map { it.info to it.udsFaultCount })
        assertTrue(done.entries.all { it.reference == null && it.identification.values.all { answer -> answer == null } })
    }

    @Test
    fun `aunque el coche calle siempre tras esa pregunta se acaba el escaneo con todos los codigos`() = runTest {
        val session = connected()
        val codes = session.scanEcus {}.map { it.info to it.udsFaultCount }
        car.reply = { command -> "NO DATA\r\r".takeIf { command.startsWith("010D") && lastRequestWasIdentification() } }
        val done = AutoScan().finish(session) as AutoScanStatus.Done
        assertEquals(codes, done.entries.map { it.info to it.udsFaultCount })
    }

    /** Si lo ultimo que se le pidio al coche, sin contar la velocidad, fue que pieza es. */
    private fun lastRequestWasIdentification(): Boolean =
        car.sent.last { !it.startsWith("AT") && !it.startsWith("010D") }.startsWith("22F1")

    @Test
    fun `si lo primero que da no es texto se le hace la segunda pregunta`() = runTest {
        val session = connected()
        fun answer(did: String, data: String): String {
            val ecu = car.sent.last { it.startsWith("ATSHDA") }.substring(6, 8)
            return "18 DA F1 $ecu 05 62 F1 $did $data\r\r"
        }
        car.reply = { command ->
            when (command) {
                "22F181" -> answer("81", "01 FF")
                "22F112" -> answer("12", "41 42")
                else -> null
            }
        }
        val done = AutoScan().finish(session) as AutoScanStatus.Done
        assertTrue(done.entries.isNotEmpty())
        for (entry in done.entries.filter { it.info.respondedToUds }) {
            assertEquals("AB", entry.reference)
            assertEquals(setOf(0xF181, 0xF112), entry.identification.keys)
        }
    }

    @Test
    fun `las que faltan por identificar en el coche real van en los dos primeros lotes`() = runTest {
        val session = connected()
        AutoScan().finish(session)
        assertTrue(car.probed().take(16).containsAll(listOf("DAE5F1", "DAEDF1", "DAB3F1")))
        assertEquals(listOf("DAB0F1", "DAB3F1"), car.probed().filter { it == "DAB0F1" || it == "DAB3F1" })
    }

    @Test
    fun `uno hecho a mano lo da por hecho`() = runTest {
        val session = connected()
        val scan = AutoScan()
        scan.replaceWith(emptyList(), atMillis = 3L)
        scan.go(session)
        assertEquals(AutoScanStatus.Done(emptyList(), 3L), scan.status)
        assertEquals(emptyList<String>(), car.sent)
    }

    @Test
    fun `uno a mano que termina a mitad de un paso no se pisa`() = runTest {
        val session = connected()
        val scan = AutoScan()
        car.broken = { if (it.startsWith("010D")) scan.replaceWith(emptyList(), atMillis = 3L); null }
        assertFalse(scan.advance(session, stopped = true) { 7L })
        assertEquals(AutoScanStatus.Done(emptyList(), 3L), scan.status)
    }

    @Test
    fun `la fila de Conexion cuenta como va`() {
        fun row(status: AutoScanStatus?, connection: ConnectionStatus = ConnectionStatus.CONECTADO, demo: Boolean = false) =
            AppCore(demoMode = demo, connection = connection, autoScan = status)
                .conexionState(nowMillis = 0, zone = ZoneOffset.UTC).details.singleOrNull { it.label == "Auto-escaneo" }?.value

        fun ecu(faults: Int?, uds: Boolean = true) =
            EcuScanEntry(EcuInfo(EcuAddress(0x18DA28F1, 0x18DAF128), respondedToObd = !uds, respondedToUds = uds, knownName = null), faults)

        val pending = AutoScanStatus.Pending(percent = 42, waiting = false)
        assertEquals(null, row(null))
        assertEquals(null, row(pending, demo = true))
        assertEquals("En curso · 42 %", row(pending))
        assertEquals("En pausa hasta parar · 42 %", row(pending.copy(waiting = true)))
        assertEquals("En pausa · 42 %", row(pending, ConnectionStatus.CONECTANDO))
        assertEquals("Sin terminar · 42 %", row(pending, ConnectionStatus.DESCONECTADO))
        assertEquals("No completado", row(AutoScanStatus.Failed))
        assertEquals("Ninguna centralita ha respondido", row(AutoScanStatus.Done(emptyList(), 0)))
        val clean = AutoScanStatus.Done(listOf(ecu(0), ecu(0)), 0)
        assertEquals("2 centralitas · sin fallos", row(clean))
        assertEquals("2 centralitas · sin fallos", row(clean, ConnectionStatus.DESCONECTADO))
        val faulty = AutoScanStatus.Done(listOf(ecu(1), ecu(0), ecu(null)), 0)
        assertEquals("3 centralitas · 1 fallo · 1 sin leer", row(faulty))
        // Sin leer ninguna no se sabe si tienen fallos: no se dice que no.
        assertEquals("1 centralita · 1 sin leer", row(AutoScanStatus.Done(listOf(ecu(null, uds = false)), 0)))
        assertEquals("2 centralitas · 2 sin leer", row(AutoScanStatus.Done(listOf(ecu(null), ecu(null)), 0)))
        val refused = ecu(null).copy(codesGap = CodesGap.NO_LOS_DA)
        val obdOnly = ecu(null).copy(codesGap = CodesGap.SIN_CODIGOS_OBD)
        assertEquals("2 centralitas · sin fallos · 1 no da códigos", row(AutoScanStatus.Done(listOf(ecu(0), refused), 0)))
        assertEquals("2 centralitas · 2 no dan códigos", row(AutoScanStatus.Done(listOf(refused, refused), 0)))
        val mixed = AutoScanStatus.Done(listOf(ecu(0), ecu(null), refused, refused, obdOnly), 0)
        assertEquals("5 centralitas · sin fallos · 1 sin leer · 2 no dan códigos · 1 sin códigos OBD", row(mixed))
    }
}
