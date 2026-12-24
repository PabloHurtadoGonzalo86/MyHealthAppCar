package com.myhealthappcar.data.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Permisos de ejecucion que la app debe tener concedidos para escanear y conectar por Bluetooth.
 *
 * - API 31+ (Android 12+): `BLUETOOTH_SCAN` y `BLUETOOTH_CONNECT`. El manifiesto declara el
 *   primero con `neverForLocation`, asi que no hace falta ubicacion.
 * - API 26-30: solo `ACCESS_FINE_LOCATION` (necesario para el escaneo BLE). Los permisos
 *   `BLUETOOTH` y `BLUETOOTH_ADMIN` de esas versiones se conceden en la instalacion.
 *
 * @param sdkInt nivel de API contra el que se calcula; se puede inyectar para pruebas.
 */
// Las constantes BLUETOOTH_SCAN/CONNECT son cadenas que el compilador inlinea y solo se leen
// cuando sdkInt >= S; lint no relaciona el parametro con SDK_INT y marcaria InlinedApi.
@SuppressLint("InlinedApi")
fun requiredBluetoothPermissions(sdkInt: Int = Build.VERSION.SDK_INT): List<String> =
    if (sdkInt >= Build.VERSION_CODES.S) {
        listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        listOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

/**
 * Permisos que completan el registro del viaje (ubicacion y aviso de que se esta grabando) y faltan por conceder. Son
 * opcionales: sin ellos se conecta y se graba igual, solo que sin ubicacion o sin aviso visible.
 */
fun Context.missingTripPermissions(): List<String> = buildList {
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

/** `true` si todos los permisos de [requiredBluetoothPermissions] estan concedidos. */
fun Context.hasBluetoothPermissions(): Boolean =
    requiredBluetoothPermissions().all { permission ->
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

/**
 * `true` si se puede conectar a un dispositivo y consultar los emparejados: en API 31+ exige
 * `BLUETOOTH_CONNECT`; antes basta el permiso `BLUETOOTH`, concedido en la instalacion.
 * Es mas laxo que [hasBluetoothPermissions] (no pide `BLUETOOTH_SCAN` ni ubicacion).
 */
internal fun Context.hasBluetoothConnectPermission(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
