package com.myhealthappcar.ui

import com.myhealthappcar.diag.LiveSpecs
import kotlinx.coroutines.delay

private const val RECONNECT_DELAY_MS = 10_000L
private const val GIVE_UP_MS = 600_000L
private const val BITMAP_STEP = 0x20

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

/** PIDs que el coche declara y la app no muestra; los multiplos de 20h solo son los mapas de PIDs soportados. */
internal fun recordOnlyPids(supported: Set<Int>): List<Int> {
    val shown = LiveSpecs.all.map { it.pid }.toSet()
    return supported.filter { it !in shown && it % BITMAP_STEP != 0 }.sorted()
}
