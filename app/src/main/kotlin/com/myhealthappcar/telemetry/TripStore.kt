package com.myhealthappcar.telemetry

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.Writer

/** Un dato del viaje tal y como se guarda: [kind] y [data] siguen el contrato del servidor. */
data class TripEvent(val timeMillis: Long, val kind: String, val data: Map<String, Any?>)

/** Un trozo cerrado del viaje, listo para enviarse como un lote. */
data class TripSegment(val file: File, val tripId: String, val events: List<String>, val lastSeq: Long)

/**
 * Guarda los viajes en [dir] como trozos de una linea JSON por evento. El trozo abierto termina en `.part`; al llegar a
 * [maxEvents] o a [maxAgeMillis] se cierra (`.jsonl`) y ya se puede enviar. Cada evento se vuelca al sistema al
 * escribirlo: si la app muere, se pierde como mucho la ultima linea a medias. Un trozo solo se borra con [delete].
 */
class TripStore(
    private val dir: File,
    private val maxEvents: Int = MAX_EVENTS,
    private val maxAgeMillis: Long = MAX_AGE_MS,
    /** Con menos espacio libre que esto se deja de grabar: los viajes sin enviar no llenan el movil. */
    private val minFreeBytes: Long = MIN_FREE_BYTES,
) {
    private var tripId: String? = null
    private var nextSeq = 1L
    private var open: OpenSegment? = null

    private class OpenSegment(val part: File, val writer: Writer, val openedAt: Long) {
        var events = 0
    }

    /** Cierra los trozos que dejo abiertos una ejecucion anterior. Se llama una vez, antes de grabar. */
    @Synchronized
    fun recover() {
        for (part in filesEndingWith(PART)) publish(part)
    }

    @Synchronized
    fun begin(newTripId: String) {
        closeSegment()
        tripId = newTripId
        nextSeq = 1L
    }

    /** Escribe [event] y devuelve cuantos lleva el viaje; sin viaje empezado no guarda nada y devuelve null. */
    @Synchronized
    fun append(event: TripEvent): Long? {
        val trip = tripId ?: return null
        val seq = nextSeq
        val segment = open ?: openSegment(trip, seq, event.timeMillis).also { open = it }
        val line = Json.encode(
            linkedMapOf("seq" to seq, "t_ms" to event.timeMillis, "kind" to event.kind, "data" to event.data),
        )
        segment.writer.write(line + "\n")
        segment.writer.flush()
        nextSeq++
        segment.events++
        if (segment.events >= maxEvents || event.timeMillis - segment.openedAt >= maxAgeMillis) closeSegment()
        return seq
    }

    @Synchronized
    fun end() {
        closeSegment()
        tripId = null
    }

    /** Trozos cerrados. El nombre lleva viaje y numeracion, asi que los de un viaje salen siempre en orden. */
    fun pending(): List<File> = filesEndingWith(DONE).sortedBy { it.name }

    /** Lee un trozo. Una linea a medias (la app murio escribiendola) se descarta; null si no queda ninguna entera. */
    fun read(file: File): TripSegment? {
        val lines = file.readLines().filter { it.startsWith(LINE_START) && it.endsWith("}}") }
        val last = lines.lastOrNull() ?: return null
        val lastSeq = last.removePrefix(LINE_START).substringBefore(',').toLongOrNull() ?: return null
        return TripSegment(file, file.name.substringBefore(SEPARATOR), lines, lastSeq)
    }

    fun delete(file: File) {
        if (!file.delete() && file.exists()) throw IOException("No se pudo borrar un trozo ya enviado.")
    }

    /** El servidor no lo admite: se conserva, pero deja de intentarse para no frenar a los demas. */
    fun setAside(file: File) = rename(file, File(dir, file.name + REJECTED))

    /** Vuelve a poner en cola lo rechazado: con otro servidor (o ya corregido) puede entrar. */
    @Synchronized
    fun retryRejected() {
        for (file in filesEndingWith(REJECTED)) rename(file, File(dir, file.name.removeSuffix(REJECTED)))
    }

    private fun openSegment(trip: String, seq: Long, now: Long): OpenSegment {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("No se pudo crear la carpeta de viajes.")
        if (dir.usableSpace < minFreeBytes) throw IOException("Queda poco espacio libre.")
        val part = File(dir, trip + SEPARATOR + seq.toString().padStart(SEQ_DIGITS, '0') + PART)
        return OpenSegment(part, FileOutputStream(part, true).writer(), now)
    }

    private fun closeSegment() {
        val segment = open ?: return
        open = null
        segment.writer.close()
        publish(segment.part)
    }

    private fun publish(part: File) = rename(part, File(dir, part.name.removeSuffix(PART) + DONE))

    private fun rename(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("No se pudo cerrar un trozo del viaje.")
    }

    private fun filesEndingWith(suffix: String): List<File> =
        dir.listFiles { file -> file.name.endsWith(suffix) }.orEmpty().toList()

    companion object {
        const val MAX_EVENTS = 500
        const val MAX_AGE_MS = 10_000L
        const val MIN_FREE_BYTES = 500L * 1024 * 1024
        private const val PART = ".part"
        private const val DONE = ".jsonl"
        private const val REJECTED = ".rejected"
        private const val SEPARATOR = '_'
        private const val SEQ_DIGITS = 10
        private const val LINE_START = "{\"seq\":"
    }
}
