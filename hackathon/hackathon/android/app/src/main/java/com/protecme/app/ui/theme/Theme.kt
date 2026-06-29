package com.protecme.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ProtecMeColorScheme = darkColorScheme(
    primary = ColorPrimary,
    onPrimary = TextPrimary,
    secondary = ColorBlue,
    onSecondary = TextPrimary,
    tertiary = ColorGreen,
    background = BgDark,
    onBackground = TextPrimary,
    surface = BgCard,
    onSurface = TextPrimary,
    error = ColorRed,
    onError = TextPrimary
)

@Composable
fun ProtecMeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ProtecMeColorScheme,
        typography = ProtecMeTypography,
        content = content
    )
}
