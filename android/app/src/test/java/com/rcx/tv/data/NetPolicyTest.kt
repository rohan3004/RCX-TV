package com.rcx.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetPolicyTest {

    @Test fun privateIpv4Ranges() {
        listOf("10.0.0.1", "10.255.255.255", "172.16.0.1", "172.31.255.254", "192.168.1.20", "169.254.10.1", "127.0.0.1", "127.1.2.3")
            .forEach { assertTrue(it, NetPolicy.isPrivateHost(it)) }
    }

    @Test fun publicIpv4IsNotPrivate() {
        listOf("8.8.8.8", "172.15.0.1", "172.32.0.1", "192.169.1.1", "11.0.0.1", "169.253.1.1", "100.64.0.1", "1.2.3.256")
            .forEach { assertFalse(it, NetPolicy.isPrivateHost(it)) }
    }

    @Test fun odd_ipv4_spellings_are_not_trusted() {
        listOf("192.168.1", "0x7f.0.0.1", "127.1", "2130706433", "192.168.1.1.evil.com", "10.0.0.1:80").forEach {
            assertFalse(it, NetPolicy.isPrivateHost(it))
        }
    }

    @Test fun localHostnames() {
        assertTrue(NetPolicy.isPrivateHost("localhost"))
        assertTrue(NetPolicy.isPrivateHost("rcx.local"))
        assertTrue(NetPolicy.isPrivateHost("RCX-Server.LOCAL"))
        assertFalse(NetPolicy.isPrivateHost(".local"))
        assertFalse(NetPolicy.isPrivateHost("example.com"))
        assertFalse(NetPolicy.isPrivateHost("local.example.com"))
        assertFalse(NetPolicy.isPrivateHost("evil-local"))
        assertFalse(NetPolicy.isPrivateHost("192.168.1.1.nip.io"))
        assertFalse(NetPolicy.isPrivateHost(""))
        assertFalse(NetPolicy.isPrivateHost(null))
    }

    @Test fun ipv6() {
        listOf("::1", "[::1]", "fe80::1", "fd12:3456::1", "fc00::1", "[fe80::1%wlan0]", "::ffff:192.168.1.5").forEach { assertTrue(it, NetPolicy.isPrivateHost(it)) }
        listOf("2001:4860:4860::8888", "[2606:4700::1111]", "::ffff:8.8.8.8", "zz::1").forEach { assertFalse(it, NetPolicy.isPrivateHost(it)) }
    }

    @Test fun serverUrls_httpOnlyOnLan_httpsAnywhere() {
        assertTrue(NetPolicy.isAllowedForServer("http://192.168.1.10:29180/api/credentials"))
        assertTrue(NetPolicy.isAllowedForServer("http://rcx.local:8080"))
        assertTrue(NetPolicy.isAllowedForServer("http://[fe80::1]:8080/x"))
        assertTrue(NetPolicy.isAllowedForServer("https://tv.example.org/api"))
        assertFalse(NetPolicy.isAllowedForServer("http://tv.example.org/api"))
        assertFalse(NetPolicy.isAllowedForServer("http://8.8.8.8:8080"))
        assertFalse(NetPolicy.isAllowedForServer("ftp://192.168.1.1/"))
        assertFalse(NetPolicy.isAllowedForServer("file:///etc/passwd"))
        assertFalse(NetPolicy.isAllowedForServer("not a url"))
        assertFalse(NetPolicy.isAllowedForServer("https://"))
    }

    @Test fun userInfoTrickDoesNotFoolTheHostCheck() {
        assertFalse(NetPolicy.isAllowedForServer("http://192.168.1.1@evil.example.com/"))
        assertFalse(NetPolicy.isAllowedForServer("http://192.168.1.1%40evil.example.com/"))
        assertFalse(NetPolicy.isAllowedForServer("http://evil.example.com#@192.168.1.1/"))
    }

    private fun run(url: String): Result<Int> {
        val req = okhttp3.Request.Builder().url(url).build()
        val chain = object : okhttp3.Interceptor.Chain {
            override fun request() = req
            override fun proceed(request: okhttp3.Request): okhttp3.Response =
                okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK").build()
            override fun connection(): okhttp3.Connection? = null
            override fun call(): okhttp3.Call = throw UnsupportedOperationException()
            override fun connectTimeoutMillis() = 0
            override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            override fun readTimeoutMillis() = 0
            override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            override fun writeTimeoutMillis() = 0
            override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
        }
        return runCatching { NetPolicy.lanOnlyInterceptor.intercept(chain).code }
    }

    @Test fun interceptor_blocksPublicCleartext_allowsLanAndHttps() {
        assertEquals(200, run("http://192.168.1.10:29180/api/x").getOrNull())
        assertEquals(200, run("http://rcx.local/x").getOrNull())
        assertEquals(200, run("https://tv.example.org/x").getOrNull())
        assertTrue(run("http://tv.example.org/x").exceptionOrNull() is java.io.IOException)
        assertTrue(run("http://8.8.8.8/x").exceptionOrNull() is java.io.IOException)
    }
}
