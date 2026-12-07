package com.rcx.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdateIntegrityTest {
    private val h = "a".repeat(64)
    private val H = "B1".repeat(32)

    private fun tmp(bytes: ByteArray): File = File.createTempFile("upd", ".apk").apply { writeBytes(bytes); deleteOnExit() }

    @Test fun httpsOnlyAndGithubHostsOnly() {
        assertTrue(AppUpdateManager.isTrustedDownloadUrl("https://github.com/rohan3004/RCX-TV/releases/download/v1/RCX-TV-v1.apk"))
        assertTrue(AppUpdateManager.isTrustedDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset/1"))
        assertTrue(AppUpdateManager.isTrustedDownloadUrl("https://release-assets.githubusercontent.com/x"))
        assertFalse(AppUpdateManager.isTrustedDownloadUrl("http://github.com/rohan3004/RCX-TV/a.apk"))
        assertFalse(AppUpdateManager.isTrustedDownloadUrl("https://evil.example.com/a.apk"))
        assertFalse(AppUpdateManager.isTrustedDownloadUrl("https://github.com.evil.com/a.apk"))
        assertFalse(AppUpdateManager.isTrustedDownloadUrl("https://evilgithubusercontent.com/a.apk"))
        assertFalse(AppUpdateManager.isTrustedDownloadUrl("ftp://github.com/a"))
        assertFalse(AppUpdateManager.isTrustedDownloadUrl("https://github.com@evil.com/a"))
    }

    @Test fun parseSha256_formats() {
        assertEquals(h, AppUpdateManager.parseSha256(h))
        assertEquals(h, AppUpdateManager.parseSha256("sha256:$h"))
        assertEquals(h, AppUpdateManager.parseSha256("$h  RCX-TV-v1.apk\n"))
        assertEquals(h, AppUpdateManager.parseSha256("$h *RCX-TV-v1.apk"))
        assertEquals(H.lowercase(), AppUpdateManager.parseSha256(H))
    }

    @Test fun parseSha256_prefersTheLineForThisFile() {
        val other = "c".repeat(64)
        val text = "$other  other.apk\n$h  RCX-TV-v1.apk\n"
        assertEquals(h, AppUpdateManager.parseSha256(text, "RCX-TV-v1.apk"))
    }

    @Test fun parseSha256_rejectsGarbage() {
        assertNull(AppUpdateManager.parseSha256(null))
        assertNull(AppUpdateManager.parseSha256(""))
        assertNull(AppUpdateManager.parseSha256("not a hash"))
        assertNull(AppUpdateManager.parseSha256("a".repeat(63)))
        assertNull(AppUpdateManager.parseSha256("g".repeat(64)))
        assertNull(AppUpdateManager.parseSha256("<html>404</html>"))
    }

    @Test fun verifySha256_matchesAndMismatches() {
        val f = tmp("hello".toByteArray())
        val hello = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        assertEquals(hello, AppUpdateManager.sha256Hex(f))
        assertTrue(AppUpdateManager.verifySha256(f, hello))
        assertTrue(AppUpdateManager.verifySha256(f, hello.uppercase()))
        assertFalse(AppUpdateManager.verifySha256(f, "0".repeat(64)))
        f.writeBytes("hellO".toByteArray()) // tampered after download
        assertFalse(AppUpdateManager.verifySha256(f, hello))
    }

    @Test fun verifySha256_refusesMissingExpectationOrFile() {
        val f = tmp("x".toByteArray())
        assertFalse(AppUpdateManager.verifySha256(f, null))
        assertFalse(AppUpdateManager.verifySha256(f, ""))
        assertFalse(AppUpdateManager.verifySha256(f, "abc"))
        assertFalse(AppUpdateManager.verifySha256(File("/nonexistent/none.apk"), h))
    }

    @Test fun assetSelection() {
        val apk = AppUpdateManager.Asset("RCX-TV-v1.2.apk", "https://github.com/a", 10)
        val sum = AppUpdateManager.Asset("RCX-TV-v1.2.apk.sha256", "https://github.com/b", 1)
        val other = AppUpdateManager.Asset("notes.txt", "https://github.com/c", 1)
        val list = listOf(other, sum, apk)
        assertEquals(apk, AppUpdateManager.pickApk(list))
        assertEquals(sum, AppUpdateManager.pickChecksumAsset(list, apk))
        assertNull(AppUpdateManager.pickChecksumAsset(listOf(apk), apk))
        assertNull(AppUpdateManager.pickApk(listOf(other, sum)))
        val old = AppUpdateManager.Asset("JTV-v1.apk", "https://github.com/d", 1)
        assertEquals(old, AppUpdateManager.pickApk(listOf(AppUpdateManager.Asset("zzz.apk", "https://github.com/e", 1), old)))
    }
}
