package app.screenlink.android.webrtc

import android.util.Log
import app.screenlink.android.protocol.ScreenLinkProtocol
import app.screenlink.android.protocol.ServerEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import kotlin.math.min

class SignalingClient(
    private val scope: CoroutineScope,
    private val onConnected: () -> Unit,
    private val onEvent: (ServerEvent) -> Unit,
    private val onDisconnected: (code: Int, reason: String) -> Unit,
    private val onError: (String) -> Unit
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var socket: WebSocket? = null
    @Volatile
    private var activeUrl: String? = null
    @Volatile
    private var intentionallyClosed = false
    private var reconnectAttempt = 0
    private var pingJob: Job? = null
    private var reconnectJob: Job? = null

    fun connect(serverOrigin: String) {
        val wsUrl = ScreenLinkProtocol.websocketUrl(serverOrigin)
        Log.i(TAG, "connect -> $wsUrl")
        intentionallyClosed = false
        activeUrl = wsUrl
        reconnectAttempt = 0
        reconnectJob?.cancel()
        openSocket(wsUrl)
    }

    fun reconnectNow() {
        val url = activeUrl ?: return
        if (intentionallyClosed) return
        if (socket != null) return
        reconnectJob?.cancel()
        openSocket(url)
    }

    fun send(payload: String): Boolean {
        val current = socket ?: run {
            Log.w(TAG, "send dropped (no socket): ${payload.take(96)}")
            return false
        }
        val ok = runCatching { current.send(payload) }.getOrDefault(false)
        if (!payload.contains("\"type\":\"ping\"") && !payload.contains("\"kind\":\"ice-candidate\"")) {
            Log.i(TAG, "TX ok=$ok: ${payload.take(140)}")
        }
        return ok
    }

    fun disconnect(code: Int = 1000, reason: String = "Client closed") {
        intentionallyClosed = true
        activeUrl = null
        reconnectJob?.cancel()
        pingJob?.cancel()
        val current = socket
        socket = null
        runCatching { current?.close(code, reason) }
    }

    fun release() {
        disconnect()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    private fun openSocket(wsUrl: String) {
        pingJob?.cancel()
        val previous = socket
        socket = null
        runCatching { previous?.close(1000, "Replacing socket") }

        val request = Request.Builder().url(wsUrl).build()
        val createdSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (intentionallyClosed || socket !== webSocket) {
                    webSocket.close(1000, "Stale socket")
                    return
                }
                Log.i(TAG, "WS open: $wsUrl")
                reconnectAttempt = 0
                startPingLoop(webSocket)
                onConnected()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (intentionallyClosed || socket !== webSocket) return
                if (!text.contains("\"type\":\"pong\"") && !text.contains("\"kind\":\"ice-candidate\"")) {
                    Log.i(TAG, "RX: ${text.take(160)}")
                }
                val event = ScreenLinkProtocol.parseServerEvent(text)
                if (event == null) {
                    Log.w(TAG, "RX unparsed: ${text.take(160)}")
                    return
                }
                if (event is ServerEvent.RoomReady) {
                    reconnectAttempt = 0
                }
                onEvent(event)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                Log.i(TAG, "WS closing code=$code reason=$reason")
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.i(TAG, "WS closed code=$code reason=$reason")
                handleClosed(webSocket, code, reason)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e(TAG, "WS failure: ${t.message}", t)
                if (intentionallyClosed || socket !== webSocket) return
                onError(t.message ?: "Falha de conexão com o servidor de sinalização.")
                handleClosed(webSocket, 1006, t.message ?: "Connection failed")
            }
        })
        socket = createdSocket
    }

    private fun startPingLoop(webSocket: WebSocket) {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (isActive && socket === webSocket && !intentionallyClosed) {
                delay(3_000L)
                if (socket === webSocket) {
                    webSocket.send(ScreenLinkProtocol.buildPing())
                }
            }
        }
    }

    private fun handleClosed(webSocket: WebSocket, code: Int, reason: String) {
        if (socket === webSocket) {
            socket = null
            pingJob?.cancel()
        }
        onDisconnected(code, reason)
        if (intentionallyClosed || code == 1000) return
        val url = activeUrl ?: return
        val delayMs = min(7_000L, 600L * (1L shl min(reconnectAttempt, 4)))
        reconnectAttempt += 1
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            if (!intentionallyClosed && socket == null && activeUrl == url) {
                openSocket(url)
            }
        }
    }

    private companion object {
        const val TAG = "ScreenLinkSig"
    }
}
