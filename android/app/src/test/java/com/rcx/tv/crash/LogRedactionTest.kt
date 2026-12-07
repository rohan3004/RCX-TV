package com.rcx.tv.crash

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixtures for the kinds of text that reach logs and crash reports (plan S13). */
class LogRedactionTest {

    @Test fun xtreamQueryLogin() {
        val out = Redact.secrets("GET http://tv.example.org:8080/player_api.php?username=alice&password=hunter2&action=get_live_streams")
        assertFalse(out, out.contains("alice") || out.contains("hunter2"))
        assertTrue(out, out.contains("action=get_live_streams"))
    }

    @Test fun credentialsEmbeddedInUrl() {
        val out = Redact.secrets("Failed https://bob:s3cret@iptv.example.org/list.m3u")
        assertFalse(out, out.contains("bob") || out.contains("s3cret"))
        assertTrue(out, out.contains("iptv.example.org/list.m3u"))
    }

    @Test fun bearerAccessCodeAndMobile() {
        val out = Redact.secrets("Authorization: Bearer abc123XYZ and mobile=9876543210 plus +91 9876543210")
        assertFalse(out, out.contains("abc123XYZ") || out.contains("9876543210"))
    }

    @Test fun ssoTokenJson() {
        val out = Redact.secrets("""{"ssoToken":"tok-value-1","authToken":"tok-value-2","crmid":"123456"}""")
        assertFalse(out, out.contains("tok-value") || out.contains("123456"))
    }

    @Test fun ordinaryTextIsUntouched() {
        val s = "Zap to channel 12 took 640 ms (drm=false)"
        assert(Redact.secrets(s) == s)
    }
}
