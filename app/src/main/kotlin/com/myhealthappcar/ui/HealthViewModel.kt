package com.myhealthappcar.ui

import android.app.Application
import android.os.SystemClock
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
import com.myhealthappcar.obd.HondaReadResult
import com.myhealthappcar.obd.ObdClient
import com.myhealthappcar.obd.ObdTransport
import com.myhealthappcar.obd.PidReading
import com.myhealthappcar.obd.SimulatedAddressing
import com.myhealthappcar.obd.SimulatedElmTransport
import com.myhealthappcar.obd.SimulatedScenario
import com.myhealthappcar.telemetry.LocationAccess
import com.myhealthappcar.telemetry.RecordingTransport
import com.myhealthappcar.telemetry.TripService
import com.myhealthappcar.telemetry.TripTelemetry
import com.myhealthappcar.telemetry.codesData
import com.myhealthappcar.telemetry.connectedData
import com.myhealthappcar.telemetry.locationAccess
import com.myhealthappcar.telemetry.hondaData
import com.myhealthappcar.telemetry.pidData
import com.myhealthappcar.telemetry.scanData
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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/** Todo el estado de la app en bruto. Las pantallas reciben su version formateada (ver `AppUiMapping`). */
data class AppCore(
    val demoMode: Boolean = true,
    val connection: ConnectionStatus = ConnectionStatus.DESCONECTADO,
    /** Motivo legible del ultimo fallo de conexion o de lectura; null si no lo hay. */
    val error: String? = null,
    /** Motivo del ultimo auto-escaneo que no termino; se borra al empezar otro o al conectar. */
    val scanError: String? = null,
    /** Por que no se ha podido ni empezar el auto-escaneo que pidio el usuario. */
    val scanHint: String? = null,
    /** Aviso de la ultima pulsacion de «Leer de nuevo». */
    val rereadNotice: String? = null,
    val adapterInfo: AdapterInfo? = null,
    val lastContactMillis: Long? = null,
    val snapshot: ObdSnapshot = ObdSnapshot(),
    val live: EnVivoUiState = EnVivoUiState(rpm = null, speedKmh = null, readings = emptyList()),
    val dtcKind: DtcListKind = DtcListKind.ALMACENADOS,
    val loadingSnapshot: Boolean = false,
    /** Fin del ultimo auto-escaneo completado. */
    val lastScanAtMillis: Long? = null,
    /** Ultima lectura de diagnostico que el coche contesto (al conectar, al releer o tras un escaneo). */
    val lastReadAtMillis: Long? = null,
    /** Se ha intentado leer el coche con este adaptador, contestara o no. */
    val readAttempted: Boolean = false,
    val scanning: Boolean = false,
    val scanProgress: Int = 0,
    val scanEntries: List<EcuScanEntry>? = null,
    /** El auto-escaneo que la app hace sola en el viaje; null si no hay viaje o el coche no usa CAN de 29 bits. */
    val autoScan: AutoScanStatus? = null,
    val permissionGranted: Boolean = false,
    val searching: Boolean = false,
    val candidates: List<AdapterCandidate> = emptyList(),
    val selectedAddress: String? = null,
    val tab: AppTab = AppTab.RESUMEN,
    /** El ultimo enlace de servidor pegado no era valido. */
    val serverLinkRejected: Boolean = false,
    val locationAccess: LocationAccess = LocationAccess.NO_PERMISSION,
)

/**
 * Logica de la app: conecta (demo o adaptador real), lee una foto completa, sondea datos en vivo y lanza el
 * auto-escaneo. Todo es de solo lectura. El modo demo usa el simulador del modulo `:obd`.
 */
class HealthViewModel(application: Application) : AndroidViewModel(application) {
    private val settings = SettingsStore(application)
    private val scanner = BluetoothAdapterScanner(application)
    private val live = LiveTracker()
    private val telemetry = TripTelemetry.get(application)
    val telemetryStatus = telemetry.status

