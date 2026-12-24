package com.myhealthappcar.telemetry

import java.net.URI
import java.net.URISyntaxException

/** Destino de los viajes. El token no aparece en [toString] para que no acabe en un registro por descuido. */
class TelemetryEndpoint internal constructor(val url: String, val token: String) {
    val host: String get() = URI(url).host.orEmpty()

    override fun toString(): String = "TelemetryEndpoint(token oculto)"

    companion object {
        private val TOKEN = Regex("[A-Za-z0-9._~+/=|-]+")

        /** Lee la linea que da el servidor, `https://host/ruta#token`. Solo se admite https; null si no es valida. */
        fun parse(link: String): TelemetryEndpoint? {
            val uri = try {
                URI(link.trim())
            } catch (_: URISyntaxException) {
                return null
            }
            val token = uri.rawFragment.orEmpty()
            val usable = uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty() &&
                uri.rawUserInfo == null && TOKEN.matches(token)
            return if (usable) TelemetryEndpoint(link.trim().substringBefore('#'), token) else null
        }
    }
}
