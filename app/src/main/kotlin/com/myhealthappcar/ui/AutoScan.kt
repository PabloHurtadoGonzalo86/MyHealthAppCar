package com.myhealthappcar.ui

import com.myhealthappcar.diag.DiagnosticsSession
import com.myhealthappcar.diag.EcuScanEntry
import com.myhealthappcar.diag.HondaEcuNames
import com.myhealthappcar.diag.LiveSpecs
import com.myhealthappcar.obd.EcuInfo
import com.myhealthappcar.obd.HondaReads

/** Direcciones por paso: poco mas de un segundo con el adaptador real, y despues se vuelve a mirar la velocidad. */
private const val BATCH_SIZE = 8

/** Pasos entre dos lecturas en vivo completas; antes de cada uno se ha leido 0 km/h. */
private const val STEPS_PER_TURN = 3

/** Pasos fallidos seguidos con los que se deja: el adaptador no puede con el escaneo y el viaje importa mas. */
private const val MAX_FAILED_STEPS = 3
private const val ALL_DONE = 100

/** Frenos, servofreno, direccion y airbags en otros Honda (ver [HondaEcuNames]): lo que el OBD estandar no consulta. */
internal val SAFETY_ECUS = HondaReads.BRAKE_ECUS + setOf(0x2B, 0x30, 0x53)

/**
 * Contestan en el coche real, pero sin nombre conocido o sin dar sus codigos: van pronto para que tambien un viaje corto les
 * pregunte que pieza son. La B0 va antes que la B3: segun opendbc pueden ser la misma camara.
 */
private val UNIDENTIFIED_ECUS = listOf(0xE5, 0xED, 0xB0, 0xB3, 0xD8, 0xB7)

/** Las 256 direcciones de 29 bits, por orden de interes: una parada corta ya da lo mas importante. */
private val CANDIDATES: List<Int> =
    (SAFETY_ECUS + UNIDENTIFIED_ECUS + HondaEcuNames.addresses + HondaReads.ALL.map { it.ecu } + (0x00..0xFF))
        .map(::physicalRequest)

/** El identificador fisico de peticion de 29 bits: `18 DA <destino> F1`. */
internal fun physicalRequest(ecu: Int): Int = 0x18DA00F1 or (ecu shl 8)

/** La velocidad, pedida ahora; null si el coche no contesta. */
internal suspend fun DiagnosticsSession.readSpeed(): Double? = readPids(listOf(LiveSpecs.PID_SPEED))[LiveSpecs.PID_SPEED]?.value

/** Como va el auto-escaneo que la app hace sola en cada viaje. */
sealed interface AutoScanStatus {
    /** Sin terminar; [waiting] si espera a que el coche pare. */
    data class Pending(val percent: Int, val waiting: Boolean) : AutoScanStatus
    data class Done(val entries: List<EcuScanEntry>, val atMillis: Long) : AutoScanStatus
    data object Failed : AutoScanStatus
}

/**
 * El auto-escaneo que la app hace sola, una vez por viaje y solo con el coche parado. Va a pasos cortos entre dos lecturas
 * de velocidad: al arrancar se queda en pausa y en la siguiente parada sigue por donde iba, sin parar los datos en vivo.
 * Dura lo que el viaje, asi que tampoco empieza de cero tras una reconexion. Los codigos los vuelve a leer [CodesReview].
 */
internal class AutoScan(candidates: List<Int> = CANDIDATES) {
    private val total = candidates.size
    private val pending = ArrayDeque(candidates)
    private val unread = ArrayDeque<EcuInfo>()
    private val unidentified = ArrayDeque<EcuScanEntry>()
    private val entries = ArrayList<EcuScanEntry>()
    private val readAt = HashMap<Int, Long>()
    private var failedSteps = 0

    /** Si el coche seguia parado al acabar el ultimo paso. */
    private var stillStopped = false

