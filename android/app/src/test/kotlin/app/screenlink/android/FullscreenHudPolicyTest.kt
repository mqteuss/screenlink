package app.screenlink.android

import app.screenlink.android.ui.screens.FullscreenHudPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FullscreenHudPolicyTest {

    @Test
    fun normalFullscreenAutoHidesWithDefaultOrRecommendedAssistiveTimeout() {
        assertEquals(
            FullscreenHudPolicy.DEFAULT_HUD_TIMEOUT_MS,
            FullscreenHudPolicy.autoHideDelayMs(
                isFullscreen = true,
                hudVisible = true,
                assistiveNavigationActive = false,
                hudHasFocus = false,
                modalOpen = false
            )
        )

        // Respects longer Android Accessibility recommended timeout when configured by user
        assertEquals(
            10_000L,
            FullscreenHudPolicy.autoHideDelayMs(
                isFullscreen = true,
                hudVisible = true,
                assistiveNavigationActive = false,
                hudHasFocus = false,
                modalOpen = false,
                recommendedTimeoutMs = 10_000L
            )
        )

        // Never shrinks below default 3.2s even if OS reports shorter value
        assertEquals(
            FullscreenHudPolicy.DEFAULT_HUD_TIMEOUT_MS,
            FullscreenHudPolicy.autoHideDelayMs(
                isFullscreen = true,
                hudVisible = true,
                assistiveNavigationActive = false,
                hudHasFocus = false,
                modalOpen = false,
                recommendedTimeoutMs = 1_000L
            )
        )
    }

    @Test
    fun assistiveNavigationOrFocusOrModalPreventsAutoHideSoLeaveRemainsReachable() {
        // TalkBack / spoken feedback active -> HUD must never vanish mid-traversal
        assertNull(
            FullscreenHudPolicy.autoHideDelayMs(
                isFullscreen = true,
                hudVisible = true,
                assistiveNavigationActive = true,
                hudHasFocus = false,
                modalOpen = false
            )
        )

        // D-pad / keyboard focus inside top HUD or CallDock -> HUD must remain visible
        assertNull(
            FullscreenHudPolicy.autoHideDelayMs(
                isFullscreen = true,
                hudVisible = true,
                assistiveNavigationActive = false,
                hudHasFocus = true,
                modalOpen = false
            )
        )

        // Any bottom sheet or leave dialog open -> HUD must remain visible
        assertNull(
            FullscreenHudPolicy.autoHideDelayMs(
                isFullscreen = true,
                hudVisible = true,
                assistiveNavigationActive = false,
                hudHasFocus = false,
                modalOpen = true
            )
        )

        // Non-fullscreen or already hidden -> no auto-hide timer
        assertNull(
            FullscreenHudPolicy.autoHideDelayMs(
                isFullscreen = false,
                hudVisible = true,
                assistiveNavigationActive = false,
                hudHasFocus = false,
                modalOpen = false
            )
        )
        assertNull(
            FullscreenHudPolicy.autoHideDelayMs(
                isFullscreen = true,
                hudVisible = false,
                assistiveNavigationActive = false,
                hudHasFocus = false,
                modalOpen = false
            )
        )
    }

    @Test
    fun namedAccessibilityLabelsClearlyExposeRevealAndHideActions() {
        assertEquals("Mostrar controles da chamada", FullscreenHudPolicy.stageToggleActionLabel(hudVisible = false))
        assertEquals("Ocultar controles da chamada", FullscreenHudPolicy.stageToggleActionLabel(hudVisible = true))
        assertEquals("Mostrar controles da chamada", FullscreenHudPolicy.revealControlsLabel())
        assertEquals("Controles ocultos", FullscreenHudPolicy.stageStateDescription(hudVisible = false))
        assertEquals("Controles visíveis", FullscreenHudPolicy.stageStateDescription(hudVisible = true))
        assertTrue(FullscreenHudPolicy.stageContentDescription(hudVisible = false).contains("Sair"))
    }
}
