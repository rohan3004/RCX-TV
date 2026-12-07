package com.rcx.tv.data

import com.rcx.tv.R
import com.rcx.tv.i18n.UiText
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.URI

/**
 * Cleartext (`http://`) policy for every call that carries the server access code or talks to an RCX-TV
 * server: plain HTTP is allowed only to private, loopback, link-local or `.local` hosts, i.e. the home
 * network. Anything else must be `https://`.
 *
 * Android's network security config cannot express CIDR ranges, so this is enforced in code. Hosts are
 * never resolved here: a name other than `localhost` / `*.local` is public as far as this check goes,
 * so a DNS answer cannot turn a public name into a "private" one.
 *
 * Not applied to Jio/CDN streams or to user IPTV playlists (those may be public `http://`, see the plan, S2).
 */
object NetPolicy {

    /** True when plain HTTP to [host] stays on the local network. */
    fun isPrivateHost(host: String?): Boolean {
        var h = host?.trim()?.lowercase().orEmpty()
        if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length - 1)
        if (h.isEmpty()) return false
        if (h == "localhost" || h.endsWith(".localhost")) return true
        if (h.endsWith(".local")) return h.length > ".local".length
        parseIpv4(h)?.let { return isPrivateV4(it) }
        if (h.contains(':')) return isPrivateV6(h)
        return false
    }

    /** True when a request to [url] is allowed: any `https`, or `http` to a private host. Other schemes are not. */
    fun isAllowedForServer(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        return when (uri.scheme?.lowercase()) {
            "https" -> !uri.host.isNullOrBlank()
            "http" -> isPrivateHost(uri.host)
            else -> false
        }
    }

    /** Throws [UserFacingException] for a server URL that would send the access code over public cleartext. */
    fun requireAllowedForServer(url: String) {
        if (!isAllowedForServer(url)) {
            throw UserFacingException(
                UiText.of(R.string.error_cleartext_blocked),
                "Plain http:// is only allowed for devices on your home network. Use https:// for this server.",
            )
        }
    }

    /** OkHttp interceptor with the same rule, for clients that talk to the server. */
    val lanOnlyInterceptor: Interceptor = Interceptor { chain ->
        val req = chain.request()
        if (!req.isHttps && !isPrivateHost(req.url.host)) {
            throw IOException("Blocked: plain http:// to a non-local host (use https)")
        }
        chain.proceed(req)
    }

    internal fun parseIpv4(h: String): IntArray? {
        val parts = h.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for ((i, p) in parts.withIndex()) {
            if (p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' }) return null
            val n = p.toInt()
            if (n > 255) return null
            out[i] = n
        }
        return out
    }

    private fun isPrivateV4(b: IntArray): Boolean = when {
        b[0] == 10 -> true
        b[0] == 127 -> true
        b[0] == 172 && b[1] in 16..31 -> true
        b[0] == 192 && b[1] == 168 -> true
        b[0] == 169 && b[1] == 254 -> true
        else -> false
    }

    /** Only called with a string that contains ':', which InetAddress parses as a literal (no DNS lookup). */
    private fun isPrivateV6(h: String): Boolean {
        val lit = h.substringBefore('%')
        if (lit.isEmpty() || !lit.all { it in '0'..'9' || it in 'a'..'f' || it == ':' || it == '.' }) return false
        val addr = runCatching { InetAddress.getByName(lit) }.getOrNull() ?: return false
        val b = addr.address
        if (b.size == 4) return isPrivateV4(IntArray(4) { b[it].toInt() and 0xFF }) // ::ffff:a.b.c.d
        if (b.size != 16) return false
        if (addr.isLoopbackAddress) return true
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        return (b0 and 0xFE) == 0xFC || (b0 == 0xFE && (b1 and 0xC0) == 0x80) // fc00::/7, fe80::/10
    }
}
