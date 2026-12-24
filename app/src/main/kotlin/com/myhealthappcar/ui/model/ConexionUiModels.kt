package com.myhealthappcar.ui.model

import androidx.compose.runtime.Immutable

/*
 * Estado hoisted de la pantalla Conexión (diseño de Juice: design_conexion.html).
 * Solo datos: la pantalla los pinta y emite callbacks; no sabe de Bluetooth ni de OBD.
 */

/** Transporte Bluetooth del adaptador: se pinta como chip «BLE» (azul) o «Clásico» (neutro). */
enum class AdapterTransport { BLE, CLASICO }

/**
 * Fila de la lista de adaptadores encontrados.
 *
 * [shortAddress] llega ya abreviada y formateada (p. ej. «00:1D:A5…98:8B»).
 * [probableObd] muestra el chip verde «Probable OBD». [selected] marca la fila elegida (radio con check).
 */
@Immutable
data class AdapterRow(
    val id: String,
    val name: String,
    val shortAddress: String,
    val transport: AdapterTransport,
    val probableObd: Boolean,
    val selected: Boolean,
)

/**
 * Fila de la tarjeta «Estado de la conexión» (Estado, Protocolo detectado, Versión del adaptador,
 * Último contacto). [value] vale «—» cuando no hay dato.
 *
 * [isStatus] marca la fila «Estado»: su color sigue a [ConexionUiState.status]
 * (menta / ámbar / gris). El resto de filas van en blanco con conexión y en gris sin ella.
 */
@Immutable
data class ConnectionDetail(
    val label: String,
    val value: String,
    val isStatus: Boolean = false,
)

/**
 * Estado completo de la pantalla Conexión.
 *
 * - [topBar]: chip «OBD · BT» y banner «MODO DEMO · DATOS SIMULADOS» (visible solo en modo demo).
 * - [demoMode]: posición del interruptor «Modo demo».
 * - [permissionNeeded]: muestra la tarjeta ámbar de permiso de Bluetooth.
 * - [searching]: búsqueda de adaptadores en curso.
 * - [adapters]: adaptadores encontrados; lista vacía = estado vacío «No se han encontrado adaptadores».
 * - [status]: conexión actual; decide el color del punto/estado y qué botón (Conectar/Desconectar) responde.
 * - [details]: filas de «Estado de la conexión».
 * - [locationBlocked]: los viajes se grabarian sin ubicacion precisa; muestra el boton para arreglarlo.
 * - [serverSetup]: muestra el boton para pegar el enlace del servidor de viajes (solo con el coche real).
 * - [canConnect]: hay un adaptador seleccionado y se puede pulsar «Conectar».
 */
@Immutable
data class ConexionUiState(
    val topBar: TopBarState,
    val demoMode: Boolean,
    val permissionNeeded: Boolean,
    val searching: Boolean,
    val adapters: List<AdapterRow>,
    val status: ConnectionStatus,
    val details: List<ConnectionDetail>,
    val canConnect: Boolean,
    val serverSetup: Boolean = false,
    val locationBlocked: Boolean = false,
)
