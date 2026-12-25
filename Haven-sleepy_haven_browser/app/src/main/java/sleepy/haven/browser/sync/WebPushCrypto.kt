package sleepy.haven.browser.sync

import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Web Push message encryption (RFC 8291, `aes128gcm`), which Firefox's Send Tab uses.
 * One record, so only for short messages.
 */
object WebPushCrypto {
    fun encrypt(receiverPublic: ByteArray, authSecret: ByteArray, plaintext: ByteArray): ByteArray {
        require(receiverPublic.size == 65 && receiverPublic[0] == 4.toByte()) { "Not an uncompressed P-256 key" }
        require(plaintext.size < 4000) { "Message too long" }
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val senderKey = pair.public as ECPublicKey
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(pair.private)
            doPhase(publicKey(receiverPublic, senderKey.params), true)
            generateSecret()
        }
        val senderPublic = byteArrayOf(4) + fixed(senderKey.w.affineX) + fixed(senderKey.w.affineY)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }

        val ikm = expand(hmac(authSecret, shared), "WebPush: info\u0000".toByteArray() + receiverPublic + senderPublic, 32)
        val prk = hmac(salt, ikm)
        val key = expand(prk, "Content-Encoding: aes128gcm\u0000".toByteArray(), 16)
        val nonce = expand(prk, "Content-Encoding: nonce\u0000".toByteArray(), 12)
        val sealed = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            doFinal(plaintext + byteArrayOf(2)) // 2 marks the last record
        }
        // Header: salt, record size (4096), key length, sender's public key.
        return salt + byteArrayOf(0, 0, 16, 0, senderPublic.size.toByte()) + senderPublic + sealed
    }

    private fun publicKey(raw: ByteArray, params: ECParameterSpec) = KeyFactory.getInstance("EC").generatePublic(
        ECPublicKeySpec(ECPoint(BigInteger(1, raw.copyOfRange(1, 33)), BigInteger(1, raw.copyOfRange(33, 65))), params),
    )

    private fun fixed(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        return ByteArray(32).also { out ->
            val from = maxOf(0, bytes.size - 32)
            bytes.copyInto(out, 32 - (bytes.size - from), from)
        }
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    /** HKDF-Expand for up to one hash block. */
    private fun expand(prk: ByteArray, info: ByteArray, length: Int): ByteArray =
        hmac(prk, info + byteArrayOf(1)).copyOf(length)
}
