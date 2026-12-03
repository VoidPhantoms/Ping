package com.voidphantoms.ping.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.util.UUID

/** App-private outbox. Message text is encrypted at rest with a dedicated Android Keystore key. */
class PingOfflineStore(context: Context) : SQLiteOpenHelper(context.applicationContext, "ping_offline.db", null, 4) {
    data class PendingText(
        val nonce: String,
        val userId: String,
        val conversationId: String,
        val body: String,
        val createdAt: String,
        val replyToId: String? = null,
        val forwardedFromId: String? = null,
        val syncAttempts: Int = 0,
        val isFailed: Boolean = false
    )

    data class PendingMediaInfo(
        val nonce: String,
        val conversationId: String,
        val fileName: String,
        val mime: String,
        val messageType: String,
        val sizeBytes: Long,
        val createdAt: String,
        val isFailed: Boolean = false
    )

    data class PendingAction(
        val nonce: String,
        val userId: String,
        val conversationId: String,
        val kind: String,
        val resourceId: String?,
        val payload: String,
        val mediaBytes: ByteArray?,
        val mime: String?,
        val fileName: String?,
        val messageType: String?,
        val createdAt: String,
        val syncAttempts: Int = 0,
        val isFailed: Boolean = false
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE pending_text (
                nonce TEXT PRIMARY KEY NOT NULL,
                user_id TEXT NOT NULL,
                conversation_id TEXT NOT NULL,
                body_cipher TEXT NOT NULL,
                body_iv TEXT NOT NULL,
                created_at TEXT NOT NULL,
                reply_to_id TEXT,
                forwarded_from_id TEXT,
                sync_attempts INTEGER NOT NULL DEFAULT 0,
                sync_failed INTEGER NOT NULL DEFAULT 0
            )"""
        )
        db.execSQL("CREATE INDEX pending_text_user_created_idx ON pending_text(user_id, created_at)")
        createPendingActionsTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE pending_text ADD COLUMN reply_to_id TEXT")
            db.execSQL("ALTER TABLE pending_text ADD COLUMN forwarded_from_id TEXT")
        }
        if (oldVersion < 3) createPendingActionsTable(db, includeSyncState = false)
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE pending_text ADD COLUMN sync_attempts INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE pending_text ADD COLUMN sync_failed INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE pending_actions ADD COLUMN sync_attempts INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE pending_actions ADD COLUMN sync_failed INTEGER NOT NULL DEFAULT 0")
        }
    }

    private fun createPendingActionsTable(db: SQLiteDatabase, includeSyncState: Boolean = true) {
        val syncColumns = if (includeSyncState) ", sync_attempts INTEGER NOT NULL DEFAULT 0, sync_failed INTEGER NOT NULL DEFAULT 0" else ""
        db.execSQL("""CREATE TABLE IF NOT EXISTS pending_actions (
            nonce TEXT PRIMARY KEY NOT NULL,
            user_id TEXT NOT NULL,
            conversation_id TEXT NOT NULL,
            kind TEXT NOT NULL CHECK(kind IN ('media','edit','reaction')),
            resource_id TEXT,
            payload_cipher BLOB NOT NULL,
            payload_iv BLOB NOT NULL,
            content_cipher BLOB,
            content_iv BLOB,
            mime TEXT,
            file_name TEXT,
            message_type TEXT,
            created_at TEXT NOT NULL$syncColumns
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS pending_actions_user_created_idx ON pending_actions(user_id, created_at)")
    }

    @Synchronized fun enqueue(
        userId: String, conversationId: String, body: String,
        replyToId: String? = null, forwardedFromId: String? = null,
        clientNonce: String = UUID.randomUUID().toString()
    ): PendingText {
        require(userId.isNotBlank() && conversationId.isNotBlank() && body.isNotBlank())
        require(clientNonce.matches(Regex("^[0-9a-fA-F-]{36}$"))) { "Invalid offline retry identifier." }
        val nonce = clientNonce
        val created = java.time.Instant.now().toString()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(body.toByteArray(Charsets.UTF_8))
        val values = ContentValues().apply {
            put("nonce", nonce); put("user_id", userId); put("conversation_id", conversationId)
            put("body_cipher", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            put("body_iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP)); put("created_at", created)
            put("reply_to_id", replyToId); put("forwarded_from_id", forwardedFromId)
        }
        writableDatabase.insertOrThrow("pending_text", null, values)
        return PendingText(nonce, userId, conversationId, body, created, replyToId, forwardedFromId)
    }

    @Synchronized fun pendingFor(userId: String): List<PendingText> {
        return loadPendingText(userId, syncOnly = false)
    }

    @Synchronized fun pendingForSync(userId: String): List<PendingText> {
        return loadPendingText(userId, syncOnly = true)
    }

    private fun loadPendingText(userId: String, syncOnly: Boolean): List<PendingText> {
        val result = mutableListOf<PendingText>()
        val selection = if (syncOnly) "user_id=? AND sync_failed=0" else "user_id=?"
        readableDatabase.query("pending_text", null, selection, arrayOf(userId), null, null, "created_at ASC").use { cursor ->
            while (cursor.moveToNext()) {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128,
                    Base64.decode(cursor.getString(cursor.getColumnIndexOrThrow("body_iv")), Base64.NO_WRAP)))
                val plain = cipher.doFinal(Base64.decode(cursor.getString(cursor.getColumnIndexOrThrow("body_cipher")), Base64.NO_WRAP))
                    .toString(Charsets.UTF_8)
                result += PendingText(
                    nonce = cursor.getString(cursor.getColumnIndexOrThrow("nonce")),
                    userId = userId,
                    conversationId = cursor.getString(cursor.getColumnIndexOrThrow("conversation_id")),
                    body = plain,
                    createdAt = cursor.getString(cursor.getColumnIndexOrThrow("created_at")),
                    replyToId = cursor.getString(cursor.getColumnIndexOrThrow("reply_to_id")),
                    forwardedFromId = cursor.getString(cursor.getColumnIndexOrThrow("forwarded_from_id")),
                    syncAttempts = cursor.getInt(cursor.getColumnIndexOrThrow("sync_attempts")),
                    isFailed = cursor.getInt(cursor.getColumnIndexOrThrow("sync_failed")) != 0
                )
            }
        }
        return result
    }

    @Synchronized fun enqueueEdit(userId: String, conversationId: String, messageId: String, text: String): PendingAction =
        enqueueAction(userId, conversationId, "edit", messageId, text)

    @Synchronized fun enqueueReaction(userId: String, conversationId: String, messageId: String, emoji: String, add: Boolean): PendingAction =
        enqueueAction(userId, conversationId, "reaction", messageId, "${if (add) "add" else "remove"}:$emoji")

    @Synchronized fun enqueueMedia(
        userId: String, conversationId: String, bytes: ByteArray, mime: String,
        fileName: String, messageType: String, clientNonce: String = UUID.randomUUID().toString()
    ): PendingAction {
        require(bytes.isNotEmpty() && bytes.size <= 25 * 1024 * 1024)
        require(messageType in setOf("image", "file", "audio", "video"))
        require(clientNonce.matches(Regex("^[0-9a-fA-F-]{36}$"))) { "Invalid offline retry identifier." }
        val nonce = clientNonce
        val created = java.time.Instant.now().toString()
        val payloadPair = encryptBytes(ByteArray(0))
        val mediaPair = encryptBytes(bytes)
        val values = ContentValues().apply {
            put("nonce", nonce); put("user_id", userId); put("conversation_id", conversationId)
            put("kind", "media"); putNull("resource_id")
            put("payload_cipher", payloadPair.first); put("payload_iv", payloadPair.second)
            put("content_cipher", mediaPair.first); put("content_iv", mediaPair.second)
            put("mime", mime); put("file_name", fileName.take(180)); put("message_type", messageType)
            put("created_at", created)
        }
        writableDatabase.insertOrThrow("pending_actions", null, values)
        return PendingAction(nonce, userId, conversationId, "media", null, "", bytes, mime, fileName, messageType, created)
    }

    @Synchronized private fun enqueueAction(
        userId: String, conversationId: String, kind: String, resourceId: String, payload: String
    ): PendingAction {
        require(userId.isNotBlank() && conversationId.isNotBlank() && resourceId.isNotBlank())
        require(kind in setOf("edit", "reaction"))
        val nonce = UUID.randomUUID().toString()
        val created = java.time.Instant.now().toString()
        val encrypted = encryptBytes(payload.toByteArray(Charsets.UTF_8))
        val empty = encryptBytes(ByteArray(0))
        val values = ContentValues().apply {
            put("nonce", nonce); put("user_id", userId); put("conversation_id", conversationId)
            put("kind", kind); put("resource_id", resourceId)
            put("payload_cipher", encrypted.first); put("payload_iv", encrypted.second)
            put("content_cipher", empty.first); put("content_iv", empty.second)
            put("created_at", created)
        }
        writableDatabase.insertOrThrow("pending_actions", null, values)
        return PendingAction(nonce, userId, conversationId, kind, resourceId, payload, null, null, null, null, created)
    }

    @Synchronized fun pendingActionsFor(
        userId: String,
        limit: Int = 1,
        syncOnly: Boolean = false,
        excludeNonces: Set<String> = emptySet()
    ): List<PendingAction> {
        val result = mutableListOf<PendingAction>()
        val filters = mutableListOf("user_id=?")
        val args = mutableListOf(userId)
        if (syncOnly) filters += "sync_failed=0"
        if (excludeNonces.isNotEmpty()) {
            filters += "nonce NOT IN (${excludeNonces.joinToString(",") { "?" }})"
            args.addAll(excludeNonces)
        }
        readableDatabase.query(
            "pending_actions", null, filters.joinToString(" AND "), args.toTypedArray(),
            null, null, "created_at ASC", limit.coerceIn(1, 20).toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val payload = decryptBytes(
                    cursor.getBlob(cursor.getColumnIndexOrThrow("payload_cipher")),
                    cursor.getBlob(cursor.getColumnIndexOrThrow("payload_iv"))
                ).toString(Charsets.UTF_8)
                val contentIndex = cursor.getColumnIndexOrThrow("content_cipher")
                val ivIndex = cursor.getColumnIndexOrThrow("content_iv")
                val media = if (!cursor.isNull(contentIndex) && !cursor.isNull(ivIndex)) {
                    decryptBytes(cursor.getBlob(contentIndex), cursor.getBlob(ivIndex)).takeIf { it.isNotEmpty() }
                } else null
                result += PendingAction(
                    nonce = cursor.getString(cursor.getColumnIndexOrThrow("nonce")),
                    userId = userId,
                    conversationId = cursor.getString(cursor.getColumnIndexOrThrow("conversation_id")),
                    kind = cursor.getString(cursor.getColumnIndexOrThrow("kind")),
                    resourceId = cursor.getString(cursor.getColumnIndexOrThrow("resource_id")),
                    payload = payload,
                    mediaBytes = media,
                    mime = cursor.getString(cursor.getColumnIndexOrThrow("mime")),
                    fileName = cursor.getString(cursor.getColumnIndexOrThrow("file_name")),
                    messageType = cursor.getString(cursor.getColumnIndexOrThrow("message_type")),
                    createdAt = cursor.getString(cursor.getColumnIndexOrThrow("created_at")),
                    syncAttempts = cursor.getInt(cursor.getColumnIndexOrThrow("sync_attempts")),
                    isFailed = cursor.getInt(cursor.getColumnIndexOrThrow("sync_failed")) != 0
                )
            }
        }
        return result
    }

