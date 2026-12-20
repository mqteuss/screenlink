package app.screenlink.android

import app.screenlink.android.data.E2eeCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class E2eeCryptoTest {

    @Test
    fun generateDeviceIdentityProducesValidIdAndKeys() {
        val dev = E2eeCrypto.generateDeviceIdentity()
        assertTrue(E2eeCrypto.DEVICE_ID_REGEX.matches(dev.deviceId))
        assertTrue(dev.deviceId.startsWith("and_"))
        assertTrue(dev.publicKeySpki.isNotBlank())
        assertTrue(dev.privateKeyPkcs8.isNotBlank())
        assertTrue(!dev.publicKeySpki.contains('\n'))
        assertTrue(!dev.privateKeyPkcs8.contains('\n'))
        assertTrue(E2eeCrypto.isValidKeyPair(dev.publicKeySpki, dev.privateKeyPkcs8))

        val reused = E2eeCrypto.generateDeviceIdentity(existingDeviceId = "pc_custom_123456")
        assertEquals("pc_custom_123456", reused.deviceId)

        val fallback = E2eeCrypto.generateDeviceIdentity(existingDeviceId = "bad")
        assertNotEquals("bad", fallback.deviceId)
        assertTrue(E2eeCrypto.DEVICE_ID_REGEX.matches(fallback.deviceId))
    }

    @Test
    fun encryptDecryptRoundTripMatchesPlaintext() {
        val recipient = E2eeCrypto.generateDeviceIdentity()
        val plaintext = """{"kind":"dm","payload":{"id":"m-1","senderId":"u-1","text":"Olá com E2EE 🔒"}}"""

        val env = E2eeCrypto.encryptEnvelope(
            senderId = "u-1",
            recipientId = "u-2",
            recipientDeviceId = recipient.deviceId,
            recipientPublicKeySpki = recipient.publicKeySpki,
            messageId = "m-1",
            plaintextJson = plaintext
        )

        assertEquals(12, Base64.getDecoder().decode(env.ivB64).size)
        assertTrue(Base64.getDecoder().decode(env.ciphertextB64).size > plaintext.toByteArray().size)

        val decrypted = E2eeCrypto.decryptEnvelope(
            senderId = "u-1",
            recipientId = "u-2",
            recipientDeviceId = recipient.deviceId,
            messageId = "m-1",
            epkSpki = env.epkSpki,
            ivB64 = env.ivB64,
            ciphertextB64 = env.ciphertextB64,
            privateKeyPkcs8 = recipient.privateKeyPkcs8
        )

        assertNotNull(decrypted)
        assertEquals(plaintext, decrypted)
    }

    @Test
    fun decryptFailsWithWrongPrivateKey() {
        val recipient = E2eeCrypto.generateDeviceIdentity()
        val intruder = E2eeCrypto.generateDeviceIdentity()
        val env = E2eeCrypto.encryptEnvelope(
            senderId = "u-1",
            recipientId = "u-2",
            recipientDeviceId = recipient.deviceId,
            recipientPublicKeySpki = recipient.publicKeySpki,
            messageId = "m-2",
            plaintextJson = """{"kind":"dm","payload":{"text":"segredo"}}"""
        )

        val decrypted = E2eeCrypto.decryptEnvelope(
            senderId = "u-1",
            recipientId = "u-2",
            recipientDeviceId = recipient.deviceId,
            messageId = "m-2",
            epkSpki = env.epkSpki,
            ivB64 = env.ivB64,
            ciphertextB64 = env.ciphertextB64,
            privateKeyPkcs8 = intruder.privateKeyPkcs8
        )

        assertNull(decrypted)
    }

    @Test
    fun decryptRejectsTamperedAadAndCiphertext() {
        val recipient = E2eeCrypto.generateDeviceIdentity()
        val env = E2eeCrypto.encryptEnvelope(
            senderId = "u-1",
            recipientId = "u-2",
            recipientDeviceId = recipient.deviceId,
            recipientPublicKeySpki = recipient.publicKeySpki,
            messageId = "m-3",
            plaintextJson = """{"kind":"dm","payload":{"text":"integridade"}}"""
        )

        // Wrong senderId in AAD
        assertNull(
            E2eeCrypto.decryptEnvelope(
                senderId = "u-spoofed",
                recipientId = "u-2",
                recipientDeviceId = recipient.deviceId,
                messageId = "m-3",
                epkSpki = env.epkSpki,
                ivB64 = env.ivB64,
                ciphertextB64 = env.ciphertextB64,
                privateKeyPkcs8 = recipient.privateKeyPkcs8
            )
        )

        // Wrong recipientDeviceId in AAD
        assertNull(
            E2eeCrypto.decryptEnvelope(
                senderId = "u-1",
                recipientId = "u-2",
                recipientDeviceId = "other_device_1234",
                messageId = "m-3",
                epkSpki = env.epkSpki,
                ivB64 = env.ivB64,
                ciphertextB64 = env.ciphertextB64,
                privateKeyPkcs8 = recipient.privateKeyPkcs8
            )
        )

        // Wrong messageId in AAD
        assertNull(
            E2eeCrypto.decryptEnvelope(
                senderId = "u-1",
                recipientId = "u-2",
                recipientDeviceId = recipient.deviceId,
                messageId = "m-3-tampered",
                epkSpki = env.epkSpki,
                ivB64 = env.ivB64,
                ciphertextB64 = env.ciphertextB64,
                privateKeyPkcs8 = recipient.privateKeyPkcs8
            )
        )

        // Flip a byte in ciphertext
        val rawCt = Base64.getDecoder().decode(env.ciphertextB64)
        rawCt[0] = (rawCt[0].toInt() xor 0xFF).toByte()
        val tamperedCt = Base64.getEncoder().encodeToString(rawCt)
        assertNull(
            E2eeCrypto.decryptEnvelope(
                senderId = "u-1",
                recipientId = "u-2",
                recipientDeviceId = recipient.deviceId,
                messageId = "m-3",
                epkSpki = env.epkSpki,
                ivB64 = env.ivB64,
                ciphertextB64 = tamperedCt,
                privateKeyPkcs8 = recipient.privateKeyPkcs8
            )
        )
    }

    @Test
    fun normalizeSharedSecret32HandlesPaddingAndSignByte() {
        val short = byteArrayOf(0x01, 0x02, 0x03)
        val padded = E2eeCrypto.normalizeSharedSecret32(short)
        assertEquals(32, padded.size)
        assertEquals(0.toByte(), padded[0])
        assertEquals(0x01.toByte(), padded[29])
        assertEquals(0x02.toByte(), padded[30])
        assertEquals(0x03.toByte(), padded[31])

        val withSignByte = ByteArray(33) { it.toByte() }
        val trimmed = E2eeCrypto.normalizeSharedSecret32(withSignByte)
        assertEquals(32, trimmed.size)
        assertEquals(1.toByte(), trimmed[0])
        assertEquals(32.toByte(), trimmed[31])
    }
}
