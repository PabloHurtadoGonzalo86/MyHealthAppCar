package com.myhealthappcar.data.bluetooth

/**
 * Acumula los bytes que llegan de un adaptador ELM327 y detecta el prompt `>` que cierra
 * cada respuesta.
 *
 * - Tolera trozos parciales: una respuesta puede llegar repartida en varios [append].
 * - Descarta los bytes NUL (0x00), que algunos adaptadores intercalan.
 * - Decodifica byte a byte como ISO-8859-1 (un byte = un caracter), de modo que un trozo
 *   cortado a mitad de una secuencia nunca corrompe el texto. El protocolo ELM327 es ASCII.
 * - `\r` y `\n` NO terminan una respuesta: son parte del texto devuelto. Solo el `>` la cierra.
 * - Varios `>` en el mismo trozo producen varias respuestas, en orden de llegada.
 * - Un `>` al principio (prompt suelto, p. ej. tras un comando vacio) produce una respuesta
 *   vacia (`""`).
 *
 * El texto devuelto es el recibido tal cual (sin `trim`) y sin el prompt; interpretarlo es
 * trabajo de la capa de protocolo.
 *
 * Para acotar la memoria, si se acumulan mas de [maxPendingChars] caracteres sin ningun prompt
 * se descartan los mas antiguos (la respuesta ya seria basura). Nunca lanza por ese motivo.
 *
 * No es seguro entre hilos: quien la use debe sincronizar el acceso (ver [ResponseInbox]).
 */
class PromptAccumulator(private val maxPendingChars: Int = DEFAULT_MAX_PENDING_CHARS) {

    private val buffer = StringBuilder()

    init {
        require(maxPendingChars > 0) { "maxPendingChars debe ser positivo: $maxPendingChars" }
    }

    /** Texto recibido hasta ahora que aun no ha sido cerrado por un prompt. */
    val pending: String
        get() = buffer.toString()

    /**
     * Procesa los primeros [length] bytes de [chunk] y devuelve las respuestas que se hayan
     * completado (texto previo a cada `>`), en orden. La lista esta vacia si aun no llego
     * ningun prompt.
     */
    fun append(chunk: ByteArray, length: Int = chunk.size): List<String> {
        require(length in 0..chunk.size) { "length fuera de rango: $length (chunk=${chunk.size})" }
        val completed = mutableListOf<String>()
        for (index in 0 until length) {
            val value = chunk[index].toInt() and BYTE_MASK
            when (value) {
                NUL -> Unit
                PROMPT -> {
                    completed += buffer.toString()
                    buffer.setLength(0)
                }
                else -> buffer.append(value.toChar())
            }
        }
        if (buffer.length > maxPendingChars) {
            buffer.delete(0, buffer.length - maxPendingChars)
        }
        return completed
    }

    /** Descarta el texto parcial acumulado (p. ej. antes de enviar un comando nuevo). */
    fun clear() {
        buffer.setLength(0)
    }

    private companion object {
        const val DEFAULT_MAX_PENDING_CHARS = 64 * 1024
        const val BYTE_MASK = 0xFF
        const val NUL = 0x00
        const val PROMPT = '>'.code
    }
}
