package com.myhealthappcar.ui.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/** Esquema oscuro (el diseno solo existe en oscuro) construido con los tokens `:root` del CSS. */
private val AppColorScheme = darkColorScheme(
    primary = AppColors.Mint,
    onPrimary = DesignColors.OnMint,
    primaryContainer = AppColors.MintBg,
    onPrimaryContainer = AppColors.Mint,
    inversePrimary = AppColors.Mint,
    secondary = AppColors.Blue,
    onSecondary = DesignColors.OnMint,
    secondaryContainer = AppColors.BlueBg,
    onSecondaryContainer = AppColors.Blue,
    tertiary = AppColors.Amber,
    onTertiary = DesignColors.OnMint,
    tertiaryContainer = AppColors.AmberBg,
    onTertiaryContainer = AppColors.Amber,
    background = AppColors.Bg,
    onBackground = AppColors.InkPrimary,
    surface = AppColors.Bg,
    onSurface = AppColors.InkPrimary,
    surfaceVariant = AppColors.SurfaceRaised,
    onSurfaceVariant = AppColors.InkSecondary,
    surfaceTint = AppColors.Mint,
    inverseSurface = AppColors.InkPrimary,
    inverseOnSurface = AppColors.Bg,
    error = AppColors.Red,
    onError = DesignColors.OnMint,
    errorContainer = AppColors.RedBg,
    onErrorContainer = AppColors.Red,
    outline = AppColors.BorderStrong,
    outlineVariant = AppColors.Border,
    scrim = Color.Black,
    surfaceBright = AppColors.SurfaceRaised,
    surfaceDim = AppColors.Bg,
    surfaceContainerLowest = AppColors.Bg,
    surfaceContainerLow = AppColors.Surface,
    surfaceContainer = AppColors.Surface,
    surfaceContainerHigh = AppColors.SurfaceRaised,
    surfaceContainerHighest = AppColors.SurfacePressed,
)

/** Todos los estilos Material usan Inter; los tamanos Material por defecto no se usan en el diseno. */
private val AppTypography: Typography = Typography().let { base ->
    Typography(
        displayLarge = base.displayLarge.copy(fontFamily = AppFonts.Sans),
        displayMedium = base.displayMedium.copy(fontFamily = AppFonts.Sans),
        displaySmall = base.displaySmall.copy(fontFamily = AppFonts.Sans),
        headlineLarge = base.headlineLarge.copy(fontFamily = AppFonts.Sans),
        headlineMedium = base.headlineMedium.copy(fontFamily = AppFonts.Sans),
        headlineSmall = base.headlineSmall.copy(fontFamily = AppFonts.Sans),
        titleLarge = base.titleLarge.copy(fontFamily = AppFonts.Sans),
        titleMedium = base.titleMedium.copy(fontFamily = AppFonts.Sans),
        titleSmall = base.titleSmall.copy(fontFamily = AppFonts.Sans),
        bodyLarge = base.bodyLarge.copy(fontFamily = AppFonts.Sans),
        bodyMedium = base.bodyMedium.copy(fontFamily = AppFonts.Sans),
        bodySmall = base.bodySmall.copy(fontFamily = AppFonts.Sans),
        labelLarge = base.labelLarge.copy(fontFamily = AppFonts.Sans),
        labelMedium = base.labelMedium.copy(fontFamily = AppFonts.Sans),
        labelSmall = base.labelSmall.copy(fontFamily = AppFonts.Sans),
    )
}

/** `html, body { font-family: Inter; font-size: 14px; line-height: 1.45; color: var(--ink-primary) }`. */
private val DesignBodyTextStyle = TextStyle(
    color = AppColors.InkPrimary,
    fontSize = 14.sp,
    lineHeight = (14 * 1.45f).sp,
    fontFamily = AppFonts.Sans,
    letterSpacing = 0.sp,
)

/**
 * El diseno no tiene ripple: solo cambios de color/opacidad en `:active` (y `-webkit-tap-highlight-color:
 * transparent`). Esta indicacion no dibuja nada; los estados pulsados los pintan los propios componentes.
 */
private object NoIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = object : Modifier.Node() {}

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = -1
}

@Composable
fun MyHealthTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AppColorScheme, typography = AppTypography) {
        CompositionLocalProvider(
            LocalIndication provides NoIndication,
            LocalContentColor provides AppColors.InkPrimary,
        ) {
            ProvideTextStyle(value = DesignBodyTextStyle, content = content)
        }
    }
}
