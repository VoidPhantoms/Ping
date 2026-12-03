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
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Supabase Auth + PostgREST + Storage client. Only the public publishable key is shipped in the APK. */
class PingBackend(context: Context) {
    private val appContext = context.applicationContext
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
        val signingOutUser = session?.userId
        runCatching { removePushTokens() }
        if (!signingOutUser.isNullOrBlank()) runCatching { PingOfflineStore(appContext).clearUser(signingOutUser) }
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

    fun listGroupMembers(conversationId: String): List<PingGroupMember> {
        ensureSession()
        val rows = JSONArray(requestRaw("/rest/v1/rpc/ping_group_members", "POST", JSONObject().put("p_conversation_id", conversationId), true))
        return (0 until rows.length()).map { PingGroupMember.fromJson(rows.getJSONObject(it)) }
    }

    fun renameGroup(conversationId: String, name: String) {
        ensureSession()
        requestRaw("/rest/v1/rpc/ping_group_rename", "POST",
            JSONObject().put("p_conversation_id", conversationId).put("p_name", name.trim()), true)
    }

    fun addGroupMembers(conversationId: String, userIds: List<String>): Int {
        ensureSession()
        val ids = JSONArray().apply { userIds.distinct().forEach(::put) }
        val raw = requestRaw("/rest/v1/rpc/ping_group_add_members", "POST",
            JSONObject().put("p_conversation_id", conversationId).put("p_member_ids", ids), true)
        return raw.trim().toIntOrNull() ?: 0
    }

    fun removeGroupMember(conversationId: String, userId: String) {
        ensureSession()
        requestRaw("/rest/v1/rpc/ping_group_remove_member", "POST",
            JSONObject().put("p_conversation_id", conversationId).put("p_member_id", userId), true)
    }

    fun setGroupAdmin(conversationId: String, userId: String, admin: Boolean) {
        ensureSession()
        requestRaw("/rest/v1/rpc/ping_group_set_admin", "POST",
            JSONObject().put("p_conversation_id", conversationId).put("p_member_id", userId).put("p_make_admin", admin), true)
    }

    fun transferGroupOwner(conversationId: String, userId: String) {
        ensureSession()
        requestRaw("/rest/v1/rpc/ping_group_transfer_owner", "POST",
            JSONObject().put("p_conversation_id", conversationId).put("p_new_owner_id", userId), true)
    }

    fun startCall(conversationId: String, mediaMode: String): PingCall {
        ensureSession()
        require(mediaMode == "voice" || mediaMode == "video") { "Unsupported call type." }
        val raw = requestRaw("/rest/v1/rpc/ping_start_call", "POST", JSONObject()
            .put("p_conversation_id", conversationId)
            .put("p_media_mode", mediaMode), true)
        val data = JSONObject(raw)
        return PingCall(
            callId = data.optString("call_id"),
            conversationId = conversationId,
            roomName = data.optString("room_name"),
            initiatedBy = currentUserId(),
            initiatorName = "You",
            mediaMode = data.optString("media_mode", mediaMode),
            status = data.optString("status", "ringing"),
            myResponse = "accepted",
            createdAt = data.optString("created_at")
        ).also { require(it.callId.isNotBlank() && it.roomName.isNotBlank()) { "The call could not be created." } }
    }

    fun currentCall(conversationId: String): PingCall? {
        ensureSession()
        val raw = requestRaw("/rest/v1/rpc/ping_current_call", "POST",
            JSONObject().put("p_conversation_id", conversationId), true).trim()
        if (raw.isBlank() || raw == "null") return null
        return PingCall.fromJson(JSONObject(raw)).takeIf { it.callId.isNotBlank() }
    }

    fun respondToCall(callId: String, accept: Boolean): PingCall? {
        ensureSession()
        val raw = requestRaw("/rest/v1/rpc/ping_respond_call", "POST",
            JSONObject().put("p_call_id", callId).put("p_accept", accept), true).trim()
        if (raw.isBlank() || raw == "null") return null
        return PingCall.fromJson(JSONObject(raw))
    }

    fun fetchCallToken(callId: String): PingCallToken {
        ensureSession()
        val raw = requestRaw("/functions/v1/ping-call-token", "POST",
            JSONObject().put("call_id", callId), true)
        return PingCallToken.fromJson(JSONObject(raw)).also {
            require(it.serverUrl.startsWith("wss://") && it.participantToken.isNotBlank()) {
                "Call service returned invalid connection details."
            }
        }
    }

