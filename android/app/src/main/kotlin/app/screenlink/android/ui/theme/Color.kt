package app.screenlink.android.ui.theme

import androidx.compose.ui.graphics.Color

object ScreenLinkColors {
    // Dark AMOLED + Flat/Soft UI neutral layering (zero blue cast: R == G == B)
    val SurfaceAmoled = Color(0xFF000000)           // True AMOLED primary canvas
    val SurfaceTertiary = SurfaceAmoled             // Main chat, list, room & settings canvas
    val SurfaceBar = Color(0xFF101010)              // Top bar, bottom nav & composer tray (distinct from #000000)
    val SurfaceSecondary = Color(0xFF161616)        // Settings cards, collapsible groups, section containers
    val SurfaceElevated = Color(0xFF1C1C1C)         // Bottom sheets & modal dialogs
    val Surface = Color(0xFF2E2E2E)                 // Matte graphite controls, search bar & subtle pills
    val SurfaceFloating = Color(0xFF2E2E2E)         // Matte graphite composer, reply card & floating overlays
    val SurfaceFloatingHigh = Color(0xFF383838)     // Brand mark tile, active/hover elevated controls
    val SurfaceElevatedSecondary = Color(0xFF3A3A3A) // Unchecked tracks & elevated pressed controls

    // Semantic matte graphite, hairline & video overlay tokens
    val ControlGraphite = Color(0xFF2E2E2E)         // Matte graphite filled/outlined circles & capsules
    val ControlGraphiteActive = Color(0xFF3A3A3A)   // Pressed/active matte graphite state
    val ControlDockSurface = Color(0xFF141414)      // Floating dock housing separating controls from #000000
    val ControlVideoScrim = Color(0xE0141414)       // High-contrast dark graphite over bright or dark video
    val ControlBorder = Color(0xFF444444)           // Subtle 1 dp matte hairline contour
    val ControlBorderStrong = Color(0xFF666666)     // Emphasized contour for active/copied states
    val HairlineSubtle = Color(0xFF242424)          // Structural hairline separating AMOLED planes
    val FocusRing = Color(0xFFFFFFFF)               // High-contrast visible focus ring

    // Monochrome rounded icon tokens
    val IconPrimary = Color(0xFFFFFFFF)
    val IconSecondary = Color(0xFFA6A6A6)

    // Chat bubbles (preserved tonal contrast)
    val BubbleIncoming = Color(0xFF2A2A2A)
    val BubbleOutgoing = Color(0xFF3A3A3A)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFA6A6A6)
    val TextTertiary = Color(0xFF8E8E8E)
    val TextDisabled = Color(0xFF666666)

    val BorderSubtle = HairlineSubtle               // Structural hairline
    val Border = ControlBorder                      // 1 dp control contour (#444444)
    val BorderStrong = ControlBorderStrong          // Active/emphasized contour

    val PrimarySolid = Color(0xFFF3F3F3)
    val PrimarySolidText = Color(0xFF0D0D0D)
    val SoftSurface = Color(0xFF222222)             // Flat low-contrast graphite fill

    // Semantic accents (preserved: live/online, info, warning, error/leave)
    val AccentBlue = Color(0xFF0285FF)
    val AccentGreen = Color(0xFF04B84C)
    val AccentOrange = Color(0xFFFB6A22)
    val AccentRed = Color(0xFFFA423E)
    val DangerContainer = Color(0x33EF4444)
    val DangerSurface = Color(0xFF2B1717)           // Matte dark-red graphite for distinct muted/off danger cues
}
