package com.myhealthappcar.data.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.util.Log
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** Tecnologia por la que se descubrio un adaptador y, por tanto, el transporte que le corresponde. */
enum class AdapterKind {
    /** Dispositivo Bluetooth clasico ya emparejado en el sistema: se usa [SppElmTransport]. */
    CLASSIC_BONDED,

    /** Dispositivo visto en un escaneo BLE: se usa [BleElmTransport]. */
    BLE,
}

/**
 * Adaptador Bluetooth candidato a ser un ELM327/OBD-II.
 *
 * @property name nombre anunciado; cadena vacia si no se conoce.
 * @property address direccion MAC; identifica de forma unica al candidato.
 * @property bonded `true` si el dispositivo esta emparejado con el telefono.
 * @property likelyObd resultado de una heuristica por nombre ([isLikelyObdName]). Es solo una
 *   pista para ordenar o resaltar la lista: NO prueba que el dispositivo sea un adaptador OBD
 *   (un adaptador con nombre generico dara `false`; un altavoz llamado "OBD" dara `true`).
 */
data class AdapterCandidate(
    val name: String,
    val address: String,
    val kind: AdapterKind,
    val bonded: Boolean,
    val likelyObd: Boolean,
)

private val OBD_NAME_HINTS = listOf("OBD", "ELM", "VGATE", "VLINK", "ICAR", "VEEPEAK", "OBDLINK")

/**
 * Heuristica: `true` si [name] contiene (sin distinguir mayusculas) alguna de las marcas
 * habituales de adaptadores OBD-II: OBD, ELM, VGATE, VLINK, ICAR, VEEPEAK u OBDLINK.
 * SOLO es una pista por nombre; no verifica nada del dispositivo.
 */
internal fun isLikelyObdName(name: String?): Boolean =
    name != null && OBD_NAME_HINTS.any { hint -> name.contains(hint, ignoreCase = true) }

/**
 * Lista adaptadores candidatos: los clasicos ya emparejados y los BLE visibles en un escaneo.
 *
 * En API 31+ no necesita ubicacion (el manifiesto declara `BLUETOOTH_SCAN` con
 * `neverForLocation`); en API 26-30 el escaneo BLE exige `ACCESS_FINE_LOCATION`. El
 * llamador debe haber obtenido antes los permisos de [requiredBluetoothPermissions].
 *
 * @param context cualquier contexto; se usa su `applicationContext`.
 */
class BluetoothAdapterScanner(context: Context) {

    private val appContext: Context = context.applicationContext

    private val adapter: BluetoothAdapter?
        get() = appContext.getSystemService(BluetoothManager::class.java)?.adapter

    /**
     * Dispositivos Bluetooth clasicos emparejados (los de tipo solo-BLE se omiten). Los que
     * [AdapterCandidate.likelyObd] van primero. Lista vacia si no hay Bluetooth o esta apagado.
     *
     * @throws SecurityException si falta el permiso `BLUETOOTH_CONNECT` (API 31+).
     */
    fun bondedClassicDevices(): List<AdapterCandidate> {
        if (!appContext.hasBluetoothConnectPermission()) throw SecurityException(BluetoothMessages.PERMISSION)
        val bluetooth = adapter?.takeIf { it.isEnabled } ?: return emptyList()
        val bonded: Set<BluetoothDevice> = try {
            bluetooth.bondedDevices.orEmpty()
        } catch (e: SecurityException) {
            throw SecurityException(BluetoothMessages.PERMISSION, e)
        }
        return bonded
            .mapNotNull { classicCandidateOrNull(it) }
            .sortedWith(CANDIDATE_ORDER)
    }

    /**
     * Escanea BLE durante [durationMs] y emite, cada vez que cambia, la lista acumulada de
     * candidatos sin repetir direcciones (una direccion vista de nuevo actualiza su entrada,
     * p. ej. cuando por fin llega el nombre). La lista va ordenada: probables OBD primero,
     * luego con nombre, luego el resto.
     *
     * El flujo termina solo al agotarse [durationMs]; cancelar la recoleccion detiene el
     * escaneo. Falla (excepcion en la recoleccion) con [SecurityException] si faltan permisos,
     * [IllegalStateException] si Bluetooth esta apagado o sin soporte BLE, o si el sistema
     * rechaza el escaneo.
     */
    fun scanBle(durationMs: Long = DEFAULT_SCAN_DURATION_MS): Flow<List<AdapterCandidate>> = callbackFlow {
        if (!appContext.hasBluetoothPermissions()) {
            close(SecurityException(BluetoothMessages.PERMISSION))
            return@callbackFlow
        }
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (scanner == null) {
            close(IllegalStateException(BluetoothMessages.SCAN_UNAVAILABLE))
            return@callbackFlow
        }

        val found = LinkedHashMap<String, AdapterCandidate>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                publish(listOf(result))
            }

