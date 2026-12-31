package com.myhealthappcar.ui

import com.myhealthappcar.diag.CodesGap
import com.myhealthappcar.diag.DiagnosticsSession
import com.myhealthappcar.diag.EcuScanEntry

/** Lo que pasa entre dos lecturas de los codigos de una centralita en un mismo viaje; despues hay que esperar a una parada. */
internal const val REVIEW_EVERY_MS = 10 * 60_000L

/** Centralitas entre dos lecturas en vivo completas; antes de cada una se ha leido 0 km/h. */
private const val READS_PER_TURN = 3

/** Lecturas seguidas con el coche callado con las que se deja el repaso hasta el siguiente. */
private const val MAX_SILENT_READS = 3

/** Primero lo que afecta a la seguridad; despues la bateria hibrida, la camara y la pasarela; el resto, como en el escaneo. */
private val FIRST_ECUS = (SAFETY_ECUS + setOf(0x01, 0xB0, 0xEF)).map(::physicalRequest)

/**
 * Vuelve a pedir los codigos a las centralitas que [scan] ya encontro, cada [REVIEW_EVERY_MS] y solo con el coche parado. El
 * auto-escaneo los lee al salir: sin esto no se veria un fallo que aparezca en marcha ni una comprobacion del propio coche
 * que termine mas tarde. Solo repite peticiones que el escaneo ya hizo; a la que no da codigos no se le insiste. Que falle no
 * cambia nada de lo ya leido.
 */
internal class CodesReview(private val scan: AutoScan) {
    /** El resultado que se esta repasando. Si [scan] pasa a tener otro (uno hecho a mano), se empieza de nuevo con ese. */
    private var base: AutoScanStatus.Done? = null

    /** Cuando se leyeron bien por ultima vez los codigos de cada una de las que se repasan, por direccion. */
    private val readAt = LinkedHashMap<Int, Long>()

    /** Las que faltan en el repaso en marcha; vacia entre uno y otro. */
    private val queue = ArrayDeque<Int>()

    /** Lo releido que aun no esta en [scan]. */
    private val reread = LinkedHashMap<Int, EcuScanEntry>()
    private var dueAt = 0L
    private var silentReads = 0
    private var stillStopped = false
    private var newFault = false

    /**
     * [stopped] tiene que salir de una lectura de velocidad recien hecha, como en [AutoScan.advance]. Al acabar el repaso, o en
     * cuanto sale un fallo nuevo, deja lo releido en [scan] y devuelve las direcciones; si no hay nada que publicar, ninguna.
     */
    suspend fun advance(session: DiagnosticsSession, stopped: Boolean, now: () -> Long): Set<Int> {
        val current = scan.status as? AutoScanStatus.Done ?: return emptySet()
        if (current !== base) startFrom(current)
        if (!stopped) return emptySet()
        if (queue.isEmpty() && now() >= dueAt) queue += readAt.keys
        if (queue.isEmpty()) return emptySet()
        newFault = false
        var reads = 0
        do read(session, current, now) while (++reads < READS_PER_TURN && stillStopped && !newFault && queue.isNotEmpty())
        // Uno a mano ha terminado mientras tanto: es mas reciente y no se pisa.
        if (scan.status !== current) return emptySet()
        if (silentReads >= MAX_SILENT_READS) queue.clear()
        if (queue.isEmpty()) {
            dueAt = now() + REVIEW_EVERY_MS
            silentReads = 0
        }
        return if (reread.isNotEmpty() && (newFault || queue.isEmpty())) publish(current) else emptySet()
    }

    private fun startFrom(done: AutoScanStatus.Done) {
        base = done
        queue.clear()
        reread.clear()
        silentReads = 0
        readAt.clear()
        done.entries.filter { it.info.respondedToUds && it.codesGap != CodesGap.NO_LOS_DA }
            .map { it.info.address.requestId }
            .sortedBy { id -> FIRST_ECUS.indexOf(id).takeIf { it >= 0 } ?: FIRST_ECUS.size }
            .associateWithTo(readAt) { scan.codesReadAt[it] ?: done.atMillis }
        dueAt = (readAt.values.minOrNull() ?: done.atMillis) + REVIEW_EVERY_MS
    }

    private suspend fun read(session: DiagnosticsSession, current: AutoScanStatus.Done, now: () -> Long) {
        val id = queue.first()
        val before = current.entries.first { it.info.address.requestId == id }
        val entry = session.readEcuCodes(before.info)
        val speed = session.readSpeed()
        stillStopped = speed == 0.0 && scan.status === current
        // Con el contacto quitado callan todas: esta se vuelve a pedir en la siguiente parada.
        if (speed == null) {
            silentReads++
            return
        }
        silentReads = 0
        queue.removeFirst()
        // Sin una respuesta con codigos, o con que no hay ninguno, se queda lo leido antes y con su hora.
        if (entry.udsFaultCount == null && entry.codesGap != CodesGap.SIN_CODIGOS_OBD) return
        readAt[id] = now()
        reread[id] = entry.copy(identification = before.identification)
        newFault = (entry.udsFaultCodes - before.udsFaultCodes).isNotEmpty()
    }

    /** La hora solo avanza hasta la de la lectura mas antigua: ninguna centralita consta como leida despues de cuando se leyo. */
    private fun publish(current: AutoScanStatus.Done): Set<Int> {
        val entries = current.entries.map { reread[it.info.address.requestId] ?: it }
        val addresses = reread.keys.toSet()
        reread.clear()
        base = scan.replaceWith(entries, maxOf(current.atMillis, readAt.values.min()))
        return addresses
    }
}
