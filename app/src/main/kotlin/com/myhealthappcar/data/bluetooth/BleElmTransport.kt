package com.myhealthappcar.data.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.util.Log
import com.myhealthappcar.obd.ObdTransport
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Transporte ELM327 sobre Bluetooth Low Energy (GATT).
 *
 * Flujo de [open]: `connectGatt` (TRANSPORT_LE, sin autoConnect) -> `requestMtu(247)` ->
 * descubrimiento de servicios -> eleccion del par de caracteristicas (ver [selectGattLayout]) ->
 * activacion de notificaciones (CCCD). Las escrituras se trocean a `mtu - 3` bytes.
 *
 * Disposiciones GATT soportadas, de mayor a menor confianza:
 * 1. OBDLink CX, segun su documentacion: servicio 0xFFF0, notify 0xFFF1, escritura 0xFFF2.
 * 2. SIN VERIFICAR: servicio 0xFFE0 con una sola caracteristica 0xFFE1 (notify + write),
 *    habitual en clones BLE baratos.
 * 3. SIN VERIFICAR: busqueda generica (primer servicio con notify/indicate y escritura).
 *
 * Android solo admite una operacion GATT pendiente: todas se serializan y cada una espera su
 * callback con un plazo propio. Si la conexion se pierde, cualquier operacion o lectura
 * pendiente falla con [IOException]; nunca queda colgada.
 *
 * Requiere `BLUETOOTH_CONNECT` en API 31+. Usos esperados: llamar a [open] una vez, alternar
 * [send]/[readResponse] y terminar con [close]. Tras [close] se puede volver a llamar a [open].
 *
 * @param context cualquier contexto; se usa su `applicationContext`.
 * @param deviceAddress direccion MAC del adaptador (p. ej. la obtenida de [BluetoothAdapterScanner]).
 */
class BleElmTransport(context: Context, private val deviceAddress: String) : ObdTransport {

    private val appContext: Context = context.applicationContext
    private val session = AtomicReference<GattSession?>(null)
    private val sendMutex = Mutex()

    // Serializa open() entre si; close() no lo toma, para poder abortar un open() colgado.
    private val openMutex = Mutex()

    /**
     * Conecta, descubre servicios y deja las notificaciones activas.
     *
     * Es idempotente, como espera `ObdClient.connect()` (que llama a `open()` en cada intento):
     * si ya hay una sesion sana solo descarta restos de respuestas; si la anterior murio
     * (enlace perdido o fallo previo), la libera y vuelve a conectar.
     *
     * @throws IOException si el adaptador no responde, no es compatible o la conexion falla.
     * @throws SecurityException si falta el permiso `BLUETOOTH_CONNECT`.
     */
    override suspend fun open() {
        openMutex.withLock {
            val existing = session.get()
            if (existing != null) {
                if (existing.isUsable) {
                    existing.inbox.discardStale()
                    return
                }
                session.compareAndSet(existing, null)
                withContext(NonCancellable) { existing.shutdown() }
            }
            val newSession = GattSession(appContext, deviceAddress)
            check(session.compareAndSet(null, newSession)) { "Estado inesperado: sesion BLE ya existente" }
            try {
                newSession.connect()
            } catch (t: Throwable) {
                // Cubre tambien la cancelacion: nunca se deja un cliente GATT a medias.
                session.compareAndSet(newSession, null)
                withContext(NonCancellable) { newSession.shutdown() }
                throw t
            }
        }
    }

    /**
     * Envia [command] mas `\r`. Antes descarta cualquier resto de respuesta anterior para que
     * un `>` tardio no se confunda con la respuesta de este comando.
     */
    override suspend fun send(command: String) {
        val active = requireSession()
        sendMutex.withLock {
            active.inbox.discardStale()
            active.write((command + "\r").toByteArray(Charsets.US_ASCII))
        }
    }

    /**
     * Espera hasta el prompt `>` y devuelve el texto previo.
     *
     * @throws com.myhealthappcar.obd.ObdTimeoutException si no llega en [timeoutMs].
     * @throws IOException si la conexion se pierde o el transporte se cierra durante la espera.
     */
    override suspend fun readResponse(timeoutMs: Long): String =
        requireSession().inbox.await(timeoutMs)

