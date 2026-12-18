package com.myhealthappcar.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.myhealthappcar.data.SettingsStore
import com.myhealthappcar.data.bluetooth.AdapterCandidate
import com.myhealthappcar.data.bluetooth.AdapterKind
import com.myhealthappcar.data.bluetooth.BleElmTransport
import com.myhealthappcar.data.bluetooth.BluetoothAdapterScanner
import com.myhealthappcar.data.bluetooth.SppElmTransport
import com.myhealthappcar.data.bluetooth.hasBluetoothPermissions
import com.myhealthappcar.diag.DiagnosticsSession
import com.myhealthappcar.diag.EcuScanEntry
import com.myhealthappcar.diag.LiveSpecs
import com.myhealthappcar.diag.LiveTracker
import com.myhealthappcar.diag.ObdSnapshot
import com.myhealthappcar.obd.AdapterInfo
import com.myhealthappcar.obd.ObdClient
import com.myhealthappcar.obd.ObdTransport
import com.myhealthappcar.obd.SimulatedElmTransport
import com.myhealthappcar.obd.SimulatedScenario
import com.myhealthappcar.ui.model.AppTab
import com.myhealthappcar.ui.model.ConnectionStatus
import com.myhealthappcar.ui.model.DtcListKind
import com.myhealthappcar.ui.model.EnVivoUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.IOException

/** Todo el estado de la app en bruto. Las pantallas reciben su version formateada (ver `AppUiMapping`). */
data class AppCore(
    val demoMode: Boolean = true,
    val connection: ConnectionStatus = ConnectionStatus.DESCONECTADO,
    /** Motivo legible del ultimo fallo de conexion o de lectura; null si no lo hay. */
    val error: String? = null,
    val adapterInfo: AdapterInfo? = null,
    val lastContactMillis: Long? = null,
    val snapshot: ObdSnapshot = ObdSnapshot(),
    val live: EnVivoUiState = EnVivoUiState(rpm = null, speedKmh = null, readings = emptyList()),
    val dtcKind: DtcListKind = DtcListKind.ALMACENADOS,
    val loadingSnapshot: Boolean = false,
    val lastScanAtMillis: Long? = null,
    val scanning: Boolean = false,
    val scanProgress: Int = 0,
    val scanEntries: List<EcuScanEntry>? = null,
    val permissionGranted: Boolean = false,
    val searching: Boolean = false,
    val candidates: List<AdapterCandidate> = emptyList(),
    val selectedAddress: String? = null,
    val tab: AppTab = AppTab.RESUMEN,
)

/**
 * Logica de la app: conecta (demo o adaptador real), lee una foto completa, sondea datos en vivo y lanza el
 * auto-escaneo. Todo es de solo lectura. El modo demo usa el simulador del modulo `:obd`.
 */
class HealthViewModel(application: Application) : AndroidViewModel(application) {
    private val settings = SettingsStore(application)
    private val scanner = BluetoothAdapterScanner(application)
    private val live = LiveTracker()

    private val _core = MutableStateFlow(AppCore(permissionGranted = application.hasBluetoothPermissions()))
    val core: StateFlow<AppCore> = _core.asStateFlow()

    private var sessionJob: Job? = null
    private var scanJob: Job? = null
    private var searchJob: Job? = null
    private var teardownJob: Job? = null
    private var session: DiagnosticsSession? = null
    private var knownKinds: Map<String, AdapterKind> = emptyMap()

    init {
        viewModelScope.launch {
            val saved = settings.current()
            val kind = saved.lastAdapterKind?.let { name -> AdapterKind.entries.firstOrNull { it.name == name } }
            val address = saved.lastAdapterAddress
            if (address != null && kind != null) knownKinds = mapOf(address to kind)
            _core.update { it.copy(demoMode = saved.demoMode, selectedAddress = address) }
            if (saved.demoMode) connect()
        }
    }

    // ---------------------------------------------------------------- navegacion y ajustes

    fun selectTab(tab: AppTab) = _core.update { it.copy(tab = tab) }

    fun selectDtcKind(kind: DtcListKind) = _core.update { it.copy(dtcKind = kind) }

    fun refreshPermission() {
        val granted = getApplication<Application>().hasBluetoothPermissions()
        _core.update { it.copy(permissionGranted = granted) }
    }

    fun setDemoMode(enabled: Boolean) {
        if (_core.value.demoMode == enabled) return
        viewModelScope.launch {
            try {
                settings.setDemoMode(enabled)
            } catch (_: IOException) {
                // No se pudo guardar la preferencia: el cambio de modo sigue valiendo para esta sesion.
            }
            disconnectInternal()
            live.reset()
            _core.update {
                AppCore(
                    demoMode = enabled,
                    permissionGranted = it.permissionGranted,
                    candidates = it.candidates,
                    selectedAddress = it.selectedAddress,
                    tab = it.tab,
                )
            }
            if (enabled) connect()
        }
    }

