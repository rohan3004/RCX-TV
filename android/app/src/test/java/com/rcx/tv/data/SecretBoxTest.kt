package com.rcx.tv.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class SecretBoxTest {

    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun cipher(key: SecretKey = newKey()) = AesGcmSecretCipher(SecretKeyProvider { key })

    @After fun restore() { SecretBox.cipher = AesGcmSecretCipher(AndroidKeystoreKeyProvider()) }

    @Test fun roundTrip_andFormat() {
        val c = cipher()
        val blob = c.encrypt("sso-token-123")!!
        assertTrue(blob.startsWith("v1:"))
        assertEquals(3, blob.split(':').size)
        assertFalse(blob.contains("sso-token-123"))
        assertEquals("sso-token-123", c.decrypt(blob))
    }

    @Test fun unicodeAndLongValues() {
        val c = cipher()
        val v = "पासवर्ड-" + "x".repeat(5000)
        assertEquals(v, c.decrypt(c.encrypt(v)!!))
    }

    @Test fun eachEncryptionUsesAFreshIv() {
        val c = cipher()
        assertNotEquals(c.encrypt("same"), c.encrypt("same"))
    }

    @Test fun tamperedCiphertextIsRejected() {
        val c = cipher()
        val parts = c.encrypt("secret")!!.split(':').toMutableList()
        val ct = parts[2].toCharArray()
        ct[0] = if (ct[0] == 'A') 'B' else 'A'
        parts[2] = String(ct)
        assertNull(c.decrypt(parts.joinToString(":")))
    }

    @Test fun wrongKeyAndGarbageGiveNullNotAnException() {
        val blob = cipher().encrypt("secret")!!
        assertNull(cipher().decrypt(blob))
        assertNull(cipher().decrypt("v1:not-base64:@@@"))
        assertNull(cipher().decrypt("v1:"))
        assertNull(cipher().decrypt("plain"))
    }

    @Test fun keyProviderFailureNeverThrows() {
        val broken = AesGcmSecretCipher(SecretKeyProvider { throw IllegalStateException("keystore gone") })
        assertNull(broken.encrypt("secret"))
        assertNull(broken.decrypt("v1:AAAAAAAAAAAAAAAA:AAAA"))
    }

    @Test fun secretBox_legacyPlaintextIsReadAsIs() {
        SecretBox.cipher = cipher()
        assertEquals("legacy-token", SecretBox.open("legacy-token"))
        assertFalse(SecretBox.isEncrypted("legacy-token"))
        assertNull(SecretBox.open(null))
        assertEquals("", SecretBox.open(""))
    }

    @Test fun secretBox_sealOpenAndEmpty() {
        SecretBox.cipher = cipher()
        val sealed = SecretBox.seal("abc")!!
        assertTrue(SecretBox.isEncrypted(sealed))
        assertEquals("abc", SecretBox.open(sealed))
        assertEquals("", SecretBox.seal(""))
    }

    @Test fun secretBox_undecryptableValueIsAbsent_andFailedSealWritesNothing() {
        SecretBox.cipher = cipher()
        val sealed = SecretBox.seal("abc")!!
        SecretBox.cipher = cipher() // key lost / different key
        assertNull(SecretBox.open(sealed))
        SecretBox.cipher = AesGcmSecretCipher(SecretKeyProvider { throw IllegalStateException() })
        assertNull(SecretBox.seal("abc")) // never falls back to plaintext
    }
}
