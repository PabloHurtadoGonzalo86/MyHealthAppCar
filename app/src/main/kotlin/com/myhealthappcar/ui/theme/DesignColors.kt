package com.myhealthappcar.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/**
 * Colores del diseno que NO son variables `:root` (literales sueltos del CSS) y por tanto no estan en [AppColors].
 * Se concentran aqui para que ningun otro fichero tenga hexadecimales; candidatos a pasar a Tokens.kt.
 */
internal object DesignColors {
    /** `.btn-primary { color: #080A0C }`: texto/icono sobre el degradado menta. */
    val OnMint = Color(0xFF080A0C)

    /** Final del degradado del boton primario: `linear-gradient(135deg, #2EE6A6 0%, #1DC48B 100%)`. */
    val MintDeep = Color(0xFF1DC48B)

    /** Final del degradado de `.health-card`: `linear-gradient(180deg, #161B22 0%, #12171D 100%)`. */
    val HealthCardEnd = Color(0xFF12171D)

    /** `#262D38`: pista del anillo de salud (`.ring-track`) y de los gauges (`.gauge-track`). */
    val Track = Color(0xFF262D38)

    /** `.tabbar { background-color: #12161C }`: es exactamente Surface al 50 % sobre Bg. */
    val TabBar = AppColors.Surface.copy(alpha = 0.5f).compositeOver(AppColors.Bg)
}
