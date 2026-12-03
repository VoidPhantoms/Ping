package com.voidphantoms.ping.data

import java.io.IOException

/** HTTP failure carrying the response code for deterministic outbox retry classification. */
class PingHttpException(val statusCode: Int, message: String) : IOException(message)

/** Keeps invalid queued work from being retried forever while preserving transient failures. */
internal object OutboxRetryPolicy {
    const val MAX_ATTEMPTS = 5

    fun shouldDeadLetter(error: Throwable, attemptNumber: Int): Boolean {
        if (attemptNumber >= MAX_ATTEMPTS) return true
        if (error is PingHttpException) {
            return when (error.statusCode) {
                408, 425, 429 -> false
                in 500..599 -> false
                else -> true
            }
        }
        // Transport errors are usually recoverable; invalid arguments/state are not.
        if (error is IOException) return false
        return true
    }
}
