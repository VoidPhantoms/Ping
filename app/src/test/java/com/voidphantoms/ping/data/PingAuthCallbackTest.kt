package com.voidphantoms.ping.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PingAuthCallbackTest {
    @Test
    fun parsesSupabaseSignupTokensFromFragment() {
        val now = 1_700_000_000L
        val result = PingAuthCallback.parse(
            "${PingAuthCallback.REDIRECT_URL}#access_token=access-token-example&refresh_token=refresh-token-example&expires_in=3600&type=signup",
            now
        )

        assertEquals("access-token-example", result.accessToken)
        assertEquals("refresh-token-example", result.refreshToken)
        assertEquals(now + 3600L, result.expiresAtEpochSeconds)
    }

    @Test
    fun parsesTokenParametersFromQueryWhenPresentThere() {
        val now = 1_700_000_000L
        val result = PingAuthCallback.parse(
            "${PingAuthCallback.REDIRECT_URL}?access_token=query-access-token&refresh_token=query-refresh-token&expires_at=${now + 600L}",
            now
        )

        assertEquals("query-access-token", result.accessToken)
        assertEquals("query-refresh-token", result.refreshToken)
        assertEquals(now + 600L, result.expiresAtEpochSeconds)
    }

    @Test
    fun rejectsNonPingRedirects() {
        assertThrows(IllegalArgumentException::class.java) {
            PingAuthCallback.parse("https://example.com/#access_token=access&refresh_token=refresh")
        }
    }

    @Test
    fun rejectsMissingRefreshToken() {
        assertThrows(IllegalArgumentException::class.java) {
            PingAuthCallback.parse("${PingAuthCallback.REDIRECT_URL}#access_token=access-token-example")
        }
    }

    @Test
    fun reportsSupabaseCallbackErrorsWithoutEchoingTheIncomingUrl() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            PingAuthCallback.parse("${PingAuthCallback.REDIRECT_URL}#error=access_denied&error_description=Email+link+expired&access_token=secret-token")
        }
        assertEquals("Email link expired", error.message)
    }
}