    // ---------------------------------------------------------------- adaptadores

    /** Busca adaptadores: los clasicos ya emparejados y los BLE visibles durante unos segundos. */
    fun searchAdapters() {
        if (!getApplication<Application>().hasBluetoothPermissions()) {
            refreshPermission()
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _core.update { it.copy(searching = true, error = null) }
            try {
                val bonded = scanner.bondedClassicDevices()
                publishCandidates(bonded)
                scanner.scanBle().collect { found -> publishCandidates(bonded + found) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: SecurityException) {
                _core.update { it.copy(error = "Falta el permiso de Bluetooth: ${e.message ?: "denegado"}") }
            } catch (e: IllegalStateException) {
                _core.update { it.copy(error = "No se pudo buscar adaptadores: ${e.message ?: "Bluetooth no disponible"}") }
            } finally {
                _core.update { it.copy(searching = false) }
            }
        }
    }

    private fun publishCandidates(all: List<AdapterCandidate>) {
        val unique = all.distinctBy { it.address }
            .sortedWith(compareByDescending<AdapterCandidate> { it.likelyObd }.thenBy { it.name })
        knownKinds = knownKinds + unique.associate { it.address to it.kind }
        _core.update { it.copy(candidates = unique) }
    }

    fun selectAdapter(address: String) {
        _core.update { it.copy(selectedAddress = address) }
    }

    // ---------------------------------------------------------------- conexion

    /** Conecta o desconecta segun el estado actual. */
    fun connectToggle() {
        if (_core.value.connection == ConnectionStatus.DESCONECTADO) connect() else disconnect()
    }

    fun connect() {
        if (sessionJob?.isActive == true) return
        sessionJob = viewModelScope.launch {
            // Si se esta cerrando una sesion anterior, se espera: un adaptador ELM suele admitir un solo enlace.
            teardownJob?.join()
            runSession()
        }
    }

    fun disconnect() {
        teardownJob = viewModelScope.launch {
            disconnectInternal()
            live.reset()
            _core.update {
                it.copy(
                    connection = ConnectionStatus.DESCONECTADO,
                    live = live.toUiState(),
                    scanning = false,
                    loadingSnapshot = false,
                )
            }
        }
    }

    private suspend fun disconnectInternal() {
        // Se captura y se limpia todo antes de cancelar: un connect() posterior no puede pisar lo que se esta cerrando.
        val scan = scanJob
        val job = sessionJob
        val closing = session
        scanJob = null
        sessionJob = null
        session = null
        scan?.cancelAndJoin()
        job?.cancelAndJoin()
        if (closing != null) closeQuietly(closing)
    }

    /** Libera el adaptador de una sesion que ha terminado por un fallo (la cancelada la cierra [disconnectInternal]). */
    private suspend fun releaseFailed(failed: DiagnosticsSession) {
        scanJob?.cancel()
        if (session === failed) session = null
        withContext(NonCancellable) { closeQuietly(failed) }
    }

    private suspend fun closeQuietly(closing: DiagnosticsSession) {
        try {
            closing.close()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // El adaptador ya no estaba: no hay nada mas que cerrar.
        }
    }

    private fun transportFor(core: AppCore): ObdTransport? {
        if (core.demoMode) return SimulatedElmTransport(SimulatedScenario.WITH_SAMPLE_FAULTS)
        val address = core.selectedAddress ?: return null
        val app = getApplication<Application>()
        return when (knownKinds[address]) {
            AdapterKind.CLASSIC_BONDED -> SppElmTransport(app, address)
            AdapterKind.BLE, null -> BleElmTransport(app, address)
        }
    }

    private suspend fun runSession() {
        val start = _core.value
        val transport = transportFor(start)
        if (transport == null) {
            _core.update { it.copy(error = "Elige primero un adaptador OBD.") }
            return
        }
        if (!start.demoMode && !getApplication<Application>().hasBluetoothPermissions()) {
            _core.update { it.copy(error = "Concede el permiso de Bluetooth para conectar.", permissionGranted = false) }
            return
        }
        _core.update { it.copy(connection = ConnectionStatus.CONECTANDO, error = null, loadingSnapshot = true) }
        val current = DiagnosticsSession(ObdClient(transport))
        session = current
        try {
            val info = current.connect()
            val first = current.readSnapshot()
            val now = System.currentTimeMillis()
            live.reset()
            live.update(first.readings)
            _core.update {
                it.copy(
                    connection = ConnectionStatus.CONECTADO,
                    adapterInfo = info,
                    snapshot = first,
                    live = live.toUiState(),
                    lastContactMillis = now,
                    lastScanAtMillis = now,
                    loadingSnapshot = false,
                )
            }
            rememberAdapter(start)
            if (start.demoMode) startScan(showTab = false)
            pollLive(current, first.supportedPids)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            failSession(e.message ?: "No se pudo comunicar con el adaptador.")
        }
        // Se llega aqui solo si la sesion acabo por un fallo: se libera el adaptador para poder reconectar.
        releaseFailed(current)
    }

    private suspend fun rememberAdapter(start: AppCore) {
        if (start.demoMode) return
        val address = start.selectedAddress ?: return
        val kind = knownKinds[address] ?: return
        try {
            settings.setLastAdapter(address, kind.name)
        } catch (_: IOException) {
            // No poder guardar el ultimo adaptador no debe tumbar una conexion sana.
        }
    }

    private fun failSession(message: String) {
        // Los datos en vivo caducan con la conexion: no se dejan en pantalla como si fueran actuales.
        live.reset()
        _core.update {
            it.copy(
                connection = ConnectionStatus.DESCONECTADO,
                error = message,
                live = live.toUiState(),
                loadingSnapshot = false,
                scanning = false,
            )
        }
    }

    /** Bucle de datos en vivo: los relojes en cada ciclo y el resto rotando de dos en dos. */
    private suspend fun pollLive(current: DiagnosticsSession, supported: Set<Int>) {
        val slow = LiveSpecs.all.map { it.pid }.filter { it in supported && it !in LiveSpecs.fast }
        val fast = LiveSpecs.fast.filter { it in supported }
        var cursor = 0
        var emptyCycles = 0
        while (currentCoroutineContext().isActive) {
            val batch = ArrayList<Int>(fast)
            repeat(minOf(SLOW_PER_CYCLE, slow.size)) {
                batch += slow[cursor % slow.size]
                cursor++
            }
            if (batch.isEmpty()) {
                // El coche no declara ningun PID en vivo: no se habla con el, asi que no se inventa un "ultimo contacto".
                delay(POLL_DELAY_MS)
                continue
            }
            val readings = current.readPids(batch)
            if (readings.isEmpty()) {
                emptyCycles++
                if (emptyCycles >= MAX_EMPTY_CYCLES) {
                    failSession("El coche dejó de responder. Comprueba el contacto y el adaptador.")
                    return
                }
            } else {
                emptyCycles = 0
                live.update(readings)
                _core.update { it.copy(live = live.toUiState(), lastContactMillis = System.currentTimeMillis()) }
            }
            delay(POLL_DELAY_MS)
        }
    }

    // ---------------------------------------------------------------- auto-escaneo

    /**
     * Auto-escaneo de centralitas (solo lectura). Con el adaptador real puede tardar un par de minutos.
     * [showTab] lleva al usuario a la pestana Escaneo (como el boton "Iniciar auto-escaneo" del diseno).
     */
    fun startScan(showTab: Boolean = true) {
        val current = session
        if (current == null) {
            _core.update { it.copy(error = "Conecta primero con el coche (ajustes de conexión) para escanear.") }
            return
        }
        if (scanJob?.isActive == true) return
        scanJob = viewModelScope.launch {
            _core.update { it.copy(scanning = true, scanProgress = 0, tab = if (showTab) AppTab.ESCANEO else it.tab) }
            try {
                val entries = current.scanEcus { percent -> _core.update { it.copy(scanProgress = percent) } }
                // El resultado del escaneo (que puede tardar minutos) se publica ya: no depende de la relectura.
                _core.update { it.copy(scanEntries = entries, scanProgress = 100) }
                val refreshed = refreshSnapshot(current)
                if (refreshed != null) live.update(refreshed.readings)
                _core.update {
                    it.copy(
                        // Una relectura vacia (el coche no contesto) no borra la foto buena anterior.
                        snapshot = refreshed ?: it.snapshot,
                        scanning = false,
                        lastScanAtMillis = System.currentTimeMillis(),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                _core.update { it.copy(scanning = false, error = e.message ?: "El auto-escaneo falló.") }
            }
        }
    }

    /** Relee la foto tras un escaneo; null si fallo o no trae ningun PID (no se sustituye una foto buena por una vacia). */
    private suspend fun refreshSnapshot(current: DiagnosticsSession): ObdSnapshot? = try {
        current.readSnapshot().takeIf { it.supportedPids.isNotEmpty() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    override fun onCleared() {
        val closing = session
        session = null
        if (closing != null) {
            // viewModelScope ya esta cancelado: se cierra el adaptador en un hilo aparte para no dejarlo abierto.
            Thread {
                try {
                    runBlocking { closing.close() }
                } catch (_: Exception) {
                    // Ya cerrado o sin conexion: nada que hacer.
                }
            }.start()
        }
    }

    private companion object {
        const val POLL_DELAY_MS = 400L
        const val SLOW_PER_CYCLE = 2
        const val MAX_EMPTY_CYCLES = 8
    }
}
