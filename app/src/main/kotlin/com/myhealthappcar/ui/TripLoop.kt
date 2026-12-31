package com.myhealthappcar.ui

import com.myhealthappcar.diag.LiveSpecs
import com.myhealthappcar.obd.HondaRead
import com.myhealthappcar.obd.HondaReadResult
import com.myhealthappcar.obd.HondaReads
import kotlinx.coroutines.delay

private const val RECONNECT_DELAY_MS = 10_000L

/** Sin noticias de un coche que estaba en marcha: lo mas probable es que se haya cortado el Bluetooth. */
private const val GIVE_UP_MS = 600_000L

/** Sin noticias de un coche que estaba parado: lo mas probable es que lo hayan apagado. */
private const val PARKED_GIVE_UP_MS = 300_000L
private const val BITMAP_STEP = 0x20

/** Lo que no cambia en un viaje: norma OBD, sondas presentes, tipo de combustible, valores maximos... Basta una vez. */
private val FIXED_PIDS = setOf(0x13, 0x1C, 0x1D, 0x4F, 0x50, 0x51, 0x5F)

/**
 * Cuando fue la ultima vez que el coche dio datos en vivo en este viaje, y si entonces estaba parado. Que el adaptador
 * conecte no cuenta: tiene corriente con el coche apagado.
 */
internal class CarContact(private val now: () -> Long) {
    private var lastAt = now()
    private var parked = false

    /** Si el coche ha llegado a dar datos en vivo. */
    var everLive = false
        private set

    /** [speed] es null si esta vez no ha llegado la velocidad: vale la ultima que se leyo. */
    fun onLive(speed: Double?) {
        everLive = true
        lastAt = now()
        if (speed != null) parked = speed == 0.0
    }

    /** Ahora no se le piden datos en vivo (auto-escaneo a mano, o un coche que no los da): eso no es que el coche calle. */
    fun onBusy() {
        lastAt = now()
    }

    /**
     * Sin nada que pedirle en vivo, si es que ha callado: ya habia dado datos en este viaje, o no ha dicho ni que PIDs
     * tiene ([declared] vacio) aunque acaba de conectar. Uno que declara otros es un coche que no los da.
     */
    fun wentSilent(declared: Set<Int>): Boolean = everLive || declared.isEmpty()

    fun lost(): Boolean = now() - lastAt >= if (parked) PARKED_GIVE_UP_MS else GIVE_UP_MS
}

/**
 * Repite [connect], que dura lo que la sesion y devuelve si hubo conexion. Si la primera falla no insiste: el usuario
 * esta delante y ve el motivo. Despues reintenta hasta que [contact] da el coche por apagado. Devuelve si el viaje ha
 * terminado asi, solo.
 */
internal suspend fun keepConnected(connect: suspend () -> Boolean, contact: CarContact, onLost: () -> Unit): Boolean {
    if (!connect()) return false
    // Siempre un reintento por lo menos: si el movil se ha dormido, el ultimo dato ya es viejo al notar la caida.
    do {
        onLost()
        delay(RECONNECT_DELAY_MS)
        // Que conecte no basta: lo que cuenta es que el coche de datos, y eso lo sabe [contact].
        val _ = connect()
    } while (!contact.lost())
    return true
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

/** Fallos seguidos con los que se deja de pedir una lectura: el coche no la tiene, o no sabe contestarla. */
private const val MAX_FAILURES = 3

/**
 * Decide que lectura propia de Honda toca. La lista no esta probada en este coche, asi que cada una se estrena con el
 * coche parado y en marcha solo se repiten las que ya contestaron, salvo las de los frenos, que nunca se piden rodando.
 */
internal class HondaRecorder(reads: List<HondaRead> = HondaReads.ALL) {
    private val untried = ArrayDeque(reads)
    private val known = ArrayDeque<HondaRead>()
    private val failures = HashMap<HondaRead, Int>()

    fun next(stopped: Boolean): HondaRead? {
        if (stopped) untried.removeFirstOrNull()?.let { return it }
        val index = known.indexOfFirst { stopped || it.ecu !in HondaReads.BRAKE_ECUS }
        return if (index < 0) null else known.removeAt(index)
    }

    /** Hay que llamarla con el resultado de cada lectura que da [next]; null es que fallo la respuesta. */
    fun onResult(read: HondaRead, result: HondaReadResult?) {
        when (result) {
            is HondaReadResult.Ok -> {
                failures.remove(read)
                known.addLast(read)
            }
            is HondaReadResult.Negative, HondaReadResult.NoResponse, null -> {
                val count = (failures[read] ?: 0) + 1
                failures[read] = count
                // Vuelve a la cola de las que solo se prueban con el coche parado.
                if (count < MAX_FAILURES) untried.addLast(read)
            }
        }
    }
}
