package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class DealSemanticColors(
    val activeBadge: Color,
    val activeBadgeContainer: Color,
    val expiredBadge: Color,
    val expiredBadgeContainer: Color,
    val expiringSoon: Color,
    val expiringSoonContainer: Color,
    val discountTag: Color,
    val onDiscountTag: Color,
)

val LocalDealSemanticColors = staticCompositionLocalOf {
    DealSemanticColors(
        activeBadge = ActiveGreen,
        activeBadgeContainer = ActiveGreenContainer,
        expiredBadge = ExpiredSlate,
        expiredBadgeContainer = ExpiredSlateContainer,
        expiringSoon = SavingsAmber,
        expiringSoonContainer = SavingsAmberContainer,
        discountTag = WarehouseCrimson,
        onDiscountTag = Color.White,
    )
}

private val LightDealColorScheme = lightColorScheme(
    primary = WarehouseCrimson,
    onPrimary = Color.White,
    primaryContainer = WarehouseCrimsonContainer,
    onPrimaryContainer = Color(0xFF410008),
    secondary = WholesaleNavy,
    onSecondary = Color.White,
    secondaryContainer = WholesaleNavyContainer,
    onSecondaryContainer = Color(0xFF001B3E),
    tertiary = SavingsAmber,
    onTertiary = Color.White,
    tertiaryContainer = SavingsAmberContainer,
    onTertiaryContainer = Color(0xFF391900),
    background = PaperBackground,
    onBackground = InkPrimary,
    surface = PaperSurface,
    onSurface = InkPrimary,
    surfaceVariant = PaperSurfaceVariant,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = PaperSurface,
    surfaceContainerLow = Color(0xFFFDFBF8),
    surfaceContainer = Color(0xFFF6F2EC),
    surfaceContainerHigh = Color(0xFFEFEAE2),
    outline = PaperOutline,
    outlineVariant = PaperOutlineVariant,
    error = Color(0xFFBA1A1A),
    onError = Color.White,
)

private val DarkDealColorScheme = darkColorScheme(
    primary = WarehouseCrimsonDark,
    onPrimary = Color(0xFF680012),
    primaryContainer = WarehouseCrimsonContainerDark,
    onPrimaryContainer = WarehouseCrimsonContainer,
    secondary = WholesaleNavyDark,
    onSecondary = Color(0xFF002F65),
    secondaryContainer = WholesaleNavyContainerDark,
    onSecondaryContainer = WholesaleNavyContainer,
    tertiary = SavingsAmberDark,
    onTertiary = Color(0xFF4E2600),
    tertiaryContainer = SavingsAmberContainerDark,
    onTertiaryContainer = SavingsAmberContainer,
    background = SlateBackground,
    onBackground = SlateTextPrimary,
    surface = SlateSurface,
    onSurface = SlateTextPrimary,
    surfaceVariant = SlateSurfaceVariant,
    onSurfaceVariant = SlateTextSecondary,
    surfaceContainerLowest = Color(0xFF0E1014),
    surfaceContainerLow = Color(0xFF171A20),
    surfaceContainer = Color(0xFF1E222A),
    surfaceContainerHigh = Color(0xFF282D37),
    outline = SlateOutline,
    outlineVariant = SlateOutlineVariant,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

@Composable
fun DealScoutTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkDealColorScheme else LightDealColorScheme
    val semanticColors = if (darkTheme) {
        DealSemanticColors(
            activeBadge = ActiveGreenDark,
            activeBadgeContainer = ActiveGreenContainerDark,
            expiredBadge = ExpiredSlateDark,
            expiredBadgeContainer = ExpiredSlateContainerDark,
            expiringSoon = SavingsAmberDark,
            expiringSoonContainer = SavingsAmberContainerDark,
            discountTag = WarehouseCrimson,
            onDiscountTag = Color.White,
        )
    } else {
        DealSemanticColors(
            activeBadge = ActiveGreen,
            activeBadgeContainer = ActiveGreenContainer,
            expiredBadge = ExpiredSlate,
            expiredBadgeContainer = ExpiredSlateContainer,
            expiringSoon = SavingsAmber,
            expiringSoonContainer = SavingsAmberContainer,
            discountTag = WarehouseCrimson,
            onDiscountTag = Color.White,
        )
    }

    CompositionLocalProvider(LocalDealSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            content = content,
        )
    }
}
