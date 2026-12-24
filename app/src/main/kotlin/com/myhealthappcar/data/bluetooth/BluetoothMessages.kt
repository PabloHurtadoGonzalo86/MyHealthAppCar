package com.myhealthappcar.data.bluetooth

/**
 * Textos de los errores de Bluetooth que llegan al usuario. El detalle tecnico (mensaje del sistema, estado GATT) va
 * siempre en la causa de la excepcion, nunca en el texto.
 */
internal object BluetoothMessages {
    const val CONNECT_FAILED =
        "No se pudo conectar con el adaptador. Comprueba que está enchufado, con el contacto puesto y que ninguna " +
            "otra app lo está usando."
    const val LINK_LOST = "Se ha perdido la conexión con el adaptador."
    const val CLOSED = "Se ha cerrado la conexión con el adaptador."
    const val NO_RESPONSE = "El adaptador no responde. Comprueba que está enchufado y con el contacto puesto."
    const val INVALID_ADDRESS = "La dirección del adaptador no es válida. Vuelve a buscarlo y a elegirlo."
    const val NO_BLUETOOTH = "Este dispositivo no tiene Bluetooth."
    const val BLUETOOTH_OFF = "El Bluetooth está desactivado. Actívalo y vuelve a intentarlo."
    const val PERMISSION = "Falta el permiso de Bluetooth. Concédelo desde Conexión."
    const val INCOMPATIBLE = "Este adaptador no es compatible: no ofrece un canal serie por Bluetooth LE."
    const val SCAN_FAILED = "No se pudo buscar adaptadores. Comprueba que el Bluetooth está activado."
    const val SCAN_UNAVAILABLE = "El Bluetooth está desactivado o el móvil no admite Bluetooth LE."
}
