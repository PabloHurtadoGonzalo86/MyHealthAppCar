package com.myhealthappcar.telemetry

/**
 * Junta las muestras de cada sensor en un solo evento cada pocos segundos: a 50 muestras por segundo, un evento por
 * muestra ahogaria al movil y al servidor. No es seguro entre hilos: lo usa solo el hilo de sensores.
 */
internal class SensorBatcher {
    private class Batch(val unit: String, val firstNanos: Long) {
        val offsetsMicros = ArrayList<Long>()
        val values = ArrayList<List<Float>>()
    }

    private val batches = LinkedHashMap<String, Batch>()

    /** [timestampNanos] usa el reloj de `SystemClock.elapsedRealtimeNanos`, como `SensorEvent.timestamp`. */
    fun add(sensor: String, unit: String, timestampNanos: Long, values: FloatArray) {
        val batch = batches.getOrPut(sensor) { Batch(unit, timestampNanos) }
        batch.offsetsMicros += (timestampNanos - batch.firstNanos) / NANOS_PER_MICRO
        batch.values += values.toList()
    }

    /**
     * Los eventos de lo acumulado, uno por sensor, y vacia. [bootMillis] es la hora de pared en la que ese reloj valia 0:
     * `t0_ms` es la hora de la primera muestra y `dt_us` lo que va de ella a cada una.
     */
    fun drain(bootMillis: Long): List<Map<String, Any?>> {
        val events = batches.map { (sensor, batch) ->
            linkedMapOf(
                "sensor" to sensor,
                "unit" to batch.unit,
                "t0_ms" to bootMillis + batch.firstNanos / NANOS_PER_MILLI,
                "dt_us" to batch.offsetsMicros,
                "values" to batch.values,
            )
        }
        batches.clear()
        return events
    }

    private companion object {
        const val NANOS_PER_MICRO = 1_000L
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
