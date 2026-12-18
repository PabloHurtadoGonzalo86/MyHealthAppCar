package com.myhealthappcar.ui.icons

import androidx.compose.ui.graphics.vector.ImageVector

/** Pestana Resumen: 4 `<rect w=7 h=7 rx=1.5>` en (3,3), (14,3), (3,14), (14,14). Trazo 1.75. */
val AppIcons.TabResumen: ImageVector get() = TabResumenIcon

private val TabResumenIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon(
        "TabResumen",
        1.75f,
        "M4.5 3H8.5A1.5 1.5 0 0 1 10 4.5V8.5A1.5 1.5 0 0 1 8.5 10H4.5A1.5 1.5 0 0 1 3 8.5V4.5A1.5 1.5 0 0 1 4.5 3Z",
        "M15.5 3H19.5A1.5 1.5 0 0 1 21 4.5V8.5A1.5 1.5 0 0 1 19.5 10H15.5A1.5 1.5 0 0 1 14 8.5V4.5A1.5 1.5 0 0 1 15.5 3Z",
        "M4.5 14H8.5A1.5 1.5 0 0 1 10 15.5V19.5A1.5 1.5 0 0 1 8.5 21H4.5A1.5 1.5 0 0 1 3 19.5V15.5A1.5 1.5 0 0 1 4.5 14Z",
        "M15.5 14H19.5A1.5 1.5 0 0 1 21 15.5V19.5A1.5 1.5 0 0 1 19.5 21H15.5A1.5 1.5 0 0 1 14 19.5V15.5A1.5 1.5 0 0 1 15.5 14Z",
    )
}

/** Pestana Escaneo: cuatro esquinas de visor + linea central (x 7..17, y 12). Trazo 1.75. */
val AppIcons.TabEscaneo: ImageVector get() = TabEscaneoIcon

private val TabEscaneoIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon(
        "TabEscaneo",
        1.75f,
        "M3 7V5a2 2 0 0 1 2-2h2",
        "M17 3h2a2 2 0 0 1 2 2v2",
        "M21 17v2a2 2 0 0 1-2 2h-2",
        "M7 21H5a2 2 0 0 1-2-2v-2",
        "M7 12L17 12",
    )
}

/** Pestana En vivo: `<polyline points="22 12 18 12 15 20 9 4 6 12 2 12">`. Trazo 1.75. */
val AppIcons.TabEnVivo: ImageVector get() = TabEnVivoIcon

private val TabEnVivoIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon("TabEnVivo", 1.75f, "M22 12L18 12L15 20L9 4L6 12L2 12")
}

/** Pestana Fallos: triangulo de aviso + barra (x 12, y 9..13) + punto (12 17 -> 12.01 17). Trazo 1.75. */
val AppIcons.TabFallos: ImageVector get() = TabFallosIcon

private val TabFallosIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon(
        "TabFallos",
        1.75f,
        "M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z",
        "M12 9L12 13",
        "M12 17L12.01 17",
    )
}
