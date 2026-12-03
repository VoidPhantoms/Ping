package com.voidphantoms.ping.data

import org.json.JSONObject

data class PingSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String,
    val expiresAtEpochSeconds: Long
)

data class PingProfile(
    val id: String,
    val username: String,
    val displayName: String,
    val avatarPath: String? = null,
    val about: String = "Available on Ping"
) {
    companion object {
        fun fromJson(o: JSONObject) = PingProfile(
            id = o.optString("id"),
            username = o.optString("username"),
            displayName = o.optString("display_name", o.optString("username")),
            avatarPath = o.optString("avatar_path").takeIf { it.isNotBlank() && it != "null" },
            about = o.optString("about", "Available on Ping")
        )
    }
}

data class PingConversation(
    val conversationId: String,
    val name: String,
    val isGroup: Boolean,
    val updatedAt: String,
    val lastMessage: String,
    val lastMessageAt: String,
    val memberCount: Int,
    val otherUserId: String? = null,
    val otherUsername: String? = null,
    val unreadCount: Int = 0
) {
    companion object {
        fun fromJson(o: JSONObject) = PingConversation(
            conversationId = o.optString("conversation_id"),
            name = o.optString("name", "Ping chat"),
            isGroup = o.optBoolean("is_group"),
            updatedAt = o.optString("updated_at"),
            lastMessage = o.optString("last_message"),
            lastMessageAt = o.optString("last_message_at"),
            memberCount = o.optInt("member_count", 2),
            otherUserId = o.optString("other_user_id").takeIf { it.isNotBlank() && it != "null" },
            otherUsername = o.optString("other_username").takeIf { it.isNotBlank() && it != "null" },
            unreadCount = o.optInt("unread_count", 0)
        )
    }
}

data class PingMessage(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val body: String,
    val type: String,
    val attachmentPath: String?,
    val createdAt: String,
    val deletedAt: String? = null,
    val replyToId: String? = null,
    val forwardedFromId: String? = null,
    val editedAt: String? = null,
    val attachmentName: String? = null,
    val attachmentMime: String? = null,
    val attachmentSize: Long = 0L,
    val pinnedAt: String? = null,
    val pinnedBy: String? = null,
    val clientNonce: String? = null,
    val isPending: Boolean = false,
    val isFailed: Boolean = false
) {
    companion object {
        fun fromJson(o: JSONObject) = PingMessage(
            id = o.optString("id"),
            conversationId = o.optString("conversation_id"),
            senderId = o.optString("sender_id"),
            body = o.optString("body"),
            type = o.optString("message_type", "text"),
            attachmentPath = o.optString("attachment_path").takeIf { it.isNotBlank() && it != "null" },
            createdAt = o.optString("created_at"),
            deletedAt = o.optString("deleted_at").takeIf { it.isNotBlank() && it != "null" },
            replyToId = o.optString("reply_to_id").takeIf { it.isNotBlank() && it != "null" },
            forwardedFromId = o.optString("forwarded_from_id").takeIf { it.isNotBlank() && it != "null" },
            editedAt = o.optString("edited_at").takeIf { it.isNotBlank() && it != "null" },
            attachmentName = o.optString("attachment_name").takeIf { it.isNotBlank() && it != "null" },
            attachmentMime = o.optString("attachment_mime").takeIf { it.isNotBlank() && it != "null" },
            attachmentSize = o.optLong("attachment_size", 0L),
            pinnedAt = o.optString("pinned_at").takeIf { it.isNotBlank() && it != "null" },
            pinnedBy = o.optString("pinned_by").takeIf { it.isNotBlank() && it != "null" },
            clientNonce = o.optString("client_nonce").takeIf { it.isNotBlank() && it != "null" }
        )
    }
}

data class PingSearchResult(
    val messageId: String,
    val conversationId: String,
    val conversationName: String,
    val senderName: String,
    val body: String,
    val createdAt: String
) {
    companion object {
        fun fromJson(o: JSONObject) = PingSearchResult(
            messageId = o.optString("message_id"),
            conversationId = o.optString("conversation_id"),
            conversationName = o.optString("conversation_name"),
            senderName = o.optString("sender_name"),
            body = o.optString("body"),
            createdAt = o.optString("created_at")
        )
    }
}

data class PingStatus(
    val id: String,
    val userId: String,
    val body: String,
    val mediaPath: String?,
    val createdAt: String,
    val expiresAt: String,
    val displayName: String,
    val username: String
) {
    companion object {
        fun fromJson(o: JSONObject) = PingStatus(
            id = o.optString("id"),
            userId = o.optString("user_id"),
            body = o.optString("body"),
            mediaPath = o.optString("media_path").takeIf { it.isNotBlank() && it != "null" },
            createdAt = o.optString("created_at"),
            expiresAt = o.optString("expires_at"),
            displayName = o.optString("display_name", "Ping user"),
            username = o.optString("username", "")
        )
    }
}

data class PingReaction(
    val messageId: String,
    val emoji: String,
    val count: Int,
    val reactedByMe: Boolean
)


data class PingSavedMessage(
    val messageId: String,
    val conversationId: String,
    val body: String,
    val type: String,
    val createdAt: String
)


data class PingGroupMember(
    val userId: String,
    val username: String,
    val displayName: String,
    val role: String,
    val joinedAt: String
) {
    companion object {
        fun fromJson(o: JSONObject) = PingGroupMember(
            userId = o.optString("user_id"),
            username = o.optString("username"),
            displayName = o.optString("display_name", o.optString("username")),
            role = o.optString("role", "member"),
            joinedAt = o.optString("joined_at")
        )
    }
}

data class PingCall(
    val callId: String,
    val conversationId: String,
    val roomName: String,
    val initiatedBy: String,
    val initiatorName: String,
    val mediaMode: String,
    val status: String,
    val myResponse: String,
    val createdAt: String
) {
    val isVideo: Boolean get() = mediaMode == "video"

    companion object {
        fun fromJson(o: JSONObject): PingCall = PingCall(
            callId = o.optString("call_id"),
            conversationId = o.optString("conversation_id"),
            roomName = o.optString("room_name"),
            initiatedBy = o.optString("initiated_by"),
            initiatorName = o.optString("initiator_name", "Ping user"),
            mediaMode = o.optString("media_mode", "voice"),
            status = o.optString("status", "ringing"),
            myResponse = o.optString("my_response", "ringing"),
            createdAt = o.optString("created_at")
        )
    }
}

data class PingCallToken(
    val serverUrl: String,
    val participantToken: String,
    val roomName: String
) {
    companion object {
        fun fromJson(o: JSONObject): PingCallToken = PingCallToken(
            serverUrl = o.optString("server_url"),
            participantToken = o.optString("participant_token"),
            roomName = o.optString("room_name")
        )
    }
}