    var status: AutoScanStatus = AutoScanStatus.Pending(percent = 0, waiting = false)
        private set

    /** Cuando se leyeron los codigos de cada centralita, por direccion: el escaneo puede acabar muchos minutos despues. */
    val codesReadAt: Map<Int, Long> get() = readAt

    /**
     * [stopped] tiene que salir de una lectura de velocidad recien hecha: sin ella, el coche cuenta como en marcha. Devuelve
     * si [status] sale de estos pasos; no si ya habia acabado o si uno hecho a mano ha terminado mientras tanto.
     */
    suspend fun advance(session: DiagnosticsSession, stopped: Boolean, now: () -> Long): Boolean {
        if (status !is AutoScanStatus.Pending) return false
        if (stopped) {
            var steps = 0
            do step(session, now) while (++steps < STEPS_PER_TURN && stillStopped && hasWork())
        }
        if (status !is AutoScanStatus.Pending) return false
        status = when {
            failedSteps >= MAX_FAILED_STEPS -> AutoScanStatus.Failed
            !hasWork() -> AutoScanStatus.Done(entries.sortedBy { it.info.address.requestId }, now())
            else -> AutoScanStatus.Pending(percent(), waiting = !stopped)
        }
        return true
    }

    private fun hasWork(): Boolean =
        status is AutoScanStatus.Pending && (pending.isNotEmpty() || unread.isNotEmpty() || unidentified.isNotEmpty())

    /** Hay otro resultado mas reciente en este viaje: uno que el usuario ha hecho a mano o el repaso de [CodesReview]. */
    fun replaceWith(newer: List<EcuScanEntry>, atMillis: Long): AutoScanStatus.Done {
        readAt.clear()
        return AutoScanStatus.Done(newer, atMillis).also { status = it }
    }

    /** Los codigos de una centralita ya encontrada; si no queda ninguna, que pieza es una ya leida o el siguiente lote. */
    private suspend fun step(session: DiagnosticsSession, now: () -> Long) {
        stillStopped = false
        val found = unread.firstOrNull()
        val read = unidentified.firstOrNull()
        val valid = when {
            found != null -> readCodes(session, found, now)
            read != null -> identify(session, read)
            else -> probe(session)
        }
        failedSteps = if (valid) 0 else failedSteps + 1
    }

    private suspend fun readCodes(session: DiagnosticsSession, ecu: EcuInfo, now: () -> Long): Boolean {
        val entry = session.readEcuCodes(ecu)
        if (!carAnswers(session)) return false
        readAt[ecu.address.requestId] = now()
        unidentified += entry
        unread.removeFirst()
        return true
    }

    /**
     * Que la centralita no diga que pieza es no es un paso fallido; solo se repite, una vez, si despues calla el coche. A la
     * segunda se sigue con la siguiente: una pregunta optativa no puede dejar sin acabar el escaneo ni perder los codigos.
     */
    private suspend fun identify(session: DiagnosticsSession, read: EcuScanEntry): Boolean {
        val entry = session.identify(read)
        if (!carAnswers(session) && failedSteps == 0) return false
        entries += entry
        unidentified.removeFirst()
        return true
    }

    private suspend fun probe(session: DiagnosticsSession): Boolean {
        val batch = pending.take(BATCH_SIZE)
        val answered = session.probeEcus(batch)
        if (answered == null || !carAnswers(session)) return false
        repeat(batch.size) { pending.removeFirst() }
        unread += answered
        return true
    }

    /** Al quitar el contacto callan todas: sin esto, las de ese paso constarian como que no existen o no dan codigos. */
    private suspend fun carAnswers(session: DiagnosticsSession): Boolean {
        val speed = session.readSpeed() ?: return false
        stillStopped = speed == 0.0
        return true
    }

    private fun percent(): Int = ((total - pending.size) * ALL_DONE / total).coerceAtMost(ALL_DONE - 1)
}
