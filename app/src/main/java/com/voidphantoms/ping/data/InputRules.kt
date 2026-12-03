package com.voidphantoms.ping.data

object InputRules {
    private val usernamePattern = Regex("^[a-z0-9_]{3,24}$")

    fun normaliseUsername(value: String): String = value.trim().removePrefix("@").lowercase()
        .filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(24)

    fun isValidUsername(value: String): Boolean = usernamePattern.matches(value)

    fun isValidEmail(value: String): Boolean = value.trim().matches(Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$"))

    fun isValidPassword(value: String): Boolean = value.length >= 8

    fun isValidMessage(value: String): Boolean = value.trim().isNotEmpty() && value.length <= 4000

    const val MAX_ATTACHMENT_BYTES: Int = 25 * 1024 * 1024
    private val allowedAttachmentMimes = setOf(
        "image/jpeg", "image/png", "image/webp",
        "application/pdf", "application/rtf", "application/zip", "application/octet-stream",
        "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-powerpoint", "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "text/plain", "text/csv",
        "audio/mp4", "audio/m4a", "audio/x-m4a", "audio/aac", "audio/mpeg", "audio/ogg", "audio/3gpp", "audio/wav", "audio/webm",
        "video/mp4", "video/webm", "video/quicktime"
    )

    fun isAllowedAttachmentMime(value: String): Boolean = value.lowercase() in allowedAttachmentMimes

    fun attachmentType(value: String): String = when {
        value.startsWith("image/") -> "image"
        value.startsWith("audio/") -> "audio"
        value.startsWith("video/") -> "video"
        else -> "file"
    }
}
