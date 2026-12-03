package com.voidphantoms.ping.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.media.MediaRecorder
import android.provider.OpenableColumns
import java.io.File
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.voidphantoms.ping.data.PingBackend
import com.voidphantoms.ping.data.PingConversation
import com.voidphantoms.ping.data.PingMessage
import com.voidphantoms.ping.data.PingProfile
import com.voidphantoms.ping.data.PingSession
import com.voidphantoms.ping.data.PingCall
import com.voidphantoms.ping.data.PingCallToken
import com.voidphantoms.ping.data.PingReaction
import com.voidphantoms.ping.data.PingOfflineStore
import com.voidphantoms.ping.data.PingMessageSyncWorker
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import io.livekit.android.compose.local.RoomScope
import io.livekit.android.compose.state.rememberTracks
import io.livekit.android.compose.ui.VideoTrackView

@Composable
fun ChatScreen(
    backend: PingBackend,
    session: PingSession,
    profile: PingProfile,
    conversation: PingConversation,
    onBack: () -> Unit,
    onBlock: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var messages by remember(conversation.conversationId) { mutableStateOf<List<PingMessage>>(emptyList()) }
    var reactions by remember(conversation.conversationId) { mutableStateOf<Map<String, List<PingReaction>>>(emptyMap()) }
    var draft by remember { mutableStateOf("") }
    var typingName by remember { mutableStateOf<String?>(null) }
    var connected by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadingOlder by remember(conversation.conversationId) { mutableStateOf(false) }
    var hasOlderMessages by remember(conversation.conversationId) { mutableStateOf(true) }
    var initialScrollDone by remember(conversation.conversationId) { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showGroupManager by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var reportTargetUserId by remember(conversation.conversationId) { mutableStateOf(conversation.otherUserId) }
    var reportMessageId by remember { mutableStateOf<String?>(null) }
    var reportReason by remember { mutableStateOf("spam") }
    var reportDetails by remember { mutableStateOf("") }
    var reportBusy by remember { mutableStateOf(false) }
    var reportError by remember { mutableStateOf<String?>(null) }
    var selectedForAction by remember { mutableStateOf<PingMessage?>(null) }
    var forwardingMessage by remember { mutableStateOf<PingMessage?>(null) }
    var forwardTargets by remember { mutableStateOf<List<PingConversation>>(emptyList()) }
    var loadingForwardTargets by remember { mutableStateOf(false) }
    var replyTo by remember { mutableStateOf<PingMessage?>(null) }
    var editingMessage by remember { mutableStateOf<PingMessage?>(null) }
    var attachmentMenuExpanded by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var recordingFile by remember { mutableStateOf<File?>(null) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var realtime by remember { mutableStateOf<com.voidphantoms.ping.data.PingRealtime?>(null) }
    var sendPulse by remember { mutableStateOf(false) }
    val sendScale by animateFloatAsState(
        targetValue = if (sendPulse) 1.12f else 1f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        finishedListener = { if (sendPulse) sendPulse = false }, label = "sendPulse"
    )
    var activeCall by remember(conversation.conversationId) { mutableStateOf<PingCall?>(null) }
    var activeCallToken by remember(conversation.conversationId) { mutableStateOf<PingCallToken?>(null) }
    var incomingCall by remember(conversation.conversationId) { mutableStateOf<PingCall?>(null) }
    var callBusy by remember { mutableStateOf(false) }
    var callError by remember { mutableStateOf<String?>(null) }
    var pendingCallMode by remember { mutableStateOf<String?>(null) }
    var pendingIncomingCall by remember { mutableStateOf<PingCall?>(null) }

    fun connectToCall(mode: String, incoming: PingCall?) {
        if (callBusy) return
        scope.launch {
            callBusy = true
            callError = null
            var joinedCall: PingCall? = null
            try {
                val call = withContext(Dispatchers.IO) {
                    if (incoming == null) backend.startCall(conversation.conversationId, mode)
                    else backend.respondToCall(incoming.callId, true)
                        ?: throw IllegalStateException("This call is no longer available.")
                }
                joinedCall = call
                val token = withContext(Dispatchers.IO) { backend.fetchCallToken(call.callId) }
                activeCall = call
                activeCallToken = token
                incomingCall = null
                pendingIncomingCall = null
                pendingCallMode = null
            } catch (e: Exception) {
                // Avoid leaving a ringing/accepted participant behind when token issuance fails.
                joinedCall?.let { failedCall ->
                    runCatching { withContext(Dispatchers.IO) { backend.leaveCall(failedCall.callId) } }
                }
                callError = e.message ?: "Could not connect the call. Please try again."
            } finally {
                callBusy = false
            }
        }
    }

    val callPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val mode = pendingCallMode
        val incoming = pendingIncomingCall
        if (mode != null && grants.values.all { it }) connectToCall(mode, incoming)
        else {
            pendingCallMode = null
            pendingIncomingCall = null
            callError = "Microphone and camera permissions are required for this call."
        }
    }

    fun requestCallPermissions(mode: String, incoming: PingCall? = null) {
        val required = if (mode == "video") listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            else listOf(Manifest.permission.RECORD_AUDIO)
        val missing = required.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) connectToCall(mode, incoming)
        else {
            pendingCallMode = mode
            pendingIncomingCall = incoming
            callPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    fun sendTextNow(value: String) {
        val clean = value.trim()
        if (clean.isEmpty() || sending) return
        val submittedDraft = value
        val editTarget = editingMessage
        val replyTarget = replyTo
        val clientNonce = if (editTarget == null) UUID.randomUUID().toString() else null
        scope.launch {
            sending = true
            var serverActionCompleted = false
            try {
                if (editTarget != null) {
                    withContext(Dispatchers.IO) { backend.editOwnMessage(editTarget.id, clean) }
                    messages = messages.map { if (it.id == editTarget.id) it.copy(body = clean, editedAt = Instant.now().toString()) else it }
                    editingMessage = null
                    serverActionCompleted = true
                } else {
                    val saved = withContext(Dispatchers.IO) {
                        backend.sendText(
                            conversation.conversationId, clean,
                            replyToId = replyTarget?.id,
                            clientNonce = clientNonce!!
                        )
                    }
                    messages = mergeMessages(messages, saved)
                    replyTo = null
                    serverActionCompleted = true
                }
                if (draft == submittedDraft) draft = ""
                sendPulse = true
            } catch (e: Exception) {
                val connectivity = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val active = connectivity.activeNetwork
                val capabilities = active?.let { connectivity.getNetworkCapabilities(it) }
                val hasInternet = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
                if (!hasInternet && editTarget != null) {
                    runCatching {
                        PingOfflineStore(context).enqueueEdit(session.userId, conversation.conversationId, editTarget.id, clean)
                        messages = messages.map { if (it.id == editTarget.id) it.copy(body = clean, editedAt = Instant.now().toString()) else it }
                        editingMessage = null
                        if (draft == submittedDraft) draft = ""
                        PingMessageSyncWorker.enqueue(context)
                        Toast.makeText(context, "Edit saved securely and queued for sync.", Toast.LENGTH_LONG).show()
                    }.onFailure { Toast.makeText(context, it.message ?: "Edit could not be queued", Toast.LENGTH_LONG).show() }
                } else if (editTarget == null && !hasInternet) {
                    runCatching {
                        val queued = PingOfflineStore(context).enqueue(
                            session.userId, conversation.conversationId, clean,
                            replyToId = replyTarget?.id, clientNonce = clientNonce!!
                        )
                        val local = PingMessage(
                            id = "local-${queued.nonce}", conversationId = conversation.conversationId,
                            senderId = session.userId, body = clean, type = "text", attachmentPath = null,
                            createdAt = queued.createdAt, clientNonce = queued.nonce, replyToId = queued.replyToId
                        )
                        messages = mergeMessages(messages, local)
                        replyTo = null
                        if (draft == submittedDraft) draft = ""
                        PingMessageSyncWorker.enqueue(context)
                        Toast.makeText(context, "Saved securely. Ping will send it when you are online.", Toast.LENGTH_LONG).show()
                    }.onFailure { Toast.makeText(context, it.message ?: "Message could not be queued", Toast.LENGTH_LONG).show() }
                } else {
                    Toast.makeText(context, e.message ?: "Message could not be sent. Try again.", Toast.LENGTH_LONG).show()
                }
            } finally { sending = false }
            // Read-marker failures must never turn a confirmed send into an outbox retry.
            if (serverActionCompleted) {
                runCatching { withContext(Dispatchers.IO) { backend.markRead(conversation.conversationId) } }
            }
        }
    }

    fun startVoiceRecording() {
        try {
            val file = File(context.cacheDir, "ping-voice-${System.currentTimeMillis()}.m4a")
            val newRecorder = MediaRecorder()
            newRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            newRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            newRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            newRecorder.setAudioEncodingBitRate(64000)
            newRecorder.setAudioSamplingRate(44100)
            newRecorder.setOutputFile(file.absolutePath)
            newRecorder.prepare()
            newRecorder.start()
            recorder = newRecorder
            recordingFile = file
            isRecording = true
        } catch (e: Exception) {
            recorder?.release(); recorder = null
            isRecording = false
            Toast.makeText(context, e.message ?: "Could not start voice recording", Toast.LENGTH_LONG).show()
        }
    }

    fun stopVoiceRecordingAndSend() {
        val activeRecorder = recorder
        val file = recordingFile
        recorder = null
        isRecording = false
        try {
            activeRecorder?.stop()
        } catch (e: RuntimeException) {
            Toast.makeText(context, "Voice note was too short. Record it again.", Toast.LENGTH_SHORT).show()
        } finally { activeRecorder?.release() }
        if (file != null && file.exists() && file.length() > 512 && file.length() <= 25L * 1024L * 1024L) {
            scope.launch {
                sending = true
                val clientNonce = UUID.randomUUID().toString()
                try {
                    val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                    val saved = withContext(Dispatchers.IO) {
                        backend.uploadFileAndSend(
                            conversation.conversationId, bytes, "audio/mp4", "Voice note.m4a", "audio", clientNonce
                        )
                    }
                    messages = mergeMessages(messages, saved)
                    sendPulse = true
                } catch (e: Exception) {
                    if (!hasValidatedInternet(context)) {
                        runCatching {
                            val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                            val queued = PingOfflineStore(context).enqueueMedia(session.userId, conversation.conversationId, bytes,
                                "audio/mp4", "Voice note.m4a", "audio", clientNonce)
                            messages = mergeMessages(messages, queued.toPendingMessage())
                            PingMessageSyncWorker.enqueue(context)
                            Toast.makeText(context, "Voice note encrypted and queued for sync.", Toast.LENGTH_LONG).show()
                        }.onFailure { Toast.makeText(context, it.message ?: "Voice note could not be queued", Toast.LENGTH_LONG).show() }
                    } else Toast.makeText(context, e.message ?: "Voice note could not be sent", Toast.LENGTH_LONG).show()
                } finally { sending = false; file.delete() }
            }
        } else file?.delete()
        recordingFile = null
    }

    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoiceRecording()
        else Toast.makeText(context, "Microphone permission is needed for voice notes.", Toast.LENGTH_LONG).show()
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                sending = true
                val clientNonce = UUID.randomUUID().toString()
                var pendingImage: Pair<ByteArray, String>? = null
                var serverSendCompleted = false
                try {
                    val (bytes, mime) = withContext(Dispatchers.IO) { compressSelectedImage(context, uri) }
                    pendingImage = bytes to mime
                    val saved = withContext(Dispatchers.IO) {
                        backend.uploadImageAndSend(conversation.conversationId, bytes, mime, clientNonce)
                    }
                    messages = mergeMessages(messages, saved)
                    serverSendCompleted = true
                    sendPulse = true
                } catch (e: Exception) {
                    val pending = pendingImage
                    if (!hasValidatedInternet(context) && pending != null) {
                        runCatching {
                            val queued = PingOfflineStore(context).enqueueMedia(session.userId, conversation.conversationId,
                                pending.first, pending.second, "image.jpg", "image", clientNonce)
                            messages = mergeMessages(messages, queued.toPendingMessage())
                            PingMessageSyncWorker.enqueue(context)
                            Toast.makeText(context, "Image encrypted and queued for sync.", Toast.LENGTH_LONG).show()
                        }.onFailure { Toast.makeText(context, it.message ?: "Image could not be queued", Toast.LENGTH_LONG).show() }
                    } else Toast.makeText(context, e.message ?: "Could not send image", Toast.LENGTH_LONG).show()
                } finally { sending = false }
                if (serverSendCompleted) {
                    runCatching { withContext(Dispatchers.IO) { backend.markRead(conversation.conversationId) } }
                }
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                sending = true
                val clientNonce = UUID.randomUUID().toString()
                var pendingAttachment: Triple<ByteArray, String, String>? = null
                var pendingType: String? = null
                try {
                    val payload = withContext(Dispatchers.IO) { readSelectedAttachment(context, uri) }
                    pendingAttachment = payload
                    val type = when {
                        payload.second.startsWith("image/") -> "image"
                        payload.second.startsWith("audio/") -> "audio"
                        payload.second.startsWith("video/") -> "video"
                        else -> "file"
                    }
                    pendingType = type
                    val saved = withContext(Dispatchers.IO) {
                        backend.uploadFileAndSend(
                            conversation.conversationId, payload.first, payload.second, payload.third, type, clientNonce
                        )
                    }
                    messages = mergeMessages(messages, saved)
                    sendPulse = true
                } catch (e: Exception) {
                    val pending = pendingAttachment
                    val type = pendingType
                    if (!hasValidatedInternet(context) && pending != null && type != null) {
                        runCatching {
                            val queued = PingOfflineStore(context).enqueueMedia(session.userId, conversation.conversationId,
                                pending.first, pending.second, pending.third, type, clientNonce)
                            messages = mergeMessages(messages, queued.toPendingMessage())
                            PingMessageSyncWorker.enqueue(context)
                            Toast.makeText(context, "Attachment encrypted and queued for sync.", Toast.LENGTH_LONG).show()
                        }.onFailure { Toast.makeText(context, it.message ?: "Attachment could not be queued", Toast.LENGTH_LONG).show() }
                    } else Toast.makeText(context, e.message ?: "Could not send attachment", Toast.LENGTH_LONG).show()
                } finally { sending = false }
            }
        }
    }

    LaunchedEffect(conversation.conversationId, session.userId, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                val lookup = runCatching {
                    withContext(Dispatchers.IO) { backend.currentCall(conversation.conversationId) }
                }
                if (lookup.isSuccess) {
                    val current = lookup.getOrNull()
                    if (current != null && current.initiatedBy != session.userId && current.myResponse == "ringing") {
                        if (incomingCall?.callId != current.callId) incomingCall = current
                    } else if (incomingCall?.callId != current?.callId) {
                        incomingCall = null
                    }
                    val joined = activeCall
                    if (joined != null && current?.callId == joined.callId && current.status != joined.status) {
                        activeCall = joined.copy(status = current.status)
                    }
                    if (joined != null && current?.callId != joined.callId) {
                        activeCall = null
                        activeCallToken = null
                    }
                }
                delay(4_000)
            }
        }
    }

    BackHandler(onBack = onBack)

    LaunchedEffect(conversation.conversationId, session.userId, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            loading = true
            try {
                val first = withContext(Dispatchers.IO) {
                    backend.markRead(conversation.conversationId)
                    backend.loadMessages(conversation.conversationId)
                }
                val offlineStore = PingOfflineStore(context)
                val queuedForChat = withContext(Dispatchers.IO) {
                    runCatching { offlineStore.pendingFor(session.userId) }
                        .getOrDefault(emptyList())
                        .filter { it.conversationId == conversation.conversationId }
                }
                val queuedMediaForChat = withContext(Dispatchers.IO) {
                    runCatching { offlineStore.pendingMediaFor(session.userId, conversation.conversationId) }
                        .getOrDefault(emptyList())
                }
                val queuedMessages = queuedForChat.map { pending ->
                    PingMessage(
                        id = "local-${pending.nonce}", conversationId = pending.conversationId,
                        senderId = session.userId, body = pending.body, type = "text", attachmentPath = null,
                        createdAt = pending.createdAt, clientNonce = pending.nonce,
                        replyToId = pending.replyToId, forwardedFromId = pending.forwardedFromId,
                        isPending = !pending.isFailed, isFailed = pending.isFailed
                    )
                }
                val queuedMediaMessages = queuedMediaForChat.map { pending ->
                    PingMessage(
                        id = "local-${pending.nonce}", conversationId = pending.conversationId,
                        senderId = session.userId, body = "", type = pending.messageType, attachmentPath = null,
                        createdAt = pending.createdAt, attachmentName = pending.fileName,
                        attachmentMime = pending.mime, attachmentSize = pending.sizeBytes,
                        clientNonce = pending.nonce, isPending = !pending.isFailed, isFailed = pending.isFailed
                    )
                }
                messages = mergeMessages(first, *(queuedMessages + queuedMediaMessages).toTypedArray())
                hasOlderMessages = first.size >= 120
                reactions = withContext(Dispatchers.IO) { backend.loadReactions(first.map { it.id }) }
                PingMessageSyncWorker.enqueue(context)
                realtime = withContext(Dispatchers.IO) {
                    backend.newRealtime(
                        conversationId = conversation.conversationId,
                        onMessage = { record ->
                            val incoming = runCatching { PingMessage.fromJson(record) }.getOrNull()
                            if (incoming != null && incoming.conversationId == conversation.conversationId) {
                                scope.launch {
                                    messages = mergeMessages(messages, incoming)
                                    if (incoming.senderId != session.userId) {
                                        runCatching { withContext(Dispatchers.IO) { backend.markRead(conversation.conversationId) } }
                                    }
                                }
                            }
                        },
                        onTyping = { name, isTyping -> scope.launch { typingName = if (isTyping) name else null } },
                        onConnection = { state -> scope.launch { connected = state } }
                    )
                }
            } catch (e: Exception) {
                connected = false
                Toast.makeText(context, e.message ?: "Live updates are unavailable. Retrying…", Toast.LENGTH_LONG).show()
            } finally { loading = false }

            // Realtime and fallback polling live only while the chat Activity is resumed.
            var iteration = 0
            try {
                while (isActive) {
                    delay(4_000)
                    iteration++
                    try {
                        if (!connected || iteration % 8 == 0) {
                            val incoming = withContext(Dispatchers.IO) {
                                backend.loadMessages(conversation.conversationId)
                            }
                            val knownIds = messages.asSequence().map { it.id }.toHashSet()
                            val hasNewIncoming = incoming.any {
                                it.id !in knownIds && it.senderId != session.userId
                            }
                            messages = mergeMessages(messages, *incoming.toTypedArray())
                            reactions = withContext(Dispatchers.IO) { backend.loadReactions(incoming.map { it.id }) }
                            if (hasNewIncoming) {
                                runCatching { withContext(Dispatchers.IO) { backend.markRead(conversation.conversationId) } }
                            }
                        }
                        if (iteration % 2 == 0) {
                            val remoteTyping = withContext(Dispatchers.IO) { backend.otherTyping(conversation.conversationId) }
                            if (remoteTyping != null) typingName = remoteTyping
                            else if (typingName != null) typingName = null
                        }
                        realtime?.refreshAccessToken()
                    } catch (_: Exception) { /* transient network errors are retried on the next cycle */ }
                }
            } finally {
                realtime?.close()
                realtime = null
                connected = false
            }
        }
    }

    LaunchedEffect(draft, realtime, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (draft.isBlank()) {
                runCatching { withContext(Dispatchers.IO) { backend.setTyping(conversation.conversationId, false) } }
                realtime?.sendTyping(profile.displayName, false)
            } else {
                delay(260)
                runCatching { withContext(Dispatchers.IO) { backend.setTyping(conversation.conversationId, true) } }
                realtime?.sendTyping(profile.displayName, true)
                delay(4200)
                runCatching { withContext(Dispatchers.IO) { backend.setTyping(conversation.conversationId, false) } }
                realtime?.sendTyping(profile.displayName, false)
            }
        }
    }

    // Scroll to the bottom only when the newest message changes. Prepending older history
    // leaves the user's reading position intact.
    LaunchedEffect(messages.lastOrNull()?.id) {
        if (messages.isNotEmpty()) {
            val visibleLast = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            val wasNearBottom = visibleLast == null || visibleLast >= messages.lastIndex - 1
            if (!initialScrollDone || wasNearBottom) listState.animateScrollToItem(messages.lastIndex)
            initialScrollDone = true
        }
    }

    LaunchedEffect(conversation.conversationId, loading, initialScrollDone) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { firstVisible ->
                if (firstVisible <= 1 && !loading && initialScrollDone && !loadingOlder && hasOlderMessages) {
                    val cursor = messages.firstOrNull { !it.id.startsWith("local-") }
                    if (cursor == null) {
                        hasOlderMessages = false
                    } else {
                        loadingOlder = true
                        val oldIndex = listState.firstVisibleItemIndex
                        val oldOffset = listState.firstVisibleItemScrollOffset
                        try {
                            val older = withContext(Dispatchers.IO) {
                                backend.loadOlderMessages(conversation.conversationId, cursor)
                            }
                            if (older.isEmpty()) {
                                hasOlderMessages = false
                            } else {
                                messages = mergeMessages(older, *messages.toTypedArray())
                                if (older.size < 60) hasOlderMessages = false
                                withFrameNanos { }
                                listState.scrollToItem(oldIndex + older.size, oldOffset)
                            }
                        } catch (_: Exception) {
                            // The existing REST reconciliation loop retries while the chat is open.
                        } finally {
                            loadingOlder = false
                        }
                    }
                }
            }
    }

    DisposableEffect(conversation.conversationId) {
        onDispose {
            runCatching { recorder?.stop() }
            recorder?.release()
            recorder = null
            recordingFile?.delete()
            realtime?.sendTyping(profile.displayName, false)
            realtime?.close()
            realtime = null
            scope.launch { runCatching { withContext(Dispatchers.IO) { backend.setTyping(conversation.conversationId, false) } } }
        }
    }

    PingAmbientBackdrop(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
                Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)
                    .pingGlass(RoundedCornerShape(26.dp)).padding(horizontal = 5.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = PingThemeColors.Text) }
                AvatarBadge(conversation.name, conversation.isGroup, size = 42)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(conversation.name, color = PingThemeColors.Text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                    Text(
                        when {
                            typingName != null -> "$typingName is typing…"
                            connected -> if (conversation.isGroup) "${conversation.memberCount} members · live" else "Connected · live updates"
                            else -> "Reconnecting…"
                        },
                        color = if (typingName != null) PingThemeColors.Mint else PingThemeColors.Muted,
                        fontSize = 10.sp
                    )
                }
                IconButton(enabled = !callBusy, onClick = { requestCallPermissions("voice") }) {
                    Icon(Icons.Default.Call, contentDescription = "Start voice call", tint = PingThemeColors.Mint)
                }
                IconButton(enabled = !callBusy, onClick = { requestCallPermissions("video") }) {
                    Icon(Icons.Default.Videocam, contentDescription = "Start video call", tint = PingThemeColors.PurpleBright)
                }
                if (conversation.isGroup || conversation.otherUserId != null) {
                    Box {
                        IconButton(onClick = { menuExpanded = true }) { Icon(Icons.Default.MoreVert, "More options", tint = PingThemeColors.Muted) }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }, modifier = Modifier.background(PingThemeColors.Surface2)) {
                            if (conversation.isGroup) {
                                DropdownMenuItem(text = { Text("Manage group", color = PingThemeColors.Text) }, onClick = {
                                    menuExpanded = false; showGroupManager = true
                                })
                            } else {
                                DropdownMenuItem(text = { Text("Report account", color = PingThemeColors.Coral) }, onClick = {
                                    menuExpanded = false; reportTargetUserId = conversation.otherUserId
                                    reportMessageId = null; showReportDialog = true; reportError = null
                                })
                                DropdownMenuItem(text = { Text("Block account", color = PingThemeColors.Coral) }, onClick = {
                                    menuExpanded = false
                                    onBlock(conversation.otherUserId!!)
                                })
                            }
                        }
                    }
                }
            }

            if (loading) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = PingThemeColors.Purple)
                }
            } else if (messages.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(64.dp).clip(CircleShape).background(PingThemeColors.Surface2), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Send, null, tint = PingThemeColors.Purple, modifier = Modifier.size(27.dp))
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("Make the first move", color = PingThemeColors.Text, fontWeight = FontWeight.Bold)
                        Text("Your messages will appear here.", color = PingThemeColors.Muted, fontSize = 12.sp)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    items(messages, key = { it.id }) { message ->
                        val incoming = message.senderId != session.userId
                        AnimatedVisibility(
                            visible = true,
                            enter = fadeIn(tween(180)) + slideInVertically(initialOffsetY = { it / 5 }, animationSpec = tween(240)) + scaleIn(initialScale = .96f)
                        ) {
                            MessageBubble(
                                backend = backend,
                                message = message,
                                mine = !incoming,
                                replyPreview = message.replyToId?.let { id -> messages.firstOrNull { it.id == id }?.body },
                                reactions = reactions[message.id].orEmpty(),
                                onRetry = {
                                    val nonce = message.clientNonce
                                    if (message.isFailed && nonce != null) {
                                        scope.launch {
                                            val restored = withContext(Dispatchers.IO) {
                                                val store = PingOfflineStore(context)
                                                if (message.type == "text") store.retryFailedText(nonce)
                                                else store.retryFailedAction(nonce)
                                            }
                                            if (restored) {
                                                messages = messages.map {
                                                    if (it.id == message.id) it.copy(isPending = true, isFailed = false) else it
                                                }
                                                PingMessageSyncWorker.enqueue(context)
                                                Toast.makeText(context, "Retry queued securely.", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                },
                                onLongPress = {
                                    if (message.deletedAt == null && !message.isPending && !message.isFailed && !message.id.startsWith("local-")) {
                                        selectedForAction = message
                                    }
                                },
                                onOpenAttachment = { url, mime ->
                                    runCatching {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { setDataAndType(Uri.parse(url), mime ?: "application/octet-stream"); addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                        context.startActivity(intent)
                                    }.onFailure { Toast.makeText(context, "No app can open this attachment.", Toast.LENGTH_SHORT).show() }
                                }
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = typingName != null, enter = fadeIn(), exit = fadeOut()) {
                TypingPill(typingName ?: "Someone")
            }

            if (replyTo != null || editingMessage != null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 3.dp)
                    .clip(RoundedCornerShape(14.dp)).background(PingThemeColors.Surface2).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (editingMessage != null) "Editing message" else "Replying to ${if (replyTo?.senderId == session.userId) "yourself" else "message"}", color = PingThemeColors.PurpleBright, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text((editingMessage ?: replyTo)?.body?.ifBlank { "Attachment" } ?: "", color = PingThemeColors.Muted, fontSize = 11.sp, maxLines = 1)
                    }
                    IconButton(onClick = { editingMessage = null; replyTo = null; draft = "" }) {
                        Icon(Icons.Default.Close, "Cancel reply or edit", tint = PingThemeColors.Muted)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
                    .pingGlass(RoundedCornerShape(28.dp)).padding(start = 5.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Box {
                    IconButton(onClick = { attachmentMenuExpanded = true }, enabled = !sending && !isRecording) {
                        Icon(Icons.Default.AttachFile, "Attach media or file", tint = PingThemeColors.Muted)
                    }
                    DropdownMenu(expanded = attachmentMenuExpanded, onDismissRequest = { attachmentMenuExpanded = false }, modifier = Modifier.background(PingThemeColors.Surface2)) {
                        DropdownMenuItem(text = { Text("Photo") }, onClick = { attachmentMenuExpanded = false; imagePicker.launch("image/*") })
                        DropdownMenuItem(text = { Text("File, PDF, audio or video") }, onClick = { attachmentMenuExpanded = false; filePicker.launch(arrayOf("*/*")) })
                    }
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it.take(4000) },
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(24.dp))
                        .background(Color.White.copy(alpha = 0.055f))
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(color = PingThemeColors.Text, fontSize = 14.sp),
                    cursorBrush = Brush.linearGradient(listOf(PingThemeColors.Purple, PingThemeColors.Blue)),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendTextNow(draft) }),
                    decorationBox = { inner ->
                        Box {
                            if (draft.isEmpty()) Text(if (isRecording) "Recording voice note…" else "Message…", color = PingThemeColors.Muted, fontSize = 14.sp)
                            inner()
                        }
                    }
                )
                IconButton(onClick = {
                    if (isRecording) stopVoiceRecordingAndSend()
                    else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startVoiceRecording()
                    else audioPermission.launch(Manifest.permission.RECORD_AUDIO)
                }, enabled = !sending && draft.isBlank()) {
                    Icon(if (isRecording) Icons.Default.Stop else Icons.Default.Mic, if (isRecording) "Stop and send voice note" else "Record voice note",
                        tint = if (isRecording) PingThemeColors.Coral else PingThemeColors.Muted)
                }
                Spacer(Modifier.width(4.dp))
                Box(
                    Modifier.size(46.dp).scale(sendScale).clip(CircleShape)
                        .background(PingThemeColors.Purple)
                        .combinedClickable(enabled = !sending && draft.isNotBlank() && !isRecording, onClick = { sendTextNow(draft) }, onLongClick = { }),
                    contentAlignment = Alignment.Center
                ) {
                    if (sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = PingThemeColors.OnAccent)
                    else Icon(Icons.Default.Send, "Send message", tint = PingThemeColors.OnAccent, modifier = Modifier.size(21.dp))
                }
            }

        }
    }

    if (showGroupManager && conversation.isGroup) {
        PingGroupManagerDialog(
            backend = backend,
            conversationId = conversation.conversationId,
            currentUserId = session.userId,
            initialName = conversation.name,
            onDismiss = { showGroupManager = false }
        )
    }

    if (showReportDialog && reportTargetUserId != null) {
        AlertDialog(
            onDismissRequest = { if (!reportBusy) showReportDialog = false },
            title = { Text(if (reportMessageId == null) "Report account" else "Report message sender", color = PingThemeColors.Text) },
            text = {
                Column {
                    Text("Choose the reason that best describes the issue. Reports are private to you and the moderation team.", color = PingThemeColors.Muted, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    listOf("spam" to "Spam", "harassment" to "Harassment", "impersonation" to "Impersonation", "inappropriate" to "Inappropriate content", "other" to "Other").forEach { (value, label) ->
                        Row(Modifier.fillMaxWidth().clickable { reportReason = value }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = reportReason == value, onClick = { reportReason = value })
                            Text(label, color = PingThemeColors.Text, fontSize = 13.sp)
                        }
                    }
                    OutlinedTextField(value = reportDetails, onValueChange = { reportDetails = it.take(1000) }, label = { Text("Additional details (optional)") }, modifier = Modifier.fillMaxWidth())
                    reportError?.let { Text(it, color = PingThemeColors.Coral, fontSize = 11.sp) }
                }
            },
            confirmButton = {
                TextButton(enabled = !reportBusy, onClick = {
                    scope.launch {
                        reportBusy = true; reportError = null
                        try {
                            withContext(Dispatchers.IO) {
                                backend.reportUser(reportTargetUserId!!, reportReason, reportDetails,
                                    conversationId = conversation.conversationId, messageId = reportMessageId)
                            }
                            showReportDialog = false
                            reportMessageId = null
                            Toast.makeText(context, "Report submitted", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) { reportError = e.message ?: "Could not submit your report." }
                        finally { reportBusy = false }
                    }
                }) { Text(if (reportBusy) "Sending…" else "Submit report", color = PingThemeColors.Coral) }
            },
            dismissButton = { TextButton(onClick = { showReportDialog = false }) { Text("Cancel") } },
            containerColor = PingThemeColors.Surface2
        )
    }

    val actionMessage = selectedForAction
    if (actionMessage != null) {
        AlertDialog(
            onDismissRequest = { selectedForAction = null },
            title = { Text("Message actions", color = PingThemeColors.Text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = { replyTo = actionMessage; editingMessage = null; selectedForAction = null }) {
                        Icon(Icons.Default.Reply, null); Spacer(Modifier.width(8.dp)); Text("Reply")
                    }
                    if (actionMessage.senderId != session.userId && !actionMessage.id.startsWith("local-") && actionMessage.deletedAt == null) {
                        TextButton(onClick = {
                            selectedForAction = null
                            reportTargetUserId = actionMessage.senderId
                            reportMessageId = actionMessage.id
                            reportError = null
                            showReportDialog = true
                        }) {
                            Icon(Icons.Default.Flag, null, tint = PingThemeColors.Coral)
                            Spacer(Modifier.width(8.dp))
                            Text("Report sender", color = PingThemeColors.Coral)
                        }
                    }
                    if (!actionMessage.id.startsWith("local-") && actionMessage.senderId == session.userId && actionMessage.type == "text" && actionMessage.deletedAt == null) {
                        TextButton(onClick = { editingMessage = actionMessage; replyTo = null; draft = actionMessage.body; selectedForAction = null }) {
                            Icon(Icons.Default.Edit, null); Spacer(Modifier.width(8.dp)); Text("Edit message")
                        }
                    }
                    if (!actionMessage.id.startsWith("local-") && actionMessage.type == "text" && actionMessage.deletedAt == null) {
                        TextButton(onClick = {
                            selectedForAction = null
                            forwardingMessage = actionMessage
                            forwardTargets = emptyList()
                            loadingForwardTargets = true
                            scope.launch {
                                try { forwardTargets = withContext(Dispatchers.IO) { backend.listConversations() } }
                                catch (e: Exception) { Toast.makeText(context, e.message ?: "Could not load conversations", Toast.LENGTH_LONG).show(); forwardingMessage = null }
                                finally { loadingForwardTargets = false }
                            }
                        }) { Icon(Icons.Default.Forward, null); Spacer(Modifier.width(8.dp)); Text("Forward to chat") }
                    }
                    if (!actionMessage.id.startsWith("local-")) TextButton(onClick = {
                        scope.launch {
                            try {
                                val pin = actionMessage.pinnedAt == null
                                withContext(Dispatchers.IO) { backend.pinMessage(actionMessage.id, pin) }
                                messages = messages.map { if (it.id == actionMessage.id) it.copy(pinnedAt = if (pin) Instant.now().toString() else null) else it }
                            } catch (e: Exception) { Toast.makeText(context, e.message ?: "Could not update pin", Toast.LENGTH_LONG).show() }
                            selectedForAction = null
                        }
                    }) { Icon(Icons.Default.PushPin, null); Spacer(Modifier.width(8.dp)); Text(if (actionMessage.pinnedAt == null) "Pin message" else "Unpin message") }
                    if (!actionMessage.id.startsWith("local-")) TextButton(onClick = {
                        scope.launch {
                            try { withContext(Dispatchers.IO) { backend.toggleStar(actionMessage.id) }; Toast.makeText(context, "Saved messages updated", Toast.LENGTH_SHORT).show() }
                            catch (e: Exception) { Toast.makeText(context, e.message ?: "Could not save message", Toast.LENGTH_LONG).show() }
                            selectedForAction = null
                        }
                    }) { Icon(Icons.Default.Star, null); Spacer(Modifier.width(8.dp)); Text("Save / unsave") }
                    if (!actionMessage.id.startsWith("local-")) Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                        listOf("👍", "❤️", "😂", "😮", "😢", "🔥").forEach { emoji ->
                            TextButton(onClick = {
                                scope.launch {
                                    val addReaction = reactions[actionMessage.id].orEmpty().firstOrNull { it.emoji == emoji }?.reactedByMe != true
                                    try {
                                        withContext(Dispatchers.IO) { backend.setReaction(actionMessage.id, emoji, addReaction) }
                                        reactions = reactions + (actionMessage.id to withContext(Dispatchers.IO) { backend.loadReactions(listOf(actionMessage.id))[actionMessage.id].orEmpty() })
                                    } catch (e: Exception) {
                                        if (!hasValidatedInternet(context)) {
                                            runCatching {
                                                PingOfflineStore(context).enqueueReaction(session.userId, conversation.conversationId,
                                                    actionMessage.id, emoji, addReaction)
                                                PingMessageSyncWorker.enqueue(context)
                                                Toast.makeText(context, "Reaction queued for sync.", Toast.LENGTH_SHORT).show()
                                            }.onFailure { Toast.makeText(context, it.message ?: "Could not queue reaction", Toast.LENGTH_LONG).show() }
                                        } else Toast.makeText(context, e.message ?: "Could not react", Toast.LENGTH_LONG).show()
                                    }
                                    selectedForAction = null
                                }
                            }) { Text(emoji) }
                        }
                    }
                    if (!actionMessage.id.startsWith("local-") && actionMessage.senderId == session.userId) {
                        TextButton(onClick = {
                            selectedForAction = null
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { backend.deleteOwnMessage(actionMessage.id) }
                                    messages = messages.map { if (it.id == actionMessage.id) it.copy(body = "Message deleted", deletedAt = Instant.now().toString()) else it }
                                } catch (e: Exception) { Toast.makeText(context, e.message ?: "Could not delete message", Toast.LENGTH_LONG).show() }
                            }
                        }) { Icon(Icons.Default.Delete, null, tint = PingThemeColors.Coral); Spacer(Modifier.width(8.dp)); Text("Delete message", color = PingThemeColors.Coral) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedForAction = null }) { Text("Done") } },
            containerColor = PingThemeColors.Surface2
        )
    }
    val sourceToForward = forwardingMessage
    if (sourceToForward != null) {
        AlertDialog(
            onDismissRequest = { forwardingMessage = null },
            title = { Text("Forward message", color = PingThemeColors.Text) },
            text = {
                when {
                    loadingForwardTargets -> Box(Modifier.fillMaxWidth().height(90.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = PingThemeColors.Purple)
                    }
                    forwardTargets.isEmpty() -> Text("No conversations are available.", color = PingThemeColors.Muted)
                    else -> LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(forwardTargets, key = { it.conversationId }) { target ->
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                backend.sendText(target.conversationId, sourceToForward.body, forwardedFromId = sourceToForward.id)
                                            }
                                            Toast.makeText(context, "Message forwarded to ${target.name}", Toast.LENGTH_SHORT).show()
                                            forwardingMessage = null
                                        } catch (e: Exception) {
                                            Toast.makeText(context, e.message ?: "Could not forward message", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }, modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    AvatarBadge(target.name, isGroup = target.isGroup, size = 34)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(target.name, color = PingThemeColors.Text, maxLines = 1)
                                        Text(if (target.isGroup) "Group conversation" else "Direct conversation", color = PingThemeColors.Muted, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { forwardingMessage = null }) { Text("Cancel") } },
            containerColor = PingThemeColors.Surface2
        )
    }

    val incoming = incomingCall
    if (incoming != null && activeCall == null) {
        AlertDialog(
            onDismissRequest = { /* Keep incoming call visible until answered or declined. */ },
            title = { Text(if (incoming.isVideo) "Incoming video call" else "Incoming voice call", color = PingThemeColors.Text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(incoming.initiatorName + if (conversation.isGroup) " · ${conversation.name}" else " is calling", color = PingThemeColors.Muted)
                    Text("Other members of this chat may also join.", color = PingThemeColors.Muted, fontSize = 11.sp)
                    if (callBusy) CircularProgressIndicator(Modifier.size(18.dp), color = PingThemeColors.Purple, strokeWidth = 2.dp)
                }
            },
            confirmButton = {
                TextButton(enabled = !callBusy, onClick = { requestCallPermissions(incoming.mediaMode, incoming) }) {
                    Text("Answer", color = PingThemeColors.Mint)
                }
            },
            dismissButton = {
                TextButton(enabled = !callBusy, onClick = {
                    scope.launch {
                        callBusy = true
                        try { withContext(Dispatchers.IO) { backend.respondToCall(incoming.callId, false) }; incomingCall = null }
                        catch (e: Exception) { callError = e.message ?: "Could not decline the call." }
                        finally { callBusy = false }
                    }
                }) { Text("Decline", color = PingThemeColors.Coral) }
            },
            containerColor = PingThemeColors.Surface2
        )
    }

    val connectedCall = activeCall
    val connectionToken = activeCallToken
    if (connectedCall != null && connectionToken != null) {
        PingCallOverlay(
            call = connectedCall,
            token = connectionToken,
            onEnd = {
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { backend.leaveCall(connectedCall.callId) } }
                    activeCall = null
                    activeCallToken = null
                }
            }
        )
    }

    callError?.let { errorMessage ->
        AlertDialog(
            onDismissRequest = { callError = null },
            title = { Text("Calling unavailable", color = PingThemeColors.Text) },
            text = { Text(errorMessage, color = PingThemeColors.Muted) },
            confirmButton = { TextButton(onClick = { callError = null }) { Text("OK") } },
            containerColor = PingThemeColors.Surface2
        )
    }
}

