package com.voidphantoms.ping.data

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/** Tokens received only after the callback has passed strict URI and parameter validation. */
internal data class PingAuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSeconds: Long
)

/**
 * Parser for the Supabase email-confirmation deep link used by Ping.
 * It intentionally never logs or includes the incoming URL in an error message because
 * the URL contains bearer credentials in its fragment.
 */
internal object PingAuthCallback {
    const val REDIRECT_URL = "com.voidphantoms.ping://auth-callback"
    private const val MAX_TOKEN_LENGTH = 16_384

    fun parse(rawUrl: String, nowEpochSeconds: Long = System.currentTimeMillis() / 1000L): PingAuthTokens {
        val uri = try {
            URI(rawUrl)
        } catch (_: Exception) {
            throw IllegalArgumentException("This is not a valid Ping confirmation link.")
        }

        val correctEndpoint =
            uri.scheme?.equals("com.voidphantoms.ping", ignoreCase = true) == true &&
            uri.host?.equals("auth-callback", ignoreCase = true) == true &&
            uri.rawUserInfo == null && uri.port == -1 &&
            (uri.rawPath.isNullOrEmpty() || uri.rawPath == "/")
        require(correctEndpoint) { "This link is not a Ping confirmation link." }

        val parameters = linkedMapOf<String, String>().apply {
            putAll(parseParameters(uri.rawQuery))
            // Supabase's implicit email-confirmation response places tokens in the URL fragment.
            putAll(parseParameters(uri.rawFragment))
        }

        val authError = parameters["error_description"]
            ?: parameters["error"]
            ?: parameters["error_code"]
        if (!authError.isNullOrBlank()) {
            throw IllegalArgumentException(authError.take(180))
        }

        val accessToken = parameters["access_token"]
            ?.takeIf { it.isNotBlank() && it.length <= MAX_TOKEN_LENGTH }
            ?: throw IllegalArgumentException(
                "The confirmation link did not contain a Ping session. Request a new email and open its link on this device."
            )
        val refreshToken = parameters["refresh_token"]
            ?.takeIf { it.isNotBlank() && it.length <= MAX_TOKEN_LENGTH }
            ?: throw IllegalArgumentException(
                "The confirmation link did not contain a refresh token. Request a new confirmation email."
            )

        val expiresAt = parameters["expires_at"]?.toLongOrNull()
            ?: (nowEpochSeconds + (parameters["expires_in"]?.toLongOrNull() ?: 3600L))
        require(expiresAt > nowEpochSeconds) {
            "This confirmation link has expired. Request a new confirmation email."
        }

        return PingAuthTokens(accessToken, refreshToken, expiresAt)
    }

    private fun parseParameters(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val values = linkedMapOf<String, String>()
        raw.split('&').forEach { part ->
            if (part.isBlank()) return@forEach
            val separator = part.indexOf('=')
            val rawKey = if (separator >= 0) part.substring(0, separator) else part
            val rawValue = if (separator >= 0) part.substring(separator + 1) else ""
            val key = URLDecoder.decode(rawKey, StandardCharsets.UTF_8.name())
            val value = URLDecoder.decode(rawValue, StandardCharsets.UTF_8.name())
            if (key.isNotBlank()) values[key] = value
        }
        return values
    }
}