    /** Desconecta y libera el cliente GATT. Idempotente y sin excepciones. */
    override suspend fun close() {
        val active = session.getAndSet(null) ?: return
        withContext(NonCancellable) { active.shutdown() }
    }

    private fun requireSession(): GattSession =
        session.get() ?: throw IOException(BluetoothMessages.LINK_LOST)
}

private const val TAG = "BleElmTransport"

private const val REQUESTED_MTU = 247
private const val DEFAULT_ATT_MTU = 23
private const val ATT_HEADER_BYTES = 3
private const val MIN_WRITE_CHUNK = 20
private const val MAX_WRITE_CHUNK = 512

private const val CONNECT_TIMEOUT_MS = 15_000L
private const val MTU_TIMEOUT_MS = 3_000L
private const val DISCOVER_TIMEOUT_MS = 10_000L
private const val DESCRIPTOR_TIMEOUT_MS = 5_000L
private const val WRITE_TIMEOUT_MS = 5_000L
private const val DISCONNECT_WAIT_MS = 1_500L

private const val MAX_BUSY_RETRIES = 5
private const val BUSY_RETRY_DELAY_MS = 40L

/** UUID del Client Characteristic Configuration Descriptor (CCCD). */
private val CCCD_UUID: UUID = bluetoothUuid(0x2902)

/**
 * Registro de depuracion. Solo escribe si se activa a mano con
 * `adb shell setprop log.tag.BleElmTransport DEBUG`; por defecto no emite nada.
 * Es el unico sitio donde puede aparecer una direccion de dispositivo.
 */
private fun debug(msg: String) {
    if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, msg)
}

private fun permissionLost(cause: SecurityException): SecurityException =
    SecurityException(BluetoothMessages.PERMISSION, cause)

/** Operaciones GATT que esperan un callback. */
private enum class OpKind { CONNECT, MTU, DISCOVER, DESCRIPTOR, WRITE }

private class PendingOp(val kind: OpKind) {
    val result = CompletableDeferred<Int>()
}

/** La pila devolvio "ocupado" al intentar escribir; se reintenta tras una pausa breve. */
private class GattBusyException : IOException("Pila GATT ocupada")

private class GattChannels(
    val notify: BluetoothGattCharacteristic,
    val write: BluetoothGattCharacteristic,
    val writeType: Int,
)

/**
 * Una conexion GATT concreta. Se crea en cada [BleElmTransport.open], de modo que los callbacks
 * rezagados de una conexion anterior nunca afectan a la siguiente.
 */
