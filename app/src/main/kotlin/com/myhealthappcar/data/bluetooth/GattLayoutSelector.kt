package com.myhealthappcar.data.bluetooth

import android.bluetooth.BluetoothGattCharacteristic
import java.util.UUID

/** Origen de la eleccion de caracteristicas, util para registrar y para saber cuan fiable es. */
internal enum class GattLayoutKind {
    /** Disposicion documentada del OBDLink CX: servicio 0xFFF0, notificacion 0xFFF1, escritura 0xFFF2. */
    OBDLINK_CX_DOCUMENTED,

    /** SIN VERIFICAR: servicio 0xFFE0 con una sola caracteristica 0xFFE1 (notify + write), tipica de clones BLE. */
    FFE0_UNVERIFIED,

    /** Busqueda generica: primer servicio con una caracteristica notify/indicate y otra de escritura. */
    GENERIC_FALLBACK,
}

/** Vista minima (sin clases de Android) de una caracteristica GATT: UUID y mascara de propiedades. */
internal data class GattCharacteristicInfo(val uuid: UUID, val properties: Int) {
    val canNotify: Boolean
        get() = properties and NOTIFY_OR_INDICATE != 0
    val canWrite: Boolean
        get() = properties and WRITE_ANY != 0
    val canWriteWithResponse: Boolean
        get() = properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
}

/** Vista minima de un servicio GATT descubierto. El orden de la lista es el de `gatt.services`. */
internal data class GattServiceInfo(val uuid: UUID, val characteristics: List<GattCharacteristicInfo>)

/**
 * Resultado de [selectGattLayout].
 *
 * @property serviceIndex posicion del servicio elegido en la lista de servicios descubiertos.
 * @property writeWithResponse `true` si se debe escribir con `WRITE_TYPE_DEFAULT`; `false` solo
 *   cuando la caracteristica carece de `WRITE` y unicamente admite `WRITE_NO_RESPONSE`.
 */
internal data class GattLayout(
    val serviceIndex: Int,
    val notifyUuid: UUID,
    val writeUuid: UUID,
    val writeWithResponse: Boolean,
    val kind: GattLayoutKind,
)

private const val NOTIFY_OR_INDICATE =
    BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE
private const val WRITE_ANY =
    BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE

/** Expande un UUID corto de 16 bits a la base Bluetooth `0000xxxx-0000-1000-8000-00805F9B34FB`. */
internal fun bluetoothUuid(short16: Int): UUID {
    require(short16 in 0..0xFFFF) { "UUID corto fuera de rango: $short16" }
    return UUID.fromString("0000${short16.toString(16).padStart(4, '0')}-0000-1000-8000-00805f9b34fb")
}

internal val OBDLINK_SERVICE_UUID: UUID = bluetoothUuid(0xFFF0)
internal val OBDLINK_NOTIFY_UUID: UUID = bluetoothUuid(0xFFF1)
internal val OBDLINK_WRITE_UUID: UUID = bluetoothUuid(0xFFF2)
internal val FFE0_SERVICE_UUID: UUID = bluetoothUuid(0xFFE0)
internal val FFE1_CHARACTERISTIC_UUID: UUID = bluetoothUuid(0xFFE1)

/**
 * Servicios que la busqueda generica ignora: no son un canal serie y algunos (DFU) exponen
 * notify + write, con lo que podrian elegirse por error y acabar enviando comandos ELM a un
 * actualizador de firmware.
 */
private val GENERIC_SKIPPED_SERVICES: Set<UUID> = setOf(
    bluetoothUuid(0x1800), // Generic Access
    bluetoothUuid(0x1801), // Generic Attribute
    bluetoothUuid(0xFE59), // Nordic Secure DFU
    UUID.fromString("00001530-1212-efde-1523-785feabcd123"), // Nordic DFU heredado
)

/**
 * Elige el par (caracteristica de notificacion, caracteristica de escritura) por el que hablar
 * con el adaptador ELM327 BLE. Orden de preferencia:
 *
 * 1. Disposicion documentada del OBDLink CX: servicio 0xFFF0, notify 0xFFF1, escritura 0xFFF2.
 * 2. Servicio 0xFFE0 con una sola caracteristica 0xFFE1 que notifica y escribe.
 *    SIN VERIFICAR: es una suposicion basada en clones baratos habituales, no en documentacion.
 * 3. Generico: el primer servicio (salvo los de [GENERIC_SKIPPED_SERVICES]) que expone una
 *    caracteristica con NOTIFY o INDICATE y una caracteristica (la misma u otra) con WRITE o
 *    WRITE_NO_RESPONSE. Para escribir se prefiere una caracteristica distinta de la de
 *    notificacion cuando existe, y siempre la primera que cumpla.
 *
 * Devuelve `null` si ninguna disposicion encaja.
 */
internal fun selectGattLayout(services: List<GattServiceInfo>): GattLayout? =
    selectObdLinkCx(services) ?: selectFfe0(services) ?: selectGeneric(services)

private fun selectObdLinkCx(services: List<GattServiceInfo>): GattLayout? {
    for ((index, service) in services.withIndex()) {
        if (service.uuid != OBDLINK_SERVICE_UUID) continue
        val notify = service.characteristics.firstOrNull { it.uuid == OBDLINK_NOTIFY_UUID && it.canNotify }
        val write = service.characteristics.firstOrNull { it.uuid == OBDLINK_WRITE_UUID && it.canWrite }
        if (notify != null && write != null) {
            return GattLayout(
                serviceIndex = index,
                notifyUuid = notify.uuid,
                writeUuid = write.uuid,
                writeWithResponse = write.canWriteWithResponse,
                kind = GattLayoutKind.OBDLINK_CX_DOCUMENTED,
            )
        }
    }
    return null
}

private fun selectFfe0(services: List<GattServiceInfo>): GattLayout? {
    for ((index, service) in services.withIndex()) {
        if (service.uuid != FFE0_SERVICE_UUID) continue
        val serial = service.characteristics.firstOrNull {
            it.uuid == FFE1_CHARACTERISTIC_UUID && it.canNotify && it.canWrite
        }
        if (serial != null) {
            return GattLayout(
                serviceIndex = index,
                notifyUuid = serial.uuid,
                writeUuid = serial.uuid,
                writeWithResponse = serial.canWriteWithResponse,
                kind = GattLayoutKind.FFE0_UNVERIFIED,
            )
        }
    }
    return null
}

private fun selectGeneric(services: List<GattServiceInfo>): GattLayout? {
    for ((index, service) in services.withIndex()) {
        if (service.uuid in GENERIC_SKIPPED_SERVICES) continue
        val notify = service.characteristics.firstOrNull { it.canNotify } ?: continue
        val write = service.characteristics.firstOrNull { it.canWrite && it !== notify }
            ?: notify.takeIf { it.canWrite }
            ?: continue
        return GattLayout(
            serviceIndex = index,
            notifyUuid = notify.uuid,
            writeUuid = write.uuid,
            writeWithResponse = write.canWriteWithResponse,
            kind = GattLayoutKind.GENERIC_FALLBACK,
        )
    }
    return null
}
