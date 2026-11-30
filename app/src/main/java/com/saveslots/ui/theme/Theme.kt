package com.saveslots.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = AccentCyan,
    onPrimary = DeepNavy,
    secondary = AccentGold,
    onSecondary = DeepNavy,
    background = DeepNavy,
    onBackground = TextPrimary,
    surface = CardSurface,
    onSurface = TextPrimary,
    error = DangerRed,
    onError = TextPrimary,
    outline = CardBorder
)

@Composable
fun SaveSlotsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        typography = Typography,
        content = content
    )
}
