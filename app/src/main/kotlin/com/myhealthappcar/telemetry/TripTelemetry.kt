package com.myhealthappcar.telemetry

import android.annotation.SuppressLint
import android.content.Context
import com.myhealthappcar.BuildConfig
import com.myhealthappcar.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.UUID

/** Lo que la pantalla Conexion cuenta del registro. */
data class TelemetryStatus(
    val recording: Boolean = false,
    /** El ultimo viaje lo ha terminado la app, porque el coche dejo de contestar. */
    val endedAlone: Boolean = false,
    /** Datos guardados en el viaje en curso o en el ultimo. */
    val events: Long = 0,
    /** Cuantos de ellos son posiciones. */
    val locations: Long = 0,
    val pendingSegments: Int = 0,
    val serverHost: String? = null,
    val lastUploadMillis: Long? = null,
    /** Motivo por el que no se guarda o no se envia; null si todo va bien. */
    val problem: String? = null,
)

/**
 * Registro de los viajes reales: guarda en el movil y envia cuando hay servidor y cobertura. Vive lo que el proceso, no
 * lo que la pantalla. El modo demo nunca pasa por aqui; la autoprueba de los builds depurables usa una carpeta aparte
 * que no se envia.
 */
class TripTelemetry private constructor(context: Context) {
    private val settings = SettingsStore(context)
    private val trips = TripStore(File(context.filesDir, "trips"))
    private val selfTestTrips = TripStore(File(context.filesDir, "trips-selftest"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Un solo consumidor escribe en el orden en que ocurren las cosas; quien anota nunca espera al disco. */
    private val writes = Channel<() -> Unit>(Channel.UNLIMITED)
    private val wakeUploader = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var active: TripStore? = null

    private val _status = MutableStateFlow(TelemetryStatus())
    val status: StateFlow<TelemetryStatus> = _status.asStateFlow()

    init {
        writes.trySend { trips.recover() }
        scope.launch { for (write in writes) runWrite(write) }
        scope.launch { uploadLoop() }
    }

    @Synchronized
    fun beginTrip(selfTest: Boolean) {
        val store = if (selfTest) selfTestTrips else trips
        val id = UUID.randomUUID().toString()
        active = store
        _status.update { it.copy(recording = true, endedAlone = false, events = 0, locations = 0, problem = null) }
        writes.trySend { store.begin(id) }
        record("session", mapOf("state" to "started"))
    }

    /** Sincronizado con [endTrip]: un dato aceptado siempre entra en la cola antes que el cierre. */
    @Synchronized
    fun record(kind: String, data: Map<String, Any?>) {
        val store = active ?: return
        val event = TripEvent(System.currentTimeMillis(), kind, data)
        writes.trySend {
            store.append(event)?.let { count ->
                val located = if (kind == "location") 1 else 0
                _status.update { it.copy(events = count, locations = it.locations + located) }
            }
        }
    }

    /** [alone]: sin que el usuario desconecte. */
    @Synchronized
    fun endTrip(alone: Boolean) {
        val store = active ?: return
        record("session", endedData(alone))
        active = null
        _status.update { it.copy(recording = false, endedAlone = alone) }
        writes.trySend {
            store.end()
            wakeUploader.trySend(Unit)
        }
    }

    /** Guarda el enlace del servidor. Devuelve false si no es valido (y conserva el que hubiera). */
    suspend fun setServer(link: String): Boolean {
        if (TelemetryEndpoint.parse(link) == null) return false
        settings.setTelemetryLink(link.trim())
        _status.update { it.copy(problem = null) }
        writes.trySend {
            trips.retryRejected()
            wakeUploader.trySend(Unit)
        }
        return true
    }

    private fun runWrite(write: () -> Unit) {
        try {
            write()
        } catch (_: IOException) {
            _status.update { it.copy(problem = "No se puede guardar el viaje: revisa el espacio libre.") }
        }
    }

    private suspend fun uploadLoop() {
        while (true) {
            val wait = try {
                uploadPending()
            } catch (_: IOException) {
                RETRY_MS
            }
            withTimeoutOrNull(wait) { wakeUploader.receive() }
        }
    }

    /** Envia lo pendiente, del trozo mas antiguo al mas nuevo. Devuelve cuanto esperar hasta la siguiente vuelta. */
    private suspend fun uploadPending(): Long {
        val link = settings.telemetryLink()
        val endpoint = link?.let(TelemetryEndpoint::parse)
        val pending = trips.pending()
        _status.update { it.copy(serverHost = endpoint?.host, pendingSegments = pending.size) }
        if (endpoint == null) return IDLE_MS
        val uploader = TelemetryUploader(settings.deviceId(), BuildConfig.VERSION_NAME)
        for ((index, file) in pending.withIndex()) {
            // Si se acaba de pegar otro enlace, lo que queda va al servidor nuevo.
            if (settings.telemetryLink() != link) return 0
            val segment = trips.read(file)
            if (segment == null) {
                trips.setAside(file)
                continue
            }
            when (val result = uploader.upload(endpoint, segment, System.currentTimeMillis())) {
                UploadResult.Stored -> {
                    trips.delete(file)
                    _status.update {
                        it.copy(
                            pendingSegments = pending.size - index - 1,
                            lastUploadMillis = System.currentTimeMillis(),
                            problem = null,
                        )
                    }
                }
                UploadResult.Rejected -> {
                    trips.setAside(file)
                    _status.update { it.copy(problem = "El servidor ha rechazado un envío. Se conserva en el móvil.") }
                }
                UploadResult.BadToken -> {
                    _status.update { it.copy(problem = "El servidor no acepta el token. Los datos siguen en el móvil.") }
                    return BAD_TOKEN_MS
                }
                is UploadResult.Retry -> {
                    _status.update { it.copy(problem = "Sin conexión con el servidor. Se reintentará solo.") }
                    return (result.afterMillis ?: RETRY_MS).coerceIn(IDLE_MS, BAD_TOKEN_MS)
                }
            }
            // Respiro entre lotes: tras horas sin cobertura puede haber cientos.
            delay(BETWEEN_UPLOADS_MS)
        }
        return IDLE_MS
    }

    companion object {
        private const val IDLE_MS = 5_000L
        private const val RETRY_MS = 15_000L
        private const val BAD_TOKEN_MS = 300_000L
        private const val BETWEEN_UPLOADS_MS = 50L

        // Solo guarda el applicationContext, que vive lo mismo que el proceso.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: TripTelemetry? = null

        fun get(context: Context): TripTelemetry = instance ?: synchronized(this) {
            instance ?: TripTelemetry(context.applicationContext).also { instance = it }
        }
    }
}
