package app.screenlink.android.data

import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class LocalE2eeDevice(
    val deviceId: String,
    val publicKeySpki: String,
    val privateKeyPkcs8: String
)

data class EncryptedEnvelope(
    val epkSpki: String,
    val ivB64: String,
    val ciphertextB64: String
)

data class EncryptedMediaBlob(
    val encryptedBytes: ByteArray,
    val relayKeyB64: String,
    val relayIvB64: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EncryptedMediaBlob) return false
        return encryptedBytes.contentEquals(other.encryptedBytes) &&
            relayKeyB64 == other.relayKeyB64 &&
            relayIvB64 == other.relayIvB64
    }

    override fun hashCode(): Int {
        var result = encryptedBytes.contentHashCode()
        result = 31 * result + relayKeyB64.hashCode()
        result = 31 * result + relayIvB64.hashCode()
        return result
    }
}

object E2eeCrypto {
    private const val CURVE_NAME = "secp256r1"
    private const val HKDF_INFO = "screenlink-e2ee-v1"
    private const val MEDIA_AAD_PREFIX = "screenlink-media-v1:"
    private const val MEDIA_KEY_LEN = 32
    private const val SHARED_SECRET_LEN = 32
    private const val GCM_IV_LEN = 12
    private const val GCM_TAG_BITS = 128
    private const val GCM_TAG_BYTES = 16
    val DEVICE_ID_REGEX = Regex("^[A-Za-z0-9_-]{8,64}$")

    private val secureRandom = SecureRandom()

    fun generateDeviceIdentity(existingDeviceId: String? = null): LocalE2eeDevice {
        val deviceId = existingDeviceId?.takeIf { DEVICE_ID_REGEX.matches(it) }
            ?: ("and_" + UUID.randomUUID().toString().replace("-", "").take(20))
        val keyPair = generateP256KeyPair()
        val encoder = Base64.getEncoder()
        return LocalE2eeDevice(
            deviceId = deviceId,
            publicKeySpki = encoder.encodeToString(keyPair.public.encoded),
            privateKeyPkcs8 = encoder.encodeToString(keyPair.private.encoded)
        )
    }

    fun isValidKeyPair(publicKeySpki: String, privateKeyPkcs8: String): Boolean {
        return runCatching {
            val decoder = Base64.getDecoder()
            val kf = KeyFactory.getInstance("EC")
            kf.generatePublic(X509EncodedKeySpec(decoder.decode(publicKeySpki)))
            kf.generatePrivate(PKCS8EncodedKeySpec(decoder.decode(privateKeyPkcs8)))
            true
        }.getOrDefault(false)
    }

