package com.voidphantoms.ping.data

object InputRules {
    private val usernamePattern = Regex("^[a-z0-9_]{3,24}$")

    fun normaliseUsername(value: String): String = value.trim().removePrefix("@").lowercase()
        .filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(24)

    fun isValidUsername(value: String): Boolean = usernamePattern.matches(value)

    fun isValidEmail(value: String): Boolean = value.trim().matches(Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$"))

    fun isValidPassword(value: String): Boolean = value.length >= 8

    fun isValidMessage(value: String): Boolean = value.trim().isNotEmpty() && value.length <= 4000
}
