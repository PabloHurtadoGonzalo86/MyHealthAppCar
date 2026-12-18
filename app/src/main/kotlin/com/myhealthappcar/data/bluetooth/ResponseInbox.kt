package com.myhealthappcar.data.bluetooth

import com.myhealthappcar.obd.ObdTimeoutException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Puente entre el hilo que recibe bytes (callback GATT o bucle de lectura RFCOMM) y la corrutina
 * que llama a `readResponse`.
 *
 * - [feed] se llama desde cualquier hilo: pasa los bytes por un [PromptAccumulator] y encola cada
 *   respuesta completa (texto previo a un `>`).
 * - [await] suspende hasta que haya una respuesta o venza el plazo. Como espera sobre
 *   un `receive()` suspendible, el plazo funciona aunque el hilo lector este bloqueado en E/S.
 * - [fail] cierra la bandeja con una causa: las respuestas ya encoladas se entregan primero y
 *   despues cualquier [await] (pendiente o futuro) lanza esa causa. Asi una desconexion nunca
 *   deja una lectura colgada.
 * - [discardStale] elimina lo pendiente antes de un comando nuevo, para que un `>` tardio de un
 *   comando anterior que vencio no se confunda con la respuesta del siguiente.
 */
internal class ResponseInbox(private val accumulator: PromptAccumulator = PromptAccumulator()) {

    private val lock = Any()
    private val responses = Channel<String>(Channel.UNLIMITED)
    private val failureCause = AtomicReference<Throwable?>(null)

    /** `true` tras [fail]: el canal ya no recibira datos y las lecturas acabaran en error. */
    val isFailed: Boolean
        get() = failureCause.get() != null

    /** Procesa [length] bytes de [chunk]. Seguro entre hilos; no lanza excepciones. */
    fun feed(chunk: ByteArray, length: Int = chunk.size) {
        synchronized(lock) {
            // El envio se hace dentro del cerrojo para conservar el orden entre hilos.
            for (response in accumulator.append(chunk, length)) {
                responses.trySend(response)
            }
        }
    }

    /** Descarta el texto parcial y las respuestas completas aun sin leer. */
    fun discardStale() {
        synchronized(lock) {
            accumulator.clear()
            while (responses.tryReceive().isSuccess) {
                // Se vacia la cola.
            }
        }
    }

    /**
     * Cierra la bandeja con [cause]. Solo cuenta la primera llamada; las siguientes se ignoran.
     */
    fun fail(cause: Throwable) {
        failureCause.compareAndSet(null, cause)
        responses.close(cause)
    }

    /**
     * Espera la siguiente respuesta completa durante como maximo [timeoutMs] milisegundos.
     *
     * @throws ObdTimeoutException si vence el plazo sin que llegue un prompt.
     * @throws Throwable la causa de [fail] si la bandeja se cerro (p. ej. [java.io.IOException]).
     */
    suspend fun await(timeoutMs: Long): String =
        withTimeoutOrNull(timeoutMs) { responses.receive() }
            ?: throw ObdTimeoutException("Sin respuesta del adaptador tras $timeoutMs ms")
}
