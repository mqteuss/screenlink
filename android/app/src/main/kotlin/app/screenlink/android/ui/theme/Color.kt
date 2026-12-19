package app.screenlink.android.ui.theme

import androidx.compose.ui.graphics.Color

object ScreenLinkColors {
    // Refined obsidian tonal layering
    val SurfaceTertiary = Color(0xFF111113)         // Deep canvas
    val SurfaceBar = Color(0xFF151518)              // Top/bottom bars on home
    val SurfaceSecondary = Color(0xFF18181B)        // Cards, headers, sheets
    val SurfaceFloating = Color(0xFF202024)         // Floating composer, overflow menu, cards
    val Surface = Color(0xFF222226)                 // Pills, inputs, incoming bubbles
    val SurfaceFloatingHigh = Color(0xFF242429)     // Elevated tonal pills & overlays
    val SurfaceElevated = Color(0xFF27272C)         // Dialogs, elevated containers
    val SurfaceElevatedSecondary = Color(0xFF34343B)

    // Chat bubbles (borderless tonal contrast)
    val BubbleIncoming = Color(0xFF222226)
    val BubbleOutgoing = Color(0xFF2E2E36)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFAFAFB8)
    val TextTertiary = Color(0xFF8C8C96)
    val TextInverse = Color(0xFF0D0D0D)
    val TextDisabled = Color(0xFF5A5A63)

    val BorderSubtle = Color(0x0DFFFFFF)            // 5% hairline
    val Border = Color(0x16FFFFFF)                  // ~8.5%
    val BorderStrong = Color(0x2BFFFFFF)            // ~17%

    val PrimarySolid = Color(0xFFF3F3F3)
    val PrimarySolidText = Color(0xFF0D0D0D)
    val SoftSurface = Color(0x12FFFFFF)             // ~7%

    val AccentBlue = Color(0xFF0285FF)
    val AccentGreen = Color(0xFF04B84C)
    val AccentOrange = Color(0xFFFB6A22)
    val AccentRed = Color(0xFFFA423E)
    val AccentRedPressed = Color(0xFFE02E2A)
    val DangerContainer = Color(0x33EF4444)
}
