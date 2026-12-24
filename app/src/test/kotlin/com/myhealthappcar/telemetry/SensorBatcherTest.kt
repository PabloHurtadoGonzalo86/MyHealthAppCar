package com.myhealthappcar.telemetry

import org.junit.Assert.assertEquals
import org.junit.Test

class SensorBatcherTest {
    @Test
    fun `un dato del movil que falla queda a null y no corta el viaje`() {
        assertEquals(null, readOrNull<Int> { throw SecurityException("fabricante") })
        assertEquals(7, readOrNull { 7 })
    }

    @Test
    fun `junta las muestras de cada sensor con su hora exacta`() {
        val batcher = SensorBatcher()
        batcher.add("gyroscope", "rad/s", 2_000_000_000L, floatArrayOf(1f, 2f))
        batcher.add("pressure", "hPa", 2_010_000_000L, floatArrayOf(1013.25f))
        batcher.add("gyroscope", "rad/s", 2_020_500_000L, floatArrayOf(3f, 4f))
        val (gyroscope, pressure) = batcher.drain(bootMillis = 1_000L)
        assertEquals(
            """{"sensor":"gyroscope","unit":"rad/s","t0_ms":3000,"dt_us":[0,20500],"values":[[1.0,2.0],[3.0,4.0]]}""",
            Json.encode(gyroscope),
        )
        assertEquals(3_010L, pressure["t0_ms"])
        assertEquals(emptyList<Any>(), batcher.drain(0))
    }

    @Test
    fun `guarda una copia de los valores porque Android reutiliza el array`() {
        val batcher = SensorBatcher()
        val reused = floatArrayOf(1f)
        batcher.add("light", "lx", 0, reused)
        reused[0] = 9f
        assertEquals(listOf(listOf(1f)), batcher.drain(0).single()["values"])
    }
}
