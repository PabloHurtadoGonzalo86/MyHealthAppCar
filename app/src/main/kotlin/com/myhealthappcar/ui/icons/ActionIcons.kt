package com.myhealthappcar.ui.icons

import androidx.compose.ui.graphics.vector.ImageVector

/** Reintentar / reescanear: `<polyline points="23 4 23 10 17 10">` + arco `M20.49 15a9 9 0 1 1-2.12-9.36L23 10`. Trazo 2. */
val AppIcons.Refresh: ImageVector get() = RefreshIcon

private val RefreshIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon("Refresh", 2f, "M23 4L23 10L17 10", "M20.49 15a9 9 0 1 1-2.12-9.36L23 10")
}

/** Marca de verificacion: `<polyline points="20 6 9 17 4 12">`. Trazo 2. */
val AppIcons.Check: ImageVector get() = CheckIcon

private val CheckIcon: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
    strokeIcon("Check", 2f, "M20 6L9 17L4 12")
}
