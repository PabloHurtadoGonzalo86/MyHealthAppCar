package com.myhealthappcar.telemetry

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPOutputStream

sealed interface UploadResult {
    /** El servidor confirma que lo ha guardado: ya se puede borrar del movil. */
    data object Stored : UploadResult

    /** Sin cobertura, servidor caido o saturado: se conserva y se reintenta. */
    data class Retry(val afterMillis: Long?) : UploadResult

    data object BadToken : UploadResult

    /** El servidor no admite este lote (400 o 413). */
    data object Rejected : UploadResult
}

/** Envia un trozo del viaje segun el contrato `POST /v1/telemetry` (JSON con gzip y token Bearer). */
class TelemetryUploader(private val deviceId: String, private val appVersion: String) {

    fun upload(endpoint: TelemetryEndpoint, segment: TripSegment, nowMillis: Long): UploadResult = try {
        send(endpoint, segment, nowMillis)
    } catch (_: IOException) {
        UploadResult.Retry(null)
    }

    private fun send(endpoint: TelemetryEndpoint, segment: TripSegment, nowMillis: Long): UploadResult {
        val body = gzip(batchJson(segment, nowMillis))
        val connection = URL(endpoint.url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            // Una redireccion podria llevar el token a otro sitio.
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer ${endpoint.token}")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Content-Encoding", "gzip")
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            return when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val answer = connection.inputStream.bufferedReader().use { it.readText() }
                    val accepted = ACCEPTED.find(answer)?.groupValues?.get(1)?.toLongOrNull()
                    // Sin confirmacion expresa del ultimo dato no se borra nada.
                    if (accepted != null && accepted >= segment.lastSeq) UploadResult.Stored else UploadResult.Retry(null)
                }
                HttpURLConnection.HTTP_BAD_REQUEST, HttpURLConnection.HTTP_ENTITY_TOO_LARGE -> UploadResult.Rejected
                HttpURLConnection.HTTP_UNAUTHORIZED -> UploadResult.BadToken
                else -> UploadResult.Retry(connection.getHeaderField("Retry-After")?.toLongOrNull()?.times(1000))
            }
        } finally {
            connection.disconnect()
        }
    }

    internal fun batchJson(segment: TripSegment, nowMillis: Long): String {
        val header = Json.encode(
            linkedMapOf(
                "schema" to 1,
                "device_id" to deviceId,
                "trip_id" to segment.tripId,
                "app_version" to appVersion,
                "sent_at_ms" to nowMillis,
            ),
        )
        // Los eventos ya estan guardados como JSON: se pegan tal cual.
        return header.dropLast(1) + segment.events.joinToString(",", prefix = ",\"events\":[", postfix = "]}")
    }

    private fun gzip(text: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(text.toByteArray()) }
        return bytes.toByteArray()
    }

    private companion object {
        const val TIMEOUT_MS = 15_000
        val ACCEPTED = Regex("\"accepted_through\"\\s*:\\s*(\\d+)")
    }
}
