package com.voidphantoms.ping.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PingRealtimeUrlTest {
    @Test
    fun buildsHttpsHandshakeUrlForSupabaseRealtime() {
        val url = buildPingRealtimeHandshakeUrl(
            "https://project-ref.supabase.co",
            "sb_publishable_test_key"
        )

        // OkHttp accepts HTTPS here and upgrades the request to WSS internally.
        assertEquals("https", url.scheme)
        assertEquals("/realtime/v1/websocket", url.encodedPath)
        assertEquals("sb_publishable_test_key", url.queryParameter("apikey"))
        assertEquals("1.0.0", url.queryParameter("vsn"))
    }

    @Test
    fun rejectsRestEndpointInsteadOfProjectUrl() {
        assertThrows(IllegalArgumentException::class.java) {
            buildPingRealtimeHandshakeUrl(
                "https://project-ref.supabase.co/rest/v1/",
                "sb_publishable_test_key"
            )
        }
    }

    @Test
    fun rejectsNonHttpsProjectUrl() {
        assertThrows(IllegalArgumentException::class.java) {
            buildPingRealtimeHandshakeUrl(
                "http://project-ref.supabase.co",
                "sb_publishable_test_key"
            )
        }
    }

    @Test
    fun rejectsMissingPublishableKey() {
        assertThrows(IllegalArgumentException::class.java) {
            buildPingRealtimeHandshakeUrl(
                "https://project-ref.supabase.co",
                "   "
            )
        }
    }
}
