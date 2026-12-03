
package com.voidphantoms.ping.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.voidphantoms.ping.data.PingBackend
import com.voidphantoms.ping.data.PingConversation
import com.voidphantoms.ping.data.PingMessage
import com.voidphantoms.ping.data.PingProfile
import com.voidphantoms.ping.data.PingSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var messages by remember(conversation.conversationId) {
        mutableStateOf<List<PingMessage>>(emptyList())
    }
    var draft by remember { mutableStateOf("") }
    var typingName by remember { mutableStateOf<String?>(null) }
    var connected by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var selectedForDelete by remember { mutableStateOf<PingMessage?>(null) }
    var realtime by remember {
        mutableStateOf<com.voidphantoms.ping.data.PingRealtime?>(null)
    }
    var sendPulse by remember { mutableStateOf(false) }

    val sendScale by animateFloatAsState(
        targetValue = if (sendPulse) 1.12f else 1f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        finishedListener = {
            if (sendPulse) sendPulse = false
        },
        label = "sendPulse"
    )

    fun sendTextNow(value: String) {
        val clean = value.trim()
        if (clean.isEmpty() || sending) return

        val submittedDraft = value

        scope.launch {
            sending = true

            try {
                val saved = withContext(Dispatchers.IO) {
                    backend.sendText(conversation.conversationId, clean)
                }

                messages = mergeMessages(messages, saved)

                if (draft == submittedDraft) {
                    draft = ""
                }

                sendPulse = true

                withContext(Dispatchers.IO) {
                    backend.markRead(conversation.conversationId)
                }
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    e.message ?: "Message could not be sent. Try again.",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                sending = false
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->

        if (uri != null) {
            scope.launch {
                sending = true

                try {
                    val (bytes, mime) = withContext(Dispatchers.IO) {
                        compressSelectedImage(context, uri)
                    }

                    val saved = withContext(Dispatchers.IO) {
                        backend.uploadImageAndSend(
                            conversation.conversationId,
                            bytes,
                            mime
                        )
                    }

                    messages = mergeMessages(messages, saved)

                    withContext(Dispatchers.IO) {
                        backend.markRead(conversation.conversationId)
                    }

                    sendPulse = true
                } catch (e: Exception) {
                    Toast.makeText(
                        context,
                        e.message ?: "Could not send image",
                        Toast.LENGTH_LONG
                    ).show()
                } finally {
                    sending = false
                }
            }
        }
    }

    BackHandler(onBack = onBack)

    LaunchedEffect(conversation.conversationId) {
        loading = true

        try {
            val first = withContext(Dispatchers.IO) {
                backend.markRead(conversation.conversationId)
                backend.loadMessages(conversation.conversationId)
            }

            messages = first

            realtime = withContext(Dispatchers.IO) {
                backend.newRealtime(
                    conversationId = conversation.conversationId,

                    onMessage = {
                        scope.launch {
                            val incoming = runCatching {
                                withContext(Dispatchers.IO) {
                                    backend.loadMessages(conversation.conversationId)
                                }
                            }.getOrNull()

                            if (incoming != null) {
                                messages = mergeMessages(
                                    messages,
                                    *incoming.toTypedArray()
                                )

                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        backend.markRead(conversation.conversationId)
                                    }
                                }
                            }
                        }
                    },

                    onTyping = { name, isTyping ->
                        scope.launch {
                            typingName = if (isTyping) name else null
                        }
                    },

                    onConnection = { state ->
                        scope.launch {
                            connected = state
                        }
                    }
                )
            }
        } catch (e: Exception) {
            connected = false

            Toast.makeText(
                context,
                e.message ?: "Live updates are unavailable. Retrying…",
                Toast.LENGTH_LONG
            ).show()
        } finally {
            loading = false
        }

        var iteration = 0

        while (isActive) {
            delay(1800)
            iteration++

            try {
                if (!connected || iteration % 3 == 0) {
                    val incoming = withContext(Dispatchers.IO) {
                        backend.loadMessages(conversation.conversationId).also {
                            backend.markRead(conversation.conversationId)
                        }
                    }

                    messages = mergeMessages(
                        messages,
                        *incoming.toTypedArray()
                    )
                }

                val remoteTyping = withContext(Dispatchers.IO) {
                    backend.otherTyping(conversation.conversationId)
                }

                realtime?.refreshAccessToken()

                if (remoteTyping != null) {
                    typingName = remoteTyping
                } else if (typingName != null) {
                    typingName = null
                }
            } catch (_: Exception) {
                // Temporary network errors are retried on the next cycle.
            }
        }
    }

    LaunchedEffect(draft, realtime) {
        if (draft.isBlank()) {
            runCatching {
                withContext(Dispatchers.IO) {
                    backend.setTyping(conversation.conversationId, false)
                }
            }

            realtime?.sendTyping(profile.displayName, false)
        } else {
            delay(260)

            runCatching {
                withContext(Dispatchers.IO) {
                    backend.setTyping(conversation.conversationId, true)
                }
            }

            realtime?.sendTyping(profile.displayName, true)

            delay(4200)

            runCatching {
                withContext(Dispatchers.IO) {
                    backend.setTyping(conversation.conversationId, false)
                }
            }

            realtime?.sendTyping(profile.displayName, false)
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    DisposableEffect(conversation.conversationId) {
        onDispose {
            realtime?.sendTyping(profile.displayName, false)
            realtime?.close()
            realtime = null

            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        backend.setTyping(conversation.conversationId, false)
                    }
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(PingThemeColors.Background)
    ) {

        Row(
            Modifier
                .fillMaxWidth()
                .background(PingThemeColors.Surface)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {

            IconButton(onClick = onBack) {
                Icon(
                    Icons.Default.ArrowBack,
                    "Back",
                    tint = PingThemeColors.Text
                )
            }

            AvatarBadge(conversation.name, conversation.isGroup, size = 42)

            Spacer(Modifier.width(10.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    conversation.name,
                    color = PingThemeColors.Text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1
                )

                Text(
                    when {
                        typingName != null -> "$typingName is typing…"
                        connected -> if (conversation.isGroup) {
                            "${conversation.memberCount} members · live"
                        } else {
                            "Connected · live updates"
                        }
                        else -> "Reconnecting…"
                    },
                    color = if (typingName != null) {
                        PingThemeColors.Mint
                    } else {
                        PingThemeColors.Muted
                    },
                    fontSize = 10.sp
                )
            }

            if (!conversation.isGroup && conversation.otherUserId != null) {
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            Icons.Default.MoreVert,
                            "More options",
                            tint = PingThemeColors.Muted
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        modifier = Modifier.background(PingThemeColors.Surface2)
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Block account",
                                    color = PingThemeColors.Coral
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onBlock(conversation.otherUserId)
                            }
                        )
                    }
                }
            }
        }

        if (loading) {
            Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = PingThemeColors.Purple)
            }
        } else if (messages.isEmpty()) {
            Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(PingThemeColors.Surface2),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Send,
                            null,
                            tint = PingThemeColors.Purple,
                            modifier = Modifier.size(27.dp)
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Text(
                        "Make the first move",
                        color = PingThemeColors.Text,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        "Your messages will appear here.",
                        color = PingThemeColors.Muted,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(
                    horizontal = 14.dp,
                    vertical = 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(messages, key = { it.id }) { message ->
                    val incoming = message.senderId != session.userId

                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn(tween(180)) +
                            slideInVertically(
                                initialOffsetY = { it / 5 },
                                animationSpec = tween(240)
                            ) +
                            scaleIn(initialScale = .96f)
                    ) {
                        MessageBubble(
                            backend = backend,
                            message = message,
                            mine = !incoming,
                            onLongPress = {
                                if (!incoming && message.deletedAt == null) {
                                    selectedForDelete = message
                                }
                            }
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = typingName != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            TypingPill(typingName ?: "Someone")
        }

        Row(
            Modifier
                .fillMaxWidth()
                .background(PingThemeColors.Surface)
                .padding(
                    start = 9.dp,
                    end = 10.dp,
                    top = 10.dp,
                    bottom = 10.dp
                ),
            verticalAlignment = Alignment.Bottom
        ) {

            IconButton(
                onClick = { imagePicker.launch("image/*") },
                enabled = !sending
            ) {
                Icon(
                    Icons.Default.AttachFile,
                    "Attach an image",
                    tint = PingThemeColors.Muted
                )
            }

            BasicTextField(
                value = draft,
                onValueChange = { draft = it.take(4000) },
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(23.dp))
                    .background(PingThemeColors.Surface2)
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = PingThemeColors.Text,
                    fontSize = 14.sp
                ),
                cursorBrush = Brush.linearGradient(
                    listOf(PingThemeColors.Purple, PingThemeColors.Blue)
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = { sendTextNow(draft) }
                ),
                decorationBox = { inner ->
                    Box {
                        if (draft.isEmpty()) {
                            Text(
                                "Message…",
                                color = PingThemeColors.Muted,
                                fontSize = 14.sp
                            )
                        }
                        inner()
                    }
                }
            )

            Spacer(Modifier.width(8.dp))

            Box(
                Modifier
                    .size(46.dp)
                    .scale(sendScale)
                    .clip(CircleShape)
                    .background(PingThemeColors.Purple)
                    .combinedClickable(
                        enabled = !sending && draft.isNotBlank(),
                        onClick = { sendTextNow(draft) },
                        onLongClick = {}
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (sending) {
                    CircularProgressIndicator(
                        Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = PingThemeColors.OnAccent
                    )
                } else {
                    Icon(
                        Icons.Default.Send,
                        "Send message",
                        tint = PingThemeColors.OnAccent,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
        }
    }

    if (selectedForDelete != null) {
        AlertDialog(
            onDismissRequest = { selectedForDelete = null },
            title = { Text("Delete this message?") },
            text = {
                Text(
                    "The message will be replaced with a deleted-message marker for everyone in this chat."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = selectedForDelete!!
                        selectedForDelete = null

                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    backend.deleteOwnMessage(target.id)
                                }

                                messages = messages.map {
                                    if (it.id == target.id) {
                                        it.copy(
                                            body = "Message deleted",
                                            deletedAt = Instant.now().toString()
                                        )
                                    } else {
                                        it
                                    }
                                }
                            } catch (e: Exception) {
                                Toast.makeText(
                                    context,
                                    e.message ?: "Could not delete message",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                ) {
                    Text("Delete", color = PingThemeColors.Coral)
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedForDelete = null }) {
                    Text("Cancel")
                }
            },
            containerColor = PingThemeColors.Surface2
        )
    }
}

@Composable
private fun TypingPill(name: String) {
    val transition = rememberInfiniteTransition(label = "typingDots")

    val a by transition.animateFloat(
        initialValue = .25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(520),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "dotA"
    )

    val b by transition.animateFloat(
        initialValue = 1f,
        targetValue = .25f,
        animationSpec = infiniteRepeatable(
            tween(520, delayMillis = 180),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "dotB"
    )

    Row(
        Modifier
            .padding(start = 18.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(PingThemeColors.Surface2)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "$name is typing",
            color = PingThemeColors.Muted,
            fontSize = 11.sp
        )

        Spacer(Modifier.width(6.dp))

        listOf(a, b, a).forEach { alpha ->
            Box(
                Modifier
                    .padding(end = 3.dp)
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(PingThemeColors.Purple.copy(alpha = alpha))
            )
        }
    }
}

@Composable
private fun MessageBubble(
    backend: PingBackend,
    message: PingMessage,
    mine: Boolean,
    onLongPress: () -> Unit
) {
    val signedImage = produceState<String?>(
        initialValue = null,
        key1 = message.attachmentPath
    ) {
        if (message.attachmentPath != null) {
            value = runCatching {
                withContext(Dispatchers.IO) {
                    backend.signedImageUrl(message.attachmentPath)
                }
            }.getOrNull()
        }
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
    ) {
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 18.dp,
                        topEnd = 18.dp,
                        bottomStart = if (mine) 18.dp else 5.dp,
                        bottomEnd = if (mine) 5.dp else 18.dp
                    )
                )
                .background(
                    if (mine) PingThemeColors.Outgoing
                    else PingThemeColors.Surface
                )
                .combinedClickable(
                    onClick = {},
                    onLongClick = onLongPress
                )
                .padding(horizontal = 13.dp, vertical = 9.dp)
        ) {
            if (message.deletedAt != null) {
                Text(
                    "Message deleted",
                    color = PingThemeColors.Muted,
                    fontSize = 12.sp,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                )
            } else if (message.type == "image") {
                if (signedImage.value != null) {
                    AsyncImage(
                        model = signedImage.value,
                        contentDescription = "Shared image",
                        modifier = Modifier
                            .widthIn(max = 260.dp)
                            .heightIn(max = 250.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                } else {
                    Box(
                        Modifier
                            .width(190.dp)
                            .height(130.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(PingThemeColors.Surface2),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            Modifier.size(20.dp),
                            color = PingThemeColors.Purple,
                            strokeWidth = 2.dp
                        )
                    }
                }
            } else {
                Text(
                    message.body,
                    color = PingThemeColors.Text,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(
                    formatMessageTime(message.createdAt),
                    color = PingThemeColors.Muted,
                    fontSize = 9.sp
                )

                if (mine) {
                    Spacer(Modifier.width(5.dp))

                    Text(
                        "✓",
                        color = PingThemeColors.Muted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private fun mergeMessages(
    current: List<PingMessage>,
    vararg incoming: PingMessage
): List<PingMessage> {
    if (incoming.isEmpty()) return current

    val byId = LinkedHashMap<String, PingMessage>()

    current.forEach {
        byId[it.id] = it
    }

    incoming.forEach {
        byId[it.id] = it
    }

    return byId.values.sortedBy { it.createdAt }
}

private fun formatMessageTime(value: String): String = runCatching {
    Instant.parse(value)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("h:mm a"))
}.getOrDefault("")

private fun compressSelectedImage(
    context: android.content.Context,
    uri: Uri
): Pair<ByteArray, String> {

    val maxDimension = 1900

    val bounds = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
    }

    context.contentResolver.openInputStream(uri).use { input ->
        if (input == null) {
            throw IllegalArgumentException(
                "The selected image could not be opened."
            )
        }

        BitmapFactory.decodeStream(input, null, bounds)
    }

    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        throw IllegalArgumentException(
            "The selected file is not a supported image."
        )
    }

    var sample = 1

    while (
        maxOf(
            bounds.outWidth / sample,
            bounds.outHeight / sample
        ) > maxDimension * 2
    ) {
        sample *= 2
    }

    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
    }

    val bitmap = context.contentResolver.openInputStream(uri).use { input ->
        if (input == null) {
            throw IllegalArgumentException(
                "The selected image could not be opened."
            )
        }

        BitmapFactory.decodeStream(input, null, options)
    } ?: throw IllegalArgumentException(
        "The selected image could not be decoded."
    )

    val ratio = minOf(
        1f,
        maxDimension.toFloat() / maxOf(bitmap.width, bitmap.height)
    )

    val resized = if (ratio < 1f) {
        Bitmap.createScaledBitmap(
            bitmap,
            maxOf(1, (bitmap.width * ratio).toInt()),
            maxOf(1, (bitmap.height * ratio).toInt()),
            true
        )
    } else {
        bitmap
    }

    val output = ByteArrayOutputStream()

    resized.compress(
        Bitmap.CompressFormat.JPEG,
        84,
        output
    )

    if (resized !== bitmap) {
        resized.recycle()
    }

    bitmap.recycle()

    return output.toByteArray() to "image/jpeg"
}
