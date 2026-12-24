package com.myhealthappcar.telemetry

/** Codificador JSON minimo para los eventos del viaje: mapas, listas, numeros, textos, booleanos y null. */
internal object Json {
    fun encode(value: Any?): String = StringBuilder().also { write(it, value) }.toString()

    private fun write(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is Boolean -> out.append(value)
            is Double -> if (value.isFinite()) out.append(value) else out.append("null")
            is Float -> if (value.isFinite()) out.append(value) else out.append("null")
            is Number -> out.append(value)
            is Map<*, *> -> writeAll(out, '{', '}', value.entries) { (key, item) ->
                writeText(out, key.toString())
                out.append(':')
                write(out, item)
            }
            is Iterable<*> -> writeAll(out, '[', ']', value) { write(out, it) }
            else -> writeText(out, value.toString())
        }
    }

    private inline fun <T> writeAll(out: StringBuilder, open: Char, close: Char, items: Iterable<T>, item: (T) -> Unit) {
        out.append(open)
        for ((index, element) in items.withIndex()) {
            if (index > 0) out.append(',')
            item(element)
        }
        out.append(close)
    }

    private fun writeText(out: StringBuilder, text: String) {
        out.append('"')
        for (char in text) {
            when {
                char == '"' || char == '\\' -> out.append('\\').append(char)
                char == '\n' -> out.append("\\n")
                char == '\r' -> out.append("\\r")
                char < ' ' || char.isSurrogate() -> out.append("\\u").append(char.code.toString(16).padStart(4, '0'))
                else -> out.append(char)
            }
        }
        out.append('"')
    }
}