    fun leaveCall(callId: String) {
        ensureSession()
        requestRaw("/rest/v1/rpc/ping_leave_call", "POST", JSONObject().put("p_call_id", callId), true)
    }

    fun reportUser(userId: String, reason: String, details: String = "", conversationId: String? = null, messageId: String? = null) {
        ensureSession()
        requestRaw("/rest/v1/rpc/ping_report_user", "POST", JSONObject()
            .put("p_reported_user_id", userId).put("p_reason", reason)
            .put("p_details", details.take(1000))
            .put("p_conversation_id", conversationId ?: JSONObject.NULL)
            .put("p_message_id", messageId ?: JSONObject.NULL), true)
    }

    fun exportMyDataJson(): String {
        ensureSession()
        return requestRaw("/rest/v1/rpc/ping_export_my_data", "POST", JSONObject(), true)
    }

    fun deleteMyAccount(confirmationEmail: String) {
        ensureSession()
        val current = session ?: throw IOException("Sign in to continue.")
        requestRaw("/functions/v1/ping-delete-account", "POST",
            JSONObject().put("confirm_email", confirmationEmail.trim()), true)
        runCatching { PingOfflineStore(appContext).clearUser(current.userId) }
        session = null
        sessionStore.clear()
    }

    fun loadMessages(conversationId: String, limit: Int = 120): List<PingMessage> {
        ensureSession()
        val columns = "id,conversation_id,sender_id,body,message_type,attachment_path,created_at,deleted_at,reply_to_id,forwarded_from_id,edited_at,attachment_name,attachment_mime,attachment_size,pinned_at,pinned_by,client_nonce"
        val url = (baseUrl + "/rest/v1/messages").toHttpUrl().newBuilder()
            .addQueryParameter("select", columns)
            .addQueryParameter("conversation_id", "eq.$conversationId")
            .addQueryParameter("order", "created_at.desc,id.desc")
            .addQueryParameter("limit", limit.coerceIn(1, 200).toString())
            .build().toString()
        val arr = JSONArray(requestRawUrl(url, "GET", null, true))
        return (0 until arr.length()).map { PingMessage.fromJson(arr.getJSONObject(it)) }.reversed()
    }

    fun loadOlderMessages(conversationId: String, before: PingMessage, limit: Int = 60): List<PingMessage> {
        ensureSession()
        if (!before.id.matches(Regex("^[0-9a-fA-F-]{36}$"))) return emptyList()
        val columns = "id,conversation_id,sender_id,body,message_type,attachment_path,created_at,deleted_at,reply_to_id,forwarded_from_id,edited_at,attachment_name,attachment_mime,attachment_size,pinned_at,pinned_by,client_nonce"
        val cursorFilter = "(created_at.lt.${before.createdAt},and(created_at.eq.${before.createdAt},id.lt.${before.id}))"
        val url = (baseUrl + "/rest/v1/messages").toHttpUrl().newBuilder()
            .addQueryParameter("select", columns)
            .addQueryParameter("conversation_id", "eq.$conversationId")
            .addQueryParameter("or", cursorFilter)
            .addQueryParameter("order", "created_at.desc,id.desc")
            .addQueryParameter("limit", limit.coerceIn(1, 100).toString())
            .build().toString()
        val arr = JSONArray(requestRawUrl(url, "GET", null, true))
        return (0 until arr.length()).map { PingMessage.fromJson(arr.getJSONObject(it)) }.reversed()
    }

    fun sendText(conversationId: String, text: String, replyToId: String? = null, forwardedFromId: String? = null, clientNonce: String = UUID.randomUUID().toString()): PingMessage {
        ensureSession()
        val clean = text.trim()
        require(clean.isNotEmpty()) { "Write a message first." }
        require(clean.length <= 4000) { "Messages are limited to 4,000 characters." }
        val payload = JSONObject()
            .put("p_conversation_id", conversationId)
            .put("p_body", clean)
            .put("p_client_nonce", clientNonce)
            .put("p_reply_to_id", replyToId ?: JSONObject.NULL)
            .put("p_forwarded_from_id", forwardedFromId ?: JSONObject.NULL)
        return PingMessage.fromJson(JSONObject(requestRaw("/rest/v1/rpc/ping_send_text", "POST", payload, true)))
    }