private class GattSession(
    private val context: Context,
    deviceAddress: String,
) : BluetoothGattCallback() {

    /** Respuestas completas recibidas por la caracteristica de notificacion. */
    val inbox = ResponseInbox()

    private val address = deviceAddress.uppercase()
    private val opLock = Mutex()
    private val pending = AtomicReference<PendingOp?>(null)
    private val gattRef = AtomicReference<BluetoothGatt?>(null)
    private val failureRef = AtomicReference<IOException?>(null)
    private val closing = AtomicBoolean(false)
    private val disconnected = CompletableDeferred<Unit>()

    @Volatile
    private var negotiatedMtu = DEFAULT_ATT_MTU

    @Volatile
    private var channels: GattChannels? = null

    /** `true` cuando [connect] ha terminado: hasta entonces un corte es un intento de conexion fallido. */
    @Volatile
    private var ready = false

    /** `true` si la conexion esta lista (canales resueltos, notificaciones activas) y sin fallos. */
    val isUsable: Boolean
        get() = channels != null && failureRef.get() == null

    // ---------------------------------------------------------------------------------------
    // Ciclo de vida
    // ---------------------------------------------------------------------------------------

    suspend fun connect() {
        if (!BluetoothAdapter.checkBluetoothAddress(address)) throw IOException(BluetoothMessages.INVALID_ADDRESS)
        if (!context.hasBluetoothConnectPermission()) throw SecurityException(BluetoothMessages.PERMISSION)
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: throw IOException(BluetoothMessages.NO_BLUETOOTH)
        if (!adapter.isEnabled) throw IOException(BluetoothMessages.BLUETOOTH_OFF)
        val device = adapter.getRemoteDevice(address)

        debug("conectando a $address")
        runOp(OpKind.CONNECT, CONNECT_TIMEOUT_MS) { startConnect(device) }
        val gatt = gattRef.get() ?: throw linkError("cliente GATT cerrado durante la conexion")

        // El MTU solo acelera escrituras largas: si no hay respuesta se sigue con el minimo.
        try {
            runOp(OpKind.MTU, MTU_TIMEOUT_MS) { startRequestMtu(gatt) }
        } catch (e: IOException) {
            debug("MTU no negociado, se usa $negotiatedMtu: ${e.cause?.message}")
        }
        debug("MTU = $negotiatedMtu")

        runOp(OpKind.DISCOVER, DISCOVER_TIMEOUT_MS) { startDiscoverServices(gatt) }
        val resolved = resolveChannels(gatt)
        channels = resolved
        enableNotifications(gatt, resolved.notify)
        ready = true
    }

    /** Desconecta y cierra el GATT. Idempotente; seguro de llamar tambien si `connect` fallo. */
    suspend fun shutdown() {
        closing.set(true)
        failAll(IOException(BluetoothMessages.CLOSED))
        val gatt = gattRef.get() ?: return
        if (!disconnected.isCompleted) {
            disconnectQuietly(gatt)
            withTimeoutOrNull(DISCONNECT_WAIT_MS) { disconnected.await() }
        }
        gattRef.getAndSet(null)?.let { closeGatt(it) }
    }

    private fun resolveChannels(gatt: BluetoothGatt): GattChannels {
        val services = gatt.services.orEmpty()
        val infos = services.map { service ->
            GattServiceInfo(
                uuid = service.uuid,
                characteristics = service.characteristics.map {
                    GattCharacteristicInfo(it.uuid, it.properties)
                },
            )
        }
        val layout = selectGattLayout(infos)
            ?: throw incompatible("sin canal serie. Servicios: " + services.joinToString { it.uuid.toString() })
        debug("disposicion GATT elegida: ${layout.kind}")
        val service = services[layout.serviceIndex]
        val notify = service.getCharacteristic(layout.notifyUuid)
        val write = service.getCharacteristic(layout.writeUuid)
        if (notify == null || write == null) {
            throw incompatible("faltan caracteristicas GATT tras el descubrimiento")
        }
        val writeType = if (layout.writeWithResponse) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        return GattChannels(notify, write, writeType)
    }

    private suspend fun enableNotifications(gatt: BluetoothGatt, notify: BluetoothGattCharacteristic) {
        if (!setCharacteristicNotification(gatt, notify)) {
            throw linkError("no se pudieron activar las notificaciones GATT")
        }
        val cccd = notify.getDescriptor(CCCD_UUID)
            ?: throw incompatible("la caracteristica de notificacion no tiene CCCD (0x2902)")
        val value = if (notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        runOp(OpKind.DESCRIPTOR, DESCRIPTOR_TIMEOUT_MS) { startWriteDescriptor(gatt, cccd, value) }
    }

    // ---------------------------------------------------------------------------------------
    // Escritura
    // ---------------------------------------------------------------------------------------

    /** Escribe [payload] troceado a `mtu - 3` bytes, una operacion GATT por trozo. */
    suspend fun write(payload: ByteArray) {
        val target = channels ?: throw linkError("canal BLE no preparado")
        val chunkSize = (negotiatedMtu - ATT_HEADER_BYTES).coerceIn(MIN_WRITE_CHUNK, MAX_WRITE_CHUNK)
        var offset = 0
        while (offset < payload.size) {
            val end = minOf(offset + chunkSize, payload.size)
            val gatt = gattRef.get() ?: throw linkError("cliente GATT cerrado")
            writeChunk(gatt, target, payload.copyOfRange(offset, end))
            offset = end
        }
    }

    private suspend fun writeChunk(gatt: BluetoothGatt, target: GattChannels, bytes: ByteArray) {
        var attempts = 0
        while (true) {
            try {
                runOp(OpKind.WRITE, WRITE_TIMEOUT_MS) {
                    startWrite(gatt, target.write, bytes, target.writeType)
                }
                return
            } catch (e: GattBusyException) {
                attempts++
                if (attempts >= MAX_BUSY_RETRIES) throw linkError("pila GATT ocupada", e)
                delay(BUSY_RETRY_DELAY_MS)
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Cola de operaciones: solo una pendiente a la vez
    // ---------------------------------------------------------------------------------------

    /**
     * Ejecuta [start] (que lanza la operacion GATT y devuelve si fue aceptada) y espera el
     * callback de tipo [kind]. Falla con [IOException] si no se acepta, vence [timeoutMs], el
     * estado devuelto no es exito o la conexion se pierde.
     */
    private suspend fun runOp(kind: OpKind, timeoutMs: Long, start: () -> Boolean) {
        opLock.withLock {
            failureRef.get()?.let { throw it }
            val op = PendingOp(kind)
            pending.set(op)
            try {
                // Segunda comprobacion: failAll pudo ejecutarse justo antes de publicar `op`.
                failureRef.get()?.let { throw it }
                if (!start()) throw linkError("no se pudo iniciar la operacion GATT $kind")
                val status = withTimeoutOrNull(timeoutMs) { op.result.await() }
                    ?: throw linkError("tiempo agotado en la operacion GATT $kind")
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    throw linkError("la operacion GATT $kind fallo (status=$status)")
                }
            } finally {
                pending.compareAndSet(op, null)
            }
        }
    }

    private fun completeOp(kind: OpKind, status: Int) {
        pending.get()?.takeIf { it.kind == kind }?.result?.complete(status)
    }

    /** Falla la operacion pendiente y las lecturas actuales y futuras. La primera causa gana. */
    private fun failAll(cause: IOException) {
        failureRef.compareAndSet(null, cause)
        val effective = failureRef.get() ?: cause
        pending.get()?.result?.completeExceptionally(effective)
        inbox.fail(effective)
    }

    /** Error de enlace para el usuario, con el detalle tecnico en la causa. */
    private fun linkError(detail: String, cause: Throwable? = null): IOException = IOException(
        if (ready) BluetoothMessages.LINK_LOST else BluetoothMessages.CONNECT_FAILED,
        IOException(detail, cause),
    )

    private fun incompatible(detail: String): IOException =
        IOException(BluetoothMessages.INCOMPATIBLE, IOException(detail))

    private fun onLinkLost(status: Int) {
        val reason = if (closing.get()) {
            IOException(BluetoothMessages.CLOSED)
        } else {
            linkError("enlace perdido o rechazado (status=$status)")
        }
        failAll(reason)
        disconnected.complete(Unit)
        // Tras un DISCONNECTED hay que cerrar el cliente GATT o se agotan los clientes del sistema.
        gattRef.getAndSet(null)?.let { closeGatt(it) }
    }

    // ---------------------------------------------------------------------------------------
    // Callbacks de BluetoothGattCallback (hilo de binder)
    // ---------------------------------------------------------------------------------------

    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        when (newState) {
            BluetoothProfile.STATE_CONNECTED -> completeOp(OpKind.CONNECT, status)
            BluetoothProfile.STATE_DISCONNECTED -> onLinkLost(status)
            else -> Unit
        }
    }

    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
        if (status == BluetoothGatt.GATT_SUCCESS) negotiatedMtu = mtu
        completeOp(OpKind.MTU, status)
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        completeOp(OpKind.DISCOVER, status)
    }

    override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
        completeOp(OpKind.DESCRIPTOR, status)
    }

    override fun onCharacteristicWrite(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int,
    ) {
        completeOp(OpKind.WRITE, status)
    }

    /** API 33+: el valor llega como parametro (copia propia, sin carreras). */
    override fun onCharacteristicChanged(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ) {
        inbox.feed(value)
    }

    /**
     * API 26-32: el valor se lee de la caracteristica; [ResponseInbox.feed] lo consume al
     * instante, asi que no hace falta copiarlo. En API 33+ la pila usa la sobrecarga con valor;
     * el filtro evita entregar los mismos bytes dos veces si algun fabricante llamara a ambas.
     */
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        characteristic.value?.let { inbox.feed(it) }
    }

    // ---------------------------------------------------------------------------------------
    // Llamadas a la API de Bluetooth. Cada una atrapa SecurityException con un mensaje claro
    // (la comprobacion previa de permisos no cubre una revocacion en caliente).
    // ---------------------------------------------------------------------------------------

    /**
     * Con compileSdk 37.x todas las sobrecargas de `connectGatt(Context, ...)` figuran como
     * obsoletas a favor de `connectGatt(BluetoothGattConnectionSettings, ...)`, que solo existe
     * en Android 17 (API 37.x). Con minSdk 26 hace falta la antigua, que sigue funcionando.
     */
    @Suppress("DEPRECATION")
    private fun startConnect(device: BluetoothDevice): Boolean {
        try {
            val gatt = device.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE)
                ?: return false
            gattRef.set(gatt)
            if (closing.get()) {
                // close() llego mientras connectGatt estaba en curso: no dejar el cliente vivo.
                gattRef.getAndSet(null)?.let { closeGatt(it) }
                return false
            }
            return true
        } catch (e: SecurityException) {
            throw permissionLost(e)
        }
    }

    private fun startRequestMtu(gatt: BluetoothGatt): Boolean {
        try {
            return gatt.requestMtu(REQUESTED_MTU)
        } catch (e: SecurityException) {
            throw permissionLost(e)
        }
    }

    private fun startDiscoverServices(gatt: BluetoothGatt): Boolean {
        try {
            return gatt.discoverServices()
        } catch (e: SecurityException) {
            throw permissionLost(e)
        }
    }

    private fun setCharacteristicNotification(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        try {
            return gatt.setCharacteristicNotification(characteristic, true)
        } catch (e: SecurityException) {
            throw permissionLost(e)
        }
    }

    private fun startWriteDescriptor(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, value: ByteArray): Boolean {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
            }
            return startWriteDescriptorLegacy(gatt, descriptor, value)
        } catch (e: SecurityException) {
            throw permissionLost(e)
        }
    }

    /** API 26-32: `BluetoothGattDescriptor.setValue` y `writeDescriptor(descriptor)` estan obsoletos. */
    @Suppress("DEPRECATION")
    private fun startWriteDescriptorLegacy(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, value: ByteArray): Boolean {
        try {
            descriptor.value = value
            return gatt.writeDescriptor(descriptor)
        } catch (e: SecurityException) {
            throw permissionLost(e)
        }
    }

    private fun startWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, bytes: ByteArray, writeType: Int): Boolean {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val status = gatt.writeCharacteristic(characteristic, bytes, writeType)
                if (status == BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY) throw GattBusyException()
                return status == BluetoothStatusCodes.SUCCESS
            }
            return startWriteLegacy(gatt, characteristic, bytes, writeType)
        } catch (e: SecurityException) {
            throw permissionLost(e)
        }
    }

    /** API 26-32: `BluetoothGattCharacteristic.setValue` y `writeCharacteristic(characteristic)` estan obsoletos. */
    @Suppress("DEPRECATION")
    private fun startWriteLegacy(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, bytes: ByteArray, writeType: Int): Boolean {
        try {
            characteristic.writeType = writeType
            characteristic.value = bytes
            return gatt.writeCharacteristic(characteristic)
        } catch (e: SecurityException) {
            throw permissionLost(e)
        }
    }

    private fun disconnectQuietly(gatt: BluetoothGatt) {
        try {
            gatt.disconnect()
        } catch (e: SecurityException) {
            // Permiso revocado: el sistema ya corta la conexion; solo queda cerrar el cliente.
            debug("disconnect sin permiso: ${e.message}")
        }
    }

    private fun closeGatt(gatt: BluetoothGatt) {
        try {
            gatt.close()
        } catch (e: SecurityException) {
            debug("close sin permiso: ${e.message}")
        }
    }
}
