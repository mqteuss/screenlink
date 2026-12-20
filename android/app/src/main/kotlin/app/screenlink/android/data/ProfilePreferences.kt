package app.screenlink.android.data

import android.content.Context
import app.screenlink.android.model.AudioSettings
import app.screenlink.android.model.OwnedRoomSession
import app.screenlink.android.model.RoomInvite
import app.screenlink.android.model.RoomProfile
import app.screenlink.android.model.ScreenShareSettings
import app.screenlink.android.model.VideoFps
import app.screenlink.android.model.VideoResolution
import app.screenlink.android.protocol.ScreenLinkProtocol

class ProfilePreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadProfile(): RoomProfile = RoomProfile(
        name = ScreenLinkProtocol.normalizeName(prefs.getString(KEY_NAME, "Você") ?: "Você"),
        avatar = ScreenLinkProtocol.normalizeAvatar(prefs.getString(KEY_AVATAR, "orbit") ?: "orbit"),
        status = ScreenLinkProtocol.normalizeStatus(prefs.getString(KEY_STATUS, "Disponível") ?: "Disponível"),
        device = "mobile"
    )

    fun saveProfile(profile: RoomProfile) {
        prefs.edit()
            .putString(KEY_NAME, ScreenLinkProtocol.normalizeName(profile.name))
            .putString(KEY_AVATAR, ScreenLinkProtocol.normalizeAvatar(profile.avatar))
            .putString(KEY_STATUS, ScreenLinkProtocol.normalizeStatus(profile.status))
            .apply()
    }

    fun loadServerOrigin(): String =
        ScreenLinkProtocol.normalizeServerOrigin(
            prefs.getString(KEY_SERVER_ORIGIN, ScreenLinkProtocol.DEFAULT_SERVER_ORIGIN)
                ?: ScreenLinkProtocol.DEFAULT_SERVER_ORIGIN
        )

    fun saveServerOrigin(origin: String) {
        prefs.edit()
            .putString(KEY_SERVER_ORIGIN, ScreenLinkProtocol.normalizeServerOrigin(origin))
            .apply()
    }

    fun loadOwnedSession(): OwnedRoomSession? {
        val roomId = prefs.getString(KEY_OWNER_ROOM_ID, null)?.takeIf { it.isNotBlank() } ?: return null
        val token = prefs.getString(KEY_OWNER_TOKEN, null)?.takeIf { it.isNotBlank() } ?: return null
        val ownerKey = prefs.getString(KEY_OWNER_KEY, null)?.takeIf { it.isNotBlank() } ?: return null
        val participantId = prefs.getString(KEY_OWNER_PARTICIPANT_ID, null)?.takeIf { it.isNotBlank() }
        val maxParticipants = prefs.getInt(KEY_OWNER_MAX_PARTICIPANTS, 8).coerceIn(2, 8)
        return OwnedRoomSession(
            invite = RoomInvite(roomId = roomId, token = token),
            ownerKey = ownerKey,
            participantId = participantId,
            maxParticipants = maxParticipants
        )
    }

    fun saveOwnedSession(session: OwnedRoomSession) {
        prefs.edit()
            .putString(KEY_OWNER_ROOM_ID, session.invite.roomId)
            .putString(KEY_OWNER_TOKEN, session.invite.token)
            .putString(KEY_OWNER_KEY, session.ownerKey)
            .putString(KEY_OWNER_PARTICIPANT_ID, session.participantId)
            .putInt(KEY_OWNER_MAX_PARTICIPANTS, session.maxParticipants)
            .apply()
    }

    fun clearOwnedSession() {
        prefs.edit()
            .remove(KEY_OWNER_ROOM_ID)
            .remove(KEY_OWNER_TOKEN)
            .remove(KEY_OWNER_KEY)
            .remove(KEY_OWNER_PARTICIPANT_ID)
            .remove(KEY_OWNER_MAX_PARTICIPANTS)
            .apply()
    }

    fun loadAudioSettings(): AudioSettings = AudioSettings(
        outputVolume = prefs.getInt(KEY_AUDIO_OUTPUT_VOL, 100).coerceIn(0, 150),
        echoCancellation = prefs.getBoolean(KEY_AUDIO_ECHO, true),
        noiseSuppression = prefs.getBoolean(KEY_AUDIO_NOISE, true),
        autoGainControl = prefs.getBoolean(KEY_AUDIO_AGC, true),
        interfaceSoundsEnabled = prefs.getBoolean(KEY_INTERFACE_SOUNDS, true),
        keepScreenAwake = prefs.getBoolean(KEY_KEEP_AWAKE, true)
    )

    fun saveAudioSettings(settings: AudioSettings) {
        prefs.edit()
            .putInt(KEY_AUDIO_OUTPUT_VOL, settings.outputVolume.coerceIn(0, 150))
            .putBoolean(KEY_AUDIO_ECHO, settings.echoCancellation)
            .putBoolean(KEY_AUDIO_NOISE, settings.noiseSuppression)
            .putBoolean(KEY_AUDIO_AGC, settings.autoGainControl)
            .putBoolean(KEY_INTERFACE_SOUNDS, settings.interfaceSoundsEnabled)
            .putBoolean(KEY_KEEP_AWAKE, settings.keepScreenAwake)
            .apply()
    }

    fun loadScreenSettings(): ScreenShareSettings {
        val savedResHeight = prefs.getInt(KEY_VIDEO_RESOLUTION, VideoResolution.P720.height)
        val savedFpsValue = prefs.getInt(KEY_VIDEO_FPS, VideoFps.FPS30.value)
        val resolution = VideoResolution.entries.firstOrNull { it.height == savedResHeight } ?: VideoResolution.P720
        val fps = VideoFps.entries.firstOrNull { it.value == savedFpsValue } ?: VideoFps.FPS30
        val manualMbps = prefs.getFloat(KEY_VIDEO_MANUAL_MBPS, 4.0f).coerceIn(0.5f, 20.0f)
        return ScreenShareSettings(
            automaticQuality = prefs.getBoolean(KEY_VIDEO_AUTO_QUALITY, true),
            resolution = resolution,
            fps = fps,
            adaptiveBitrate = prefs.getBoolean(KEY_VIDEO_ADAPTIVE_BITRATE, true),
            manualBitrateMbps = manualMbps,
            includeSystemAudio = prefs.getBoolean(KEY_VIDEO_SYSTEM_AUDIO, true)
        )
    }

    fun saveScreenSettings(settings: ScreenShareSettings) {
        prefs.edit()
            .putBoolean(KEY_VIDEO_AUTO_QUALITY, settings.automaticQuality)
            .putInt(KEY_VIDEO_RESOLUTION, settings.resolution.height)
            .putInt(KEY_VIDEO_FPS, settings.fps.value)
            .putBoolean(KEY_VIDEO_ADAPTIVE_BITRATE, settings.adaptiveBitrate)
            .putFloat(KEY_VIDEO_MANUAL_MBPS, settings.manualBitrateMbps.coerceIn(0.5f, 20.0f))
            .putBoolean(KEY_VIDEO_SYSTEM_AUDIO, settings.includeSystemAudio)
            .apply()
    }

    fun loadMutedConversations(): Set<String> {
        val stored = prefs.getStringSet(KEY_MUTED_CONVS, null) ?: return emptySet()
        return stored.filter { it.isNotBlank() }.toSet()
    }

    fun saveMutedConversations(ids: Set<String>) {
        prefs.edit()
            .putStringSet(KEY_MUTED_CONVS, HashSet(ids))
            .apply()
    }

    fun loadOrCreateE2eeDevice(): LocalE2eeDevice {
        val storedId = prefs.getString(KEY_E2EE_DEVICE_ID, null)?.trim()
        val storedPub = prefs.getString(KEY_E2EE_PUB_SPKI, null)?.trim()
        val storedPriv = prefs.getString(KEY_E2EE_PRIV_PKCS8, null)?.trim()
        if (
            !storedId.isNullOrBlank() &&
            E2eeCrypto.DEVICE_ID_REGEX.matches(storedId) &&
            !storedPub.isNullOrBlank() &&
            !storedPriv.isNullOrBlank() &&
            E2eeCrypto.isValidKeyPair(storedPub, storedPriv)
        ) {
            return LocalE2eeDevice(
                deviceId = storedId,
                publicKeySpki = storedPub,
                privateKeyPkcs8 = storedPriv
            )
        }
        val created = E2eeCrypto.generateDeviceIdentity(existingDeviceId = storedId)
        prefs.edit()
            .putString(KEY_E2EE_DEVICE_ID, created.deviceId)
            .putString(KEY_E2EE_PUB_SPKI, created.publicKeySpki)
            .putString(KEY_E2EE_PRIV_PKCS8, created.privateKeyPkcs8)
            .apply()
        return created
    }

    private companion object {
        const val PREFS_NAME = "screenlink_android_prefs"
        const val KEY_NAME = "profile_name"
        const val KEY_AVATAR = "profile_avatar"
        const val KEY_STATUS = "profile_status"
        const val KEY_SERVER_ORIGIN = "server_origin"
        const val KEY_OWNER_ROOM_ID = "owner_room_id"
        const val KEY_OWNER_TOKEN = "owner_token"
        const val KEY_OWNER_KEY = "owner_key"
        const val KEY_OWNER_PARTICIPANT_ID = "owner_participant_id"
        const val KEY_OWNER_MAX_PARTICIPANTS = "owner_max_participants"
        const val KEY_AUDIO_OUTPUT_VOL = "audio_output_volume"
        const val KEY_AUDIO_ECHO = "audio_echo_cancellation"
        const val KEY_AUDIO_NOISE = "audio_noise_suppression"
        const val KEY_AUDIO_AGC = "audio_auto_gain"
        const val KEY_INTERFACE_SOUNDS = "audio_interface_sounds"
        const val KEY_KEEP_AWAKE = "keep_screen_awake"
        const val KEY_VIDEO_AUTO_QUALITY = "video_auto_quality"
        const val KEY_VIDEO_RESOLUTION = "video_resolution"
        const val KEY_VIDEO_FPS = "video_fps"
        const val KEY_VIDEO_ADAPTIVE_BITRATE = "video_adaptive_bitrate"
        const val KEY_VIDEO_MANUAL_MBPS = "video_manual_mbps"
        const val KEY_VIDEO_SYSTEM_AUDIO = "video_system_audio"
        const val KEY_MUTED_CONVS = "muted_conversation_ids"
        const val KEY_E2EE_DEVICE_ID = "e2ee_device_id"
        const val KEY_E2EE_PUB_SPKI = "e2ee_public_key_spki"
        const val KEY_E2EE_PRIV_PKCS8 = "e2ee_private_key_pkcs8"
    }
}
