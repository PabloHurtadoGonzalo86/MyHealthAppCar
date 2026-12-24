package com.myhealthappcar.ui

import com.myhealthappcar.diag.LiveSpecs
import kotlinx.coroutines.delay

private const val RECONNECT_DELAY_MS = 10_000L
private const val GIVE_UP_MS = 600_000L
private const val BITMAP_STEP = 0x20

/** Lo que no cambia en un viaje: norma OBD, sondas presentes, tipo de combustible, valores maximos... Basta una vez. */
private val FIXED_PIDS = setOf(0x13, 0x1C, 0x1D, 0x4F, 0x50, 0x51, 0x5F)

/**
 * Repite [connect], que dura lo que la sesion y devuelve si hubo conexion. Si la primera falla no insiste: el usuario
 * esta delante y ve el motivo. Despues reintenta hasta pasar [GIVE_UP_MS] seguidos sin conectar.
 */
internal suspend fun keepConnected(connect: suspend () -> Boolean, now: () -> Long, onLost: () -> Unit) {
    if (!connect()) return
    var lastContact = now()
    while (now() - lastContact < GIVE_UP_MS) {
        onLost()
        delay(RECONNECT_DELAY_MS)
        if (connect()) lastContact = now()
    }
}

/** Lo que mas cambia al conducir: pedal, aire y mezcla, y tension y corriente de la bateria hibrida (9A). */
private val BUSY_PIDS = setOf(0x24, 0x49, 0x66, 0x9A)

/**
 * Reparte en rondas los PIDs que el coche declara y la app no muestra, para grabarlos sin frenar los relojes. Los
 * multiplos de 20h solo son los mapas de PIDs soportados.
 */
internal class RecordOnlyPids(supported: Set<Int>) {
    private val shown = LiveSpecs.all.map { it.pid }.toSet()
    private val declared = supported.filter { it !in shown && it % BITMAP_STEP != 0 }.sorted()
    private val busy = ArrayDeque(declared.filter { it in BUSY_PIDS })
    private val rest = ArrayDeque(declared.filter { it !in BUSY_PIDS })

    /** Uno de los que mas cambian y los [count] siguientes del resto; los de valor fijo salen solo la primera vez. */
    fun next(count: Int): List<Int> = buildList {
        busy.removeFirstOrNull()?.let {
            add(it)
            busy.addLast(it)
        }
        repeat(minOf(count, rest.size)) {
            val pid = rest.removeFirst()
            add(pid)
            if (pid !in FIXED_PIDS) rest.addLast(pid)
        }
    }
}
