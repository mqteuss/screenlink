package app.screenlink.android.data

import android.content.Context
import android.util.Log
import app.screenlink.android.model.CloudProfile
import app.screenlink.android.model.FriendEntry
import app.screenlink.android.model.FriendRequestEntry
import app.screenlink.android.model.IncomingRoomInvite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit

data class AuthActionResult(
    val signedIn: Boolean = false,
    val needsEmailConfirmation: Boolean = false,
    val error: String? = null
)

data class FriendActionResult(
    val ok: Boolean,
    val message: String
)

data class FriendsSnapshotData(
    val friends: List<FriendEntry> = emptyList(),
    val incomingRequests: List<FriendRequestEntry> = emptyList(),
    val outgoingRequests: List<FriendRequestEntry> = emptyList(),
    val incomingInvites: List<IncomingRoomInvite> = emptyList()
)

data class RemoteE2eeDevice(
    val deviceId: String,
    val publicKeySpki: String
)

data class RelayQueueRow(
    val id: String,
    val senderId: String,
    val recipientId: String,
    val recipientDeviceId: String,
    val messageId: String,
    val epkSpki: String,
    val ivB64: String,
    val ciphertextB64: String,
    val createdAt: String
)

class SupabaseRepository(context: Context) {

    private data class StoredSession(
        val accessToken: String,
        val refreshToken: String,
        val expiresAtSec: Long,
        val userId: String,
        val email: String
    )

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val mediaClient = client.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var session: StoredSession? = loadSession()

    val isSignedIn: Boolean get() = session != null
    val currentUserId: String? get() = session?.userId

    suspend fun currentAccessToken(): String? = withContext(Dispatchers.IO) {
        validSession()?.accessToken
    }

    fun normalizeUsername(raw: String): String =
        raw.trim().removePrefix("@").lowercase().replace(Regex("[^a-z0-9._]"), "").take(24)

    fun isValidUsername(username: String): Boolean = USERNAME_REGEX.matches(username)

    suspend fun signUp(
        email: String,
        password: String,
        username: String,
        displayName: String,
        avatar: String,
        statusText: String
    ): AuthActionResult = withContext(Dispatchers.IO) {
        val cleanUser = normalizeUsername(username)
        if (!isValidUsername(cleanUser)) {
            return@withContext AuthActionResult(error = "Use de 3 a 24 caracteres no @usuario (letras, números, ponto ou _).")
        }
        val cleanEmail = email.trim().lowercase()
        if (!cleanEmail.contains("@")) {
            return@withContext AuthActionResult(error = "Digite um e-mail válido.")
        }
        if (password.length < 6) {
            return@withContext AuthActionResult(error = "A senha deve ter pelo menos 6 caracteres.")
        }

        val body = buildJsonObject {
            put("email", cleanEmail)
            put("password", password)
            put("data", buildJsonObject {
                put("username", cleanUser)
                put("display_name", displayName.trim().take(28).ifBlank { cleanUser })
                put("avatar", sanitizeCloudAvatar(avatar))
                put("status_text", statusText.trim().take(64).ifBlank { "Disponível" })
            })
        }.toString()

        val (code, raw) = executeRaw("POST", "$SUPABASE_URL/auth/v1/signup", body, accessToken = null)
        if (code !in 200..299) {
            return@withContext AuthActionResult(error = translateError(extractErrorMessage(raw)))
        }
        val obj = parseObj(raw)
        val parsedSession = parseSessionFromAuthResponse(obj, cleanEmail)
        if (parsedSession != null) {
            saveSession(parsedSession)
            ensureOwnProfile(cleanUser, displayName, avatar, statusText)
            AuthActionResult(signedIn = true)
        } else {
            AuthActionResult(signedIn = false, needsEmailConfirmation = true)
        }
    }

    suspend fun signIn(email: String, password: String): AuthActionResult = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase()
        val body = buildJsonObject {
            put("email", cleanEmail)
            put("password", password)
        }.toString()

