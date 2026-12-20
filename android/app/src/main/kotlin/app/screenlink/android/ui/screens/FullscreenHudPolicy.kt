package app.screenlink.android.ui.screens

/**
 * Pure policy governing fullscreen HUD auto-hide and accessible reveal semantics
 * in RoomScreen so TalkBack, Switch Access, and D-pad users never lose access
 * to call controls (including Leave / Sair).
 */
object FullscreenHudPolicy {
    const val DEFAULT_HUD_TIMEOUT_MS: Long = 3_200L

    fun autoHideDelayMs(
        isFullscreen: Boolean,
        hudVisible: Boolean,
        assistiveNavigationActive: Boolean,
        hudHasFocus: Boolean,
        modalOpen: Boolean,
        recommendedTimeoutMs: Long = DEFAULT_HUD_TIMEOUT_MS
    ): Long? {
        if (!isFullscreen || !hudVisible) return null
        if (assistiveNavigationActive || hudHasFocus || modalOpen) return null
        return recommendedTimeoutMs.coerceAtLeast(DEFAULT_HUD_TIMEOUT_MS)
    }

    fun stageToggleActionLabel(hudVisible: Boolean): String =
        if (hudVisible) "Ocultar controles da chamada" else "Mostrar controles da chamada"

    fun stageContentDescription(hudVisible: Boolean): String =
        if (hudVisible) {
            "Vídeo em tela cheia, controles visíveis"
        } else {
            "Vídeo em tela cheia, controles ocultos. Ative para mostrar controles e botão Sair"
        }

    fun stageStateDescription(hudVisible: Boolean): String =
        if (hudVisible) "Controles visíveis" else "Controles ocultos"

    fun revealControlsLabel(): String = "Mostrar controles da chamada"
}