    fun uploadFileAndSend(
        conversationId: String, bytes: ByteArray, mime: String, fileName: String, messageType: String,
        clientNonce: String = UUID.randomUUID().toString()
    ): PingMessage {
        ensureSession()
        require(bytes.isNotEmpty() && bytes.size <= InputRules.MAX_ATTACHMENT_BYTES) { "Attachments must be 25 MB or smaller." }
        require(InputRules.isAllowedAttachmentMime(mime)) { "This file format is not supported by Ping." }
        require(messageType in setOf("image", "file", "audio", "video") && messageType == InputRules.attachmentType(mime)) { "Attachment type does not match its format." }
        require(mime.length <= 120 && fileName.length <= 180) { "Attachment details are too long." }
        val extension = fileName.substringAfterLast('.', "bin").lowercase().filter { it.isLetterOrDigit() }.take(8).ifBlank { "bin" }
        require(clientNonce.matches(Regex("^[0-9a-fA-F-]{36}$"))) { "Invalid offline retry identifier." }
        val safeName = "$clientNonce.$extension"
        val path = "$conversationId/$safeName"
        val encodedPath = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8") }
        val objectUrl = (baseUrl + "/storage/v1/object/ping-media/$encodedPath").toHttpUrl()
        val request = Request.Builder().url(objectUrl)
            .header("apikey", publishableKey)
            .header("Authorization", "Bearer ${session!!.accessToken}")
            .header("Content-Type", mime)
            .header("x-upsert", "true")
            .post(bytes.toRequestBody(mime.toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw PingHttpException(response.code, errorMessage(body, response.code))
        }
        val payload = JSONObject()
            .put("conversation_id", conversationId).put("sender_id", session!!.userId)
            .put("body", "").put("message_type", messageType).put("attachment_path", path)
            .put("attachment_name", fileName.take(180)).put("attachment_mime", mime)
            .put("attachment_size", bytes.size).put("client_nonce", clientNonce)
        val insertPath = "/rest/v1/messages?on_conflict=sender_id,client_nonce"
        val arr = JSONArray(requestRaw(insertPath, "POST", payload, true,
            prefer = "resolution=ignore-duplicates,return=representation"))
        if (arr.length() > 0) return PingMessage.fromJson(arr.getJSONObject(0))
        val lookupUrl = (baseUrl + "/rest/v1/messages").toHttpUrl().newBuilder()
            .addQueryParameter("select", "id,conversation_id,sender_id,body,message_type,attachment_path,created_at,deleted_at,reply_to_id,forwarded_from_id,edited_at,attachment_name,attachment_mime,attachment_size,pinned_at,pinned_by,client_nonce")
            .addQueryParameter("sender_id", "eq.${session!!.userId}")
            .addQueryParameter("client_nonce", "eq.$clientNonce").build().toString()
        val existing = JSONArray(requestRawUrl(lookupUrl, "GET", null, true))
        if (existing.length() == 0) throw IOException("The media upload completed but its message could not be confirmed. Retry safely.")
        return PingMessage.fromJson(existing.getJSONObject(0))
    }

    fun uploadImageAndSend(
        conversationId: String, bytes: ByteArray, mime: String,
        clientNonce: String = UUID.randomUUID().toString()
    ): PingMessage = uploadFileAndSend(
        conversationId, bytes, mime,
        "image.${if (mime.contains("png")) "png" else "jpg"}", "image", clientNonce
    )

    fun editOwnMessage(messageId: String, text: String) {
        ensureSession()
        val clean = text.trim()
        require(clean.isNotEmpty() && clean.length <= 4000) { "Messages must be 1 to 4,000 characters." }
        request("/rest/v1/messages?id=eq.$messageId&sender_id=eq.${session!!.userId}&deleted_at=is.null", "PATCH",
            JSONObject().put("body", clean), prefer = "return=minimal")
    }

    fun pinMessage(messageId: String, pin: Boolean) {
        ensureSession()
        requestRaw("/rest/v1/rpc/ping_toggle_pin", "POST", JSONObject().put("p_message_id", messageId).put("p_pin", pin), true)
    }

    fun loadReactions(messageIds: List<String>): Map<String, List<PingReaction>> {
        ensureSession()
        val ids = messageIds.distinct().filter { it.matches(Regex("^[0-9a-fA-F-]{36}$")) }.take(200)
        if (ids.isEmpty()) return emptyMap()
        val url = (baseUrl + "/rest/v1/message_reactions").toHttpUrl().newBuilder()
            .addQueryParameter("select", "message_id,user_id,emoji")
            .addQueryParameter("message_id", "in.(${ids.joinToString(",")})")
            .build().toString()
        val rows = JSONArray(requestRawUrl(url, "GET", null, true))
        data class Key(val messageId: String, val emoji: String)
        val counts = linkedMapOf<Key, Int>()
        val mine = mutableSetOf<Key>()
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            val key = Key(row.optString("message_id"), row.optString("emoji"))
            counts[key] = (counts[key] ?: 0) + 1
            if (row.optString("user_id") == session!!.userId) mine += key
        }
        return counts.entries.groupBy({ it.key.messageId }, { entry ->
            PingReaction(entry.key.messageId, entry.key.emoji, entry.value, entry.key in mine)
        })
    }

