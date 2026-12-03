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
    val deletedAt: String? = null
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
            deletedAt = o.optString("deleted_at").takeIf { it.isNotBlank() && it != "null" }
        )
    }
}
