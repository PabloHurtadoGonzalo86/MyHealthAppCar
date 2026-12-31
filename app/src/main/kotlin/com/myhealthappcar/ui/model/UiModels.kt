package com.myhealthappcar.ui.model

import com.myhealthappcar.diag.CodesGap

/*
 * Contrato entre la logica (ViewModel) y las pantallas Compose.
 * Las pantallas SOLO leen estos estados y emiten callbacks; no conocen OBD ni Bluetooth.
 * Los textos ya llegan formateados en espanol de Espana (p. ej. "64.820 km", "14,1").
 */

enum class AppTab { RESUMEN, ESCANEO, EN_VIVO, FALLOS }

/** Color semantico: OK=menta, ATENCION=ambar, FALLO=rojo, SIN_DATOS=gris. */
enum class HealthLevel { OK, ATENCION, FALLO, SIN_DATOS }

enum class ConnectionStatus { CONECTADO, CONECTANDO, DESCONECTADO }

/** Chip superior (p. ej. "OBD · BT") con punto verde / ambar / gris. */
data class ConnectionChip(val label: String, val status: ConnectionStatus)

/** Franja bajo la barra superior. [visible] solo en modo demo. */
data class DemoBanner(val visible: Boolean, val text: String, val vehicleLabel: String)

data class TopBarState(val connection: ConnectionChip, val banner: DemoBanner)

// ---------- Resumen ----------

enum class SystemId { BATERIA_HIBRIDA, MOTOR, TRANSMISION, FRENOS_ABS, AIRBAGS_SRS, EMISIONES }

/** [value] ya formateado: "84 %", "88 °C", "1 aviso", "0 fallos" o "—". */
data class SystemCard(val id: SystemId, val title: String, val level: HealthLevel, val value: String)

/** [vin] y [odometer] son null cuando el coche no los da: la pantalla muestra "—". */
data class VehicleData(val vin: String?, val odometer: String?)

data class ResumenUiState(
    val score: Int?,
    val scoreLabel: String,
    val scoreLevel: HealthLevel,
    val lastScanText: String,
    val systems: List<SystemCard>,
    val vehicle: VehicleData,
    val scanning: Boolean,
)

// ---------- Escaneo ----------

enum class EcuStatus { RESPONDIO, SIN_RESPUESTA, NO_VERIFICADO }

/** [address] ya formateado: "CAN 0x7E0". [faultCount] y [codesGap] solo con sentido si status == RESPONDIO. */
data class EcuRow(
    val name: String,
    val address: String,
    val status: EcuStatus,
    val faultCount: Int?,
    /** Por que no da sus codigos una centralita que contesta a UDS; null si los da o si no contesta a UDS. */
    val codesGap: CodesGap? = null,
    /** Referencia de pieza que da la propia centralita; null si no la da. */
    val reference: String? = null,
)

/** [notice]: aviso que el usuario debe ver; [footnote]: aclaracion sobre lo que se lista. */
data class EscaneoUiState(
    val title: String,
    val progressPercent: Int,
    val running: Boolean,
    val rows: List<EcuRow>,
    val notice: String? = null,
    val footnote: String? = null,
)

// ---------- En vivo ----------

/** [history]: muestras normalizadas 0..1 para la sparkline (puede estar vacia). */
data class LiveReading(val label: String, val value: String, val unit: String, val history: List<Float>)

/** [rpm]/[speedKmh] null = sin dato (el reloj se muestra en reposo con "—"). [notice] explica por que no hay datos. */
data class EnVivoUiState(
    val rpm: Int?,
    val speedKmh: Int?,
    val readings: List<LiveReading>,
    val notice: String? = null,
)

// ---------- Fallos ----------

enum class DtcListKind { ALMACENADOS, PENDIENTES, PERMANENTES }

/**
 * [categoryLabel]: Motor / Chasis / Carrocería / Red.
 * [description]: null cuando no hay descripcion verificada (la pantalla no inventa texto).
 * [critical]: pinta el codigo en rojo (`.dtc-code.critical`); si no, en ambar.
 */
data class DtcRow(
    val code: String,
    val categoryLabel: String,
    val isGeneric: Boolean,
    val description: String?,
    val critical: Boolean = false,
)

/** Por que no hay filas: el coche dijo que no hay codigos, no contesto a la lectura o todavia no se ha leido nada. */
enum class DtcEmptyReason { SIN_CODIGOS, SIN_RESPUESTA, SIN_LEER }

data class FallosUiState(
    val selected: DtcListKind,
    val rows: List<DtcRow>,
    val loading: Boolean,
    val emptyReason: DtcEmptyReason = DtcEmptyReason.SIN_LEER,
    val notice: String? = null,
)
