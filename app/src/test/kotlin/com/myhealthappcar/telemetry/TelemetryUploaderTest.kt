package com.myhealthappcar.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread

class TelemetryUploaderTest {
    private val segment = TripSegment(
        file = File("no-se-usa"),
        tripId = "viaje",
        events = listOf("{\"seq\":1,\"t_ms\":5,\"kind\":\"pid\",\"data\":{}}", "{\"seq\":2,\"t_ms\":6,\"kind\":\"pid\",\"data\":{}}"),
        lastSeq = 2,
    )
    private val uploader = TelemetryUploader(deviceId = "movil", appVersion = "1.0")

    private class Received(val head: String, val body: String)

    /** Servidor de una sola peticion en este mismo equipo. */
    private fun exchange(status: String, answer: String = "", header: String = ""): Pair<UploadResult, Received> {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            var received: Received? = null
            val worker = thread {
                server.accept().use { socket ->
                    val input = socket.getInputStream()
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
                    val length = Regex("(?i)content-length: (\\d+)").find(head)!!.groupValues[1].toInt()
                    val body = GZIPInputStream(ByteArrayInputStream(input.readNBytes(length))).readBytes().decodeToString()
                    received = Received(head.toString(), body)
                    socket.getOutputStream().write(
                        "HTTP/1.1 $status\r\n${header}Content-Length: ${answer.length}\r\nConnection: close\r\n\r\n$answer"
                            .toByteArray(),
                    )
                }
            }
            val endpoint = TelemetryEndpoint("http://127.0.0.1:${server.localPort}/v1/telemetry", "secreto")
            val result = uploader.upload(endpoint, segment, nowMillis = 7)
            worker.join()
            return result to checkNotNull(received)
        }
    }

    @Test
    fun `envia el lote del contrato y solo lo da por guardado con confirmacion`() {
        val (result, received) = exchange("200 OK", "{\"accepted_through\": 2}")
        assertEquals(UploadResult.Stored, result)
        assertTrue(received.head.startsWith("POST /v1/telemetry "))
        assertTrue(received.head.contains("Authorization: Bearer secreto"))
        assertEquals(
            "{\"schema\":1,\"device_id\":\"movil\",\"trip_id\":\"viaje\",\"app_version\":\"1.0\",\"sent_at_ms\":7," +
                "\"events\":[" + segment.events.joinToString(",") + "]}",
            received.body,
        )
    }

    @Test
    fun `un 200 sin confirmar el ultimo dato se reintenta`() {
        assertEquals(UploadResult.Retry(null), exchange("200 OK", "{\"accepted_through\": 1}").first)
        assertEquals(UploadResult.Retry(null), exchange("200 OK", "hola").first)
    }

    @Test
    fun `cada error se trata como pide el contrato`() {
        assertEquals(UploadResult.Rejected, exchange("400 Bad Request").first)
        assertEquals(UploadResult.Rejected, exchange("413 Too Large").first)
        assertEquals(UploadResult.Retry(30_000), exchange("503 Unavailable", header = "Retry-After: 30\r\n").first)
        assertEquals(UploadResult.Retry(null), exchange("302 Found", header = "Location: http://127.0.0.1:1/\r\n").first)
    }

    @Test
    fun `un token rechazado se distingue de un fallo de red`() {
        assertEquals(UploadResult.BadToken, exchange("401 Unauthorized").first)
        val closed = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val endpoint = TelemetryEndpoint("http://127.0.0.1:$closed/", "secreto")
        assertEquals(UploadResult.Retry(null), uploader.upload(endpoint, segment, 0))
    }
}
