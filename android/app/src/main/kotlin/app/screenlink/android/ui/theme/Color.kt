package app.screenlink.android.ui.theme

import androidx.compose.ui.graphics.Color

object ScreenLinkColors {
    // Pure neutral ChatGPT charcoal layering (zero blue cast: R == G == B)
    val SurfaceTertiary = Color(0xFF212121)         // Main chat & list canvas
    val SurfaceBar = Color(0xFF171717)              // Top bar & bottom nav
    val SurfaceSecondary = Color(0xFF2A2A2A)        // Settings cards, chips, headers
    val Surface = Color(0xFF2B2B2B)                 // Subtle pills, search bar, surfaces
    val SurfaceFloating = Color(0xFF2F2F2F)         // Floating composer, overflow menu, cards
    val SurfaceFloatingHigh = Color(0xFF383838)     // Elevated hover/active pills & overlays
    val SurfaceElevated = Color(0xFF343434)         // Dialogs, elevated buttons
    val SurfaceElevatedSecondary = Color(0xFF424242)

    // Chat bubbles (borderless tonal contrast on #212121)
    val BubbleIncoming = Color(0xFF2A2A2A)
    val BubbleOutgoing = Color(0xFF3A3A3A)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB4B4B4)
    val TextTertiary = Color(0xFF8E8E8E)
    val TextInverse = Color(0xFF0D0D0D)
    val TextDisabled = Color(0xFF5E5E5E)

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