    /** Metadata-only query for pending media bubbles; never decrypts large queued file blobs. */
    @Synchronized fun pendingMediaFor(userId: String, conversationId: String): List<PendingMediaInfo> {
        val result = mutableListOf<PendingMediaInfo>()
        readableDatabase.query(
            "pending_actions",
            arrayOf("nonce", "conversation_id", "file_name", "mime", "message_type", "length(content_cipher)", "created_at", "sync_failed"),
            "user_id=? AND conversation_id=? AND kind='media'",
            arrayOf(userId, conversationId), null, null, "created_at ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val encryptedSize = if (cursor.isNull(5)) 0L else cursor.getLong(5)
                result += PendingMediaInfo(
                    nonce = cursor.getString(0),
                    conversationId = cursor.getString(1),
                    fileName = cursor.getString(2) ?: "Attachment",
                    mime = cursor.getString(3) ?: "application/octet-stream",
                    messageType = cursor.getString(4) ?: "file",
                    sizeBytes = (encryptedSize - 16L).coerceAtLeast(0L),
                    createdAt = cursor.getString(6),
                    isFailed = cursor.getInt(7) != 0
                )
            }
        }
        return result
    }

    @Synchronized fun removeAction(nonce: String) {
        writableDatabase.delete("pending_actions", "nonce=?", arrayOf(nonce))
    }

    @Synchronized fun recordTextFailure(nonce: String, deadLetter: Boolean) {
        writableDatabase.execSQL(
            "UPDATE pending_text SET sync_attempts=sync_attempts+1, sync_failed=? WHERE nonce=?",
            arrayOf<Any>(if (deadLetter) 1 else 0, nonce)
        )
    }

    @Synchronized fun recordActionFailure(nonce: String, deadLetter: Boolean) {
        writableDatabase.execSQL(
            "UPDATE pending_actions SET sync_attempts=sync_attempts+1, sync_failed=? WHERE nonce=?",
            arrayOf<Any>(if (deadLetter) 1 else 0, nonce)
        )
    }

    @Synchronized fun retryFailedText(nonce: String): Boolean {
        val values = ContentValues().apply { put("sync_attempts", 0); put("sync_failed", 0) }
        return writableDatabase.update("pending_text", values, "nonce=? AND sync_failed=1", arrayOf(nonce)) > 0
    }

    @Synchronized fun retryFailedAction(nonce: String): Boolean {
        val values = ContentValues().apply { put("sync_attempts", 0); put("sync_failed", 0) }
        return writableDatabase.update("pending_actions", values, "nonce=? AND sync_failed=1", arrayOf(nonce)) > 0
    }

    private fun encryptBytes(value: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        return cipher.doFinal(value) to cipher.iv
    }

    private fun decryptBytes(value: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(value)
    }

    @Synchronized fun remove(nonce: String) {
        writableDatabase.delete("pending_text", "nonce=?", arrayOf(nonce))
    }

    @Synchronized fun clearUser(userId: String) {
        writableDatabase.delete("pending_text", "user_id=?", arrayOf(userId))
        writableDatabase.delete("pending_actions", "user_id=?", arrayOf(userId))
    }

    private fun getOrCreateKey(): SecretKey {
        val alias = "ping.outbox.v1"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }
}
