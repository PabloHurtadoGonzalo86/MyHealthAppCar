package com.myhealthappcar.data.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.util.Log
import com.myhealthappcar.obd.ObdTransport
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Transporte ELM327 sobre Bluetooth clasico (RFCOMM / Serial Port Profile).
 *
 * Usa `createRfcommSocketToServiceRecord` con el UUID SPP estandar. El adaptador debe estar
 * emparejado previamente desde los ajustes del sistema. La E/S es bloqueante y se ejecuta en
 * [Dispatchers.IO]; un bucle de lectura alimenta un [ResponseInbox] y [readResponse] espera
 * sobre una cola suspendible, de modo que su plazo funciona aunque la lectura este bloqueada.
 *
 * [open] y [close] son seguros ante cancelacion: si se cancela una conexion en curso, el socket
 * se cierra para liberar el hilo bloqueado. Si la conexion se pierde, las lecturas pendientes
 * fallan con [IOException]. Tras [close] se puede volver a llamar a [open].
 *
 * Requiere `BLUETOOTH_CONNECT` en API 31+ (y `BLUETOOTH_SCAN` para cancelar un descubrimiento
 * en curso; si falta, se omite ese paso).
 *
 * @param context cualquier contexto; se usa su `applicationContext`.
 * @param deviceAddress direccion MAC del adaptador emparejado.
 */
class SppElmTransport(context: Context, private val deviceAddress: String) : ObdTransport {

    private val appContext: Context = context.applicationContext
    private val connection = AtomicReference<Connection?>(null)
    private val sendMutex = Mutex()

    // Serializa open() entre si; close() no lo toma, para poder abortar un open() colgado.
    private val openMutex = Mutex()

    // Socket en plena conexion: close() lo cierra para abortar un connect() bloqueado.
    private val connectingSocket = AtomicReference<BluetoothSocket?>(null)

    /**
     * Abre el socket RFCOMM y arranca el bucle de lectura.
     *
     * Es idempotente, como espera `ObdClient.connect()` (que llama a `open()` en cada intento):
     * si ya hay una conexion sana solo descarta restos de respuestas; si la anterior murio,
     * la libera y vuelve a conectar.
     *
     * @throws IOException si el adaptador no esta disponible, apagado o la conexion falla (tambien
     *   si [close] aborta la conexion en curso).
     * @throws SecurityException si falta el permiso `BLUETOOTH_CONNECT`.
     */
    override suspend fun open() {
        openMutex.withLock {
            val existing = connection.get()
            if (existing != null) {
                if (!existing.inbox.isFailed) {
                    existing.inbox.discardStale()
                    return
                }
                connection.compareAndSet(existing, null)
                withContext(NonCancellable + Dispatchers.IO) { existing.shutdown() }
            }
            connectNew()
        }
    }

    private suspend fun connectNew() {
        val address = deviceAddress.uppercase()
        require(BluetoothAdapter.checkBluetoothAddress(address)) { "Direccion Bluetooth no valida" }
        if (!appContext.hasBluetoothConnectPermission()) throw SecurityException(PERMISSION_MESSAGE)
        val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter
            ?: throw IOException("Este dispositivo no tiene Bluetooth")
        if (!adapter.isEnabled) throw IOException("Bluetooth desactivado")
        val device = adapter.getRemoteDevice(address)

        debug("conectando SPP a $address")
        val socket = createSocket(device)
        connectingSocket.set(socket)
        try {
            connectCancellable(adapter, socket)
            val newConnection = Connection(socket)
            check(connection.compareAndSet(null, newConnection)) { "Estado inesperado: conexion SPP ya existente" }
            newConnection.startReading()
        } catch (t: Throwable) {
            closeQuietly(socket)
            throw t
        } finally {
            connectingSocket.compareAndSet(socket, null)
        }
    }

    /**
     * Envia [command] mas `\r`. Antes descarta cualquier resto de respuesta anterior para que
     * un `>` tardio no se confunda con la respuesta de este comando.
     */
    override suspend fun send(command: String) {
        val active = requireConnection()
        val bytes = (command + "\r").toByteArray(Charsets.US_ASCII)
        sendMutex.withLock {
            active.inbox.discardStale()
            withContext(Dispatchers.IO) {
                try {
                    active.output.write(bytes)
                    active.output.flush()
                } catch (e: IOException) {
                    active.inbox.fail(e)
                    throw e
                }
            }
        }
    }

