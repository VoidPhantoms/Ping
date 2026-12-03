package com.voidphantoms.ping.data

import java.net.URLEncoder

/** Validates that a status row can only request deletion inside its owner's status folder. */
internal fun encodeOwnStatusMediaPath(path: String, userId: String): String {
    require(userId.isNotBlank()) { "A signed-in user is required." }
    val segments = path.split('/')
    require(
        segments.size == 3 && segments[0] == "status" && segments[1] == userId &&
            segments[2].isNotBlank() && segments.none { it == "." || it == ".." }
    ) { "This status does not own a valid media object." }
    return segments.joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
}
