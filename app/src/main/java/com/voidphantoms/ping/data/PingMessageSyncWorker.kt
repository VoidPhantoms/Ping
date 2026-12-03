package com.voidphantoms.ping.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.BackoffPolicy
import java.util.concurrent.TimeUnit

/** Retries encrypted, locally queued work without allowing one invalid item to block the rest. */
class PingMessageSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val backend = PingBackend(applicationContext)
        val session = backend.currentSession() ?: return Result.failure()
        val store = PingOfflineStore(applicationContext)
        var retryNeeded = false

        for (pending in store.pendingForSync(session.userId)) {
            try {
                backend.sendText(
                    conversationId = pending.conversationId,
                    text = pending.body,
                    clientNonce = pending.nonce,
                    replyToId = pending.replyToId,
                    forwardedFromId = pending.forwardedFromId
                )
                store.remove(pending.nonce)
            } catch (error: Exception) {
                val deadLetter = OutboxRetryPolicy.shouldDeadLetter(error, pending.syncAttempts + 1)
                store.recordTextFailure(pending.nonce, deadLetter)
                if (!deadLetter) retryNeeded = true
            }
        }

        // Pull one media/action at a time to avoid decrypting a large batch of attachments
        // into memory. Exclude items already attempted during this worker run, even when a
        // transient failure leaves them eligible for a later WorkManager retry.
        val attemptedActions = mutableSetOf<String>()
        var processedActions = 0
        while (processedActions < 900) {
            val action = store.pendingActionsFor(
                session.userId, limit = 1, syncOnly = true, excludeNonces = attemptedActions
            ).firstOrNull() ?: break
            attemptedActions += action.nonce
            processedActions++
            try {
                when (action.kind) {
                    "edit" -> backend.editOwnMessage(action.resourceId ?: error("Missing message ID"), action.payload)
                    "reaction" -> {
                        val split = action.payload.split(":", limit = 2)
                        require(split.size == 2 && split[0] in setOf("add", "remove")) { "Invalid queued reaction" }
                        backend.setReaction(action.resourceId ?: error("Missing message ID"), split[1], split[0] == "add")
                    }
                    "media" -> backend.uploadFileAndSend(
                        conversationId = action.conversationId,
                        bytes = action.mediaBytes ?: error("Queued attachment is missing"),
                        mime = action.mime ?: error("Queued attachment MIME type is missing"),
                        fileName = action.fileName ?: "attachment",
                        messageType = action.messageType ?: error("Queued attachment type is missing"),
                        clientNonce = action.nonce
                    )
                    else -> error("Unsupported queued action")
                }
                store.removeAction(action.nonce)
            } catch (error: Exception) {
                val deadLetter = OutboxRetryPolicy.shouldDeadLetter(error, action.syncAttempts + 1)
                store.recordActionFailure(action.nonce, deadLetter)
                if (!deadLetter) retryNeeded = true
            }
        }
        // If more than the per-run safety cap remain, schedule another pass instead of
        // allowing a very large outbox to be silently stranded.
        if (store.pendingActionsFor(session.userId, limit = 1, syncOnly = true, excludeNonces = attemptedActions).isNotEmpty()) {
            retryNeeded = true
        }

        return if (retryNeeded) Result.retry() else Result.success()
    }

    companion object {
        fun enqueue(context: Context) {
            val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val request = OneTimeWorkRequestBuilder<PingMessageSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                "ping-offline-outbox", ExistingWorkPolicy.APPEND_OR_REPLACE, request
            )
        }
    }
}
