package app.screenlink.android.viewmodel

import app.screenlink.android.model.RoomMode
import app.screenlink.android.model.RoomUiState
import java.util.Locale
import kotlin.math.roundToInt

enum class CallDiagnosticAction(val label: String) {
    UNMUTE_PLAYBACK("Ativar som da chamada"),
    RETRY_RECONNECT("Tentar reconectar")
}

data class CallDiagnosticRow(
    val label: String,
    val value: String
)

data class CallDiagnosticSummary(
    val headline: String,
    val rows: List<CallDiagnosticRow>,
    val nextAction: CallDiagnosticAction?
)

/**
 * Pure mapper producing an honest, compact call diagnostic summary from real room telemetry.
 * Never claims "Conectado" while signaling is offline, in error, or peers are not yet connected.
 */
fun buildCallDiagnosticSummary(
    signalingConnected: Boolean,
    mode: RoomMode,
    peerCount: Int,
    connectedPeerCount: Int = peerCount,
    networkLevel: Int,
    latencyMs: Int?,
    packetLossPercent: Double?,
    turnAvailable: Boolean,
    localScreenSharing: Boolean,
    screenSharePending: Boolean,
    micEnabled: Boolean,
    playbackMuted: Boolean
): CallDiagnosticSummary {
    val safePeerCount = peerCount.coerceAtLeast(0)
    val safeConnectedPeerCount = connectedPeerCount.coerceAtLeast(0)
    val disconnected = mode == RoomMode.ERROR || mode == RoomMode.CONNECTING || !signalingConnected
    val unstable = (latencyMs != null && latencyMs > 220) ||
        (packetLossPercent != null && packetLossPercent >= 5.0) ||
        networkLevel >= 2

    val headline = when {
        disconnected -> "Reconectando à sala…"
        safePeerCount == 0 -> "Aguardando participantes"
        safeConnectedPeerCount == 0 -> "Reconectando à sala…"
        unstable -> "Conexão instável"
        else -> "Conectado"
    }

    val latencyValue = if (latencyMs != null && latencyMs >= 0) "$latencyMs ms" else "—"
    val lossValue = if (packetLossPercent != null && packetLossPercent >= 0.0) {
        val roundedTenth = (packetLossPercent * 10.0).roundToInt() / 10.0
        val ptBr = Locale.forLanguageTag("pt-BR")
        if (roundedTenth % 1.0 == 0.0) {
            "${roundedTenth.toInt()}%"
        } else {
            String.format(ptBr, "%.1f%%", roundedTenth)
        }
    } else {
        "—"
    }

    val participantsValue = when {
        safePeerCount == 0 -> "Só você"
        else -> "${safePeerCount + 1} na sala"
    }

    val routeValue = if (turnAvailable) "Relay disponível" else "P2P direto"

    val screenValue = when {
        screenSharePending -> "Preparando…"
        localScreenSharing && safePeerCount == 0 -> "Captura local · aguardando pares"
        localScreenSharing -> "Compartilhando (${safePeerCount + 1} na sala)"
        else -> "Inativa"
    }

    val micLabel = if (micEnabled) "Microfone ativo" else "Microfone silenciado"
    val audioValue = if (playbackMuted) "$micLabel · Som da chamada mudo" else micLabel

    val nextAction = when {
        mode == RoomMode.ERROR || !signalingConnected -> CallDiagnosticAction.RETRY_RECONNECT
        playbackMuted -> CallDiagnosticAction.UNMUTE_PLAYBACK
        else -> null
    }

    return CallDiagnosticSummary(
        headline = headline,
        rows = listOf(
            CallDiagnosticRow("Latência", latencyValue),
            CallDiagnosticRow("Perda", lossValue),
            CallDiagnosticRow("Participantes", participantsValue),
            CallDiagnosticRow("Rota", routeValue),
            CallDiagnosticRow("Tela", screenValue),
            CallDiagnosticRow("Áudio", audioValue)
        ),
        nextAction = nextAction
    )
}

fun buildCallDiagnosticSummary(state: RoomUiState): CallDiagnosticSummary {
    return buildCallDiagnosticSummary(
        signalingConnected = state.signalingConnected,
        mode = state.mode,
        peerCount = state.remoteParticipants.size,
        connectedPeerCount = state.connectedPeerCount,
        networkLevel = state.telemetry.networkLevel,
        latencyMs = state.telemetry.rttMs,
        packetLossPercent = state.telemetry.packetLoss?.let { it * 100.0 },
        turnAvailable = state.turnAvailable,
        localScreenSharing = state.sharingScreen,
        screenSharePending = state.screenSharePending,
        micEnabled = state.microphoneEnabled,
        playbackMuted = state.playbackMuted
    )
}
