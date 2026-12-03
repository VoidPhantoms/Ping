package com.voidphantoms.ping.data

import android.content.Context
import android.net.Uri
import com.voidphantoms.ping.BuildConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Supabase Auth + PostgREST + Storage client. Only the public publishable key is shipped in the APK. */
class PingBackend(context: Context) {
    internal val baseUrl = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
    internal val publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
    val isConfigured: Boolean
        get() = publishableKey.isNotBlank() && runCatching {
            val projectUrl = baseUrl.toHttpUrl()
            projectUrl.scheme == "https" && projectUrl.encodedPath == "/" &&
                projectUrl.encodedQuery == null && projectUrl.encodedFragment == null
        }.getOrDefault(false)
    val sessionStore = SecureSessionStore(context)
    @Volatile private var session: PingSession? = sessionStore.load()

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    fun currentSession(): PingSession? = session

    fun signUp(email: String, password: String, username: String, displayName: String): JSONObject {
        if (!isConfigured) throw IOException("Ping is not connected to Supabase. Check the Project URL and publishable key.")
        val payload = JSONObject()
            .put("email", email.trim())
            .put("password", password)
            .put("data", JSONObject().put("username", username.trim().lowercase()).put("display_name", displayName.trim()))
        val signupUrl = (baseUrl + "/auth/v1/signup").toHttpUrl().newBuilder()
            .addQueryParameter("redirect_to", PingAuthCallback.REDIRECT_URL)
            .build()
            .toString()
        val result = JSONObject(requestRawUrl(signupUrl, "POST", payload, authenticated = false))
        acceptSession(result)
        return result
    }

    /**
     * Completes the email-confirmation link. The access token is validated against
     * Supabase's /auth/v1/user endpoint before the encrypted session store is updated.
     */
    fun completeAuthCallback(callbackUrl: String) {
        if (!isConfigured) throw IOException("Ping is not connected to Supabase. Check the Project URL and publishable key.")
        val tokens = PingAuthCallback.parse(callbackUrl)
        val userUrl = (baseUrl + "/auth/v1/user").toHttpUrl()
        val request = Request.Builder()
            .url(userUrl)
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer ${tokens.accessToken}")
            .header("Accept", "application/json")
            .get()
            .build()
        val user = http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException(errorMessage(raw, response.code))
            JSONObject(raw)
        }
        val verifiedUserId = user.optString("id")
        if (verifiedUserId.isBlank()) throw IOException("Supabase did not return a valid account for this confirmation link.")

