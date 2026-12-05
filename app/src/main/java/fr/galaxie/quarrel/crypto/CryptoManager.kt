package fr.galaxie.quarrel.crypto

import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedPayload(
    val ivBase64: String,
    val cipherBase64: String
)

data class GeneratedIdentityKeys(
    val peerId: String,
    val publicKeyBase64: String,
    val privateKeyBase64: String
)

object CryptoManager {
    private const val EC_CURVE = "secp256r1"
    private const val AES_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    private val HKDF_SALT = "Nexo-P2P-E2EE-Salt-v1".toByteArray(StandardCharsets.UTF_8)
    private val HKDF_INFO = "Nexo-AES256-GCM-Session".toByteArray(StandardCharsets.UTF_8)
    private val secureRandom = SecureRandom()

    fun generateIdentityKeys(): GeneratedIdentityKeys {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(EC_CURVE), secureRandom)
        val pair = kpg.generateKeyPair()
        val pubBase64 = Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP)
        val privBase64 = Base64.encodeToString(pair.private.encoded, Base64.NO_WRAP)
        val peerId = derivePeerId(pair.public.encoded)
        return GeneratedIdentityKeys(
            peerId = peerId,
            publicKeyBase64 = pubBase64,
            privateKeyBase64 = privBase64
        )
    }

    fun derivePeerId(publicKeyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBytes)
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }

    fun derivePeerIdFromBase64(publicKeyBase64: String): String {
        val bytes = Base64.decode(publicKeyBase64, Base64.DEFAULT)
        return derivePeerId(bytes)
    }

    fun deriveSharedKey(myPrivateKeyBase64: String, peerPublicKeyBase64: String): SecretKey {
        val keyFactory = KeyFactory.getInstance("EC")
        val myPriv = keyFactory.generatePrivate(
            PKCS8EncodedKeySpec(Base64.decode(myPrivateKeyBase64, Base64.DEFAULT))
        )
        val peerPub = keyFactory.generatePublic(
            X509EncodedKeySpec(Base64.decode(peerPublicKeyBase64, Base64.DEFAULT))
        )
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(myPriv)
        agreement.doPhase(peerPub, true)
        val sharedSecret = agreement.generateSecret()

        // HKDF-SHA256 (Extract + Expand to 32 bytes)
        val prkMac = Mac.getInstance("HmacSHA256")
        prkMac.init(SecretKeySpec(HKDF_SALT, "HmacSHA256"))
        val prk = prkMac.doFinal(sharedSecret)

        val expandMac = Mac.getInstance("HmacSHA256")
        expandMac.init(SecretKeySpec(prk, "HmacSHA256"))
        expandMac.update(HKDF_INFO)
        expandMac.update(0x01.toByte())
        val aesKeyBytes = expandMac.doFinal().copyOf(32)
        return SecretKeySpec(aesKeyBytes, "AES")
    }

    fun encrypt(
        sharedKey: SecretKey,
        plaintext: ByteArray,
        aad: String
    ): EncryptedPayload {
        val iv = ByteArray(GCM_IV_LENGTH).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, sharedKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        cipher.updateAAD(aad.toByteArray(StandardCharsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedPayload(
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
            cipherBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        )
    }

    fun decrypt(
        sharedKey: SecretKey,
        ivBase64: String,
        cipherBase64: String,
        aad: String
    ): ByteArray {
        val iv = Base64.decode(ivBase64, Base64.DEFAULT)
        val ciphertext = Base64.decode(cipherBase64, Base64.DEFAULT)
        val cipher = Cipher.getInstance(AES_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, sharedKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        cipher.updateAAD(aad.toByteArray(StandardCharsets.UTF_8))
        return cipher.doFinal(ciphertext)
    }

    fun computeSafetyFingerprint(myPubBase64: String, peerPubBase64: String): String {
        val sorted = listOf(myPubBase64.trim(), peerPubBase64.trim()).sorted()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((sorted[0] + "|" + sorted[1]).toByteArray(StandardCharsets.UTF_8))
        val chunks = (0 until 6).map { i ->
            val a = digest[i * 2].toInt() and 0xFF
            val b = digest[i * 2 + 1].toInt() and 0xFF
            val num = ((a shl 8) or b) % 10000
            "%04d".format(num)
        }
        return chunks.joinToString(" ")
    }
}
