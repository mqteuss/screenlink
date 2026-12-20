package app.screenlink.android.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

private val ScreenLinkDarkScheme = darkColorScheme(
    primary = ScreenLinkColors.PrimarySolid,
    onPrimary = ScreenLinkColors.PrimarySolidText,
    primaryContainer = ScreenLinkColors.ControlGraphite,
    onPrimaryContainer = ScreenLinkColors.TextPrimary,
    secondary = ScreenLinkColors.AccentBlue,
    onSecondary = ScreenLinkColors.TextPrimary,
    background = ScreenLinkColors.SurfaceAmoled,
    onBackground = ScreenLinkColors.TextPrimary,
    surface = ScreenLinkColors.SurfaceBar,
    onSurface = ScreenLinkColors.TextPrimary,
    surfaceVariant = ScreenLinkColors.ControlGraphite,
    onSurfaceVariant = ScreenLinkColors.TextSecondary,
    surfaceContainerLowest = ScreenLinkColors.SurfaceAmoled,
    surfaceContainerLow = ScreenLinkColors.SurfaceBar,
    surfaceContainer = ScreenLinkColors.SurfaceSecondary,
    surfaceContainerHigh = ScreenLinkColors.SurfaceElevated,
    surfaceContainerHighest = ScreenLinkColors.ControlGraphite,
    outline = ScreenLinkColors.ControlBorder,
    outlineVariant = ScreenLinkColors.HairlineSubtle,
    error = ScreenLinkColors.AccentRed,
    onError = ScreenLinkColors.TextPrimary
)

@Composable
fun ScreenLinkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ScreenLinkDarkScheme,
        typography = ScreenLinkTypography
    ) {
        CompositionLocalProvider(
            LocalContentColor provides ScreenLinkColors.TextPrimary,
            content = content
        )
    }
}