        val (code, raw) = executeRaw("POST", "$SUPABASE_URL/auth/v1/token?grant_type=password", body, accessToken = null)
        if (code !in 200..299) {
            return@withContext AuthActionResult(error = translateError(extractErrorMessage(raw)))
        }
        val parsed = parseSessionFromAuthResponse(parseObj(raw), cleanEmail)
            ?: return@withContext AuthActionResult(error = "Não foi possível iniciar sessão.")
        saveSession(parsed)
        AuthActionResult(signedIn = true)
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        val token = session?.accessToken
        clearSession()
        if (!token.isNullOrBlank()) {
            runCatching { executeRaw("POST", "$SUPABASE_URL/auth/v1/logout", "{}", accessToken = token) }
        }
    }

    suspend fun ensureOwnProfile(
        preferredUsername: String? = null,
        displayName: String = "Você",
        avatar: String = "orbit",
        statusText: String = "Disponível"
    ): CloudProfile? = withContext(Dispatchers.IO) {
        val active = validSession() ?: return@withContext null
        val url = "$SUPABASE_URL/rest/v1/profiles?select=id,username,display_name,avatar,status_text,last_seen_at&id=eq.${enc(active.userId)}"
        val (code, raw) = executeRaw("GET", url, null, active.accessToken)
        if (code in 200..299) {
            val existing = parseArr(raw)?.firstOrNull()?.let { parseProfile(it.jsonObject) }
            if (existing != null) return@withContext existing
        }

        val fallback = "user_${active.userId.replace("-", "").take(8)}"
        val candidate = preferredUsername?.let(::normalizeUsername)?.takeIf(::isValidUsername) ?: fallback
        val upsertBody = buildJsonObject {
            put("id", active.userId)
            put("username", candidate)
            put("display_name", displayName.trim().take(28).ifBlank { candidate })
            put("avatar", sanitizeCloudAvatar(avatar))
            put("status_text", statusText.trim().take(64).ifBlank { "Disponível" })
            put("last_seen_at", Instant.now().toString())
        }.toString()

        val (upCode, upRaw) = executeRaw(
            method = "POST",
            url = "$SUPABASE_URL/rest/v1/profiles?on_conflict=id",
            body = upsertBody,
            accessToken = active.accessToken,
            extraHeaders = mapOf("Prefer" to "resolution=merge-duplicates,return=representation")
        )
        if (upCode in 200..299) {
            parseArr(upRaw)?.firstOrNull()?.let { parseProfile(it.jsonObject) }
        } else null
    }

    suspend fun syncOwnProfile(displayName: String, avatar: String, statusText: String): CloudProfile? = withContext(Dispatchers.IO) {
        val active = validSession() ?: return@withContext null
        val body = buildJsonObject {
            put("display_name", displayName.trim().take(28).ifBlank { "Você" })
            put("avatar", sanitizeCloudAvatar(avatar))
            put("status_text", statusText.trim().take(64).ifBlank { "Disponível" })
            put("last_seen_at", Instant.now().toString())
        }.toString()
        val (code, raw) = executeRaw(
            method = "PATCH",
            url = "$SUPABASE_URL/rest/v1/profiles?id=eq.${enc(active.userId)}",
            body = body,
            accessToken = active.accessToken,
            extraHeaders = mapOf("Prefer" to "return=representation")
        )
        if (code in 200..299) parseArr(raw)?.firstOrNull()?.let { parseProfile(it.jsonObject) } else null
    }

    suspend fun touchHeartbeat() = withContext(Dispatchers.IO) {
        val active = validSession() ?: return@withContext
        val body = buildJsonObject {
            put("last_seen_at", Instant.now().toString())
        }.toString()
        executeRaw("PATCH", "$SUPABASE_URL/rest/v1/profiles?id=eq.${enc(active.userId)}", body, active.accessToken)
    }

    suspend fun fetchFriendsSnapshot(): FriendsSnapshotData? = withContext(Dispatchers.IO) {
        val active = validSession() ?: return@withContext null
        val uid = active.userId

        val fUrl = "$SUPABASE_URL/rest/v1/friendships?select=id,requester_id,addressee_id,status,created_at,updated_at" +
            "&or=(requester_id.eq.${enc(uid)},addressee_id.eq.${enc(uid)})&order=updated_at.desc"
        val nowIso = Instant.now().toString()
        val iUrl = "$SUPABASE_URL/rest/v1/room_invites?select=id,sender_id,recipient_id,room_id,room_token,join_code,status,created_at,expires_at" +
            "&recipient_id=eq.${enc(uid)}&status=eq.pending&expires_at=gt.${enc(nowIso)}&order=created_at.desc&limit=12"

        val (fCode, fRaw) = executeRaw("GET", fUrl, null, active.accessToken)
        val (iCode, iRaw) = executeRaw("GET", iUrl, null, active.accessToken)
        if (fCode !in 200..299 || iCode !in 200..299) return@withContext null

        val fRows = parseArr(fRaw)?.mapNotNull { runCatching { it.jsonObject }.getOrNull() }.orEmpty()
        val iRows = parseArr(iRaw)?.mapNotNull { runCatching { it.jsonObject }.getOrNull() }.orEmpty()

        val relatedIds = linkedSetOf<String>()
        for (row in fRows) {
            val req = row.str("requester_id") ?: continue
            val addr = row.str("addressee_id") ?: continue
            relatedIds.add(if (req == uid) addr else req)
        }
        for (inv in iRows) {
            inv.str("sender_id")?.let { relatedIds.add(it) }
        }

        val profiles = mutableMapOf<String, CloudProfile>()
        if (relatedIds.isNotEmpty()) {
            val inList = relatedIds.joinToString(",")
            val pUrl = "$SUPABASE_URL/rest/v1/profiles?select=id,username,display_name,avatar,status_text,last_seen_at&id=in.(${enc(inList)})"
            val (pCode, pRaw) = executeRaw("GET", pUrl, null, active.accessToken)
            if (pCode in 200..299) {
                parseArr(pRaw)?.forEach { elem ->
                    runCatching { parseProfile(elem.jsonObject) }.getOrNull()?.let { profiles[it.id] = it }
                }
            }
        }

        val nowMs = System.currentTimeMillis()
        val friends = mutableListOf<FriendEntry>()
        val incoming = mutableListOf<FriendRequestEntry>()
        val outgoing = mutableListOf<FriendRequestEntry>()

        for (row in fRows) {
            val id = row.str("id") ?: continue
            val req = row.str("requester_id") ?: continue
            val addr = row.str("addressee_id") ?: continue
            val status = row.str("status") ?: continue
            val otherId = if (req == uid) addr else req
            val prof = profiles[otherId] ?: continue

            if (status == "accepted") {
                val online = (nowMs - prof.lastSeenAtMs) in 0..ONLINE_WINDOW_MS
                friends.add(FriendEntry(friendshipId = id, profile = prof, online = online))
            } else if (addr == uid) {
                incoming.add(FriendRequestEntry(friendshipId = id, incoming = true, profile = prof))
            } else {
                outgoing.add(FriendRequestEntry(friendshipId = id, incoming = false, profile = prof))
            }
        }

        friends.sortWith(compareByDescending<FriendEntry> { it.online }.thenBy { it.profile.displayName.lowercase() })

        val invites = iRows.mapNotNull { inv ->
            val id = inv.str("id") ?: return@mapNotNull null
            val senderId = inv.str("sender_id") ?: return@mapNotNull null
            val roomId = inv.str("room_id") ?: return@mapNotNull null
            val roomToken = inv.str("room_token") ?: return@mapNotNull null
            IncomingRoomInvite(
                id = id,
                senderId = senderId,
                senderProfile = profiles[senderId],
                roomId = roomId,
                roomToken = roomToken,
                joinCode = inv.str("join_code") ?: "",
                createdAtMs = inv.str("created_at")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L,
                expiresAtMs = inv.str("expires_at")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
            )
        }

        FriendsSnapshotData(
            friends = friends,
            incomingRequests = incoming,
            outgoingRequests = outgoing,
            incomingInvites = invites
        )
    }

    suspend fun sendFriendRequestByUsername(rawUsername: String): FriendActionResult = withContext(Dispatchers.IO) {
        val active = validSession() ?: return@withContext FriendActionResult(false, "Entre na sua conta primeiro.")
        val clean = normalizeUsername(rawUsername)
        if (!isValidUsername(clean)) {
            return@withContext FriendActionResult(false, "Digite um @usuario válido (ex.: joao.silva).")
        }

        val lookupUrl = "$SUPABASE_URL/rest/v1/profiles?select=id,username,display_name&username=ilike.${enc(clean)}&limit=1"
        val (lCode, lRaw) = executeRaw("GET", lookupUrl, null, active.accessToken)
        if (lCode !in 200..299) {
            return@withContext FriendActionResult(false, "Não foi possível buscar este usuário agora.")
        }
        val target = parseArr(lRaw)?.firstOrNull()?.let { runCatching { it.jsonObject }.getOrNull() }
            ?: return@withContext FriendActionResult(false, "Usuário @$clean não encontrado.")
        val targetId = target.str("id") ?: return@withContext FriendActionResult(false, "Usuário @$clean não encontrado.")
        val targetHandle = target.str("username") ?: clean
        if (targetId == active.userId) {
            return@withContext FriendActionResult(false, "Você não pode adicionar a si mesmo.")
        }

        val pairUrl = "$SUPABASE_URL/rest/v1/friendships?select=id,requester_id,addressee_id,status" +
            "&or=(and(requester_id.eq.${enc(active.userId)},addressee_id.eq.${enc(targetId)}),and(requester_id.eq.${enc(targetId)},addressee_id.eq.${enc(active.userId)}))&limit=1"
        val (pCode, pRaw) = executeRaw("GET", pairUrl, null, active.accessToken)
        if (pCode in 200..299) {
            val existing = parseArr(pRaw)?.firstOrNull()?.let { runCatching { it.jsonObject }.getOrNull() }
            if (existing != null) {
                val status = existing.str("status")
                val existingId = existing.str("id")
                if (status == "accepted") {
                    return@withContext FriendActionResult(false, "@$targetHandle já está na sua lista de amigos.")
                }
                if (existing.str("addressee_id") == active.userId && existingId != null) {
                    acceptFriendRequest(existingId)
                    return@withContext FriendActionResult(true, "Você e @$targetHandle agora são amigos!")
                }
                return@withContext FriendActionResult(false, "Pedido já enviado para @$targetHandle.")
            }
        }

        val body = buildJsonObject {
            put("requester_id", active.userId)
            put("addressee_id", targetId)
            put("status", "pending")
        }.toString()
        val (code, raw) = executeRaw("POST", "$SUPABASE_URL/rest/v1/friendships", body, active.accessToken)
        if (code in 200..299) {
            FriendActionResult(true, "Pedido enviado para @$targetHandle.")
        } else {
            FriendActionResult(false, translateError(extractErrorMessage(raw)))
        }
    }

    suspend fun acceptFriendRequest(friendshipId: String): Boolean = withContext(Dispatchers.IO) {
        val active = validSession() ?: return@withContext false
        val body = buildJsonObject { put("status", "accepted") }.toString()
        val (code, _) = executeRaw("PATCH", "$SUPABASE_URL/rest/v1/friendships?id=eq.${enc(friendshipId)}", body, active.accessToken)
        code in 200..299
    }

    suspend fun removeFriendship(friendshipId: String): Boolean = withContext(Dispatchers.IO) {
        val active = validSession() ?: return@withContext false
        val (code, _) = executeRaw("DELETE", "$SUPABASE_URL/rest/v1/friendships?id=eq.${enc(friendshipId)}", null, active.accessToken)
        code in 200..299
    }

    suspend fun sendDirectRoomInvite(
        recipientId: String,
        roomId: String,
        roomToken: String,
        joinCode: String,
        expectedAccountId: String
    ): Boolean = withContext(Dispatchers.IO) {
        val active = validSession() ?: return@withContext false
        if (active.userId != expectedAccountId) return@withContext false
        val body = buildJsonObject {
            put("sender_id", active.userId)
            put("recipient_id", recipientId)
            put("room_id", roomId)
            put("room_token", roomToken)
            put("join_code", joinCode)
            put("status", "pending")
        }.toString()
        val (code, _) = executeRaw("POST", "$SUPABASE_URL/rest/v1/room_invites", body, active.accessToken)
        code in 200..299
    }

    suspend fun respondToRoomInvite(inviteId: String, status: String, expectedAccountId: String): Boolean =
        withContext(Dispatchers.IO) {
            val active = validSession() ?: return@withContext false
            if (active.userId != expectedAccountId) return@withContext false
            val body = buildJsonObject { put("status", status) }.toString()
            val (code, payload) = executeRaw(
                method = "PATCH",
                url = "$SUPABASE_URL/rest/v1/room_invites?id=eq.${enc(inviteId)}&recipient_id=eq.${enc(active.userId)}&select=id",
                body = body,
                accessToken = active.accessToken,
                extraHeaders = mapOf("Prefer" to "return=representation")
            )
            code in 200..299 && parseArr(payload).orEmpty().any {
                (it as? JsonObject)?.str("id") == inviteId
            }
        }

    suspend fun registerE2eeDevice(deviceId: String, publicKeySpki: String): Boolean = withContext(Dispatchers.IO) {
        val active = validSession() ?: return@withContext false
        if (deviceId.isBlank() || publicKeySpki.isBlank()) return@withContext false
        val body = buildJsonObject {
            put("user_id", active.userId)
            put("device_id", deviceId)
            put("public_key_spki", publicKeySpki)
            put("platform", "android")
            put("updated_at", Instant.now().toString())
        }.toString()
        val (code, _) = executeRaw(
            method = "POST",
            url = "$SUPABASE_URL/rest/v1/user_e2ee_devices?on_conflict=user_id,device_id",
            body = body,
            accessToken = active.accessToken,
            extraHeaders = mapOf("Prefer" to "resolution=merge-duplicates,return=minimal")
        )
        code in 200..299
    }

    suspend fun fetchRecipientE2eeDevices(recipientId: String): List<RemoteE2eeDevice> = withContext(Dispatchers.IO) {
        val active = validSession() ?: return@withContext emptyList()
        if (recipientId.isBlank()) return@withContext emptyList()
        val url = "$SUPABASE_URL/rest/v1/user_e2ee_devices?user_id=eq.${enc(recipientId)}" +
            "&select=device_id,public_key_spki&order=updated_at.desc&limit=10"
        val (code, raw) = executeRaw("GET", url, null, active.accessToken)
        if (code !in 200..299) return@withContext emptyList()
        parseArr(raw)?.mapNotNull { elem ->
            val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
            val deviceId = obj.str("device_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val pub = obj.str("public_key_spki")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            RemoteE2eeDevice(deviceId = deviceId, publicKeySpki = pub)
        }.orEmpty()
    }

    suspend fun enqueueEncryptedRelayRows(rows: List<JsonObject>): Boolean = withContext(Dispatchers.IO) {
        if (rows.isEmpty()) return@withContext false
        val active = validSession() ?: return@withContext false
        val body = JsonArray(rows).toString()
        val (code, _) = executeRaw(
            method = "POST",
            url = "$SUPABASE_URL/rest/v1/dm_relay_queue?on_conflict=recipient_id,recipient_device_id,message_id",
            body = body,
            accessToken = active.accessToken,
            extraHeaders = mapOf("Prefer" to "resolution=ignore-duplicates,return=minimal")
        )
        code in 200..299
    }

    suspend fun fetchPendingRelayRows(recipientDeviceId: String): List<RelayQueueRow> = withContext(Dispatchers.IO) {
        val active = validSession() ?: return@withContext emptyList()
        if (recipientDeviceId.isBlank()) return@withContext emptyList()
        val url = "$SUPABASE_URL/rest/v1/dm_relay_queue?recipient_id=eq.${enc(active.userId)}" +
            "&recipient_device_id=eq.${enc(recipientDeviceId)}" +
            "&select=id,sender_id,recipient_id,recipient_device_id,message_id,epk_spki,iv_b64,ciphertext_b64,created_at" +
            "&order=created_at.asc&limit=100"
        val (code, raw) = executeRaw("GET", url, null, active.accessToken)
        if (code !in 200..299) return@withContext emptyList()
        parseArr(raw)?.mapNotNull { elem ->
            val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
            val id = obj.str("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val senderId = obj.str("sender_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val recipientId = obj.str("recipient_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val devId = obj.str("recipient_device_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val messageId = obj.str("message_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val epkSpki = obj.str("epk_spki")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val ivB64 = obj.str("iv_b64")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val ciphertextB64 = obj.str("ciphertext_b64")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            RelayQueueRow(
                id = id,
                senderId = senderId,
                recipientId = recipientId,
                recipientDeviceId = devId,
                messageId = messageId,
                epkSpki = epkSpki,
                ivB64 = ivB64,
                ciphertextB64 = ciphertextB64,
                createdAt = obj.str("created_at").orEmpty()
            )
        }.orEmpty()
    }

    suspend fun deleteRelayRowsByIds(ids: List<String>) = withContext(Dispatchers.IO) {
        val clean = ids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return@withContext
        val active = validSession() ?: return@withContext
        clean.chunked(50).forEach { batch ->
            val inList = batch.joinToString(",")
            executeRaw(
                method = "DELETE",
                url = "$SUPABASE_URL/rest/v1/dm_relay_queue?id=in.(${enc(inList)})",
                body = null,
                accessToken = active.accessToken
            )
        }
    }

    suspend fun deleteRelayRowByMessageId(recipientDeviceId: String, messageId: String) = withContext(Dispatchers.IO) {
        if (recipientDeviceId.isBlank() || messageId.isBlank()) return@withContext
        val active = validSession() ?: return@withContext
        executeRaw(
            method = "DELETE",
            url = "$SUPABASE_URL/rest/v1/dm_relay_queue?recipient_id=eq.${enc(active.userId)}" +
                "&recipient_device_id=eq.${enc(recipientDeviceId)}&message_id=eq.${enc(messageId)}",
            body = null,
            accessToken = active.accessToken
        )
    }

    suspend fun uploadEncryptedMediaRelay(
        recipientId: String,
        mediaId: String,
        encryptedBytes: ByteArray
    ): String? = withContext(Dispatchers.IO) {
        val active = validSession() ?: return@withContext null
        val relayPath = "$recipientId/${active.userId}/$mediaId.bin"
        if (!RealtimeDmClient.MEDIA_RELAY_PATH_REGEX.matches(relayPath)) {
            Log.w(TAG, "Invalid media relay path rejected: $relayPath")
            return@withContext null
        }
        runCatching {
            val req = Request.Builder()
                .url("$SUPABASE_URL/storage/v1/object/$MEDIA_RELAY_BUCKET/$relayPath")
                .header("apikey", SUPABASE_PUBLISHABLE_KEY)
                .header("Authorization", "Bearer ${active.accessToken}")
                .header("x-upsert", "true")
                .post(encryptedBytes.toRequestBody(OCTET_STREAM_MEDIA_TYPE))
                .build()
            mediaClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    relayPath
                } else {
                    Log.w(TAG, "Media relay upload failed HTTP ${resp.code}")
                    null
                }
            }
        }.getOrElse { err ->
            Log.w(TAG, "Media relay upload error: ${err.message}")
            null
        }
    }

    suspend fun downloadEncryptedMediaRelay(
        relayPath: String,
        onProgress: (Float) -> Unit = {}
    ): ByteArray? = withContext(Dispatchers.IO) {
        if (!RealtimeDmClient.MEDIA_RELAY_PATH_REGEX.matches(relayPath)) return@withContext null
        val active = validSession() ?: return@withContext null
        runCatching {
            val req = Request.Builder()
                .url("$SUPABASE_URL/storage/v1/object/authenticated/$MEDIA_RELAY_BUCKET/$relayPath")
                .header("apikey", SUPABASE_PUBLISHABLE_KEY)
                .header("Authorization", "Bearer ${active.accessToken}")
                .get()
                .build()
            mediaClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "Media relay download failed HTTP ${resp.code}")
                    return@use null
                }
                val body = resp.body ?: return@use null
                val contentLength = body.contentLength()
                val out = ByteArrayOutputStream(if (contentLength > 0) contentLength.toInt().coerceAtMost(16 * 1024 * 1024) else 32 * 1024)
                val buf = ByteArray(16 * 1024)
                var downloaded = 0L
                body.byteStream().use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        downloaded += read
                        if (contentLength > 0L) {
                            onProgress((downloaded.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
                out.toByteArray()
            }
        }.getOrElse { err ->
            Log.w(TAG, "Media relay download error: ${err.message}")
            null
        }
    }

    suspend fun deleteEncryptedMediaRelay(relayPath: String) = withContext(Dispatchers.IO) {
        if (!RealtimeDmClient.MEDIA_RELAY_PATH_REGEX.matches(relayPath)) return@withContext
        val active = validSession() ?: return@withContext
        runCatching {
            val req = Request.Builder()
                .url("$SUPABASE_URL/storage/v1/object/$MEDIA_RELAY_BUCKET/$relayPath")
                .header("apikey", SUPABASE_PUBLISHABLE_KEY)
                .header("Authorization", "Bearer ${active.accessToken}")
                .delete()
                .build()
            mediaClient.newCall(req).execute().close()
        }.onFailure { err ->
            Log.w(TAG, "Media relay delete error: ${err.message}")
        }
    }

    private fun validSession(): StoredSession? {
        val current = session ?: return null
        val nowSec = System.currentTimeMillis() / 1000L
        if (current.expiresAtSec - nowSec > 90L) return current
        return refreshSession(current) ?: current
    }

    private fun refreshSession(current: StoredSession): StoredSession? {
        val body = buildJsonObject { put("refresh_token", current.refreshToken) }.toString()
        val (code, raw) = executeRaw("POST", "$SUPABASE_URL/auth/v1/token?grant_type=refresh_token", body, accessToken = null)
        if (code in 200..299) {
            val refreshed = parseSessionFromAuthResponse(parseObj(raw), current.email)
            if (refreshed != null) {
                saveSession(refreshed)
                return refreshed
            }
        } else if (code == 400 || code == 401) {
            clearSession()
        }
        return null
    }

    private fun executeRaw(
        method: String,
        url: String,
        body: String?,
        accessToken: String?,
        extraHeaders: Map<String, String> = emptyMap()
    ): Pair<Int, String> {
        return runCatching {
            val builder = Request.Builder()
                .url(url)
                .header("apikey", SUPABASE_PUBLISHABLE_KEY)
                .header("Accept", "application/json")
            if (!accessToken.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $accessToken")
            }
            for ((k, v) in extraHeaders) builder.header(k, v)

            val reqBody = body?.toRequestBody(jsonMediaType)
            when (method) {
                "GET" -> builder.get()
                "POST" -> builder.post(reqBody ?: "{}".toRequestBody(jsonMediaType))
                "PATCH" -> builder.patch(reqBody ?: "{}".toRequestBody(jsonMediaType))
                "DELETE" -> if (reqBody != null) builder.delete(reqBody) else builder.delete()
                else -> builder.get()
            }
            client.newCall(builder.build()).execute().use { resp ->
                resp.code to (resp.body?.string().orEmpty())
            }
        }.getOrElse { err ->
            Log.w(TAG, "$method $url failed: ${err.message}")
            0 to (err.message ?: "Erro de conexão")
        }
    }

    private fun parseSessionFromAuthResponse(obj: JsonObject?, fallbackEmail: String): StoredSession? {
        if (obj == null) return null
        val access = obj.str("access_token") ?: return null
        val refresh = obj.str("refresh_token") ?: return null
        val expiresIn = obj.long("expires_in") ?: 3600L
        val expiresAt = obj.long("expires_at") ?: (System.currentTimeMillis() / 1000L + expiresIn)
        val userObj = obj["user"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val userId = userObj?.str("id") ?: return null
        val email = userObj.str("email") ?: fallbackEmail
        return StoredSession(access, refresh, expiresAt, userId, email)
    }

    private fun parseProfile(obj: JsonObject): CloudProfile? {
        val id = obj.str("id") ?: return null
        val username = obj.str("username") ?: return null
        val lastSeenStr = obj.str("last_seen_at")
        val lastSeenMs = lastSeenStr?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
        return CloudProfile(
            id = id,
            username = username,
            displayName = obj.str("display_name") ?: username,
            avatar = obj.str("avatar") ?: "orbit",
            statusText = obj.str("status_text") ?: "Disponível",
            lastSeenAtMs = lastSeenMs
        )
    }

    private fun saveSession(s: StoredSession) {
        session = s
        prefs.edit()
            .putString(KEY_ACCESS, s.accessToken)
            .putString(KEY_REFRESH, s.refreshToken)
            .putLong(KEY_EXPIRES, s.expiresAtSec)
            .putString(KEY_UID, s.userId)
            .putString(KEY_EMAIL, s.email)
            .apply()
    }

    private fun clearSession() {
        session = null
        prefs.edit()
            .remove(KEY_ACCESS)
            .remove(KEY_REFRESH)
            .remove(KEY_EXPIRES)
            .remove(KEY_UID)
            .remove(KEY_EMAIL)
            .apply()
    }

    private fun loadSession(): StoredSession? {
        val access = prefs.getString(KEY_ACCESS, null)?.takeIf { it.isNotBlank() } ?: return null
        val refresh = prefs.getString(KEY_REFRESH, null)?.takeIf { it.isNotBlank() } ?: return null
        val uid = prefs.getString(KEY_UID, null)?.takeIf { it.isNotBlank() } ?: return null
        val email = prefs.getString(KEY_EMAIL, "") ?: ""
        val exp = prefs.getLong(KEY_EXPIRES, 0L)
        return StoredSession(access, refresh, exp, uid, email)
    }

    private fun parseObj(raw: String): JsonObject? =
        runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()

    private fun parseArr(raw: String): JsonArray? =
        runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull()

    private fun extractErrorMessage(raw: String): String {
        val obj = parseObj(raw) ?: return raw
        return obj.str("msg") ?: obj.str("message") ?: obj.str("error_description") ?: obj.str("error") ?: raw
    }

    private fun translateError(message: String): String {
        val lower = message.lowercase()
        return when {
            "invalid login credentials" in lower -> "E-mail ou senha incorretos."
            "email not confirmed" in lower -> "Confirme seu e-mail antes de entrar."
            "user already registered" in lower -> "Este e-mail já possui uma conta."
            "password should be at least" in lower -> "A senha precisa ter pelo menos 6 caracteres."
            "rate limit" in lower || "too many requests" in lower -> "Muitas tentativas seguidas. Aguarde um instante."
            "duplicate key" in lower || "profiles_username" in lower -> "Este @usuario já está em uso."
            else -> message.ifBlank { "Não foi possível concluir agora." }
        }
    }

    private fun sanitizeCloudAvatar(avatar: String): String =
        if (avatar.trim().startsWith("data:image/", ignoreCase = true)) "orbit" else avatar.trim().ifBlank { "orbit" }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    private companion object {
        const val TAG = "ScreenLinkSupabase"
        const val SUPABASE_URL = "https://xpvlhnjjgkxcxmxeklwk.supabase.co"
        const val SUPABASE_PUBLISHABLE_KEY = "sb_publishable_G57g91oRy8d5smLbacs1HQ_bxv5uA3E"
        const val PREFS_NAME = "screenlink_supabase_session"
        const val KEY_ACCESS = "access_token"
        const val KEY_REFRESH = "refresh_token"
        const val KEY_EXPIRES = "expires_at"
        const val KEY_UID = "user_id"
        const val KEY_EMAIL = "user_email"
        const val ONLINE_WINDOW_MS = 95_000L
        const val MEDIA_RELAY_BUCKET = "e2ee-media-relay"
        val OCTET_STREAM_MEDIA_TYPE = "application/octet-stream".toMediaType()
        val USERNAME_REGEX = Regex("^[a-z0-9._]{3,24}$")
    }
}
