package app.screenlink.android

import app.screenlink.android.model.RoomEntry
import app.screenlink.android.model.RoomInvite
import app.screenlink.android.model.VideoFps
import app.screenlink.android.model.VideoResolution
import app.screenlink.android.protocol.DataChannelChatEvent
import app.screenlink.android.protocol.ScreenLinkProtocol
import app.screenlink.android.protocol.ServerEvent
import app.screenlink.android.webrtc.SdpCodecHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenLinkProtocolTest {

    @Test
    fun parseRoomEntryHandlesInviteUrlShortCodeAndDotPair() {
        val invite = ScreenLinkProtocol.createPrivateInvite()
        val url = ScreenLinkProtocol.inviteUrl(invite)

        val parsedUrl = ScreenLinkProtocol.parseRoomEntry(url)
        assertEquals(RoomEntry.Invite(invite), parsedUrl)

        val parsedPair = ScreenLinkProtocol.parseRoomEntry("${invite.roomId}.${invite.token}")
        assertEquals(RoomEntry.Invite(invite), parsedPair)

        val parsedCode = ScreenLinkProtocol.parseRoomEntry("  a4b9 k2 ")
        assertEquals(RoomEntry.Code("A4B9K2"), parsedCode)

        assertNull(ScreenLinkProtocol.parseRoomEntry("001100"))
        assertNull(ScreenLinkProtocol.parseRoomEntry("not a valid link!"))
        assertNull(ScreenLinkProtocol.parseRoomEntry("123"))
    }

    @Test
    fun parseRoomEntryHandlesFullSharedInviteMessageAndLabeledCode() {
        val invite = ScreenLinkProtocol.createPrivateInvite()
        val url = ScreenLinkProtocol.inviteUrl(invite)
        val sharedMessage = "Entre na minha chamada no ScreenLink (código: DC73A2)\n$url"

        assertEquals(RoomEntry.Invite(invite), ScreenLinkProtocol.parseRoomEntry(sharedMessage))
        assertEquals(
            RoomEntry.Code("DC73A2"),
            ScreenLinkProtocol.parseRoomEntry("Entre na minha chamada no ScreenLink (código: dc73a2)")
        )
        assertEquals(
            RoomEntry.Code("K8M2P4"),
            ScreenLinkProtocol.parseRoomEntry("Sala K8M2P4")
        )
    }

    @Test
    fun websocketUrlConvertsHttpAndHttpsCorrectly() {
        assertEquals(
            "wss://screenlink-jgnx.onrender.com/ws",
            ScreenLinkProtocol.websocketUrl("https://screenlink-jgnx.onrender.com/")
        )
        assertEquals(
            "ws://192.168.15.20:8787/ws",
            ScreenLinkProtocol.websocketUrl("http://192.168.15.20:8787")
        )
    }

    @Test
    fun parseRoomReadyAndPeerSignalMatchesServerContract() {
        val roomReadyJson = """
            {
              "type": "room-ready",
              "roomId": "abc1234567890",
              "joinCode": "K8M2P4",
              "invite": { "roomId": "abc1234567890", "token": "0123456789abcdef0123456789abcdef" },
              "selfId": "11111111-1111-4111-8111-111111111111",
              "leaderId": "11111111-1111-4111-8111-111111111111",
              "maxParticipants": 8,
              "isOwner": true,
              "resumed": false,
              "iceServers": [{ "urls": ["stun:stun.cloudflare.com:3478"] }],
              "participants": [{
                "id": "11111111-1111-4111-8111-111111111111",
                "name": "Mateus",
                "avatar": "orbit",
                "status": "Disponível",
                "device": "mobile",
                "joinedAt": 1700000000000,
                "sharing": false,
                "microphoneEnabled": true,
                "connected": true
              }]
            }
        """.trimIndent()

        val ready = ScreenLinkProtocol.parseServerEvent(roomReadyJson) as? ServerEvent.RoomReady
        assertNotNull(ready)
        assertEquals("K8M2P4", ready!!.joinCode)
        assertEquals(1, ready.participants.size)
        assertEquals("Mateus", ready.participants.first().name)
        assertEquals("stun:stun.cloudflare.com:3478", ready.iceServers.first().urls.first())

        val iceJson = """
            {
              "type": "peer-signal",
              "fromId": "peer-2",
              "kind": "ice-candidate",
              "candidate": { "candidate": "candidate:1 1 UDP 2122252543 192.168.1.2 50000 typ host", "sdpMid": "1", "sdpMLineIndex": 1 }
            }
        """.trimIndent()
        val iceEvent = ScreenLinkProtocol.parseServerEvent(iceJson) as? ServerEvent.PeerIceCandidate
        assertNotNull(iceEvent)
        assertEquals("peer-2", iceEvent!!.fromId)
        assertEquals(1, iceEvent.candidate.sdpMLineIndex)
    }

    @Test
    fun parseDataChannelPayloadsSupportsRawEnvelopeAckAndHistory() {
        val rawMsg = """{"id":"msg-1","senderId":"peer-a","senderName":"Ana","text":"Oi!","sentAt":${System.currentTimeMillis()}}"""
        val ev1 = ScreenLinkProtocol.parseDataChannelPayload(rawMsg, "peer-a", "Ana") as? DataChannelChatEvent.Message
        assertNotNull(ev1)
        assertEquals("Oi!", ev1!!.message.text)

        val ack = ScreenLinkProtocol.parseDataChannelPayload("""{"type":"chat-ack","messageId":"msg-1"}""", "peer-a", "Ana")
        assertEquals(DataChannelChatEvent.Ack("msg-1"), ack)
    }

    @Test
    fun adaptiveBitrateMatchesWebFormula() {
        assertEquals(3.6, ScreenLinkProtocol.adaptiveTargetBitrateMbps(VideoResolution.P720, VideoFps.FPS30, 1, 0), 0.001)
        assertEquals(14.0, ScreenLinkProtocol.adaptiveTargetBitrateMbps(VideoResolution.P1080, VideoFps.FPS60, 1, 0), 0.001)
        assertEquals(9.0, ScreenLinkProtocol.adaptiveTargetBitrateMbps(VideoResolution.P1080, VideoFps.FPS60, 2, 0), 0.001)
    }

    @Test
    fun normalizeAvatarAcceptsPresetsAndValidBoundedDataUrls() {
        assertEquals("nova", ScreenLinkProtocol.normalizeAvatar("nova"))
        assertEquals("orbit", ScreenLinkProtocol.normalizeAvatar("unknown"))

        val validJpeg = "data:image/jpeg;base64,/9j/4AAQSkZJRg=="
        assertEquals(validJpeg, ScreenLinkProtocol.normalizeAvatar(validJpeg))
        assertEquals(validJpeg, ScreenLinkProtocol.normalizeAvatar("  $validJpeg  "))

        val validWebp = "data:image/webp;base64,UklGRh4AAABXRUJQ"
        assertEquals(validWebp, ScreenLinkProtocol.normalizeAvatar(validWebp))

        assertEquals("orbit", ScreenLinkProtocol.normalizeAvatar("data:image/svg+xml;base64,PHN2Zz4="))
        assertEquals("orbit", ScreenLinkProtocol.normalizeAvatar("data:image/jpeg;base64,abc def"))
        val oversized = "data:image/jpeg;base64," + "A".repeat(ScreenLinkProtocol.MAX_AVATAR_DATA_URL_LENGTH)
        assertEquals("orbit", ScreenLinkProtocol.normalizeAvatar(oversized))
    }

    @Test
    fun sdpCodecHelperPrioritizesH264Mode1AndRtx() {
        val sampleSdp = listOf(
            "v=0",
            "m=video 9 UDP/TLS/RTP/SAVPF 96 97 98 99 102 103 104 105",
            "a=rtpmap:96 VP8/90000",
            "a=rtpmap:97 rtx/90000",
            "a=fmtp:97 apt=96",
            "a=rtpmap:98 VP9/90000",
            "a=rtpmap:99 rtx/90000",
            "a=fmtp:99 apt=98",
            "a=rtpmap:102 H264/90000",
            "a=fmtp:102 level-asymmetry-allowed=1;packetization-mode=0;profile-level-id=42001f",
            "a=rtpmap:103 rtx/90000",
            "a=fmtp:103 apt=102",
            "a=rtpmap:104 H264/90000",
            "a=fmtp:104 level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=42e01f",
            "a=rtpmap:105 rtx/90000",
            "a=fmtp:105 apt=104"
        ).joinToString("\r\n")

        val reordered = SdpCodecHelper.preferVideoCodec(sampleSdp, "H264")
        val mLine = reordered.split("\r\n").first { it.startsWith("m=video ") }
        assertTrue(
            "Expected H264 mode=1 (104,105) then mode=0 (102,103) first, got: $mLine",
            mLine == "m=video 9 UDP/TLS/RTP/SAVPF 104 105 102 103 96 97 98 99"
        )
    }
}
