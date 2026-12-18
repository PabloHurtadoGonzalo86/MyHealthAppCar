package com.myhealthappcar.ui.icons

import androidx.compose.ui.graphics.vector.ImageVector
import com.myhealthappcar.ui.model.SystemId

/** Bateria con rayo: `<rect x=2 y=7 w=18 h=10 rx=2>`, borne (22, 11..13) y polyline `11 9 9 12 13 12 11 15`. */
val AppIcons.SystemBattery: ImageVector get() = SystemBatteryIcon

private val SystemBatteryIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon(
        "SystemBattery",
        1.75f,
        "M4 7H18A2 2 0 0 1 20 9V15A2 2 0 0 1 18 17H4A2 2 0 0 1 2 15V9A2 2 0 0 1 4 7Z",
        "M22 11L22 13",
        "M11 9L9 12L13 12L11 15",
    )
}

/** Motor: `<rect x=5 y=8 w=14 h=10 rx=2>` + tapa (9..15, 5), tubo (12, 5..8) y ejes (2..5, 12) y (19..22, 12). */
val AppIcons.SystemEngine: ImageVector get() = SystemEngineIcon

private val SystemEngineIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon(
        "SystemEngine",
        1.75f,
        "M7 8H17A2 2 0 0 1 19 10V16A2 2 0 0 1 17 18H7A2 2 0 0 1 5 16V10A2 2 0 0 1 7 8Z",
        "M9 5L15 5",
        "M12 5L12 8",
        "M2 12L5 12",
        "M19 12L22 12",
    )
}

/** Transmision: circulo r=7, circulo r=2.5 y aguja (12, 5..9.5). */
val AppIcons.SystemTransmission: ImageVector get() = SystemTransmissionIcon

private val SystemTransmissionIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon(
        "SystemTransmission",
        1.75f,
        "M19 12A7 7 0 1 1 5 12A7 7 0 1 1 19 12Z",
        "M14.5 12A2.5 2.5 0 1 1 9.5 12A2.5 2.5 0 1 1 14.5 12Z",
        "M12 5L12 9.5",
    )
}

/** Frenos y ABS: dos circulos concentricos r=8 y r=3. */
val AppIcons.SystemBrakes: ImageVector get() = SystemBrakesIcon

private val SystemBrakesIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon(
        "SystemBrakes",
        1.75f,
        "M20 12A8 8 0 1 1 4 12A8 8 0 1 1 20 12Z",
        "M15 12A3 3 0 1 1 9 12A3 3 0 1 1 15 12Z",
    )
}

/** Airbags SRS: escudo. */
val AppIcons.SystemShield: ImageVector get() = SystemShieldIcon

private val SystemShieldIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon("SystemShield", 1.75f, "M12 3l7 4v5c0 5-3.5 8-7 9-3.5-1-7-4-7-9V7l7-4z")
}

/** Emisiones: dos ondas. */
val AppIcons.SystemWaves: ImageVector get() = SystemWavesIcon

private val SystemWavesIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon(
        "SystemWaves",
        1.75f,
        "M4 15c2-2 4-2 6 0s4 2 6 0 4-2 4-2",
        "M4 10c2-2 4-2 6 0s4 2 6 0",
    )
}

/** Icono de cada tarjeta del Resumen, como en el HTML (un icono por sistema). */
fun AppIcons.forSystem(id: SystemId): ImageVector = when (id) {
    SystemId.BATERIA_HIBRIDA -> SystemBattery
    SystemId.MOTOR -> SystemEngine
    SystemId.TRANSMISION -> SystemTransmission
    SystemId.FRENOS_ABS -> SystemBrakes
    SystemId.AIRBAGS_SRS -> SystemShield
    SystemId.EMISIONES -> SystemWaves
}
