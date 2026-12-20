package app.screenlink.android

import app.screenlink.android.model.RoomInvite
import app.screenlink.android.model.RoomMode
import app.screenlink.android.model.RoomProfile
import app.screenlink.android.protocol.ScreenLinkProtocol
import app.screenlink.android.protocol.ServerEvent
import app.screenlink.android.webrtc.SignalingClient
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SignalingRetryTest {

    private class FakeWebSocket(
        private val req: Request,
        val listener: WebSocketListener,
        private val onSend: (FakeWebSocket, String) -> Boolean
    ) : WebSocket {
        val sentMessages = mutableListOf<String>()
        var closedCode: Int? = null
        var closedReason: String? = null
        var cancelled = false

        override fun request(): Request = req
        override fun queueSize(): Long = 0L
        override fun send(text: String): Boolean {
            sentMessages.add(text)
            return onSend(this, text)
        }
        override fun send(bytes: ByteString): Boolean = true
        override fun close(code: Int, reason: String?): Boolean {
            closedCode = code
            closedReason = reason
            return true
        }
        override fun cancel() {
            cancelled = true
        }

        fun simulateOpen() {
            val response = Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(101)
                .message("Switching Protocols")
                .build()
            listener.onOpen(this, response)
        }

        fun simulateMessage(json: String) {
            listener.onMessage(this, json)
        }

        fun simulateClosed(code: Int = 1000, reason: String = "closed") {
            listener.onClosed(this, code, reason)
        }

        fun simulateFailure(error: Throwable) {
            listener.onFailure(this, error, null)
        }
    }

    @Test
    fun retryAfterRoomFullWithPreviousSocketStillOpenSendsExactlyOneNewJoinAndConnectsWhenSlotFrees() {
        val scope = TestScope(StandardTestDispatcher())
        val createdSockets = mutableListOf<FakeWebSocket>()
        var roomFull = true
        var mode = RoomMode.CONNECTING
        var lastError = ""
        var joinPayloadsSent = 0
        var disconnectedCallbacks = 0

        val invite = RoomInvite(roomId = "room-full-fixture", token = "tok-fixture")
        val profile = RoomProfile(name = "Tester", avatar = "orbit", status = "Disponível")

        lateinit var client: SignalingClient
        val factory = WebSocket.Factory { request, listener ->
            lateinit var ws: FakeWebSocket
            ws = FakeWebSocket(request, listener) { socket, text ->
                if (text.contains("\"type\":\"join-group-room\"")) {
                    joinPayloadsSent += 1
                    if (roomFull) {
                        socket.simulateMessage(
                            """{"type":"error","code":"ROOM_FULL","message":"A sala está cheia."}"""
                        )
                    } else {
                        socket.simulateMessage(
                            """{
                              "type":"room-ready",
                              "roomId":"room-full-fixture",
                              "roomToken":"tok-fixture",
                              "joinCode":"FIX123",
                              "selfId":"peer-self",
                              "leaderId":"peer-owner",
                              "maxParticipants":4,
                              "participants":[
                                {"id":"peer-self","name":"Tester","avatar":"orbit","status":"Disponível","device":"mobile","connected":true}
                              ],
                              "iceServers":[]
                            }""".trimIndent()
                        )
                    }
                }
                true
            }
            createdSockets.add(ws)
            ws
        }

        client = SignalingClient(
            scope = scope,
            onConnected = {
                client.send(
                    ScreenLinkProtocol.buildJoinGroupRoom(
                        invite = invite,
                        participantId = null,
                        resumeToken = null,
                        profile = profile
                    )
                )
            },
            onEvent = { event ->
                when (event) {
                    is ServerEvent.Error -> {
                        mode = RoomMode.ERROR
                        lastError = event.message
                    }
                    is ServerEvent.RoomReady -> {
                        mode = RoomMode.CONNECTED
                        lastError = ""
                    }
                    else -> Unit
                }
            },
            onDisconnected = { _, _ -> disconnectedCallbacks += 1 },
            onError = { lastError = it },
            webSocketFactory = factory
        )

        // 1) Initial attempt hits ROOM_FULL while the socket remains open
        client.connect("https://fixture.local")
        assertEquals(1, createdSockets.size)
        createdSockets[0].simulateOpen()

        assertEquals(RoomMode.ERROR, mode)
        assertEquals("A sala está cheia.", lastError)
        assertEquals(1, joinPayloadsSent)

        // 2) A slot frees up in the local fixture, user taps Retry (reconnectNow(force = true))
        roomFull = false
        mode = RoomMode.CONNECTING
        val reconnected = client.reconnectNow(force = true)
        assertTrue(reconnected)
        assertEquals(2, createdSockets.size)
        assertEquals(1000, createdSockets[0].closedCode)

        // Delayed close callback from replaced socket must NOT disrupt the new connection
        createdSockets[0].simulateClosed(1000, "Replacing socket")
        assertEquals(0, disconnectedCallbacks)

        // 3) New socket opens -> sends EXACTLY ONE new join and transitions to CONNECTED
        createdSockets[1].simulateOpen()
        assertEquals(2, joinPayloadsSent)
        assertEquals(RoomMode.CONNECTED, mode)
        assertEquals("", lastError)

        client.disconnect()
    }

    @Test
    fun retryAfterFatalDisconnectReopensOnceAndReportsExplicitErrorIfRoomStillFullOrTransportFails() {
        val scope = TestScope(StandardTestDispatcher())
        val createdSockets = mutableListOf<FakeWebSocket>()
        var mode = RoomMode.CONNECTING
        var lastError = ""
        var joinPayloadsSent = 0

        val invite = RoomInvite(roomId = "room-full-2", token = "tok-2")
        val profile = RoomProfile(name = "Tester", avatar = "orbit", status = "Disponível")

        lateinit var client: SignalingClient
        val factory = WebSocket.Factory { request, listener ->
            lateinit var ws: FakeWebSocket
            ws = FakeWebSocket(request, listener) { socket, text ->
                if (text.contains("\"type\":\"join-group-room\"")) {
                    joinPayloadsSent += 1
                    socket.simulateMessage(
                        """{"type":"error","code":"ROOM_FULL","message":"Sala lotada."}"""
                    )
                }
                true
            }
            createdSockets.add(ws)
            ws
        }

        client = SignalingClient(
            scope = scope,
            onConnected = {
                client.send(
                    ScreenLinkProtocol.buildJoinGroupRoom(
                        invite = invite,
                        participantId = null,
                        resumeToken = null,
                        profile = profile
                    )
                )
            },
            onEvent = { event ->
                if (event is ServerEvent.Error) {
                    mode = RoomMode.ERROR
                    lastError = event.message
                    client.disconnect(1000, "Fatal room error: ${event.code}")
                }
            },
            onDisconnected = { _, _ -> },
            onError = { lastError = it },
            webSocketFactory = factory
        )

        client.connect("https://fixture.local")
        createdSockets[0].simulateOpen()
        assertEquals(RoomMode.ERROR, mode)
        assertEquals(1, joinPayloadsSent)

        // After disconnect(), reconnectNow(force = true) returns false -> caller falls back to connect()
        assertFalse(client.reconnectNow(force = true))

        mode = RoomMode.CONNECTING
        lastError = ""
        client.connect("https://fixture.local")
        assertEquals(2, createdSockets.size)
        createdSockets[1].simulateOpen()
        assertEquals(2, joinPayloadsSent)
        assertEquals(RoomMode.ERROR, mode)
        assertEquals("Sala lotada.", lastError)

        // Transport failure surfaces explicit error instead of hanging silently
        mode = RoomMode.CONNECTING
        lastError = ""
        client.connect("https://fixture.local")
        assertEquals(3, createdSockets.size)
        createdSockets[2].simulateFailure(IOException("Conexão recusada"))
        assertEquals("Conexão recusada", lastError)

        client.disconnect()
    }

    @Test
    fun queuedCallbacksFromReplacedSocketNeverReachRoomState() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val sockets = mutableListOf<FakeWebSocket>()
        val callbacks = mutableListOf<String>()
        val client = SignalingClient(
            scope = scope,
            onConnected = { callbacks.add("open") },
            onEvent = { callbacks.add("event") },
            onDisconnected = { _, _ -> callbacks.add("closed") },
            onError = { callbacks.add("error") },
            webSocketFactory = WebSocket.Factory { request, listener ->
                FakeWebSocket(request, listener) { _, _ -> true }.also(sockets::add)
            },
            callbackDispatcher = dispatcher
        )
        client.connect("https://fixture.local")
        sockets.single().simulateOpen()
        sockets.single().simulateMessage("""{"type":"error","code":"ROOM_NOT_FOUND","message":"Old room"}""")
        sockets.single().simulateFailure(IOException("Old socket"))
        assertTrue(client.reconnectNow(force = true))
        scope.testScheduler.runCurrent()
        assertTrue(callbacks.isEmpty())

        sockets.last().simulateOpen()
        scope.testScheduler.runCurrent()
        assertEquals(listOf("open"), callbacks)
        client.disconnect()
    }

    @Test
    fun repeatedRoomHandshakeFailureUsesBackoffAndCancelStopsRetry() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val sockets = mutableListOf<FakeWebSocket>()
        val client = SignalingClient(
            scope = scope,
            onConnected = {},
            onEvent = {},
            onDisconnected = { _, _ -> },
            onError = {},
            webSocketFactory = WebSocket.Factory { request, listener ->
                FakeWebSocket(request, listener) { _, _ -> true }.also(sockets::add)
            },
            callbackDispatcher = dispatcher
        )
        client.connect("https://fixture.local")
        sockets.single().simulateOpen()
        scope.testScheduler.runCurrent()
        assertTrue(client.retryRoomHandshake())
        assertEquals(4103, sockets.single().closedCode)
        assertFalse(client.retryRoomHandshake())

        scope.testScheduler.advanceTimeBy(599)
        assertEquals(1, sockets.size)
        scope.testScheduler.advanceTimeBy(1)
        scope.testScheduler.runCurrent()
        assertEquals(2, sockets.size)
        sockets.last().simulateOpen()
        scope.testScheduler.runCurrent()

        assertTrue(client.retryRoomHandshake())
        scope.testScheduler.advanceTimeBy(600)
        scope.testScheduler.runCurrent()
        assertEquals(2, sockets.size) // not reset just by opening the transport
        client.disconnect()
        scope.testScheduler.advanceTimeBy(7_000)
        scope.testScheduler.runCurrent()
        assertEquals(2, sockets.size)
    }


}
