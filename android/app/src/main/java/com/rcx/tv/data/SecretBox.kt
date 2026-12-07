package com.rcx.tv.data

import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Encrypts secret values (Jio tokens, server access code, playlist passwords) before they reach DataStore.
 * Stored form: `v1:<base64 iv>:<base64 ciphertext+tag>`. Anything without that prefix is legacy plaintext.
 *
 * Failure policy: [encrypt] / [decrypt] never throw and never log the value. A failure yields `null`, so a
 * value that cannot be protected is not written, and a value that cannot be read counts as absent (the user
 * signs in again). Plaintext is never used as a fallback for new writes.
 */
interface SecretCipher {
    fun encrypt(plain: String): String?
    fun decrypt(blob: String): String?
}

/** Supplies the AES key; a fake in tests, the Android Keystore key in the app. */
fun interface SecretKeyProvider {
    fun key(): SecretKey
}

@OptIn(ExperimentalEncodingApi::class)
class AesGcmSecretCipher(
    private val keys: SecretKeyProvider,
    private val random: SecureRandom = SecureRandom(),
) : SecretCipher {

    override fun encrypt(plain: String): String? = try {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.ENCRYPT_MODE, keys.key(), GCMParameterSpec(TAG_BITS, iv))
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        PREFIX + Base64.Default.encode(iv) + ":" + Base64.Default.encode(ct)
    } catch (_: Exception) {
        null
    }

    override fun decrypt(blob: String): String? = try {
        val parts = blob.split(':')
        if (parts.size != 3 || parts[0] + ":" != PREFIX) null
        else {
            val iv = Base64.Default.decode(parts[1])
            val ct = Base64.Default.decode(parts[2])
            if (iv.size != IV_BYTES) null
            else {
                val c = Cipher.getInstance(TRANSFORMATION)
                c.init(Cipher.DECRYPT_MODE, keys.key(), GCMParameterSpec(TAG_BITS, iv))
                String(c.doFinal(ct), Charsets.UTF_8)
            }
        }
    } catch (_: Exception) { // tampered data, wrong/lost key, Keystore failure, bad base64
        null
    }

    companion object {
        const val PREFIX = "v1:"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
    }
}

/** AES-256 key held in the Android Keystore (alias [ALIAS]); created on first use. */
class AndroidKeystoreKeyProvider(private val alias: String = ALIAS) : SecretKeyProvider {
    @Volatile private var cached: SecretKey? = null

    override fun key(): SecretKey {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
            val existing = ks.getKey(alias, null) as? SecretKey
            val key = existing ?: createKey()
            cached = key
            return key
        }
    }

    private fun createKey(): SecretKey {
        val gen = KeyGenerator.getInstance("AES", PROVIDER)
        gen.init(
            android.security.keystore.KeyGenParameterSpec.Builder(
                alias,
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(false) // we supply our own random 12-byte IV
                .build(),
        )
        return gen.generateKey()
    }

    companion object {
        const val ALIAS = "rcx_settings_v1"
        private const val PROVIDER = "AndroidKeyStore"
    }
}

/** Process-wide access to the cipher; tests swap [cipher]. */
object SecretBox {
    @Volatile var cipher: SecretCipher = AesGcmSecretCipher(AndroidKeystoreKeyProvider())

    fun isEncrypted(stored: String?): Boolean = stored != null && stored.startsWith(AesGcmSecretCipher.PREFIX)

    /** Encrypts [plain]; empty stays empty. Null when the key store failed (the caller must not store plaintext). */
    fun seal(plain: String): String? = if (plain.isEmpty()) "" else cipher.encrypt(plain)

    /**
     * The plaintext for a stored value: a legacy plaintext value is returned as is (it is re-encrypted by
     * [SettingsManager.migrateSecrets]); an encrypted value that cannot be opened gives null.
     */
    fun open(stored: String?): String? = when {
        stored == null -> null
        stored.isEmpty() -> ""
        !isEncrypted(stored) -> stored
        else -> cipher.decrypt(stored)
    }
}
