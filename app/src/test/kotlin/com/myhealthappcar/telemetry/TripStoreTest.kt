package com.myhealthappcar.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class TripStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun event(time: Long, value: Any? = 1) = TripEvent(time, "pid", mapOf("pid" to "0C", "value" to value))

    @Test
    fun `sin viaje empezado no se guarda nada`() {
        val store = TripStore(folder.root)
        assertNull(store.append(event(0)))
        assertEquals(0, folder.root.listFiles().orEmpty().size)
    }

    @Test
    fun `un trozo se cierra al llegar al maximo y la numeracion sigue`() {
        val store = TripStore(folder.root, maxEvents = 2)
        store.begin("viaje")
        repeat(5) { store.append(event(it.toLong())) }
        store.end()
        val segments = store.pending().sortedBy { it.name }.map { checkNotNull(store.read(it)) }
        assertEquals(listOf(2L, 4L, 5L), segments.map { it.lastSeq })
        assertEquals(setOf("viaje"), segments.map { it.tripId }.toSet())
    }

    @Test
    fun `un trozo se cierra por tiempo aunque lleve pocos datos`() {
        val store = TripStore(folder.root, maxAgeMillis = 1_000)
        store.begin("viaje")
        store.append(event(0))
        assertEquals(0, store.pending().size)
        store.append(event(1_000))
        assertEquals(1, store.pending().size)
    }

    @Test
    fun `tras una muerte de la app se recupera lo entero y se descarta la linea a medias`() {
        val whole = (1..2).joinToString("") { "{\"seq\":$it,\"t_ms\":$it,\"kind\":\"pid\",\"data\":{}}\n" }
        File(folder.root, "viaje_0000000001.part").writeText(whole + "{\"seq\":3,\"t_ms\":2,\"ki")

        val store = TripStore(folder.root)
        store.recover()
        val segment = checkNotNull(store.read(store.pending().single()))
        assertEquals(2, segment.events.size)
        assertEquals(2L, segment.lastSeq)
    }

    @Test
    fun `un trozo rechazado se conserva pero deja de estar pendiente`() {
        val store = TripStore(folder.root)
        store.begin("viaje")
        store.append(event(0))
        store.end()
        store.setAside(store.pending().single())
        assertEquals(0, store.pending().size)
        assertEquals(1, folder.root.listFiles().orEmpty().size)
        store.retryRejected()
        assertEquals(1L, store.read(store.pending().single())?.lastSeq)
    }

    @Test
    fun `los trozos de un viaje salen en orden aunque el reloj vaya hacia atras`() {
        val store = TripStore(folder.root, maxEvents = 1)
        store.begin("viaje")
        repeat(12) { store.append(event(it.toLong())) }
        store.pending().forEachIndexed { index, file -> file.setLastModified(1_000_000L - index * 10_000L) }
        assertEquals((1L..12L).toList(), store.pending().map { store.read(it)?.lastSeq })
    }

    @Test(expected = IOException::class)
    fun `con poco espacio libre no se graba`() {
        val store = TripStore(folder.root, minFreeBytes = Long.MAX_VALUE)
        store.begin("viaje")
        store.append(event(0))
    }

    @Test
    fun `borrar quita solo el trozo enviado`() {
        val store = TripStore(folder.root, maxEvents = 1)
        store.begin("viaje")
        store.append(event(0))
        store.append(event(1))
        store.delete(store.pending().minBy { it.name })
        assertEquals(2L, store.read(store.pending().single())?.lastSeq)
    }

    @Test
    fun `un fichero vacio no es un trozo`() {
        val file = File(folder.root, "viaje_0000000001.jsonl").apply { writeText("") }
        assertNull(TripStore(folder.root).read(file))
    }

    @Test
    fun `el json escapa textos y no escribe numeros imposibles`() {
        val text = Json.encode(mapOf("a" to "x\"\\\r\n\u0001", "b" to listOf(1, 2.5, null, true), "c" to Double.NaN))
        assertEquals("{\"a\":\"x\\\"\\\\\\r\\n\\u0001\",\"b\":[1,2.5,null,true],\"c\":null}", text)
    }

    @Test
    fun `solo se admite un enlace https con token`() {
        val good = TelemetryEndpoint.parse("  https://ejemplo.test/v1/telemetry#abc-123_X \n")
        assertNotNull(good)
        assertEquals("https://ejemplo.test/v1/telemetry", good?.url)
        assertEquals("abc-123_X", good?.token)
        assertEquals("ejemplo.test", good?.host)
        assertTrue("abc-123_X" !in good.toString())
        val bad = listOf(
            "", "hola", "http://ejemplo.test/v1#abc", "https://ejemplo.test/v1", "https://ejemplo.test/v1#",
            "https://u:p@ejemplo.test/v1#abc", "https:///v1#abc", "https://ejemplo.test/v1#a b",
        )
        for (link in bad) assertNull(link, TelemetryEndpoint.parse(link))
    }
}
