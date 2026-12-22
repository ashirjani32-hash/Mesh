package com.example.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Genuine End-to-End Encryption engine backed by Android Keystore.
 *
 * - Protects the device's ECDH P-256 identity private key using an AES-256-GCM master key
 *   stored inside the hardware-backed Android Keystore.
 * - Derives pairwise shared secrets via ECDH + SHA-256 KDF.
 * - Encrypts/decrypts messages with AES-256-GCM authenticated encryption (12-byte random IV).
 * - Formats human-verifiable safety numbers from public key hashes.
 * - Supports compact `[ML1:<iv>:<ct>]` transport framing for offline Bluetooth, Wi-Fi Direct,
 *   relay packets, and optional encrypted SIM SMS fallback.
 */
class E2EEncryptionManager(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    private val identityKeyPair: KeyPair by lazy { loadOrCreateIdentityKeyPair() }

    fun getPublicKeyBase64(): String {
        return Base64.encodeToString(identityKeyPair.public.encoded, Base64.NO_WRAP)
    }

    fun getSafetyNumber(peerPublicKeyBase64: String? = null): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val ownBytes = identityKeyPair.public.encoded
        if (peerPublicKeyBase64.isNullOrBlank()) {
            digest.update(ownBytes)
        } else {
            val peerBytes = runCatching { Base64.decode(peerPublicKeyBase64, Base64.NO_WRAP) }.getOrNull()
            if (peerBytes != null) {
                // Canonical lexicographical order so both devices display the exact same number
                if (compareBytes(ownBytes, peerBytes) <= 0) {
                    digest.update(ownBytes)
                    digest.update(peerBytes)
                } else {
                    digest.update(peerBytes)
                    digest.update(ownBytes)
                }
            } else {
                digest.update(ownBytes)
            }
        }
        val hash = digest.digest()
        val sb = StringBuilder()
        for (i in 0 until 6) {
            val chunk = ((hash[i * 2].toInt() and 0xFF) shl 8) or (hash[i * 2 + 1].toInt() and 0xFF)
            if (i > 0) sb.append(' ')
            sb.append((chunk % 10000).toString().padStart(4, '0'))
        }
        return sb.toString()
    }

    /**
     * Encrypts plaintext for a peer when their ECDH public key is known; otherwise wraps with
     * the device's local Keystore AES-256-GCM key for safe at-rest/queue protection until key exchange.
     */
    fun encryptForPeer(plaintext: String, peerPublicKeyBase64: String?): String {
        val key = deriveSessionKeyOrLocal(peerPublicKeyBase64)
        val iv = ByteArray(GCM_IV_LENGTH).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        val mode = if (peerPublicKeyBase64.isNullOrBlank()) "L" else "E"
        return "$ENVELOPE_PREFIX$mode:$ivB64:$ctB64"
    }

    /**
     * Decrypts a compact MeshLink envelope (`ML1:E:...` or `ML1:L:...`).
     * Returns null if decryption fails or authentication tag mismatches.
     */
    fun decryptEnvelope(envelope: String, senderPublicKeyBase64: String?): String? {
        if (!envelope.startsWith(ENVELOPE_PREFIX)) return null
        return runCatching {
            val parts = envelope.removePrefix(ENVELOPE_PREFIX).split(":")
            if (parts.size != 3) return null
            val mode = parts[0]
            val iv = Base64.decode(parts[1], Base64.NO_WRAP)
            val ct = Base64.decode(parts[2], Base64.NO_WRAP)
            val key = if (mode == "E") {
                if (senderPublicKeyBase64.isNullOrBlank()) return null
                deriveSessionKey(senderPublicKeyBase64)
            } else {
                getOrCreateLocalMasterKey()
            }
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    /**
     * Generates a compact AES-256-GCM encrypted envelope using a shared passphrase/channel key
     * for local Bluetooth / Wi-Fi Direct broadcasts prior to full ECDH exchange.
     */
    fun encryptWithChannelKey(plaintext: String, channelId: String): String {
        val key = deriveChannelKey(channelId)
        val iv = ByteArray(GCM_IV_LENGTH).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        return "${ENVELOPE_PREFIX}C:${Base64.encodeToString(iv, Base64.NO_WRAP)}:${Base64.encodeToString(ciphertext, Base64.NO_WRAP)}"
    }

    fun decryptWithChannelKey(envelope: String, channelId: String): String? {
        if (!envelope.startsWith("${ENVELOPE_PREFIX}C:")) return null
        return runCatching {
            val parts = envelope.removePrefix("${ENVELOPE_PREFIX}C:").split(":")
            if (parts.size != 2) return null
            val key = deriveChannelKey(channelId)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, Base64.decode(parts[0], Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    private fun deriveChannelKey(channelId: String): SecretKey {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("meshlink-v1-channel:$channelId".toByteArray(StandardCharsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }

    private fun deriveSessionKeyOrLocal(peerPublicKeyBase64: String?): SecretKey {
        if (peerPublicKeyBase64.isNullOrBlank()) return getOrCreateLocalMasterKey()
        return runCatching { deriveSessionKey(peerPublicKeyBase64) }
            .getOrElse { getOrCreateLocalMasterKey() }
    }

    private fun deriveSessionKey(peerPublicKeyBase64: String): SecretKey {
        val peerBytes = Base64.decode(peerPublicKeyBase64, Base64.NO_WRAP)
        val peerPublicKey: PublicKey = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(peerBytes))
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(identityKeyPair.private)
        agreement.doPhase(peerPublicKey, true)
        val sharedSecret = agreement.generateSecret()
        val kdf = MessageDigest.getInstance("SHA-256").apply {
            update(sharedSecret)
            update("meshlink-ecdh-aes256-v1".toByteArray(StandardCharsets.UTF_8))
        }
        return SecretKeySpec(kdf.digest(), "AES")
    }

    private fun loadOrCreateIdentityKeyPair(): KeyPair {
        val wrappedPriv = prefs.getString(KEY_WRAPPED_PRIV, null)
        val wrappedIv = prefs.getString(KEY_WRAPPED_IV, null)
        val pubB64 = prefs.getString(KEY_PUB, null)
        if (wrappedPriv != null && wrappedIv != null && pubB64 != null) {
            val restored = runCatching {
                val master = getOrCreateLocalMasterKey()
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, master, GCMParameterSpec(GCM_TAG_BITS, Base64.decode(wrappedIv, Base64.NO_WRAP)))
                val privBytes = cipher.doFinal(Base64.decode(wrappedPriv, Base64.NO_WRAP))
                val pubBytes = Base64.decode(pubB64, Base64.NO_WRAP)
                val kf = KeyFactory.getInstance("EC")
                val priv: PrivateKey = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
                val pub: PublicKey = kf.generatePublic(X509EncodedKeySpec(pubBytes))
                KeyPair(pub, priv)
            }.getOrNull()
            if (restored != null) return restored
        }

        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        val pair = kpg.generateKeyPair()
        val master = getOrCreateLocalMasterKey()
        val iv = ByteArray(GCM_IV_LENGTH).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, master, GCMParameterSpec(GCM_TAG_BITS, iv))
        val wrapped = cipher.doFinal(pair.private.encoded)
        prefs.edit()
            .putString(KEY_WRAPPED_PRIV, Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .putString(KEY_WRAPPED_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(KEY_PUB, Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP))
            .apply()
        return pair
    }

    private fun getOrCreateLocalMasterKey(): SecretKey {
        val existing = keyStore.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun compareBytes(a: ByteArray, b: ByteArray): Int {
        val min = minOf(a.size, b.size)
        for (i in 0 until min) {
            val cmp = (a[i].toInt() and 0xFF).compareTo(b[i].toInt() and 0xFF)
            if (cmp != 0) return cmp
        }
        return a.size.compareTo(b.size)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "meshlink_keystore_master_aes256"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128
        private const val PREFS_NAME = "meshlink_identity_keys"
        private const val KEY_WRAPPED_PRIV = "wrapped_ec_priv"
        private const val KEY_WRAPPED_IV = "wrapped_ec_iv"
        private const val KEY_PUB = "ec_pub"
        const val ENVELOPE_PREFIX = "ML1:"
    }
}