@Composable
private fun PingCallOverlay(
    call: PingCall,
    token: PingCallToken,
    onEnd: () -> Unit
) {
    var microphoneEnabled by remember(call.callId) { mutableStateOf(true) }
    var cameraEnabled by remember(call.callId) { mutableStateOf(call.isVideo) }
    var controlError by remember(call.callId) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Dialog(
        onDismissRequest = { /* A call must be ended explicitly so it cannot be left running by an accidental tap. */ },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        RoomScope(
            url = token.serverUrl,
            token = token.participantToken,
            audio = true,
            video = call.isVideo,
            connect = true,
            onError = { _, error -> controlError = error?.message ?: "Could not connect to the call server." }
        ) { room ->
            val tracks by rememberTracks()
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color(0xFF080D18)
            ) {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(if (call.isVideo) "Ping video call" else "Ping voice call", color = PingThemeColors.Text, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(if (call.status == "ringing") "Waiting for others to join…" else "Connected · in call", color = PingThemeColors.Muted, fontSize = 11.sp)
                    Spacer(Modifier.height(18.dp))
                    if (call.isVideo) {
                        if (tracks.isEmpty()) {
                            Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(PingThemeColors.Surface2), contentAlignment = Alignment.Center) {
                                Text("Waiting for video…", color = PingThemeColors.Muted)
                            }
                        } else {
                            androidx.compose.foundation.lazy.LazyColumn(
                                Modifier.weight(1f).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(tracks.size) { index ->
                                    VideoTrackView(
                                        trackReference = tracks[index],
                                        modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(16.dp))
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                        Box(Modifier.size(132.dp).clip(CircleShape).background(PingThemeColors.Purple.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Call, contentDescription = null, tint = PingThemeColors.Mint, modifier = Modifier.size(52.dp))
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Audio is connected through LiveKit", color = PingThemeColors.Muted, fontSize = 12.sp)
                        Spacer(Modifier.weight(1f))
                    }
                    controlError?.let { Text(it, color = PingThemeColors.Coral, fontSize = 11.sp) }
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalIconButton(onClick = {
                            val next = !microphoneEnabled
                            scope.launch {
                                val ok = runCatching { room.localParticipant.setMicrophoneEnabled(next) }.getOrDefault(false)
                                if (ok) microphoneEnabled = next else controlError = "Could not change microphone state."
                            }
                        }) {
                            Icon(if (microphoneEnabled) Icons.Default.Mic else Icons.Default.MicOff, contentDescription = if (microphoneEnabled) "Mute microphone" else "Unmute microphone")
                        }
                        if (call.isVideo) {
                            FilledTonalIconButton(onClick = {
                                val next = !cameraEnabled
                                scope.launch {
                                    val ok = runCatching { room.localParticipant.setCameraEnabled(next) }.getOrDefault(false)
                                    if (ok) cameraEnabled = next else controlError = "Could not change camera state."
                                }
                            }) {
                                Icon(if (cameraEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff, contentDescription = if (cameraEnabled) "Turn camera off" else "Turn camera on")
                            }
                        }
                        IconButton(onClick = onEnd, modifier = Modifier.size(58.dp).clip(CircleShape).background(PingThemeColors.Coral)) {
                            Icon(Icons.Default.CallEnd, contentDescription = "End call", tint = Color.White, modifier = Modifier.size(27.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TypingPill(name: String) {
    val transition = rememberInfiniteTransition(label = "typingDots")
    val a by transition.animateFloat(initialValue = .25f, targetValue = 1f, animationSpec = infiniteRepeatable(tween(520), repeatMode = androidx.compose.animation.core.RepeatMode.Reverse), label = "dotA")
    val b by transition.animateFloat(initialValue = 1f, targetValue = .25f, animationSpec = infiniteRepeatable(tween(520, delayMillis = 180), repeatMode = androidx.compose.animation.core.RepeatMode.Reverse), label = "dotB")
    Row(Modifier.padding(start = 18.dp, bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(PingThemeColors.Surface2).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$name is typing", color = PingThemeColors.Muted, fontSize = 11.sp)
        Spacer(Modifier.width(6.dp))
        listOf(a, b, a).forEach { alpha -> Box(Modifier.padding(end = 3.dp).size(4.dp).clip(CircleShape).background(PingThemeColors.Purple.copy(alpha = alpha))) }
    }
}

@Composable
private fun MessageBubble(
    backend: PingBackend, message: PingMessage, mine: Boolean, replyPreview: String?, reactions: List<PingReaction>,
    onRetry: () -> Unit,
    onLongPress: () -> Unit, onOpenAttachment: (String, String?) -> Unit
) {
    val signedAttachment = produceState<String?>(initialValue = null, key1 = message.attachmentPath) {
        if (message.attachmentPath != null) {
            value = runCatching { withContext(Dispatchers.IO) { backend.signedAttachmentUrl(message.attachmentPath) } }.getOrNull()
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        val bubbleShape = RoundedCornerShape(
            topStart = 22.dp, topEnd = 22.dp,
            bottomStart = if (mine) 22.dp else 6.dp,
            bottomEnd = if (mine) 6.dp else 22.dp
        )
        Column(
            Modifier.widthIn(max = 310.dp)
                .shadow(10.dp, bubbleShape, clip = false)
                .clip(bubbleShape)
                .background(
                    if (mine) Brush.linearGradient(listOf(PingThemeColors.Purple.copy(alpha = 0.34f), PingThemeColors.Outgoing))
                    else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.095f), Color.White.copy(alpha = 0.045f), PingThemeColors.Surface))
                )
                .border(1.dp, if (mine) PingThemeColors.Purple.copy(alpha = 0.30f) else PingThemeColors.Border, bubbleShape)
                .combinedClickable(onClick = { if (message.isFailed) onRetry() }, onLongClick = onLongPress)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            if (message.forwardedFromId != null) {
                Text("Forwarded", color = PingThemeColors.PurpleBright, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
            }
            if (replyPreview != null) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(Color.Black.copy(alpha = .18f)).padding(8.dp)) {
                    Text("Reply", color = PingThemeColors.PurpleBright, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(replyPreview, color = PingThemeColors.Muted, fontSize = 11.sp, maxLines = 2)
                }
                Spacer(Modifier.height(6.dp))
            }
            if (message.deletedAt != null) {
                Text("Message deleted", color = PingThemeColors.Muted, fontSize = 12.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            } else if (message.type == "image") {
                if (signedAttachment.value != null) {
                    AsyncImage(model = signedAttachment.value, contentDescription = "Shared image", modifier = Modifier.widthIn(max = 260.dp).heightIn(max = 250.dp).clip(RoundedCornerShape(12.dp)))
                } else {
                    Box(Modifier.width(190.dp).height(130.dp).clip(RoundedCornerShape(12.dp)).background(PingThemeColors.Surface2), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = PingThemeColors.Purple, strokeWidth = 2.dp)
                    }
                }
            } else if (message.type in setOf("file", "audio", "video")) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .16f))
                    .clickable(enabled = signedAttachment.value != null) { signedAttachment.value?.let { onOpenAttachment(it, message.attachmentMime) } }
                    .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.InsertDriveFile, null, tint = PingThemeColors.PurpleBright, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(message.attachmentName ?: when (message.type) { "audio" -> "Voice note"; "video" -> "Video"; else -> "File" }, color = PingThemeColors.Text, fontSize = 12.sp, maxLines = 1)
                        Text(if (message.attachmentSize > 0) "${(message.attachmentSize / 1024).coerceAtLeast(1)} KB · Tap to open" else "Tap to open", color = PingThemeColors.Muted, fontSize = 10.sp)
                    }
                }
            } else {
                Text(message.body, color = PingThemeColors.Text, fontSize = 14.sp, lineHeight = 20.sp)
            }
            if (reactions.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    reactions.sortedByDescending { it.count }.take(6).forEach { reaction ->
                        Text(
                            "${reaction.emoji} ${reaction.count}",
                            modifier = Modifier.clip(CircleShape)
                                .background(if (reaction.reactedByMe) PingThemeColors.Purple.copy(alpha = .28f) else Color.Black.copy(alpha = .18f))
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            color = PingThemeColors.Text, fontSize = 10.sp
                        )
                    }
                }
            }
            if (message.pinnedAt != null) Text("Pinned", color = PingThemeColors.PurpleBright, fontSize = 9.sp)
            if (message.isFailed) {
                Text("Not sent · kept on this device", color = PingThemeColors.Coral, fontSize = 9.sp)
            } else if (message.isPending) {
                Text("Waiting to send", color = PingThemeColors.Muted, fontSize = 9.sp)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, modifier = Modifier.align(Alignment.End)) {
                Text(formatMessageTime(message.createdAt) + if (message.editedAt != null) " · edited" else "", color = PingThemeColors.Muted, fontSize = 9.sp)
                if (mine) {
                    Spacer(Modifier.width(5.dp))
                    Text(
                        when {
                            message.isFailed -> "!"
                            message.isPending -> "…"
                            else -> "✓"
                        },
                        color = if (message.isFailed) PingThemeColors.Coral else PingThemeColors.Muted,
                        fontSize = 10.sp, fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun PingGroupManagerDialog(
    backend: PingBackend,
    conversationId: String,
    currentUserId: String,
    initialName: String,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var members by remember { mutableStateOf<List<com.voidphantoms.ping.data.PingGroupMember>>(emptyList()) }
    var groupName by remember { mutableStateOf(initialName) }
    var username by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val myRole = members.firstOrNull { it.userId == currentUserId }?.role ?: "member"
    val canManage = myRole == "owner" || myRole == "admin"

    fun refresh() {
        scope.launch {
            loading = true; error = null
            try {
                val loaded = withContext(Dispatchers.IO) { backend.listGroupMembers(conversationId) }
                members = loaded
            } catch (e: Exception) { error = e.message ?: "Could not load group members." }
            finally { loading = false }
        }
    }
    LaunchedEffect(conversationId) { refresh() }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Group management", color = PingThemeColors.Text) },
        text = {
            Column(Modifier.heightIn(max = 520.dp)) {
                if (canManage) {
                    OutlinedTextField(value = groupName, onValueChange = { groupName = it.take(60) }, label = { Text("Group name") }, modifier = Modifier.fillMaxWidth())
                    TextButton(enabled = !busy && groupName.trim().isNotEmpty(), onClick = {
                        scope.launch {
                            busy = true; error = null
                            try { withContext(Dispatchers.IO) { backend.renameGroup(conversationId, groupName) }; notice = "Group name updated" }
                            catch (e: Exception) { error = e.message ?: "Could not rename group" }
                            finally { busy = false }
                        }
                    }) { Text("Save group name", color = PingThemeColors.PurpleBright) }
                    OutlinedTextField(value = username, onValueChange = { username = it.take(24) }, label = { Text("Add by exact username") }, modifier = Modifier.fillMaxWidth())
                    TextButton(enabled = !busy && username.trim().length >= 3, onClick = {
                        scope.launch {
                            busy = true; error = null
                            try {
                                val found = withContext(Dispatchers.IO) { backend.searchPeople(username) }.firstOrNull()
                                    ?: throw IllegalArgumentException("No user found with that username")
                                withContext(Dispatchers.IO) { backend.addGroupMembers(conversationId, listOf(found.id)) }
                                username = ""; notice = "Member added"; refresh()
                            } catch (e: Exception) { error = e.message ?: "Could not add member" }
                            finally { busy = false }
                        }
                    }) { Text("Add member", color = PingThemeColors.PurpleBright) }
                }
                Spacer(Modifier.height(6.dp))
                Text("MEMBERS · ${members.size}", color = PingThemeColors.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = PingThemeColors.Purple)
                members.forEach { member ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(member.displayName, color = PingThemeColors.Text, fontSize = 13.sp, maxLines = 1)
                            Text("@${member.username} · ${member.role}", color = PingThemeColors.Muted, fontSize = 10.sp)
                        }
                        if (myRole == "owner" && member.userId != currentUserId && member.role != "owner") {
                            TextButton(enabled = !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    try { withContext(Dispatchers.IO) { backend.setGroupAdmin(conversationId, member.userId, member.role != "admin") }; notice = "Role updated"; refresh() }
                                    catch (e: Exception) { error = e.message ?: "Could not change role" }
                                    finally { busy = false }
                                }
                            }) { Text(if (member.role == "admin") "Demote" else "Make admin", fontSize = 10.sp) }
                        }
                        if (canManage && member.userId != currentUserId && member.role != "owner" && (myRole == "owner" || member.role == "member")) {
                            TextButton(enabled = !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    try { withContext(Dispatchers.IO) { backend.removeGroupMember(conversationId, member.userId) }; notice = "Member removed"; refresh() }
                                    catch (e: Exception) { error = e.message ?: "Could not remove member" }
                                    finally { busy = false }
                                }
                            }) { Text("Remove", color = PingThemeColors.Coral, fontSize = 10.sp) }
                        }
                        if (myRole == "owner" && member.userId != currentUserId) {
                            TextButton(enabled = !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    try { withContext(Dispatchers.IO) { backend.transferGroupOwner(conversationId, member.userId) }; notice = "Ownership transferred"; refresh() }
                                    catch (e: Exception) { error = e.message ?: "Could not transfer ownership" }
                                    finally { busy = false }
                                }
                            }) { Text("Transfer", fontSize = 10.sp) }
                        }
                    }
                }
                if (myRole != "owner" && members.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(enabled = !busy, onClick = {
                        scope.launch {
                            busy = true; error = null
                            try {
                                withContext(Dispatchers.IO) { backend.removeGroupMember(conversationId, currentUserId) }
                                notice = "You left the group"
                                onDismiss()
                            } catch (e: Exception) { error = e.message ?: "Could not leave group" }
                            finally { busy = false }
                        }
                    }) { Text("Leave group", color = PingThemeColors.Coral) }
                }
                notice?.let { Text(it, color = PingThemeColors.Mint, fontSize = 11.sp) }
                error?.let { Text(it, color = PingThemeColors.Coral, fontSize = 11.sp) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = if (myRole != "owner") ({ TextButton(enabled = !busy, onClick = {
            scope.launch {
                busy = true
                try { withContext(Dispatchers.IO) { backend.removeGroupMember(conversationId, currentUserId) }; onDismiss() }
                catch (e: Exception) { error = e.message ?: "Could not leave group" }
                finally { busy = false }
            }
        }) { Text("Leave group", color = PingThemeColors.Coral) } }) else null,
        containerColor = PingThemeColors.Surface2
    )
}

private fun PingOfflineStore.PendingAction.toPendingMessage(): PingMessage = PingMessage(
    id = "local-$nonce", conversationId = conversationId, senderId = userId,
    body = "", type = messageType ?: "file", attachmentPath = null, createdAt = createdAt,
    attachmentName = fileName, attachmentMime = mime, attachmentSize = mediaBytes?.size?.toLong() ?: 0L,
    clientNonce = nonce, isPending = !isFailed, isFailed = isFailed
)

private fun hasValidatedInternet(context: android.content.Context): Boolean {
    val connectivity = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val active = connectivity.activeNetwork ?: return false
    val capabilities = connectivity.getNetworkCapabilities(active) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

private fun mergeMessages(current: List<PingMessage>, vararg incoming: PingMessage): List<PingMessage> {
    if (incoming.isEmpty()) return current
    // Incoming server rows overwrite cached rows so remote deletes are reflected.
    val byId = LinkedHashMap<String, PingMessage>()
    current.forEach { byId[it.id] = it }
    incoming.forEach { serverMessage ->
        val nonce = serverMessage.clientNonce
        if (!nonce.isNullOrBlank()) byId.remove("local-$nonce")
        byId[serverMessage.id] = serverMessage
    }
    return byId.values.sortedBy { it.createdAt }
}

private fun formatMessageTime(value: String): String = runCatching {
    Instant.parse(value).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a"))
}.getOrDefault("")

private fun readSelectedAttachment(context: android.content.Context, uri: Uri): Triple<ByteArray, String, String> {
    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
    var displayName = "attachment"
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) displayName = cursor.getString(0) ?: displayName
    }
    val output = ByteArrayOutputStream()
    context.contentResolver.openInputStream(uri).use { input ->
        if (input == null) throw IllegalArgumentException("The selected file could not be opened.")
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > 25 * 1024 * 1024) throw IllegalArgumentException("Attachments must be 25 MB or smaller.")
            output.write(buffer, 0, count)
        }
    }
    return Triple(output.toByteArray(), mime, displayName.take(180))
}

private fun compressSelectedImage(context: android.content.Context, uri: Uri): Pair<ByteArray, String> {
    val maxDimension = 1900
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri).use { input ->
        if (input == null) throw IllegalArgumentException("The selected image could not be opened.")
        BitmapFactory.decodeStream(input, null, bounds)
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        throw IllegalArgumentException("The selected file is not a supported image.")
    }
    var sample = 1
    while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > maxDimension * 2) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = context.contentResolver.openInputStream(uri).use { input ->
        if (input == null) throw IllegalArgumentException("The selected image could not be opened.")
        BitmapFactory.decodeStream(input, null, options)
    } ?: throw IllegalArgumentException("The selected image could not be decoded.")
    val ratio = minOf(1f, maxDimension.toFloat() / maxOf(bitmap.width, bitmap.height))
    val resized = if (ratio < 1f) Bitmap.createScaledBitmap(
        bitmap, maxOf(1, (bitmap.width * ratio).toInt()), maxOf(1, (bitmap.height * ratio).toInt()), true
    ) else bitmap
    val output = ByteArrayOutputStream()
    resized.compress(Bitmap.CompressFormat.JPEG, 84, output)
    if (resized !== bitmap) resized.recycle()
    bitmap.recycle()
    return output.toByteArray() to "image/jpeg"
}
