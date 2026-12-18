package com.myhealthappcar.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.myhealthappcar.R

/** Tokens copiados 1:1 de las variables CSS `:root` del diseno de Juice (juice/design_v2.html). */
object AppColors {
    val Bg = Color(0xFF0E1116)
    val Surface = Color(0xFF161B22)
    val SurfaceRaised = Color(0xFF1C222B)
    val SurfacePressed = Color(0xFF222934)
    val Border = Color(0xFF242A34)
    val BorderStrong = Color(0xFF2E3643)
    val BorderDashed = Color(0xFF3A4352)

    val InkPrimary = Color(0xFFF5F6FA)
    val InkSecondary = Color(0xFFC6CBD3)
    val InkMuted = Color(0xFF8B939E)
    val InkDim = Color(0xFF6B7480)

    val Mint = Color(0xFF2EE6A6)
    val MintBg = Color(0xFF132C26)
    val MintBorder = Color(0xFF1E4D40)
    val Amber = Color(0xFFFFB020)
    val AmberBg = Color(0xFF2E2414)
    val AmberBorder = Color(0xFF543F1A)
    val Red = Color(0xFFFF5A5F)
    val RedBg = Color(0xFF2E181B)
    val RedBorder = Color(0xFF59252B)
    val Blue = Color(0xFF38BDF8)
    val BlueBg = Color(0xFF122634)
    val BlueBorder = Color(0xFF1E445E)
}

object AppRadius {
    val Sm = 10.dp
    val Md = 16.dp
    val Lg = 20.dp
    val Pill = 999.dp
}

/**
 * Familias tipograficas del diseno: Inter (sans) y JetBrains Mono (numeros/codigos).
 * Fuentes variables de res/font (SIL OFL 1.1, ver THIRD_PARTY_NOTICES.md) con los pesos 400/500/600/700
 * que usa el CSS (`wght@400;500;600;700`). Inter lleva ademas `opsz` fijo en 14 (valor por defecto del eje),
 * que es lo que sirve Google Fonts al pedir solo `wght`.
 */
object AppFonts {
    private val Weights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)

    val Sans: FontFamily = FontFamily(
        Weights.map { weight ->
            Font(
                resId = R.font.inter_variable,
                weight = weight,
                variationSettings = FontVariation.Settings(
                    FontVariation.weight(weight.weight),
                    FontVariation.Setting("opsz", 14f),
                ),
            )
        },
    )

    val Mono: FontFamily = FontFamily(
        Weights.map { weight ->
            Font(
                resId = R.font.jetbrains_mono_variable,
                weight = weight,
                variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
            )
        },
    )
}