    /**
     * Espera hasta el prompt `>` y devuelve el texto previo.
     *
     * @throws com.myhealthappcar.obd.ObdTimeoutException si no llega en [timeoutMs].
     * @throws IOException si la conexion se pierde o el transporte se cierra durante la espera.
     */
    override suspend fun readResponse(timeoutMs: Long): String =
        requireConnection().inbox.await(timeoutMs)

    /**
     * Cierra socket y flujos. Idempotente y sin excepciones; libera tambien una lectura pendiente
     * y aborta un [open] que este conectando.
     */
    override suspend fun close() {
        withContext(NonCancellable + Dispatchers.IO) {
            connectingSocket.getAndSet(null)?.let { closeQuietly(it) }
            connection.getAndSet(null)?.shutdown()
        }
    }

    private fun requireConnection(): Connection =
        connection.get() ?: throw IOException("Transporte SPP no abierto o ya cerrado")

    private fun createSocket(device: BluetoothDevice): BluetoothSocket {
        try {
            return device.createRfcommSocketToServiceRecord(SPP_UUID)
        } catch (e: SecurityException) {
            throw permissionLost(e)
        }
    }

    /**
     * `BluetoothSocket.connect()` bloquea y no responde a la cancelacion de corrutinas: se
     * ejecuta en un hijo y, si el padre se cancela, se cierra el socket, lo que hace que
     * `connect()` falle y el hilo quede libre.
     */
    private suspend fun connectCancellable(adapter: BluetoothAdapter, socket: BluetoothSocket) {
        coroutineScope {
            val connecting = async(Dispatchers.IO) {
                cancelDiscoveryIfPossible(adapter)
                try {
                    socket.connect()
                } catch (e: SecurityException) {
                    throw permissionLost(e)
                }
            }
            try {
                connecting.await()
            } catch (e: CancellationException) {
                closeQuietly(socket)
                throw e
            }
        }
    }

    /** Un descubrimiento en curso ralentiza o rompe `connect()`: se cancela antes de conectar. */
    private fun cancelDiscoveryIfPossible(adapter: BluetoothAdapter) {
        try {
            adapter.cancelDiscovery()
        } catch (e: SecurityException) {
            // Sin BLUETOOTH_SCAN esta app no puede haber iniciado un descubrimiento: se sigue.
            debug("cancelDiscovery omitido sin permiso: ${e.message}")
        }
    }

    /** Socket conectado, sus flujos y el bucle de lectura. */
    private class Connection(private val socket: BluetoothSocket) {
        val inbox = ResponseInbox()
        val output: OutputStream = socket.outputStream
        private val input: InputStream = socket.inputStream

        // Una excepcion inesperada en el bucle de lectura no debe tumbar la app: se convierte
        // en un fallo de la bandeja y las lecturas pendientes se enteran.
        private val readerScope = CoroutineScope(
            SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error ->
                inbox.fail(IOException("Error inesperado en la lectura SPP: ${error.message}", error))
            },
        )

        fun startReading() {
            readerScope.launch {
                val buffer = ByteArray(READ_BUFFER_BYTES)
                try {
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        inbox.feed(buffer, read)
                    }
                    inbox.fail(IOException("El adaptador cerro la conexion SPP"))
                } catch (e: IOException) {
                    inbox.fail(IOException("Conexion SPP perdida: ${e.message}", e))
                }
            }
        }

        /** Cierra todo; el cierre del socket desbloquea el `read()` del bucle de lectura. */
        fun shutdown() {
            inbox.fail(IOException("Transporte SPP cerrado"))
            closeQuietly(output)
            closeQuietly(input)
            closeQuietly(socket)
            readerScope.cancel()
        }
    }
}

private const val TAG = "SppElmTransport"

private const val READ_BUFFER_BYTES = 1024

private const val PERMISSION_MESSAGE =
    "Falta el permiso BLUETOOTH_CONNECT; concedelo antes de usar el adaptador SPP"

/** UUID estandar del Serial Port Profile. */
private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

/**
 * Registro de depuracion. Solo escribe si se activa a mano con
 * `adb shell setprop log.tag.SppElmTransport DEBUG`; por defecto no emite nada.
 * Es el unico sitio donde puede aparecer una direccion de dispositivo.
 */
private fun debug(msg: String) {
    if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, msg)
}

private fun permissionLost(cause: SecurityException): SecurityException =
    SecurityException(PERMISSION_MESSAGE, cause)

private fun closeQuietly(closeable: Closeable) {
    try {
        closeable.close()
    } catch (e: IOException) {
        debug("cierre con error: ${e.message}")
    } catch (e: SecurityException) {
        debug("cierre sin permiso: ${e.message}")
    }
}
