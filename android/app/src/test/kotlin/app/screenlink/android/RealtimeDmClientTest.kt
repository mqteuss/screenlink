package app.screenlink.android

import app.screenlink.android.data.DirectMediaMetadata
import app.screenlink.android.data.IncomingDirectMessage
import app.screenlink.android.data.LocalMessageDatabase
import app.screenlink.android.data.ParsedBroadcastEvent
import app.screenlink.android.data.RealtimeDmClient
import app.screenlink.android.model.MediaAttachment
import app.screenlink.android.model.MediaKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RealtimeDmClientTest {

    @Test
    fun parsePhoenixDmBroadcastFrameExtractsAllFields() {
        val frame = """
            {
              "topic": "realtime:screenlink-dm-inbox:user-2",
              "event": "broadcast",
              "payload": {
                "type": "broadcast",
                "event": "dm",
                "payload": {
                  "id": "msg-123",
                  "senderId": "user-1",
                  "senderName": "Ana",
                  "senderHandle": "ana.silva",
                  "senderAvatar": "nova",
                  "recipientId": "user-2",
                  "text": "Bora entrar na call?",
                  "sentAt": 1734640000000,
                  "replyTo": {
                    "id": "msg-100",
                    "senderName": "João",
                    "text": "Oi!"
                  }
                }
              },
              "ref": null
            }
        """.trimIndent()

        val parsed = RealtimeDmClient.parseIncomingBroadcastFrame(frame)
        assertTrue(parsed is ParsedBroadcastEvent.Dm)
        val dm = (parsed as ParsedBroadcastEvent.Dm).message
        assertEquals("msg-123", dm.id)
        assertEquals("user-1", dm.senderId)
        assertEquals("Ana", dm.senderName)
        assertEquals("ana.silva", dm.senderHandle)
        assertEquals("nova", dm.senderAvatar)
        assertEquals("user-2", dm.recipientId)
        assertEquals("Bora entrar na call?", dm.text)
        assertEquals(1734640000000L, dm.sentAt)
        assertNotNull(dm.replyTo)
        assertEquals("msg-100", dm.replyTo?.id)
        assertEquals("João", dm.replyTo?.senderName)
        assertEquals("Oi!", dm.replyTo?.text)
    }

    @Test
    fun parseMediaDmAllowsBlankTextAndExtractsMetadata() {
        val frame = """
            {
              "topic": "realtime:screenlink-dm-inbox:user-2",
              "event": "broadcast",
              "payload": {
                "type": "broadcast",
                "event": "dm",
                "payload": {
                  "id": "msg-media-1",
                  "senderId": "user-1",
                  "senderName": "Ana",
                  "senderHandle": "ana",
                  "senderAvatar": "orbit",
                  "recipientId": "user-2",
                  "text": "",
                  "sentAt": 1734640000500,
                  "media": {
                    "id": "media-xyz",
                    "kind": "video",
                    "mime": "video/mp4",
                    "name": "clip.mp4",
                    "size": 1048576,
                    "width": 1280,
                    "height": 720,
                    "durationMs": 14500,
                    "totalChunks": 22,
                    "thumbBase64": "data:image/jpeg;base64,/9j/4AAQ"
                  }
                }
              },
              "ref": null
            }
        """.trimIndent()

        val parsed = RealtimeDmClient.parseIncomingBroadcastFrame(frame)
        assertTrue(parsed is ParsedBroadcastEvent.Dm)
        val dm = (parsed as ParsedBroadcastEvent.Dm).message
        assertEquals("", dm.text)
        val media = dm.media
        assertNotNull(media)
        assertEquals("media-xyz", media?.id)
        assertEquals("video", media?.kind)
        assertEquals("video/mp4", media?.mime)
        assertEquals("clip.mp4", media?.name)
        assertEquals(1048576L, media?.size)
        assertEquals(1280, media?.width)
        assertEquals(720, media?.height)
        assertEquals(14500L, media?.durationMs)
        assertEquals(22, media?.totalChunks)
        assertEquals("data:image/jpeg;base64,/9j/4AAQ", media?.thumbBase64)
    }

    @Test
    fun parseMediaChunkFrameExtractsFieldsAndValidatesBounds() {
        val valid = """
            {
              "topic": "realtime:screenlink-dm-inbox:user-2",
              "event": "broadcast",
              "payload": {
                "event": "dm-media-chunk",
                "payload": {
                  "messageId": "msg-media-1",
                  "mediaId": "media-xyz",
                  "senderId": "user-1",
                  "recipientId": "user-2",
                  "index": 0,
                  "total": 3,
                  "dataBase64": "AQIDBA=="
                }
              }
            }
        """.trimIndent()

        val parsed = RealtimeDmClient.parseIncomingBroadcastFrame(valid)
        assertTrue(parsed is ParsedBroadcastEvent.MediaChunk)
        val chunk = (parsed as ParsedBroadcastEvent.MediaChunk).chunk
        assertEquals("msg-media-1", chunk.messageId)
        assertEquals("media-xyz", chunk.mediaId)
        assertEquals("user-1", chunk.senderId)
        assertEquals("user-2", chunk.recipientId)
        assertEquals(0, chunk.index)
        assertEquals(3, chunk.total)
        assertEquals("AQIDBA==", chunk.dataBase64)

        val outOfBounds = valid.replace("\"index\": 0", "\"index\": 3")
        assertNull(RealtimeDmClient.parseIncomingBroadcastFrame(outOfBounds))
    }

    @Test
    fun parseMediaReqReactionAndTypingFrames() {
        val reqFrame = """
            {
              "event": "broadcast",
              "payload": {
                "event": "dm-media-req",
                "payload": {
                  "messageId": "msg-1",
                  "mediaId": "media-1",
                  "senderId": "user-2",
                  "recipientId": "user-1"
                }
              }
            }
        """.trimIndent()
        val req = RealtimeDmClient.parseIncomingBroadcastFrame(reqFrame)
        assertTrue(req is ParsedBroadcastEvent.MediaReq)
        assertEquals("media-1", (req as ParsedBroadcastEvent.MediaReq).req.mediaId)

        val reactFrame = """
            {
              "event": "broadcast",
              "payload": {
                "event": "dm-react",
                "payload": {
                  "messageId": "msg-1",
                  "senderId": "user-2",
                  "recipientId": "user-1",
                  "emoji": "❤️"
                }
              }
            }
        """.trimIndent()
        val react = RealtimeDmClient.parseIncomingBroadcastFrame(reactFrame)
        assertTrue(react is ParsedBroadcastEvent.React)
        assertEquals("❤️", (react as ParsedBroadcastEvent.React).reaction.emoji)

        val typingOnFrame = """
            {
              "event": "broadcast",
              "payload": {
                "event": "dm-typing",
                "payload": {
                  "senderId": "user-2",
                  "recipientId": "user-1",
                  "typing": true
                }
              }
            }
        """.trimIndent()
        val typingOn = RealtimeDmClient.parseIncomingBroadcastFrame(typingOnFrame)
        assertTrue(typingOn is ParsedBroadcastEvent.Typing)
        assertTrue((typingOn as ParsedBroadcastEvent.Typing).typing.typing)
        assertEquals("typing", typingOn.typing.activity)

        val typingOffFrame = typingOnFrame.replace("true", "false")
        val typingOff = RealtimeDmClient.parseIncomingBroadcastFrame(typingOffFrame)
        assertTrue(typingOff is ParsedBroadcastEvent.Typing)
        assertFalse((typingOff as ParsedBroadcastEvent.Typing).typing.typing)

        val recordingFrame = """
            {
              "event": "broadcast",
              "payload": {
                "event": "dm-typing",
                "payload": {
                  "senderId": "user-2",
                  "recipientId": "user-1",
                  "typing": true,
                  "activity": "recording"
                }
              }
            }
        """.trimIndent()
        val recording = RealtimeDmClient.parseIncomingBroadcastFrame(recordingFrame)
        assertTrue(recording is ParsedBroadcastEvent.Typing)
        val recEvent = (recording as ParsedBroadcastEvent.Typing).typing
        assertTrue(recEvent.typing)
        assertEquals("recording", recEvent.activity)
    }

    @Test
    fun parsePhoenixDmAckBroadcastFrameExtractsAck() {
        val frame = """
            {
              "topic": "realtime:screenlink-dm-inbox:user-1",
              "event": "broadcast",
              "payload": {
                "type": "broadcast",
                "event": "dm-ack",
                "payload": {
                  "messageId": "msg-123",
                  "senderId": "user-2",
                  "recipientId": "user-1"
                }
              },
              "ref": null
            }
        """.trimIndent()

        val parsed = RealtimeDmClient.parseIncomingBroadcastFrame(frame)
        assertTrue(parsed is ParsedBroadcastEvent.Ack)
        val ack = (parsed as ParsedBroadcastEvent.Ack).ack
        assertEquals("msg-123", ack.messageId)
        assertEquals("user-2", ack.senderId)
        assertEquals("user-1", ack.recipientId)
    }

    @Test
    fun parseIgnoresNonBroadcastAndIncompleteFrames() {
        val reply = """{"topic":"phoenix","event":"phx_reply","payload":{"status":"ok","response":{}},"ref":"1"}"""
        assertNull(RealtimeDmClient.parseIncomingBroadcastFrame(reply))

        val missingText = """{"topic":"realtime:screenlink-dm-inbox:u2","event":"broadcast","payload":{"event":"dm","payload":{"id":"m1","senderId":"u1"}}}"""
        assertNull(RealtimeDmClient.parseIncomingBroadcastFrame(missingText))

        val missingAckId = """{"topic":"realtime:screenlink-dm-inbox:u1","event":"broadcast","payload":{"event":"dm-ack","payload":{"senderId":"u2"}}}"""
        assertNull(RealtimeDmClient.parseIncomingBroadcastFrame(missingAckId))

        assertNull(RealtimeDmClient.parseIncomingBroadcastFrame("{invalid json"))
    }

    @Test
    fun topicAndConversationIdAndPreviewHelpersMatchContract() {
        assertEquals("screenlink-dm-inbox:abc-123", RealtimeDmClient.inboxTopic("abc-123"))
        assertEquals("realtime:screenlink-dm-inbox:abc-123", RealtimeDmClient.phoenixTopic("abc-123"))
        assertEquals("dm:peer-42", LocalMessageDatabase.dmConversationId("peer-42"))
        assertEquals("room:K8M2P4", LocalMessageDatabase.roomConversationId("K8M2P4"))

        val photo = MediaAttachment(id = "m1", kind = MediaKind.IMAGE, mime = "image/jpeg")
        val video = MediaAttachment(id = "m2", kind = MediaKind.VIDEO, mime = "video/mp4")
        val audio = MediaAttachment(id = "m3", kind = MediaKind.AUDIO, mime = "audio/mp4")
        assertEquals("📷 Foto", LocalMessageDatabase.computeMessagePreview("", photo))
        assertEquals("🎬 Vídeo", LocalMessageDatabase.computeMessagePreview("", video))
        assertEquals("🎤 Áudio", LocalMessageDatabase.computeMessagePreview("", audio))
        assertEquals("legenda", LocalMessageDatabase.computeMessagePreview("legenda", video))
        assertEquals("ouve isso", LocalMessageDatabase.computeMessagePreview("ouve isso", audio))
    }

    @Test
    fun parseAudioDmFramesFromPcAndAndroid() {
        val pcFrame = """
            {
              "topic": "realtime:screenlink-dm-inbox:user-2",
              "event": "broadcast",
              "payload": {
                "type": "broadcast",
                "event": "dm",
                "payload": {
                  "id": "msg-audio-pc",
                  "senderId": "user-1",
                  "senderName": "Ana",
                  "senderHandle": "ana",
                  "senderAvatar": "orbit",
                  "recipientId": "user-2",
                  "text": "",
                  "sentAt": 1734640002000,
                  "media": {
                    "id": "aud-pc-1",
                    "kind": "audio",
                    "mime": "audio/webm;codecs=opus",
                    "name": "voice.webm",
                    "size": 49152,
                    "durationMs": 12400,
                    "totalChunks": 1
                  }
                }
              },
              "ref": null
            }
        """.trimIndent()

        val parsedPc = RealtimeDmClient.parseIncomingBroadcastFrame(pcFrame)
        assertTrue(parsedPc is ParsedBroadcastEvent.Dm)
        val dmPc = (parsedPc as ParsedBroadcastEvent.Dm).message
        assertEquals("", dmPc.text)
        assertNotNull(dmPc.media)
        assertEquals("audio", dmPc.media?.kind)
        assertEquals("audio/webm;codecs=opus", dmPc.media?.mime)
        assertEquals("voice.webm", dmPc.media?.name)
        assertEquals(49152L, dmPc.media?.size)
        assertEquals(12400L, dmPc.media?.durationMs)
        assertEquals(1, dmPc.media?.totalChunks)

        val androidFrame = """
            {
              "topic": "realtime:screenlink-dm-inbox:user-1",
              "event": "broadcast",
              "payload": {
                "type": "broadcast",
                "event": "dm",
                "payload": {
                  "id": "msg-audio-and",
                  "senderId": "user-2",
                  "senderName": "João",
                  "senderHandle": "joao",
                  "senderAvatar": "nova",
                  "recipientId": "user-1",
                  "text": "",
                  "sentAt": 1734640003000,
                  "media": {
                    "id": "aud-and-1",
                    "kind": "audio",
                    "mime": "audio/mp4",
                    "name": "audio.m4a",
                    "size": 84200,
                    "durationMs": 14000,
                    "totalChunks": 2
                  }
                }
              },
              "ref": null
            }
        """.trimIndent()

        val parsedAnd = RealtimeDmClient.parseIncomingBroadcastFrame(androidFrame)
        assertTrue(parsedAnd is ParsedBroadcastEvent.Dm)
        val dmAnd = (parsedAnd as ParsedBroadcastEvent.Dm).message
        assertNotNull(dmAnd.media)
        assertEquals("audio", dmAnd.media?.kind)
        assertEquals("audio/mp4", dmAnd.media?.mime)
        assertEquals("audio.m4a", dmAnd.media?.name)
        assertEquals(84200L, dmAnd.media?.size)
        assertEquals(14000L, dmAnd.media?.durationMs)
        assertEquals(2, dmAnd.media?.totalChunks)
    }

    @Test
    fun buildBroadcastBodyMatchesSupabaseRestFormat() {
        val payload = buildJsonObject {
            put("id", "m1")
            put("text", "oi")
        }
        val body = RealtimeDmClient.buildBroadcastBody("screenlink-dm-inbox:u2", "dm", payload)
        val root = Json.parseToJsonElement(body).jsonObject
        val first = root["messages"]?.jsonArray?.firstOrNull()?.jsonObject
        assertNotNull(first)
        assertEquals("screenlink-dm-inbox:u2", first!!["topic"]?.jsonPrimitive?.content)
        assertEquals("dm", first["event"]?.jsonPrimitive?.content)
        assertEquals("oi", first["payload"]?.jsonObject?.get("text")?.jsonPrimitive?.content)
    }

    @Test
    fun parseAvatarUpdateAndRequestFrames() {
        val dataUrl = "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/"
        val avatarFrame = """
            {
              "topic": "realtime:screenlink-dm-inbox:user-2",
              "event": "broadcast",
              "payload": {
                "type": "broadcast",
                "event": "dm-avatar",
                "payload": {
                  "senderId": "user-1",
                  "recipientId": "user-2",
                  "avatar": "$dataUrl",
                  "updatedAt": 1734640001234
                }
              }
            }
        """.trimIndent()
        val parsedAvatar = RealtimeDmClient.parseIncomingBroadcastFrame(avatarFrame)
        assertTrue(parsedAvatar is ParsedBroadcastEvent.Avatar)
        val update = (parsedAvatar as ParsedBroadcastEvent.Avatar).update
        assertEquals("user-1", update.senderId)
        assertEquals("user-2", update.recipientId)
        assertEquals(dataUrl, update.avatar)
        assertEquals(1734640001234L, update.updatedAt)

        val presetResetFrame = avatarFrame.replace(dataUrl, "orbit")
        val parsedReset = RealtimeDmClient.parseIncomingBroadcastFrame(presetResetFrame)
        assertTrue(parsedReset is ParsedBroadcastEvent.Avatar)
        assertEquals("orbit", (parsedReset as ParsedBroadcastEvent.Avatar).update.avatar)

        val invalidDataUrlFrame = avatarFrame.replace(dataUrl, "data:image/svg+xml;base64,PHN2Zz4=")
        assertNull(RealtimeDmClient.parseIncomingBroadcastFrame(invalidDataUrlFrame))

        val avatarReqFrame = """
            {
              "event": "broadcast",
              "payload": {
                "event": "dm-avatar-req",
                "payload": {
                  "senderId": "user-2",
                  "recipientId": "user-1"
                }
              }
            }
        """.trimIndent()
        val parsedReq = RealtimeDmClient.parseIncomingBroadcastFrame(avatarReqFrame)
        assertTrue(parsedReq is ParsedBroadcastEvent.AvatarRequest)
        val req = (parsedReq as ParsedBroadcastEvent.AvatarRequest).req
        assertEquals("user-2", req.senderId)
        assertEquals("user-1", req.recipientId)
    }

    @Test
    fun reactionsJsonRoundTrip() {
        val original = mapOf(
            "❤️" to listOf("u1", "u2"),
            "🔥" to listOf("u1")
        )
        val serialized = LocalMessageDatabase.serializeReactionsJson(original)
        val parsed = LocalMessageDatabase.parseReactionsJson(serialized)
        assertEquals(original, parsed)
    }

    @Test
    fun mediaRelayFieldsSerializeParseAndRejectUnsafePaths() {
        val validPath = "recipient_123456/sender_654321/m-123456-abc.bin"
        val msg = IncomingDirectMessage(
            id = "msg-relay-1",
            senderId = "sender_654321",
            senderName = "Ana",
            senderHandle = "ana",
            senderAvatar = "orbit",
            recipientId = "recipient_123456",
            text = "",
            sentAt = 1734640005000L,
            media = DirectMediaMetadata(
                id = "m-123456-abc",
                kind = "image",
                mime = "image/jpeg",
                name = "foto.jpg",
                size = 2048L,
                width = 800,
                height = 600,
                durationMs = 0L,
                totalChunks = 1,
                relayPath = validPath,
                relayKeyB64 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                relayIvB64 = "BBBBBBBBBBBBBBBB"
            )
        )

        val payload = RealtimeDmClient.buildDmPayload("recipient_123456", msg)
        val parsed = RealtimeDmClient.parseEventPayload(RealtimeDmClient.EVENT_DM, payload)
        assertTrue(parsed is ParsedBroadcastEvent.Dm)
        val parsedMedia = (parsed as ParsedBroadcastEvent.Dm).message.media
        assertNotNull(parsedMedia)
        assertEquals(validPath, parsedMedia?.relayPath)
        assertEquals("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", parsedMedia?.relayKeyB64)
        assertEquals("BBBBBBBBBBBBBBBB", parsedMedia?.relayIvB64)

        val traversalFrame = """
            {
              "event": "broadcast",
              "payload": {
                "event": "dm",
                "payload": {
                  "id": "msg-bad-path",
                  "senderId": "sender_654321",
                  "recipientId": "recipient_123456",
                  "text": "",
                  "media": {
                    "id": "m-bad",
                    "kind": "image",
                    "mime": "image/jpeg",
                    "relayPath": "../../secret/file.bin",
                    "relayKeyB64": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                    "relayIvB64": "BBBBBBBBBBBBBBBB"
                  }
                }
              }
            }
        """.trimIndent()
        val parsedBad = RealtimeDmClient.parseIncomingBroadcastFrame(traversalFrame)
        assertTrue(parsedBad is ParsedBroadcastEvent.Dm)
        val badMedia = (parsedBad as ParsedBroadcastEvent.Dm).message.media
        assertNotNull(badMedia)
        assertNull(badMedia?.relayPath)
        assertNull(badMedia?.relayKeyB64)
        assertNull(badMedia?.relayIvB64)
    }
}