    private val _core = MutableStateFlow(
        AppCore(
            permissionGranted = application.hasBluetoothPermissions(),
            locationAccess = application.locationAccess(),
        ),
    )
    val core: StateFlow<AppCore> = _core.asStateFlow()

    private var sessionJob: Job? = null
    private var scanJob: Job? = null
    private var searchJob: Job? = null
    private var teardownJob: Job? = null
    private var rereadJob: Job? = null
    private var session: DiagnosticsSession? = null

    /** Sube con cada auto-escaneo y cada relectura: descarta una tanda de datos en vivo que se haya cruzado con ellos. */
    private var readGeneration = 0

    /** Una relectura entera (leer y publicar) cada vez: una mas antigua no puede pisar a una mas nueva. */
    private val refreshLock = Mutex()
    private var knownKinds: Map<String, AdapterKind> = emptyMap()

    /** Autoprueba de los builds depurables: el simulador recorre el camino del coche real, sin enviar nada. */
    private var selfTest = false

    private val loadJob: Job

    init {
        loadJob = viewModelScope.launch {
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
        val app = getApplication<Application>()
        val granted = app.hasBluetoothPermissions()
        val location = app.locationAccess()
        _core.update { it.copy(permissionGranted = granted, locationAccess = location) }
        // Con un viaje en marcha, el servicio empieza a grabar la ubicacion en cuanto se concede.
        if (telemetry.status.value.recording) TripService.start(app)
    }

    fun setDemoMode(enabled: Boolean) {
        if (_core.value.demoMode == enabled) return
        val previous = teardownJob
        // Es un cierre mas: un connect() pulsado mientras tanto espera a que termine, ya con el modo nuevo.
        teardownJob = viewModelScope.launch {
            disconnectInternal()
            previous?.join()
            try {
                settings.setDemoMode(enabled)
            } catch (_: IOException) {
                // No se pudo guardar la preferencia: el cambio de modo sigue valiendo para esta sesion.
            }
            live.reset()
            _core.update {
                AppCore(
                    demoMode = enabled,
                    permissionGranted = it.permissionGranted,
                    searching = it.searching,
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
            } catch (_: SecurityException) {
                _core.update { it.copy(error = "Falta el permiso de Bluetooth para buscar adaptadores.") }
            } catch (e: IllegalStateException) {
                // El escaner ya trae el texto en espanol y guarda el del sistema como causa.
                _core.update { it.copy(error = e.message ?: "No se pudo buscar adaptadores.") }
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

    /**
     * Marcar otro adaptador con la sesion abierta dejaria elegido uno que no se esta usando: primero se desconecta. En
     * modo demo la sesion no usa ningun adaptador, asi que no hay nada que cortar.
     */
    fun selectAdapter(address: String) {
        val core = _core.value
        val inUse = !core.demoMode && core.connection != ConnectionStatus.DESCONECTADO
        if (inUse && (address != core.selectedAddress || teardownJob?.isActive == true)) {
            disconnect(thenSelect = address)
        } else {
            _core.update { it.adapterSelected(address) }
        }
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
            if (canRecordTrip()) runTrip() else runSession()
        }
    }

    /** Dura todo el viaje: lo aprendido parado sigue valiendo tras una reconexion en marcha. */
    private var honda = HondaRecorder()
    private var autoScan = AutoScan()
    private var codesReview = CodesReview(autoScan)
    private var contact = CarContact(SystemClock::elapsedRealtime)

    /** Solo lo llama `MainActivity` en builds depurables. */
    fun startSelfTest() {
        if (selfTest) return
        selfTest = true
        viewModelScope.launch {
            loadJob.join()
            setDemoMode(false)
            teardownJob?.join()
            connect()
        }
    }

    /** Pega el enlace del servidor de viajes; el resultado se ve en la fila «Servidor». */
    fun setTelemetryServer(link: String) {
        viewModelScope.launch {
            val saved = try {
                telemetry.setServer(link)
            } catch (_: IOException) {
                false
            }
            _core.update { it.copy(serverLinkRejected = !saved) }
        }
    }

    private fun canRecordTrip(): Boolean {
        val core = _core.value
        if (core.demoMode) return false
        return selfTest || (core.selectedAddress != null && getApplication<Application>().hasBluetoothPermissions())
    }

    /**
     * Un viaje con el coche real: graba todo y, si la conexion se cae despues de haber funcionado, la recupera sin que
     * nadie toque el movil. Termina al desconectar o, sola, si el coche pasa unos minutos sin contestar ([CarContact]).
     */
    private suspend fun runTrip() {
        val app = getApplication<Application>()
        telemetry.beginTrip(selfTest)
        honda = HondaRecorder()
        autoScan = AutoScan()
        codesReview = CodesReview(autoScan)
        contact = CarContact(SystemClock::elapsedRealtime)
        _core.update { it.copy(autoScan = null) }
        TripService.start(app)
        var endedAlone = false
        try {
            endedAlone = keepConnected(connect = ::runSession, contact = contact) {
                _core.update {
                    it.copy(connection = ConnectionStatus.CONECTANDO, error = "Conexión perdida. Reintentando sola…")
                }
            }
            // El coche apagado no es un error: el ultimo reintento fallido no se queda en pantalla.
            _core.update {
                it.copy(connection = ConnectionStatus.DESCONECTADO, error = if (endedAlone) null else it.error)
            }
        } finally {
            telemetry.endTrip(endedAlone)
            TripService.stop(app)
        }
    }

    fun disconnect() = disconnect(thenSelect = null)

    private fun disconnect(thenSelect: String?) {
        val previous = teardownJob
        teardownJob = viewModelScope.launch {
            // disconnectInternal captura la sesion en el acto; despues se espera a un cierre anterior aun en curso.
            disconnectInternal()
            previous?.join()
            live.reset()
            _core.update {
                val closed = it.sessionClosed(live.toUiState())
                if (thenSelect == null) closed else closed.adapterSelected(thenSelect)
            }
        }
    }

    private suspend fun disconnectInternal() {
        // Se captura y se limpia todo antes de cancelar: un connect() posterior no puede pisar lo que se esta cerrando.
        val scan = scanJob
        val reread = rereadJob
        val job = sessionJob
        val closing = session
        scanJob = null
        rereadJob = null
        sessionJob = null
        session = null
        // Aunque la app se cierre a la mitad, el adaptador no se queda abierto.
        withContext(NonCancellable) {
            scan?.cancelAndJoin()
            reread?.cancelAndJoin()
            job?.cancelAndJoin()
            if (closing != null) closeQuietly(closing)
        }
    }

    /** Libera el adaptador de una sesion que ha terminado por un fallo (la cancelada la cierra [disconnectInternal]). */
    private suspend fun releaseFailed(failed: DiagnosticsSession) {
        scanJob?.cancel()
        rereadJob?.cancel()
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
        val transport = rawTransportFor(core) ?: return null
        return if (core.demoMode) transport else RecordingTransport(transport, telemetry::record)
    }

    private fun rawTransportFor(core: AppCore): ObdTransport? {
        if (core.demoMode || selfTest) {
            // CAN de 29 bits, como el coche real probado: la demo recorre el mismo camino.
            return SimulatedElmTransport(SimulatedScenario.WITH_SAMPLE_FAULTS, SimulatedAddressing.TWENTY_NINE_BIT)
        }
        val address = core.selectedAddress ?: return null
        val app = getApplication<Application>()
        return when (knownKinds[address]) {
            AdapterKind.CLASSIC_BONDED -> SppElmTransport(app, address)
            AdapterKind.BLE, null -> BleElmTransport(app, address)
        }
    }

    /** Una sesion entera, de conectar a perder el enlace. Devuelve si llego a haber conexion con el coche. */
    private suspend fun runSession(): Boolean {
        val start = _core.value
        val transport = transportFor(start)
        if (transport == null) {
            _core.update { it.copy(error = "Elige primero un adaptador OBD.") }
            return false
        }
        if (!start.demoMode && !selfTest && !getApplication<Application>().hasBluetoothPermissions()) {
            _core.update { it.copy(error = "Concede el permiso de Bluetooth para conectar.", permissionGranted = false) }
            return false
        }
        _core.update {
            it.copy(
                connection = ConnectionStatus.CONECTANDO,
                error = null,
                scanError = null,
                scanHint = null,
                rereadNotice = null,
                loadingSnapshot = true,
            )
        }
        val current = DiagnosticsSession(ObdClient(transport))
        session = current
        var connected = false
        val failure = try {
            val info = current.connect()
            connected = true
            val first = current.readSnapshot()
            val now = System.currentTimeMillis()
            val anythingRead = first.supportedPids.isNotEmpty() || first.hasDiagnosticAnswer
            // El de este mismo viaje sigue valiendo tras una reconexion, con su hora; el de otra conexion, no.
            // Ha vuelto a conectar con el coche ya apagado: la ultima lectura del viaje, con su hora, no se borra por eso.
            val keepLast = !start.demoMode && !anythingRead && contact.everLive
            val scanned = (autoScan.status as? AutoScanStatus.Done).takeUnless { start.demoMode }
            live.reset()
            live.update(first.readings)
            noteContact(first.readings)
            _core.update {
                it.copy(
                    connection = ConnectionStatus.CONECTADO,
                    error = null,
                    scanHint = null,
                    adapterInfo = info,
                    snapshot = if (keepLast) it.snapshot else first,
                    live = live.toUiState(),
                    lastContactMillis = now,
                    lastReadAtMillis = if (keepLast) it.lastReadAtMillis else now.takeIf { anythingRead },
                    readAttempted = true,
                    scanEntries = scanned?.entries,
                    scanProgress = if (scanned == null) 0 else 100,
                    lastScanAtMillis = scanned?.atMillis,
                    loadingSnapshot = false,
                )
            }
            if (!start.demoMode) {
                telemetry.record("session", connectedData(info, first))
                first.vin?.let { telemetry.record("vehicle", mapOf("vin" to it)) }
                telemetry.record("codes", codesData(first))
                recordReadings(first.readings.values)
                current.probeVehicleInfo()
            }
            rememberAdapter(start)
            if (start.demoMode) startScan(showTab = false)
            pollLive(current, first.supportedPids)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            userMessage(e)
        }
        // Se llega aqui solo si la sesion acabo por un fallo. Primero se libera el adaptador y despues se publica el
        // fallo: cuando la pantalla ofrece reconectar, ya se puede.
        releaseFailed(current)
        currentCoroutineContext().ensureActive()
        if (!start.demoMode) telemetry.record("error", mapOf("message" to failure))
        failSession(failure)
        return connected
    }

    /** La velocidad leida, no la supuesta: si falta, el coche sigue como estaba. */
    private fun noteContact(readings: Map<Int, PidReading>) {
        if (readings.isNotEmpty()) contact.onLive(readings[LiveSpecs.PID_SPEED]?.value)
    }

    private fun recordReadings(readings: Collection<PidReading>) {
        for (reading in readings) telemetry.record("pid", pidData(reading))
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
        _core.update { it.sessionFailed(message, live.toUiState()) }
    }

    /**
     * Bucle de datos en vivo: los relojes en cada ciclo y el resto rotando de dos en dos. Solo termina si el coche deja
     * de responder, y entonces devuelve el motivo.
     */
    private suspend fun pollLive(current: DiagnosticsSession, supported: Set<Int>): String {
        val slow = LiveSpecs.all.map { it.pid }.filter { it in supported && it !in LiveSpecs.fast }
        val fast = LiveSpecs.fast.filter { it in supported }
        val recording = !_core.value.demoMode
        // El resto de lo que declara el coche no se ve en pantalla, pero se pide poco a poco para el registro.
        val extra = RecordOnlyPids(if (recording) supported else emptySet())
        val autoScanning = recording && _core.value.adapterInfo?.protocolNumber in TWENTY_NINE_BIT_PROTOCOLS
        var voltageReadAt: Long? = null
        var codesReadAt = SystemClock.elapsedRealtime()
        var cursor = 0
        var emptyCycles = 0
        var stopped = false
        while (true) {
            currentCoroutineContext().ensureActive()
            if (_core.value.scanning) {
                // El auto-escaneo ocupa el adaptador: no se pide nada hasta que acabe.
                stopped = false
                contact.onBusy()
                delay(POLL_DELAY_MS)
                continue
            }
            val batch = ArrayList<Int>(fast)
            repeat(minOf(SLOW_PER_CYCLE, slow.size)) {
                batch += slow[cursor % slow.size]
                cursor++
            }
            // Si el coche esta callado, solo se insiste con lo basico para saber cuanto antes si se ha ido.
            if (emptyCycles == 0) {
                for (pid in extra.next(EXTRA_PER_CYCLE)) recordReadings(current.readAllValues(pid))
                if (recording) {
                    honda.next(stopped)?.let { read ->
                        val result = current.readHonda(read)
                        honda.onResult(read, result)
                        if (result is HondaReadResult.Ok) telemetry.record("did", hondaData(read, result.data))
                    }
                }
            }
            val clock = SystemClock.elapsedRealtime()
            if (recording && voltageReadAt.let { it == null || clock - it >= VOLTAGE_EVERY_MS }) {
                voltageReadAt = clock
                current.adapterVoltage()?.let { telemetry.record("adapter", mapOf("voltage" to it)) }
            }
            if (recording && SystemClock.elapsedRealtime() - codesReadAt >= CODES_EVERY_MS) {
                codesReadAt = SystemClock.elapsedRealtime()
                recordFreshCodes(current)
            }
            if (batch.isEmpty()) {
                if (recording && contact.wentSilent(supported)) return CAR_SILENT
                // El coche no declara ningun PID en vivo: no se habla con el, asi que no se inventa un "ultimo contacto".
                contact.onBusy()
                delay(POLL_DELAY_MS)
                continue
            }
            val generation = readGeneration
            val readings = current.readPids(batch)
            stopped = readings[LiveSpecs.PID_SPEED]?.value == 0.0
            // Si un auto-escaneo o una relectura se ha cruzado con la tanda, parte de ella puede ser de antes: se descarta.
            if (generation != readGeneration) continue
            if (readings.isEmpty()) {
                emptyCycles++
                // Los valores que hayan caducado se quitan de la pantalla sin esperar a dar la conexion por perdida.
                _core.update { it.copy(live = live.toUiState()) }
                if (emptyCycles >= MAX_EMPTY_CYCLES) {
                    return CAR_SILENT
                }
            } else {
                emptyCycles = 0
                live.update(readings)
                noteContact(readings)
                if (recording) recordReadings(readings.values)
                _core.update { it.copy(live = live.toUiState(), lastContactMillis = System.currentTimeMillis()) }
                // Justo despues de leer la velocidad, para no sondear centralitas con el coche ya en marcha.
                if (autoScanning) advanceAutoScan(current, stopped)
            }
            delay(if (recording && emptyCycles == 0) RECORD_DELAY_MS else POLL_DELAY_MS)
        }
    }

    /** Un paso del auto-escaneo del viaje. Al acabar se publica y se graba igual que uno pedido a mano. */
    private suspend fun advanceAutoScan(current: DiagnosticsSession, stopped: Boolean) {
        if (!autoScan.advance(current, stopped, System::currentTimeMillis)) return reviewCodes(current, stopped)
        val status = autoScan.status
        _core.update { it.autoScanned(status) }
        when (status) {
            is AutoScanStatus.Pending -> Unit
            is AutoScanStatus.Done -> telemetry.record("scan", scanData(status.entries))
            AutoScanStatus.Failed -> telemetry.record("error", mapOf("message" to "Auto-escaneo no completado"))
        }
    }

    /** Con el auto-escaneo ya hecho, el repaso de los codigos de cada centralita: se publica y se graba como otro escaneo. */
    private suspend fun reviewCodes(current: DiagnosticsSession, stopped: Boolean) {
        val reread = codesReview.advance(current, stopped, System::currentTimeMillis)
        val status = autoScan.status
        if (reread.isEmpty() || status !is AutoScanStatus.Done) return
        _core.update { it.autoScanned(status) }
        telemetry.record("scan", scanData(status.entries, reread))
    }

    /** Relee los codigos cada cierto tiempo durante un viaje: uno que aparezca en marcha queda registrado y a la vista. */
    private suspend fun recordFreshCodes(current: DiagnosticsSession) = refreshLock.withLock {
        val fresh = current.refresh(_core.value.snapshot) ?: return@withLock
        val now = System.currentTimeMillis()
        telemetry.record("codes", codesData(fresh))
        recordReadings(fresh.readings.values)
        live.update(fresh.readings)
        _core.update {
            it.copy(snapshot = fresh, live = live.toUiState(), lastReadAtMillis = now, lastContactMillis = now)
        }
    }

    // ---------------------------------------------------------------- codigos de fallo

    /**
     * "Leer de nuevo": sin conexion, conecta; conectado, relee la foto entera (codigos y valores). El resultado,
     * o el motivo de no poder leer, se ve en la propia pantalla Fallos.
     */
    fun rereadCodes() {
        val core = _core.value
        when (core.connection) {
            ConnectionStatus.DESCONECTADO -> connect()
            ConnectionStatus.CONECTANDO -> Unit
            ConnectionStatus.CONECTADO -> {
                val current = session ?: return
                if (core.scanning) {
                    _core.update { it.copy(rereadNotice = "Espera a que termine el auto-escaneo.") }
                } else if (rereadJob?.isActive != true) {
                    rereadJob = viewModelScope.launch { reread(current) }
                }
            }
        }
    }

    private suspend fun reread(current: DiagnosticsSession) {
        _core.update { it.copy(loadingSnapshot = true, rereadNotice = null) }
        try {
            refreshLock.withLock { rereadAndPublish(current) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            endBrokenSession(current, userMessage(e))
        }
    }

    private suspend fun rereadAndPublish(current: DiagnosticsSession) {
        val fresh = current.refresh(_core.value.snapshot)
        readGeneration++
        if (fresh != null) live.update(fresh.readings)
        val now = System.currentTimeMillis()
        _core.update {
            if (fresh == null) {
                it.copy(
                    loadingSnapshot = false,
                    rereadNotice = NOT_REFRESHED,
                )
            } else {
                it.copy(
                    loadingSnapshot = false,
                    snapshot = fresh,
                    live = live.toUiState(),
                    lastReadAtMillis = now,
                    lastContactMillis = now,
                )
            }
        }
    }

    /** Una lectura pedida por el usuario ha encontrado el enlace roto: se cierra la sesion entera y despues se avisa. */
    private suspend fun endBrokenSession(broken: DiagnosticsSession, message: String) {
        if (session !== broken) return
        val scan = scanJob
        val poll = sessionJob
        scanJob = null
        sessionJob = null
        session = null
        withContext(NonCancellable) {
            scan?.cancelAndJoin()
            poll?.cancelAndJoin()
            closeQuietly(broken)
        }
        currentCoroutineContext().ensureActive()
        failSession(message)
    }

    // ---------------------------------------------------------------- auto-escaneo

    /**
     * Auto-escaneo de centralitas (solo lectura). Con el adaptador real puede tardar un par de minutos.
     * [showTab] lleva al usuario a la pestana Escaneo (como el boton "Iniciar auto-escaneo" del diseno).
     */
    fun startScan(showTab: Boolean = true) {
        val current = session
        if (current == null || _core.value.connection != ConnectionStatus.CONECTADO) {
            _core.update { it.scanRejected(showTab) }
            return
        }
        if (scanJob?.isActive == true) return
        // El auto-escaneo lo relee todo: una relectura a medias sobra y se quedaria esperando hasta que acabase.
        rereadJob?.cancel()
        readGeneration++
        // Antes de lanzar la corrutina: llamada desde otra, empieza mas tarde y el bucle en vivo ya debe estar en pausa.
        _core.update {
            it.copy(
                scanning = true,
                scanProgress = 0,
                scanError = null,
                scanHint = null,
                rereadNotice = null,
                loadingSnapshot = false,
                tab = if (showTab) AppTab.ESCANEO else it.tab,
            )
        }
        scanJob = viewModelScope.launch {
            try {
                val entries = current.scanEcus { percent -> _core.update { it.copy(scanProgress = percent) } }
                // El resultado del escaneo (que puede tardar minutos) se publica ya: no depende de la relectura.
                _core.update {
                    it.copy(scanEntries = entries, scanProgress = 100, lastScanAtMillis = System.currentTimeMillis())
                }
                if (!_core.value.demoMode) {
                    telemetry.record("scan", scanData(entries))
                    autoScan.replaceWith(entries, System.currentTimeMillis())
                    // Sin auto-escaneo del viaje (CAN de 11 bits) no hay fila que actualizar.
                    _core.update { it.copy(autoScan = it.autoScan?.let { autoScan.status }) }
                }
                val refreshed = refreshSnapshot(current)
                if (refreshed != null) live.update(refreshed.readings)
                val now = System.currentTimeMillis()
                _core.update {
                    it.copy(
                        // Una relectura vacia (el coche no contesto) no borra la foto buena anterior.
                        snapshot = refreshed ?: it.snapshot,
                        // Las lecturas en vivo anteriores al escaneo que hayan caducado desaparecen aqui.
                        live = live.toUiState(),
                        scanning = false,
                        rereadNotice = NOT_REFRESHED.takeIf { refreshed == null },
                        lastScanAtMillis = now,
                        lastReadAtMillis = if (refreshed != null) now else it.lastReadAtMillis,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                _core.update {
                    it.copy(scanning = false, scanError = userMessage(e), rereadNotice = null, live = live.toUiState())
                }
            }
        }
    }

    /** Relee la foto tras un escaneo; null si fallo o no contesto (no se sustituye una foto buena por una vacia). */
    private suspend fun refreshSnapshot(current: DiagnosticsSession): ObdSnapshot? = try {
        current.refresh(_core.value.snapshot)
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
        const val NOT_REFRESHED = "El coche no ha respondido. Se muestra la lectura anterior."
        const val CAR_SILENT = "El coche dejó de responder. Comprueba el contacto y el adaptador."
        const val POLL_DELAY_MS = 400L
        const val SLOW_PER_CYCLE = 2
        const val MAX_EMPTY_CYCLES = 8

        // Durante un viaje se pregunta casi sin pausa: cuantas mas muestras, mejor queda el registro.
        const val RECORD_DELAY_MS = 50L
        const val EXTRA_PER_CYCLE = 2
        const val VOLTAGE_EVERY_MS = 10_000L
        const val CODES_EVERY_MS = 300_000L

        /** ISO 15765-4 de 29 bits a 500 y a 250 kbit/s: el auto-escaneo del viaje solo conoce esas direcciones. */
        val TWENTY_NINE_BIT_PROTOCOLS = setOf("7", "9")
    }
}
