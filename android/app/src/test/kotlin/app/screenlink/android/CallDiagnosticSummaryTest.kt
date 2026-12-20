package app.screenlink.android

import app.screenlink.android.model.NetworkTelemetry
import app.screenlink.android.model.RoomMode
import app.screenlink.android.model.RoomParticipant
import app.screenlink.android.model.RoomUiState
import app.screenlink.android.viewmodel.CallDiagnosticAction
import app.screenlink.android.viewmodel.buildCallDiagnosticSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallDiagnosticSummaryTest {

    private fun rowValue(summaryRows: List<app.screenlink.android.viewmodel.CallDiagnosticRow>, label: String): String? =
        summaryRows.firstOrNull { it.label == label }?.value

    @Test
    fun waitingForPeersWithLocalScreenShareReportsLocalOnlyHonestly() {
        val summary = buildCallDiagnosticSummary(
            signalingConnected = true,
            mode = RoomMode.CONNECTED,
            peerCount = 0,
            connectedPeerCount = 0,
            networkLevel = 0,
            latencyMs = null,
            packetLossPercent = null,
            turnAvailable = false,
            localScreenSharing = true,
            screenSharePending = false,
            micEnabled = true,
            playbackMuted = false
        )

        assertEquals("Aguardando participantes", summary.headline)
        assertEquals("—", rowValue(summary.rows, "Latência"))
        assertEquals("—", rowValue(summary.rows, "Perda"))
        assertEquals("Só você", rowValue(summary.rows, "Participantes"))
        assertEquals("P2P direto", rowValue(summary.rows, "Rota"))
        assertEquals("Captura local · aguardando pares", rowValue(summary.rows, "Tela"))
        assertEquals("Microfone ativo", rowValue(summary.rows, "Áudio"))
        assertNull(summary.nextAction)
    }

    @Test
    fun connectedWithPeersLatencyLossAndRelayShowsAccurateDetails() {
        val state = RoomUiState(
            mode = RoomMode.CONNECTED,
            selfId = "self",
            signalingConnected = true,
            connectedPeerCount = 1,
            turnAvailable = true,
            sharingScreen = true,
            microphoneEnabled = false,
            playbackMuted = false,
            telemetry = NetworkTelemetry(rttMs = 42, packetLoss = 0.015, networkLevel = 0),
            participants = listOf(
                RoomParticipant("self", "Você", "orbit", "Disponível", "mobile", 1L, true, false, true),
                RoomParticipant("peer-1", "Ana", "nova", "Disponível", "desktop", 2L, false, true, true)
            )
        )

        val summary = buildCallDiagnosticSummary(state)

        assertEquals("Conectado", summary.headline)
        assertEquals("42 ms", rowValue(summary.rows, "Latência"))
        assertEquals("1,5%", rowValue(summary.rows, "Perda"))
        assertEquals("2 na sala", rowValue(summary.rows, "Participantes"))
        assertEquals("Relay disponível", rowValue(summary.rows, "Rota"))
        assertEquals("Compartilhando (2 na sala)", rowValue(summary.rows, "Tela"))
        assertEquals("Microfone silenciado", rowValue(summary.rows, "Áudio"))
        assertNull(summary.nextAction)
    }

    @Test
    fun reconnectingSignalingNeverClaimsConnectedAndOffersRetry() {
        val summary = buildCallDiagnosticSummary(
            signalingConnected = false,
            mode = RoomMode.CONNECTED,
            peerCount = 1,
            connectedPeerCount = 1,
            networkLevel = 0,
            latencyMs = 35,
            packetLossPercent = 0.0,
            turnAvailable = true,
            localScreenSharing = false,
            screenSharePending = true,
            micEnabled = true,
            playbackMuted = false
        )

        assertEquals("Reconectando à sala…", summary.headline)
        assertNotEquals("Conectado", summary.headline)
        assertEquals("Preparando…", rowValue(summary.rows, "Tela"))
        assertEquals(CallDiagnosticAction.RETRY_RECONNECT, summary.nextAction)
    }

    @Test
    fun playbackMutedWhileHealthyOffersUnmuteActionAndReportsAudioState() {
        val summary = buildCallDiagnosticSummary(
            signalingConnected = true,
            mode = RoomMode.CONNECTED,
            peerCount = 1,
            connectedPeerCount = 1,
            networkLevel = 0,
            latencyMs = 50,
            packetLossPercent = 0.0,
            turnAvailable = false,
            localScreenSharing = false,
            screenSharePending = false,
            micEnabled = true,
            playbackMuted = true
        )

        assertEquals("Conectado", summary.headline)
        assertEquals("Microfone ativo · Som da chamada mudo", rowValue(summary.rows, "Áudio"))
        assertEquals(CallDiagnosticAction.UNMUTE_PLAYBACK, summary.nextAction)
    }

    @Test
    fun errorStateOffersRetryAndReportsReconnectingHeadline() {
        val summary = buildCallDiagnosticSummary(
            signalingConnected = false,
            mode = RoomMode.ERROR,
            peerCount = 0,
            connectedPeerCount = 0,
            networkLevel = 0,
            latencyMs = null,
            packetLossPercent = null,
            turnAvailable = false,
            localScreenSharing = false,
            screenSharePending = false,
            micEnabled = false,
            playbackMuted = true
        )

        assertEquals("Reconectando à sala…", summary.headline)
        assertEquals("Inativa", rowValue(summary.rows, "Tela"))
        assertEquals(CallDiagnosticAction.RETRY_RECONNECT, summary.nextAction)
    }

    @Test
    fun highLatencyOrLossFlagsUnstableConnection() {
        val summary = buildCallDiagnosticSummary(
            signalingConnected = true,
            mode = RoomMode.CONNECTED,
            peerCount = 1,
            connectedPeerCount = 1,
            networkLevel = 0,
            latencyMs = 310,
            packetLossPercent = 7.0,
            turnAvailable = true,
            localScreenSharing = false,
            screenSharePending = false,
            micEnabled = true,
            playbackMuted = false
        )

        assertEquals("Conexão instável", summary.headline)
        assertEquals("310 ms", rowValue(summary.rows, "Latência"))
        assertEquals("7%", rowValue(summary.rows, "Perda"))
        assertNull(summary.nextAction)
    }

    @Test
    fun peersPresentWithoutPeerConnectionYetNeverClaimsConnected() {
        val summary = buildCallDiagnosticSummary(
            signalingConnected = true,
            mode = RoomMode.CONNECTED,
            peerCount = 1,
            connectedPeerCount = 0,
            networkLevel = 0,
            latencyMs = null,
            packetLossPercent = null,
            turnAvailable = false,
            localScreenSharing = false,
            screenSharePending = false,
            micEnabled = true,
            playbackMuted = false
        )

        assertEquals("Reconectando à sala…", summary.headline)
        assertNotEquals("Conectado", summary.headline)
    }
}