    fun setReaction(messageId: String, emoji: String, add: Boolean) {
        ensureSession()
        require(emoji in setOf("👍", "❤️", "😂", "😮", "😢", "🔥", "👏", "🙏")) { "Choose a supported reaction." }
        if (add) {
            request("/rest/v1/message_reactions?on_conflict=message_id,user_id,emoji", "POST",
                JSONObject().put("message_id", messageId).put("user_id", session!!.userId).put("emoji", emoji),
                prefer = "resolution=ignore-duplicates,return=minimal")
        } else {
            val deleteUrl = (baseUrl + "/rest/v1/message_reactions").toHttpUrl().newBuilder()
                .addQueryParameter("message_id", "eq.$messageId")
                .addQueryParameter("user_id", "eq.${session!!.userId}")
                .addQueryParameter("emoji", "eq.$emoji").build().toString()
            execute(deleteUrl, "DELETE", null, true, "return=minimal", true)
        }
    }

    fun toggleReaction(messageId: String, emoji: String) {
        ensureSession()
        require(emoji in setOf("👍", "❤️", "😂", "😮", "😢", "🔥", "👏", "🙏")) { "Choose a supported reaction." }
        val url = (baseUrl + "/rest/v1/message_reactions").toHttpUrl().newBuilder()
            .addQueryParameter("select", "message_id")
            .addQueryParameter("message_id", "eq.$messageId")
            .addQueryParameter("user_id", "eq.${session!!.userId}")
            .addQueryParameter("emoji", "eq.$emoji").build().toString()
        val exists = JSONArray(requestRawUrl(url, "GET", null, true)).length() > 0
        setReaction(messageId, emoji, add = !exists)
    }

    fun toggleStar(messageId: String) {
        ensureSession()
        val url = (baseUrl + "/rest/v1/message_stars").toHttpUrl().newBuilder()
            .addQueryParameter("select", "message_id").addQueryParameter("message_id", "eq.$messageId")
            .addQueryParameter("user_id", "eq.${session!!.userId}").build().toString()
        if (JSONArray(requestRawUrl(url, "GET", null, true)).length() > 0) {
            val deleteUrl = (baseUrl + "/rest/v1/message_stars").toHttpUrl().newBuilder()
                .addQueryParameter("message_id", "eq.$messageId").addQueryParameter("user_id", "eq.${session!!.userId}").build().toString()
            execute(deleteUrl, "DELETE", null, true, "return=minimal", true)
        } else {
            request("/rest/v1/message_stars", "POST", JSONObject().put("message_id", messageId)
                .put("user_id", session!!.userId), prefer = "return=minimal")
        }
    }

