package com.myhealthappcar.ui.icons

import androidx.compose.ui.graphics.vector.ImageVector

/** Marca de la barra superior: `<rect x=4 y=6 w=16 h=12 rx=3>` + 3 lineas verticales (x = 8, 12, 16). Trazo 1.75. */
val AppIcons.Brand: ImageVector get() = BrandIcon

private val BrandIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon(
        "Brand",
        1.75f,
        "M7 6H17A3 3 0 0 1 20 9V15A3 3 0 0 1 17 18H7A3 3 0 0 1 4 15V9A3 3 0 0 1 7 6Z",
        "M8 10L8 14",
        "M12 10L12 14",
        "M16 10L16 14",
    )
}

/** Engranaje de Ajustes: `<circle cx=12 cy=12 r=3>` + path del engranaje. Trazo 1.75. */
val AppIcons.Settings: ImageVector get() = SettingsIcon

private val SettingsIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon(
        "Settings",
        1.75f,
        "M15 12A3 3 0 1 1 9 12A3 3 0 1 1 15 12Z",
        "M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9c.26.6.85 1 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z",
    )
}
