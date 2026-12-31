package com.myhealthappcar.ui

import com.myhealthappcar.obd.ObdTransport
import com.myhealthappcar.obd.SimulatedAddressing
import com.myhealthappcar.obd.SimulatedElmTransport
import com.myhealthappcar.obd.SimulatedScenario

/** El simulador de 29 bits con lo que se le manda apuntado; [broken] puede fallar en vez de contestar a una orden. */
internal class LoggedTransport : ObdTransport {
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

    /** A que centralita va la peticion [index] (la ultima si no se dice): la ultima cabecera puesta antes; vacio si ninguna. */
    fun target(index: Int = sent.lastIndex): String =
        sent.take(index).lastOrNull { it.startsWith("ATSH") }.orEmpty().removePrefix("ATSHDA").take(2)
}