    fun listSavedMessages(): List<PingSavedMessage> {
        ensureSession()
        val url = (baseUrl + "/rest/v1/message_stars").toHttpUrl().newBuilder()
            .addQueryParameter("select", "message_id,created_at,messages(id,conversation_id,body,message_type,created_at)")
            .addQueryParameter("order", "created_at.desc")
            .addQueryParameter("limit", "100")
            .build().toString()
        val rows = JSONArray(requestRawUrl(url, "GET", null, true))
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.getJSONObject(index)
            val message = row.optJSONObject("messages") ?: return@mapNotNull null
            PingSavedMessage(
                messageId = message.optString("id"),
                conversationId = message.optString("conversation_id"),
                body = message.optString("body"),
                type = message.optString("message_type", "text"),
                createdAt = message.optString("created_at")
            )
        }
    }

    fun searchMessages(query: String): List<PingSearchResult> {
        ensureSession()
        val clean = query.trim().take(80)
        if (clean.length < 2) return emptyList()
        val arr = JSONArray(requestRaw("/rest/v1/rpc/ping_search_messages", "POST", JSONObject().put("p_query", clean), true))
        return (0 until arr.length()).map { PingSearchResult.fromJson(arr.getJSONObject(it)) }
    }

    fun listStatuses(): List<PingStatus> {
        ensureSession()
        val arr = JSONArray(requestRaw("/rest/v1/rpc/ping_list_statuses", "POST", JSONObject(), true))
        return (0 until arr.length()).map { PingStatus.fromJson(arr.getJSONObject(it)) }
    }

    fun publishStatus(text: String) {
        ensureSession()
        val clean = text.trim()
        require(clean.isNotEmpty() && clean.length <= 500) { "A status must be 1 to 500 characters." }
        request("/rest/v1/ping_statuses", "POST", JSONObject().put("user_id", session!!.userId)
            .put("body", clean), prefer = "return=minimal")
    }

    fun uploadStatusImageAndPublish(bytes: ByteArray, mime: String, fileName: String, caption: String = "") {
        ensureSession()
        require(bytes.isNotEmpty() && bytes.size <= 12 * 1024 * 1024) { "Status images must be 12 MB or smaller." }
        require(mime in setOf("image/jpeg", "image/png", "image/webp")) { "Choose a JPG, PNG or WebP image." }
        val ext = when (mime) { "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg" }
        val path = "status/${session!!.userId}/${UUID.randomUUID()}.$ext"
        val encodedPath = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8") }
        val upload = Request.Builder().url((baseUrl + "/storage/v1/object/ping-media/$encodedPath").toHttpUrl())
            .header("apikey", publishableKey).header("Authorization", "Bearer ${session!!.accessToken}")
            .header("Content-Type", mime).header("x-upsert", "false")
            .post(bytes.toRequestBody(mime.toMediaType())).build()
        http.newCall(upload).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException(errorMessage(raw, response.code))
        }
        request("/rest/v1/ping_statuses", "POST", JSONObject().put("user_id", session!!.userId)
            .put("body", caption.trim().take(500)).put("media_path", path), prefer = "return=minimal")
    }

    fun deleteStatus(statusId: String) {
        ensureSession()
        val currentUserId = session!!.userId
        val statusUrl = (baseUrl + "/rest/v1/ping_statuses").toHttpUrl().newBuilder()
            .addQueryParameter("select", "media_path")
            .addQueryParameter("id", "eq.$statusId")
            .addQueryParameter("user_id", "eq.$currentUserId")
            .addQueryParameter("limit", "1")
            .build().toString()
        val rows = JSONArray(requestRawUrl(statusUrl, "GET", null, true))
        val mediaPath = rows.optJSONObject(0)?.optString("media_path")
            ?.takeIf { it.isNotBlank() && it != "null" }

        // Remove the object first. If Storage rejects the delete, keep the status row so
        // the user can retry; deleting the row first would make the object undiscoverable.
        if (mediaPath != null) {
            val encodedPath = encodeOwnStatusMediaPath(mediaPath, currentUserId)
            requestRaw("/storage/v1/object/ping-media/$encodedPath", "DELETE", null, true)
        }
        request("/rest/v1/ping_statuses?id=eq.$statusId&user_id=eq.${session!!.userId}", "DELETE", null, prefer = "return=minimal")
    }

    fun signedImageUrl(path: String): String = signedAttachmentUrl(path)

    fun signedAttachmentUrl(path: String): String {
        ensureSession()
        val safePath = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8") }
        val response = JSONObject(requestRaw("/storage/v1/object/sign/ping-media/$safePath", "POST", JSONObject().put("expiresIn", 3600), true))
        val signed = response.optString("signedURL")
        if (signed.isBlank()) throw IOException("Could not create attachment URL.")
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

    fun registerPushToken(token: String) {
        ensureSession()
        require(token.isNotBlank() && token.length <= 4096) { "Invalid notification token." }
        request("/rest/v1/ping_push_tokens?on_conflict=user_id,token", "POST",
            JSONObject().put("user_id", session!!.userId).put("token", token).put("platform", "android"),
            prefer = "resolution=ignore-duplicates,return=minimal")
    }

    fun removePushTokens() {
        val current = session ?: return
        val url = (baseUrl + "/rest/v1/ping_push_tokens").toHttpUrl().newBuilder()
            .addQueryParameter("user_id", "eq.${current.userId}").build().toString()
        execute(url, "DELETE", null, true, "return=minimal", true)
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
            if (!response.isSuccessful) throw PingHttpException(response.code, errorMessage(raw, response.code))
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