        val response = JSONObject()
            .put("access_token", tokens.accessToken)
            .put("refresh_token", tokens.refreshToken)
            .put("expires_at", tokens.expiresAtEpochSeconds)
            .put("user", user)
        acceptSession(response)
        val savedSession = session
        if (savedSession == null || savedSession.userId != verifiedUserId) {
            throw IOException("Ping could not save the verified account session. Please sign in again.")
        }
    }

    fun signIn(email: String, password: String): JSONObject {
        val result = request("/auth/v1/token?grant_type=password", "POST", JSONObject()
            .put("email", email.trim()).put("password", password), authenticated = false)
        acceptSession(result)
        return result
    }

    fun signOut() {
        runCatching { request("/auth/v1/logout", "POST", JSONObject(), authenticated = true) }
        session = null
        sessionStore.clear()
    }

    fun ensureSession() {
        val current = session ?: throw IOException("Sign in to continue.")
        if (current.accessToken.isBlank()) throw IOException("Your session expired. Sign in again.")
        if (current.expiresAtEpochSeconds > 0 && current.expiresAtEpochSeconds < (System.currentTimeMillis() / 1000L) + 45) {
            refreshSession()
        }
    }

    @Synchronized private fun refreshSession() {
        val current = session ?: throw IOException("Sign in to continue.")
        val result = request("/auth/v1/token?grant_type=refresh_token", "POST",
            JSONObject().put("refresh_token", current.refreshToken), authenticated = false, retryOnUnauthorized = false)
        acceptSession(result)
        if (session == null) throw IOException("Session refresh failed. Sign in again.")
    }

    fun myProfile(): PingProfile {
        ensureSession()
        val rows = JSONArray(requestRaw("/rest/v1/rpc/ping_my_profile", "POST", JSONObject(), true))
        if (rows.length() == 0) throw IOException("Your Ping profile is missing. Re-register or contact the project owner.")
        return PingProfile.fromJson(rows.getJSONObject(0))
    }

    fun updateProfile(displayName: String, about: String) {
        ensureSession()
        val uid = session!!.userId
        request("/rest/v1/profiles?id=eq.$uid", "PATCH", JSONObject()
            .put("display_name", displayName.trim()).put("about", about.trim()), prefer = "return=minimal")
    }

    fun searchPeople(query: String): List<PingProfile> {
        ensureSession()
        val clean = query.trim().removePrefix("@").lowercase()
            .filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }
        if (clean.length < 3) return emptyList()
        val payload = JSONObject().put("p_username", clean)
        return parseProfiles(requestRaw("/rest/v1/rpc/ping_search_people", "POST", payload, true))
    }

    fun listConversations(): List<PingConversation> {
        ensureSession()
        val arr = JSONArray(requestRaw("/rest/v1/rpc/list_my_conversations", "POST", JSONObject(), true))
        return (0 until arr.length()).map { PingConversation.fromJson(arr.getJSONObject(it)) }
    }

    fun createDirectConversation(otherUserId: String): String {
        ensureSession()
        val raw = requestRaw("/rest/v1/rpc/create_direct_conversation", "POST", JSONObject().put("p_other_user_id", otherUserId), true)
        return org.json.JSONTokener(raw).nextValue().toString().trim('"')
    }

    fun createGroupConversation(name: String, memberIds: List<String>): String {
        ensureSession()
        val ids = JSONArray().apply { memberIds.distinct().forEach(::put) }
        val raw = requestRaw("/rest/v1/rpc/create_group_conversation", "POST",
            JSONObject().put("p_name", name.trim()).put("p_member_ids", ids), true)
        return org.json.JSONTokener(raw).nextValue().toString().trim('"')
    }

    fun loadMessages(conversationId: String, limit: Int = 120): List<PingMessage> {
        ensureSession()
        val url = (baseUrl + "/rest/v1/messages").toHttpUrl().newBuilder()
            .addQueryParameter("select", "id,conversation_id,sender_id,body,message_type,attachment_path,created_at,deleted_at")
            .addQueryParameter("conversation_id", "eq.$conversationId")
            .addQueryParameter("order", "created_at.asc")
            .addQueryParameter("limit", limit.coerceIn(1, 200).toString())
            .build().toString()
        val arr = JSONArray(requestRawUrl(url, "GET", null, true))
        return (0 until arr.length()).map { PingMessage.fromJson(arr.getJSONObject(it)) }
    }

    fun sendText(conversationId: String, text: String): PingMessage {
        ensureSession()
        val clean = text.trim()
        require(clean.isNotEmpty()) { "Write a message first." }
        require(clean.length <= 4000) { "Messages are limited to 4,000 characters." }
        val payload = JSONObject()
            .put("conversation_id", conversationId)
            .put("sender_id", session!!.userId)
            .put("body", clean)
            .put("message_type", "text")
            .put("client_nonce", UUID.randomUUID().toString())
        val arr = JSONArray(requestRaw("/rest/v1/messages", "POST", payload, true, prefer = "return=representation"))
        return PingMessage.fromJson(arr.getJSONObject(0))
    }

    fun uploadImageAndSend(conversationId: String, bytes: ByteArray, mime: String): PingMessage {
        ensureSession()
        require(bytes.isNotEmpty() && bytes.size <= 12 * 1024 * 1024) { "Choose an image smaller than 12 MB." }
        val ext = if (mime.contains("png")) "png" else if (mime.contains("webp")) "webp" else "jpg"
        val path = "$conversationId/${UUID.randomUUID()}.$ext"
        val objectUrl = (baseUrl + "/storage/v1/object/ping-media/$path").toHttpUrl()
        val request = Request.Builder().url(objectUrl)
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer ${session!!.accessToken}")
            .header("Content-Type", mime)
            .header("x-upsert", "false")
            .post(bytes.toRequestBody(mime.toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException(errorMessage(body, response.code))
        }
        val payload = JSONObject()
            .put("conversation_id", conversationId)
            .put("sender_id", session!!.userId)
            .put("body", "")
            .put("message_type", "image")
            .put("attachment_path", path)
            .put("client_nonce", UUID.randomUUID().toString())
        return PingMessage.fromJson(JSONArray(requestRaw("/rest/v1/messages", "POST", payload, true, prefer = "return=representation")).getJSONObject(0))
    }

    fun signedImageUrl(path: String): String {
        ensureSession()
        val safePath = path.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8") }
        val response = JSONObject(requestRaw("/storage/v1/object/sign/ping-media/$safePath", "POST", JSONObject().put("expiresIn", 3600), true))
        val signed = response.optString("signedURL")
        if (signed.isBlank()) throw IOException("Could not create image URL.")
        return if (signed.startsWith("http")) signed else "$baseUrl/storage/v1${if (signed.startsWith("/")) signed else "/$signed"}"
    }

    fun markRead(conversationId: String) {
        ensureSession()
        val now = java.time.Instant.now().toString()
        request("/rest/v1/conversation_members?conversation_id=eq.$conversationId&user_id=eq.${session!!.userId}",
            "PATCH", JSONObject().put("last_read_at", now), prefer = "return=minimal")
    }

    fun setTyping(conversationId: String, isTyping: Boolean) {
        ensureSession()
        val payload = JSONObject().put("p_conversation_id", conversationId).put("p_is_typing", isTyping)
        requestRaw("/rest/v1/rpc/ping_set_typing", "POST", payload, authenticated = true)
    }

    fun otherTyping(conversationId: String): String? {
        ensureSession()
        val url = (baseUrl + "/rest/v1/typing_presence").toHttpUrl().newBuilder()
            .addQueryParameter("select", "user_id,is_typing,updated_at,profiles(display_name)")
            .addQueryParameter("conversation_id", "eq.$conversationId")
            .addQueryParameter("user_id", "neq.${session!!.userId}")
            .addQueryParameter("is_typing", "eq.true")
            .addQueryParameter("updated_at", "gt.${java.time.Instant.now().minusSeconds(7)}")
            .build().toString()
        val arr = JSONArray(requestRawUrl(url, "GET", null, true))
        if (arr.length() == 0) return null
        val row = arr.getJSONObject(0)
        return row.optJSONObject("profiles")?.optString("display_name")?.takeIf { !it.isNullOrBlank() }
            ?: "Someone"
    }

    fun blockUser(userId: String) {
        ensureSession()
        request("/rest/v1/user_blocks", "POST", JSONObject().put("blocker_id", session!!.userId).put("blocked_id", userId),
            prefer = "resolution=ignore-duplicates,return=minimal")
    }

    fun deleteOwnMessage(messageId: String) {
        ensureSession()
        request("/rest/v1/messages?id=eq.$messageId&sender_id=eq.${session!!.userId}", "PATCH",
            JSONObject().put("deleted_at", java.time.Instant.now().toString()), prefer = "return=minimal")
    }


    fun newRealtime(
        conversationId: String,
        onMessage: (JSONObject) -> Unit,
        onTyping: (String, Boolean) -> Unit,
        onConnection: (Boolean) -> Unit
    ): PingRealtime {
        ensureSession()
        return PingRealtime(baseUrl, publishableKey, { currentAccessToken() }, conversationId, session!!.userId,
            onMessage, onTyping, onConnection)
    }

    fun currentUserId(): String = session?.userId ?: ""

    fun currentAccessToken(): String = session?.accessToken ?: ""

    private fun parseProfiles(raw: String): List<PingProfile> {
        val arr = JSONArray(raw)
        return (0 until arr.length()).map { PingProfile.fromJson(arr.getJSONObject(it)) }
    }

    private fun acceptSession(o: JSONObject) {
        val access = o.optString("access_token")
        val refresh = o.optString("refresh_token")
        val user = o.optJSONObject("user")
        if (access.isNotBlank() && refresh.isNotBlank() && user != null) {
            val expires = o.optLong("expires_at", (System.currentTimeMillis() / 1000L) + o.optLong("expires_in", 3600))
            val newSession = PingSession(access, refresh, user.optString("id"), user.optString("email"), expires)
            session = newSession
            sessionStore.save(newSession)
        }
    }

    private fun request(
        path: String,
        method: String,
        payload: JSONObject? = null,
        authenticated: Boolean = true,
        prefer: String? = null,
        retryOnUnauthorized: Boolean = true
    ): JSONObject = JSONObject(requestRaw(path, method, payload, authenticated, prefer, retryOnUnauthorized).ifBlank { "{}" })

    private fun requestArray(path: String): JSONArray = JSONArray(requestRaw(path, "GET", null, true))

    private fun requestRawUrl(url: String, method: String, payload: JSONObject?, authenticated: Boolean): String =
        execute(url, method, payload, authenticated, null, true)

    private fun requestRaw(
        path: String,
        method: String,
        payload: JSONObject? = null,
        authenticated: Boolean = true,
        prefer: String? = null,
        retryOnUnauthorized: Boolean = true
    ): String {
        if (!isConfigured) throw IOException("Ping is not connected yet. Add your Supabase URL and publishable key to the build settings.")
        if (authenticated) ensureSession()
        val url = (baseUrl + path).toHttpUrl().toString()
        return execute(url, method, payload, authenticated, prefer, retryOnUnauthorized)
    }

    private fun execute(
        url: String,
        method: String,
        payload: JSONObject?,
        authenticated: Boolean,
        prefer: String?,
        retryOnUnauthorized: Boolean
    ): String {
        val token = if (authenticated) session?.accessToken ?: throw IOException("Sign in to continue.") else null
        val body = payload?.toString()?.toRequestBody("application/json; charset=utf-8".toMediaType())
        val builder = Request.Builder().url(url).header("apikey", publishableKey).header("Accept", "application/json")
        if (token != null) builder.header("Authorization", "Bearer $token")
        if (prefer != null) builder.header("Prefer", prefer)
        when (method.uppercase()) {
            "GET" -> builder.get()
            "POST" -> builder.post(body ?: "{}".toRequestBody("application/json".toMediaType()))
            "PATCH" -> builder.patch(body ?: "{}".toRequestBody("application/json".toMediaType()))
            "DELETE" -> builder.delete(body)
            else -> throw IllegalArgumentException("Unsupported HTTP method: $method")
        }
        http.newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (response.code == 401 && authenticated && retryOnUnauthorized && session?.refreshToken?.isNotBlank() == true) {
                synchronized(this) { refreshSession() }
                return execute(url, method, payload, authenticated, prefer, false)
            }
            if (!response.isSuccessful) throw IOException(errorMessage(raw, response.code))
            return raw
        }
    }

    private fun errorMessage(raw: String, code: Int): String = runCatching {
        val o = JSONObject(raw)
        o.optString("message").takeIf { it.isNotBlank() }
            ?: o.optString("msg").takeIf { it.isNotBlank() }
            ?: o.optString("error_description").takeIf { it.isNotBlank() }
            ?: o.optString("error").takeIf { it.isNotBlank() }
            ?: "Request failed ($code)."
    }.getOrDefault("Request failed ($code). Check your connection and try again.")
}
