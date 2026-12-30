package com.lanscan.bridge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Shared palette with the desktop dashboard (E:\Visual\QR\pc) so both ends look like one product.
val Bg = Color(0xFF0B1220)
val CardBg = Color(0xFF111C2E)
val CardHigh = Color(0xFF17253B)
val BorderColor = Color(0xFF22324A)
val AccentColor = Color(0xFF2DD4BF)
val AccentInk = Color(0xFF042F2E)
val AccentContainer = Color(0xFF0F3D3A)
val TextPrimary = Color(0xFFE6EDF7)
val TextSecondary = Color(0xFF93A4BC)
val OkColor = Color(0xFF34D399)
val WarnColor = Color(0xFFFBBF24)
val DangerColor = Color(0xFFF87171)
val InfoColor = Color(0xFF60A5FA)

private val BridgeColors = darkColorScheme(
    primary = AccentColor,
    onPrimary = AccentInk,
    primaryContainer = AccentContainer,
    onPrimaryContainer = Color(0xFFB8F5EC),
    secondary = Color(0xFF7DD3FC),
    onSecondary = Color(0xFF082F49),
    background = Bg,
    onBackground = TextPrimary,
    surface = CardBg,
    onSurface = TextPrimary,
    surfaceVariant = CardHigh,
    onSurfaceVariant = TextSecondary,
    outline = BorderColor,
    outlineVariant = BorderColor,
    error = DangerColor,
    onError = Color(0xFF3B0A0A),
    surfaceContainer = CardBg,
    surfaceContainerLow = Bg,
    surfaceContainerHigh = CardHigh,
    surfaceContainerHighest = CardHigh,
)

@Composable
fun LanScanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = BridgeColors, content = content)
}
