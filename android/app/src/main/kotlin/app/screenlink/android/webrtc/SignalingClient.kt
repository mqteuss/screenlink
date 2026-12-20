package app.screenlink.android.webrtc

import android.util.Log
import app.screenlink.android.protocol.ScreenLinkProtocol
import app.screenlink.android.protocol.ServerEvent
import kotlinx.coroutines.CoroutineDispatcher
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
    private val onError: (String) -> Unit,
    private val webSocketFactory: WebSocket.Factory? = null,
    private val callbackDispatcher: CoroutineDispatcher? = null
) {
    private val client: OkHttpClient? = if (webSocketFactory == null) {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()
    } else {
        null
    }

    private fun activeWebSocketFactory(): WebSocket.Factory =
        webSocketFactory ?: checkNotNull(client)

    private fun logInfo(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    private fun logWarn(message: String) {
        runCatching { Log.w(TAG, message) }
    }

    private fun logError(message: String, throwable: Throwable) {
        runCatching { Log.e(TAG, message, throwable) }
    }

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
        logInfo("connect -> $wsUrl")
        intentionallyClosed = false
        activeUrl = wsUrl
        reconnectAttempt = 0
        reconnectJob?.cancel()
        openSocket(wsUrl)
    }

    fun reconnectNow(force: Boolean = false): Boolean {
        val url = activeUrl ?: return false
        if (intentionallyClosed && !force) return false
        if (socket != null && !force) return false
        intentionallyClosed = false
        if (force) {
            reconnectAttempt = 0
        }
        reconnectJob?.cancel()
        openSocket(url)
        return true
    }

    /** Retry with normal backoff after a connected transport could not enter the room. */
    fun retryRoomHandshake(): Boolean {
        val current = socket ?: return false
        handleClosed(current, 4103, "Waiting for room")
        runCatching { current.close(4103, "Waiting for room") }
        return true
    }

    fun send(payload: String): Boolean {
        val current = socket ?: run {
            logWarn("send dropped (no socket): ${payload.take(96)}")
            return false
        }
        val ok = runCatching { current.send(payload) }.getOrDefault(false)
        if (!payload.contains("\"type\":\"ping\"") && !payload.contains("\"kind\":\"ice-candidate\"")) {
            logInfo("TX ok=$ok: ${payload.take(140)}")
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
        client?.dispatcher?.executorService?.shutdown()
        client?.connectionPool?.evictAll()
    }

    private fun openSocket(wsUrl: String) {
        pingJob?.cancel()
        val previous = socket
        socket = null
        runCatching { previous?.close(1000, "Replacing socket") }

        val request = Request.Builder().url(wsUrl).build()
        val createdSocket = activeWebSocketFactory().newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = dispatchCallback {
                if (intentionallyClosed || socket !== webSocket) {
                    webSocket.close(1000, "Stale socket")
                    return@dispatchCallback
                }
                logInfo("WS open: $wsUrl")
                startPingLoop(webSocket)
                onConnected()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (intentionallyClosed || socket !== webSocket) return
                if (!text.contains("\"type\":\"pong\"") && !text.contains("\"kind\":\"ice-candidate\"")) {
                    logInfo("RX: ${text.take(160)}")
                }
                val event = ScreenLinkProtocol.parseServerEvent(text)
                if (event == null) {
                    logWarn("RX unparsed: ${text.take(160)}")
                    return
                }
                dispatchCallback {
                    if (intentionallyClosed || socket !== webSocket) return@dispatchCallback
                    if (event is ServerEvent.RoomReady) {
                        reconnectAttempt = 0
                    }
                    onEvent(event)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                logInfo("WS closing code=$code reason=$reason")
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = dispatchCallback {
                logInfo("WS closed code=$code reason=$reason")
                handleClosed(webSocket, code, reason)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = dispatchCallback {
                logError("WS failure: ${t.message}", t)
                if (intentionallyClosed || socket !== webSocket) return@dispatchCallback
                onError(t.message ?: "Falha de conexão com o servidor de sinalização.")
                handleClosed(webSocket, 1006, t.message ?: "Connection failed")
            }
        })
        socket = createdSocket
    }

    private fun dispatchCallback(block: () -> Unit) {
        // In production, socket identity and the room UI state are both checked on Main;
        // a callback queued by a replaced socket cannot join or mutate the newer room.
        val dispatcher = callbackDispatcher
        if (dispatcher == null) block() else scope.launch(dispatcher) { block() }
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
        if (socket !== webSocket) return
        socket = null
        pingJob?.cancel()
        onDisconnected(code, reason)
        if (intentionallyClosed) return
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
