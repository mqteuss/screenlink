package app.screenlink.android.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

private val ScreenLinkDarkScheme = darkColorScheme(
    primary = ScreenLinkColors.PrimarySolid,
    onPrimary = ScreenLinkColors.PrimarySolidText,
    primaryContainer = ScreenLinkColors.SurfaceElevated,
    onPrimaryContainer = ScreenLinkColors.TextPrimary,
    secondary = ScreenLinkColors.AccentBlue,
    onSecondary = ScreenLinkColors.TextPrimary,
    background = ScreenLinkColors.Surface,
    onBackground = ScreenLinkColors.TextPrimary,
    surface = ScreenLinkColors.Surface,
    onSurface = ScreenLinkColors.TextPrimary,
    surfaceVariant = ScreenLinkColors.SurfaceElevated,
    onSurfaceVariant = ScreenLinkColors.TextSecondary,
    surfaceContainerLowest = ScreenLinkColors.SurfaceTertiary,
    surfaceContainerLow = ScreenLinkColors.SurfaceSecondary,
    surfaceContainer = ScreenLinkColors.Surface,
    surfaceContainerHigh = ScreenLinkColors.SurfaceElevated,
    surfaceContainerHighest = ScreenLinkColors.SurfaceElevatedSecondary,
    outline = ScreenLinkColors.Border,
    outlineVariant = ScreenLinkColors.BorderSubtle,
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