    fun encryptEnvelope(
        senderId: String,
        recipientId: String,
        recipientDeviceId: String,
        recipientPublicKeySpki: String,
        messageId: String,
        plaintextJson: String
    ): EncryptedEnvelope {
        val decoder = Base64.getDecoder()
        val encoder = Base64.getEncoder()

        val keyFactory = KeyFactory.getInstance("EC")
        val recipientPubKey = keyFactory.generatePublic(
            X509EncodedKeySpec(decoder.decode(recipientPublicKeySpki))
        )

        val ephemeralPair = generateP256KeyPair()
        val keyAgreement = KeyAgreement.getInstance("ECDH")
        keyAgreement.init(ephemeralPair.private)
        keyAgreement.doPhase(recipientPubKey, true)
        val sharedSecret32 = normalizeSharedSecret32(keyAgreement.generateSecret())

        val iv = ByteArray(GCM_IV_LEN)
        secureRandom.nextBytes(iv)

        val aesKey = deriveAesKey(sharedSecret32, iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, aesKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val aad = buildAad(senderId, recipientId, recipientDeviceId, messageId)
        cipher.updateAAD(aad)
        val ciphertextWithTag = cipher.doFinal(plaintextJson.toByteArray(StandardCharsets.UTF_8))

        return EncryptedEnvelope(
            epkSpki = encoder.encodeToString(ephemeralPair.public.encoded),
            ivB64 = encoder.encodeToString(iv),
            ciphertextB64 = encoder.encodeToString(ciphertextWithTag)
        )
    }

    fun decryptEnvelope(
        senderId: String,
        recipientId: String,
        recipientDeviceId: String,
        messageId: String,
        epkSpki: String,
        ivB64: String,
        ciphertextB64: String,
        privateKeyPkcs8: String
    ): String? {
        return runCatching {
            val decoder = Base64.getDecoder()
            val iv = decoder.decode(ivB64)
            if (iv.size != GCM_IV_LEN) return null
            val ciphertextWithTag = decoder.decode(ciphertextB64)
            if (ciphertextWithTag.size < GCM_TAG_BYTES) return null

            val keyFactory = KeyFactory.getInstance("EC")
            val recipientPrivKey = keyFactory.generatePrivate(
                PKCS8EncodedKeySpec(decoder.decode(privateKeyPkcs8))
            )
            val ephemeralPubKey = keyFactory.generatePublic(
                X509EncodedKeySpec(decoder.decode(epkSpki))
            )

            val keyAgreement = KeyAgreement.getInstance("ECDH")
            keyAgreement.init(recipientPrivKey)
            keyAgreement.doPhase(ephemeralPubKey, true)
            val sharedSecret32 = normalizeSharedSecret32(keyAgreement.generateSecret())

            val aesKey = deriveAesKey(sharedSecret32, iv)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val aad = buildAad(senderId, recipientId, recipientDeviceId, messageId)
            cipher.updateAAD(aad)
            val plaintextBytes = cipher.doFinal(ciphertextWithTag)
            String(plaintextBytes, StandardCharsets.UTF_8)
        }.getOrNull()
    }

    fun encryptMediaBytes(mediaId: String, rawBytes: ByteArray): EncryptedMediaBlob {
        val mediaKey = ByteArray(MEDIA_KEY_LEN)
        val mediaIv = ByteArray(GCM_IV_LEN)
        secureRandom.nextBytes(mediaKey)
        secureRandom.nextBytes(mediaIv)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(mediaKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, mediaIv))
        cipher.updateAAD(buildMediaAad(mediaId))
        val encryptedBytes = cipher.doFinal(rawBytes)

        val encoder = Base64.getEncoder()
        return EncryptedMediaBlob(
            encryptedBytes = encryptedBytes,
            relayKeyB64 = encoder.encodeToString(mediaKey),
            relayIvB64 = encoder.encodeToString(mediaIv)
        )
    }

    fun decryptMediaBytes(
        mediaId: String,
        encryptedBytes: ByteArray,
        relayKeyB64: String,
        relayIvB64: String
    ): ByteArray? {
        return runCatching {
            if (encryptedBytes.size < GCM_TAG_BYTES) return null
            val decoder = Base64.getDecoder()
            val mediaKey = decoder.decode(relayKeyB64)
            if (mediaKey.size != MEDIA_KEY_LEN) return null
            val mediaIv = decoder.decode(relayIvB64)
            if (mediaIv.size != GCM_IV_LEN) return null

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(mediaKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, mediaIv))
            cipher.updateAAD(buildMediaAad(mediaId))
            cipher.doFinal(encryptedBytes)
        }.getOrNull()
    }

    private fun generateP256KeyPair() = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec(CURVE_NAME), secureRandom)
    }.generateKeyPair()

    internal fun normalizeSharedSecret32(raw: ByteArray): ByteArray {
        return when {
            raw.size == SHARED_SECRET_LEN -> raw
            raw.size > SHARED_SECRET_LEN -> raw.copyOfRange(raw.size - SHARED_SECRET_LEN, raw.size)
            else -> ByteArray(SHARED_SECRET_LEN).also { padded ->
                System.arraycopy(raw, 0, padded, SHARED_SECRET_LEN - raw.size, raw.size)
            }
        }
    }

    private fun deriveAesKey(sharedSecret32: ByteArray, iv12: ByteArray): SecretKeySpec {
        val prk = hmacSha256(key = iv12, data = sharedSecret32)
        val infoWithCounter = HKDF_INFO.toByteArray(StandardCharsets.UTF_8) + byteArrayOf(0x01)
        val okm = hmacSha256(key = prk, data = infoWithCounter)
        return SecretKeySpec(okm, "AES")
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun buildAad(
        senderId: String,
        recipientId: String,
        recipientDeviceId: String,
        messageId: String
    ): ByteArray = "$senderId:$recipientId:$recipientDeviceId:$messageId".toByteArray(StandardCharsets.UTF_8)

    private fun buildMediaAad(mediaId: String): ByteArray =
        "$MEDIA_AAD_PREFIX$mediaId".toByteArray(StandardCharsets.UTF_8)
}
