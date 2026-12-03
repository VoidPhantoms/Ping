package com.voidphantoms.ping.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.app.PendingIntent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Optional FCM integration. It stays dormant until the owner adds a matching google-services.json. */
class PingPushMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { PingBackend(applicationContext).registerPushToken(token) }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        // Keep lock-screen content private. Never mirror message text into notifications.
        val conversationId = message.data["conversation_id"]
        val callId = message.data["call_id"]
        val isCall = message.data["type"] == "incoming_call"
        val video = message.data["call_mode"] == "video"
        val title = if (isCall) "Incoming Ping call" else "Ping"
        val body = if (isCall) {
            if (video) "Incoming video call. Tap to open Ping." else "Incoming voice call. Tap to open Ping."
        } else "You have a new message. Open Ping to read it."
        showNotification(title, body, conversationId, callId, isCall)
    }

    private fun showNotification(title: String, body: String, conversationId: String?, callId: String?, isCall: Boolean) {
        PingPushRegistration.ensureNotificationChannel(this)
        val openPing = Intent(this, com.voidphantoms.ping.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            conversationId?.let { putExtra("ping_conversation_id", it) }
            callId?.let { putExtra("ping_call_id", it) }
        }
        val tapIntent = PendingIntent.getActivity(
            this, callId?.hashCode() ?: conversationId?.hashCode() ?: 0, openPing,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, if (isCall) CALL_CHANNEL_ID else CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(title.take(80))
            .setContentText(body.take(180))
            .setStyle(NotificationCompat.BigTextStyle().bigText(body.take(300)))
            .setAutoCancel(true)
            .setContentIntent(tapIntent)
            .setPriority(if (isCall) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (isCall) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification) }
    }

    companion object {
        private const val CHANNEL_ID = "ping_messages"
        private const val CALL_CHANNEL_ID = "ping_calls"
    }
}

object PingPushRegistration {
    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel("ping_messages", "Ping messages", NotificationManager.IMPORTANCE_DEFAULT)
            )
            manager.createNotificationChannel(
                NotificationChannel("ping_calls", "Ping calls", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Incoming voice and video calls"
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
                }
            )
        }
    }

    fun registerIfConfigured(context: Context, backend: PingBackend) {
        if (FirebaseApp.getApps(context).isEmpty()) return
        runCatching {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                CoroutineScope(Dispatchers.IO).launch { runCatching { backend.registerPushToken(token) } }
            }
        }
    }
}