            override fun onBatchScanResults(results: List<ScanResult>) {
                publish(results)
            }

            override fun onScanFailed(errorCode: Int) {
                val detail = IllegalStateException("onScanFailed: codigo $errorCode")
                close(IllegalStateException(BluetoothMessages.SCAN_FAILED, detail))
            }

            private fun publish(results: List<ScanResult>) {
                val snapshot = try {
                    synchronized(found) {
                        var changed = false
                        for (result in results) {
                            val candidate = bleCandidate(result, found[result.device.address])
                            if (found.put(candidate.address, candidate) != candidate) changed = true
                        }
                        if (changed) found.values.sortedWith(CANDIDATE_ORDER) else null
                    }
                } catch (e: SecurityException) {
                    close(SecurityException(BluetoothMessages.PERMISSION, e))
                    return
                }
                if (snapshot != null) trySend(snapshot)
            }
        }

        try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        } catch (e: SecurityException) {
            close(SecurityException(BluetoothMessages.PERMISSION, e))
            return@callbackFlow
        } catch (e: IllegalStateException) {
            // Bluetooth apagado entre la comprobacion y la llamada: el texto del sistema no llega al usuario.
            close(IllegalStateException(BluetoothMessages.SCAN_FAILED, e))
            return@callbackFlow
        }
        debug("escaneo BLE iniciado ($durationMs ms)")

        val timer = launch {
            delay(durationMs)
            close()
        }
        awaitClose {
            timer.cancel()
            try {
                scanner.stopScan(callback)
            } catch (e: SecurityException) {
                debug("stopScan sin permiso: ${e.message}")
            } catch (e: IllegalStateException) {
                debug("stopScan con el Bluetooth apagado: ${e.message}")
            }
            debug("escaneo BLE detenido")
        }
    }.conflate()

    private fun classicCandidateOrNull(device: BluetoothDevice): AdapterCandidate? {
        try {
            if (device.type == BluetoothDevice.DEVICE_TYPE_LE) return null
            val name = device.name.orEmpty()
            return AdapterCandidate(
                name = name,
                address = device.address,
                kind = AdapterKind.CLASSIC_BONDED,
                bonded = true,
                likelyObd = isLikelyObdName(name),
            )
        } catch (e: SecurityException) {
            throw SecurityException(BluetoothMessages.PERMISSION, e)
        }
    }

    /**
     * Construye el candidato de un resultado de escaneo. El nombre del anuncio
     * (`scanRecord.deviceName`) no requiere permisos; si falta se conserva el de [previous]
     * (la misma direccion vista antes) y, como ultimo recurso, el nombre en cache del sistema.
     */
    private fun bleCandidate(result: ScanResult, previous: AdapterCandidate?): AdapterCandidate {
        try {
            val device = result.device
            val name = result.scanRecord?.deviceName
                ?: previous?.name?.takeIf { it.isNotEmpty() }
                ?: device.name.orEmpty()
            return AdapterCandidate(
                name = name,
                address = device.address,
                kind = AdapterKind.BLE,
                bonded = device.bondState == BluetoothDevice.BOND_BONDED,
                likelyObd = isLikelyObdName(name),
            )
        } catch (e: SecurityException) {
            throw SecurityException(BluetoothMessages.PERMISSION, e)
        }
    }
}

private const val TAG = "BtAdapterScanner"

private const val DEFAULT_SCAN_DURATION_MS = 8_000L

/** Probables OBD primero, luego los que tienen nombre, luego por nombre y direccion. */
private val CANDIDATE_ORDER: Comparator<AdapterCandidate> =
    compareByDescending<AdapterCandidate> { it.likelyObd }
        .thenByDescending { it.name.isNotEmpty() }
        .thenBy { it.name.lowercase() }
        .thenBy { it.address }

/**
 * Registro de depuracion. Solo escribe si se activa a mano con
 * `adb shell setprop log.tag.BtAdapterScanner DEBUG`; por defecto no emite nada.
 */
private fun debug(msg: String) {
    if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, msg)
}
