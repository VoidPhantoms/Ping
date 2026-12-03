package com.voidphantoms.ping.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PeopleAlt
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.voidphantoms.ping.R
import com.voidphantoms.ping.data.InputRules
import com.voidphantoms.ping.data.PingBackend
import com.voidphantoms.ping.data.PingConversation
import com.voidphantoms.ping.data.PingProfile
import com.voidphantoms.ping.data.PingSession
import com.voidphantoms.ping.data.PingSearchResult
import com.voidphantoms.ping.data.PingStatus
import com.voidphantoms.ping.data.PingSavedMessage
import com.voidphantoms.ping.data.PingPushRegistration
import com.voidphantoms.ping.data.PingMessageSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

@Composable
fun AuthScreen(backend: PingBackend, onSignedIn: () -> Unit, authCallbackError: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var createAccount by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    PingAmbientBackdrop(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 26.dp).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            androidx.compose.foundation.Image(
                painter = painterResource(R.drawable.ping_logo),
                contentDescription = "Ping — messaging",
                modifier = Modifier.size(172.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text("Ping", fontSize = 38.sp, fontWeight = FontWeight.ExtraBold, color = PingThemeColors.Text)
            Text("Conversations, in motion.", color = PingThemeColors.Muted, fontSize = 14.sp)
            Spacer(Modifier.height(28.dp))

            Row(Modifier.fillMaxWidth().pingGlass(CircleShape, elevated = false).padding(4.dp)) {
                AuthModeButton("Sign in", !createAccount, Modifier.weight(1f)) { createAccount = false; message = null; error = null }
                AuthModeButton("Create account", createAccount, Modifier.weight(1f)) { createAccount = true; message = null; error = null }
            }
            Spacer(Modifier.height(18.dp))

            if (createAccount) {
                PingInput(value = displayName, onValueChange = { displayName = it }, label = "Display name")
                Spacer(Modifier.height(10.dp))
                PingInput(value = username, onValueChange = { username = InputRules.normaliseUsername(it) }, label = "Username (3–24 characters)", leading = "@")
                Spacer(Modifier.height(10.dp))
            }
            PingInput(value = email, onValueChange = { email = it }, label = "Email address", keyboardType = KeyboardType.Email)
            Spacer(Modifier.height(10.dp))
            PingInput(value = password, onValueChange = { password = it }, label = "Password", password = true)

            val visibleError = authCallbackError ?: error
            if (visibleError != null) {
                Spacer(Modifier.height(10.dp))
                Text(visibleError, color = PingThemeColors.Coral, fontSize = 13.sp)
            }
            if (message != null) {
                Spacer(Modifier.height(10.dp))
                Text(message!!, color = PingThemeColors.Mint, fontSize = 13.sp)
            }
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = {
                    error = null; message = null
                    if (!InputRules.isValidEmail(email)) { error = "Enter a valid email address."; return@Button }
                    if (!InputRules.isValidPassword(password)) { error = "Use a password with at least 8 characters."; return@Button }
                    if (createAccount && (!InputRules.isValidUsername(username) || displayName.isBlank())) { error = "Add a display name and a 3–24 character username."; return@Button }
                    scope.launch {
                        busy = true
                        try {
                            val result = withContext(Dispatchers.IO) {
                                if (createAccount) backend.signUp(email, password, username, displayName)
                                else backend.signIn(email, password)
                            }
                            if (backend.currentSession() != null) onSignedIn()
                            else message = "Account created. Check your email and open the confirmation link on this device to return to Ping."
                        } catch (e: Exception) {
                            error = e.message ?: "Could not complete the request."
                        } finally { busy = false }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = PingThemeColors.Purple)
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = PingThemeColors.OnAccent)
                else Text(if (createAccount) "Create your Ping account" else "Continue to Ping", color = PingThemeColors.OnAccent, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(16.dp))
            Text("Your account is yours. Never share your password or verification codes.", color = PingThemeColors.Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun AuthModeButton(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.clip(CircleShape)
        .background(if (selected) PingThemeColors.Purple else Color.Transparent)
        .clickable(onClick = onClick).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 13.sp, color = if (selected) PingThemeColors.OnAccent else PingThemeColors.Muted,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
fun PingInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    leading: String? = null,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        leadingIcon = if (leading != null) ({ Text(leading, color = PingThemeColors.Purple) }) else null,
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(22.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = PingThemeColors.Purple,
            unfocusedBorderColor = PingThemeColors.Border,
            focusedLabelColor = PingThemeColors.PurpleBright,
            unfocusedLabelColor = PingThemeColors.Muted,
            cursorColor = PingThemeColors.Purple,
            focusedTextColor = PingThemeColors.Text,
            unfocusedTextColor = PingThemeColors.Text,
            focusedContainerColor = PingThemeColors.Surface,
            unfocusedContainerColor = PingThemeColors.Surface
        )
    )
}

private enum class PingTab(val label: String) { Chats("Chats"), People("People"), Updates("Updates"), You("You") }

@Composable
fun PingShell(
    backend: PingBackend,
    session: PingSession,
    initialProfile: PingProfile,
    onSignedOut: () -> Unit,
    onProfileChanged: (PingProfile) -> Unit,
    notificationConversationId: String? = null,
    onNotificationHandled: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var profile by remember(initialProfile.id) { mutableStateOf(initialProfile) }
    var tab by remember { mutableStateOf(PingTab.Chats) }
    var activeConversation by remember { mutableStateOf<PingConversation?>(null) }
    var conversations by remember { mutableStateOf<List<PingConversation>>(emptyList()) }
    var refreshing by remember { mutableStateOf(false) }
    var inboxError by remember { mutableStateOf<String?>(null) }

    suspend fun refreshInbox() {
        refreshing = true
        try {
            conversations = withContext(Dispatchers.IO) { backend.listConversations() }
            inboxError = null
        } catch (e: Exception) {
            inboxError = e.message ?: "Could not load chats."
        } finally { refreshing = false }
    }

    LaunchedEffect(notificationConversationId, conversations) {
        val requestedId = notificationConversationId ?: return@LaunchedEffect
        val target = conversations.firstOrNull { it.conversationId == requestedId }
        if (target != null) {
            activeConversation = target
            onNotificationHandled()
        }
    }

    LaunchedEffect(session.userId, lifecycleOwner) {
        PingPushRegistration.ensureNotificationChannel(context)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        PingPushRegistration.registerIfConfigured(context, backend)
        PingMessageSyncWorker.enqueue(context)
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            refreshInbox()
            while (isActive) {
                delay(12_000)
                runCatching { refreshInbox() }
            }
        }
    }

    suspend fun openPerson(person: PingProfile) {
        try {
            val id = withContext(Dispatchers.IO) { backend.createDirectConversation(person.id) }
            refreshInbox()
            activeConversation = conversations.firstOrNull { it.conversationId == id }
                ?: PingConversation(id, person.displayName, false, "", "", "", 2, person.id, person.username)
        } catch (e: Exception) {
            Toast.makeText(context, e.message ?: "Could not open chat", Toast.LENGTH_LONG).show()
        }
    }

    suspend fun createGroup(name: String, ids: List<String>) {
        try {
            val id = withContext(Dispatchers.IO) { backend.createGroupConversation(name, ids) }
            refreshInbox()
            activeConversation = conversations.firstOrNull { it.conversationId == id }
                ?: PingConversation(id, name, true, "", "", "", ids.size + 1)
        } catch (e: Exception) {
            Toast.makeText(context, e.message ?: "Could not create group", Toast.LENGTH_LONG).show()
        }
    }

    if (activeConversation != null) {
        ChatScreen(
            backend = backend,
            session = session,
            profile = profile,
            conversation = activeConversation!!,
            onBack = { activeConversation = null; scope.launch { refreshInbox() } },
            onBlock = { userId ->
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { backend.blockUser(userId) } }
                        .onSuccess {
                            Toast.makeText(context, "Account blocked", Toast.LENGTH_SHORT).show()
                            activeConversation = null
                            refreshInbox()
                        }
                        .onFailure { Toast.makeText(context, it.message ?: "Could not block account", Toast.LENGTH_LONG).show() }
                }
            }
        )
    } else {
        PingAmbientBackdrop(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        PingTab.Chats -> InboxScreen(
                            backend = backend,
                            conversations = conversations,
                            refreshing = refreshing,
                            error = inboxError,
                            onRefresh = { scope.launch { refreshInbox() } },
                            onNewChat = { tab = PingTab.People },
                            onOpenChat = { activeConversation = it },
                            onOpenSearchResult = { result ->
                                scope.launch {
                                    val target = conversations.firstOrNull { it.conversationId == result.conversationId }
                                        ?: withContext(Dispatchers.IO) { backend.listConversations().firstOrNull { it.conversationId == result.conversationId } }
                                    if (target != null) activeConversation = target
                                }
                            }
                        )
                        PingTab.People -> PeopleScreen(
                            backend = backend,
                            onOpenPerson = { person -> scope.launch { openPerson(person) } },
                            onCreateGroup = { name, ids -> scope.launch { createGroup(name, ids) } }
                        )
                        PingTab.Updates -> UpdatesScreen(backend = backend, currentUserId = session.userId)
                        PingTab.You -> ProfileScreen(
                            backend = backend,
                            profile = profile,
                            email = session.email,
                            onSaved = { updated ->
                                profile = updated
                                onProfileChanged(updated)
                                Toast.makeText(context, "Profile updated", Toast.LENGTH_SHORT).show()
                            },
                            onSignOut = onSignedOut,
                            onOpenConversation = { conversationId ->
                                scope.launch {
                                    val target = conversations.firstOrNull { it.conversationId == conversationId }
                                        ?: withContext(Dispatchers.IO) { backend.listConversations().firstOrNull { it.conversationId == conversationId } }
                                    if (target != null) activeConversation = target
                                }
                            }
                        )
                    }
                }
                PingBottomBar(tab = tab, onSelect = { tab = it })
            }
        }
    }

}

@Composable
private fun InboxScreen(
    backend: PingBackend,
    conversations: List<PingConversation>,
    refreshing: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onNewChat: () -> Unit,
    onOpenChat: (PingConversation) -> Unit,
    onOpenSearchResult: (PingSearchResult) -> Unit
) {
    var filter by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<PingSearchResult>>(emptyList()) }
    var searchingMessages by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(filter) {
        if (filter.trim().length < 2) {
            searchResults = emptyList(); searchError = null; searchingMessages = false
        } else {
            delay(350)
            searchingMessages = true; searchError = null
            try { searchResults = withContext(Dispatchers.IO) { backend.searchMessages(filter) } }
            catch (e: Exception) { searchError = e.message ?: "Message search is unavailable." }
            finally { searchingMessages = false }
        }
    }
    val visible = conversations.filter {
        it.name.contains(filter, true) || it.lastMessage.contains(filter, true)
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
                .pingGlass(RoundedCornerShape(28.dp)).padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.foundation.Image(painterResource(R.drawable.ping_logo), "Ping logo", Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Ping", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = PingThemeColors.Text)
                Text("Your conversations, connected", fontSize = 11.sp, color = PingThemeColors.Muted)
            }
            IconButton(onClick = onRefresh) { if (refreshing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = PingThemeColors.Purple) else Icon(Icons.Default.Tune, "Refresh", tint = PingThemeColors.Muted) }
            IconButton(onClick = onNewChat, modifier = Modifier.size(46.dp).shadow(12.dp, CircleShape).background(PingThemeColors.Purple, CircleShape)) {
                Icon(Icons.Default.Add, "New conversation", tint = PingThemeColors.OnAccent)
            }
        }
        OutlinedTextField(
            value = filter, onValueChange = { filter = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            placeholder = { Text("Search messages or chats", color = PingThemeColors.Muted) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = PingThemeColors.Muted) },
            singleLine = true, shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = PingThemeColors.Purple,
                unfocusedBorderColor = PingThemeColors.Border,
                cursorColor = PingThemeColors.Purple,
                focusedTextColor = PingThemeColors.Text,
                unfocusedTextColor = PingThemeColors.Text,
                focusedContainerColor = PingThemeColors.Surface,
                unfocusedContainerColor = PingThemeColors.Surface
            )
        )
        if (filter.trim().length >= 2) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("MESSAGE RESULTS", color = PingThemeColors.Muted, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.4.sp)
                Spacer(Modifier.weight(1f))
                if (searchingMessages) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = PingThemeColors.Purple)
            }
            if (searchError != null) Text(searchError!!, Modifier.padding(horizontal = 22.dp), color = PingThemeColors.Coral, fontSize = 11.sp)
            LazyColumn(Modifier.heightIn(max = 240.dp), contentPadding = PaddingValues(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(searchResults, key = { it.messageId }) { result ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(PingThemeColors.Surface2)
                        .clickable { onOpenSearchResult(result) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(result.conversationName, color = PingThemeColors.PurpleBright, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            Text(result.body, color = PingThemeColors.Text, fontSize = 12.sp, maxLines = 2)
                            Text("${result.senderName} · ${timeLabel(result.createdAt)}", color = PingThemeColors.Muted, fontSize = 10.sp)
                        }
                    }
                }
            }
            if (searchResults.isEmpty() && !searchingMessages && searchError == null) {
                Text("No matching messages", Modifier.padding(horizontal = 22.dp), color = PingThemeColors.Muted, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("MESSAGES", color = PingThemeColors.Muted, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.8.sp)
            Spacer(Modifier.weight(1f))
            Text("${conversations.size} chats", color = PingThemeColors.Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(8.dp))
        if (error != null) {
            Text(error, Modifier.padding(22.dp), color = PingThemeColors.Coral, fontSize = 13.sp)
        }
        if (visible.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(28.dp)) {
                    Box(Modifier.size(78.dp).clip(CircleShape).background(PingThemeColors.Surface2), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.ChatBubbleOutline, null, tint = PingThemeColors.Purple, modifier = Modifier.size(34.dp))
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(if (filter.isBlank()) "Your next conversation starts here" else "No matching chats", color = PingThemeColors.Text, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(if (filter.isBlank()) "Find someone by their Ping username and say hello." else "Try a different name or message.", color = PingThemeColors.Muted, fontSize = 13.sp)
                    if (filter.isBlank()) {
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = onNewChat, colors = ButtonDefaults.buttonColors(containerColor = PingThemeColors.Purple)) {
                            Text("Find people", color = PingThemeColors.OnAccent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(visible, key = { it.conversationId }) { conversation ->
                    ConversationRow(conversation, onClick = { onOpenChat(conversation) })
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(conversation: PingConversation, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
            .pingGlass(RoundedCornerShape(22.dp), elevated = false)
            .clickable(onClick = onClick).padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarBadge(conversation.name, isGroup = conversation.isGroup)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(conversation.name, color = PingThemeColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(conversation.lastMessage.ifBlank { "Start a conversation" }, color = PingThemeColors.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(timeLabel(conversation.lastMessageAt), color = PingThemeColors.Muted, fontSize = 10.sp)
            if (conversation.unreadCountForUi() > 0) {
                Spacer(Modifier.height(7.dp))
                Box(Modifier.defaultMinSize(minWidth = 20.dp, minHeight = 20.dp).clip(CircleShape).background(PingThemeColors.Purple).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                    Text(conversation.unreadCountForUi().toString(), color = PingThemeColors.OnAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// The current backend view returns unread_count; this extension keeps the screen model compact.
private fun PingConversation.unreadCountForUi(): Int = unreadCount

@Composable
fun AvatarBadge(name: String, isGroup: Boolean = false, size: Int = 52) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Brush.linearGradient(listOf(PingThemeColors.Purple.copy(alpha = .78f), PingThemeColors.Blue.copy(alpha = .42f), Color(0xFF17121F)))), contentAlignment = Alignment.Center) {
        if (isGroup) Icon(Icons.Default.Groups, null, tint = PingThemeColors.PurpleBright, modifier = Modifier.size((size * .48f).dp))
        else Text(name.trim().firstOrNull()?.uppercase() ?: "P", color = PingThemeColors.Text, fontSize = (size * .36f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PeopleScreen(
    backend: PingBackend,
    onOpenPerson: (PingProfile) -> Unit,
    onCreateGroup: (String, List<String>) -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<PingProfile>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var groupMode by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>() }

    LaunchedEffect(query, groupMode) {
        if (query.trim().length < 3) { results = emptyList(); error = null; return@LaunchedEffect }
        delay(350)
        searching = true
        try { results = withContext(Dispatchers.IO) { backend.searchPeople(query) }; error = null }
        catch (e: Exception) { error = e.message ?: "Search failed" }
        finally { searching = false }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Find people", color = PingThemeColors.Text, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
                Text("Search by Ping username", color = PingThemeColors.Muted, fontSize = 12.sp)
            }
            TextButton(onClick = { groupMode = !groupMode; selected.clear() }) {
                Icon(Icons.Default.Groups, null, tint = PingThemeColors.Purple)
                Spacer(Modifier.width(5.dp))
                Text(if (groupMode) "Direct chat" else "New group", color = PingThemeColors.PurpleBright)
            }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            placeholder = { Text("Enter a username", color = PingThemeColors.Muted) },
            leadingIcon = { Text("@", color = PingThemeColors.Purple, fontWeight = FontWeight.Bold) },
            singleLine = true, shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = PingThemeColors.Purple, unfocusedBorderColor = PingThemeColors.Border,
                cursorColor = PingThemeColors.Purple, focusedTextColor = PingThemeColors.Text, unfocusedTextColor = PingThemeColors.Text,
                focusedContainerColor = PingThemeColors.Surface, unfocusedContainerColor = PingThemeColors.Surface)
        )
        if (groupMode) {
            Spacer(Modifier.height(10.dp))
            PingInput(groupName, { groupName = it.take(60) }, "Group name", modifier = Modifier.padding(horizontal = 20.dp))
            Text("Select at least one person", color = PingThemeColors.Muted, fontSize = 11.sp, modifier = Modifier.padding(start = 22.dp, top = 7.dp))
        }
        if (searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = PingThemeColors.Purple, trackColor = PingThemeColors.Surface)
        if (error != null) Text(error!!, Modifier.padding(20.dp), color = PingThemeColors.Coral, fontSize = 12.sp)
        if (query.length < 3) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.PeopleAlt, null, tint = PingThemeColors.Purple, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Find your people on Ping", color = PingThemeColors.Text, fontWeight = FontWeight.Bold)
                    Text("Enter an exact Ping username (at least 3 characters).", color = PingThemeColors.Muted, fontSize = 12.sp)
                }
            }
        } else if (results.isEmpty() && !searching && error == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No Ping account found for @$query", color = PingThemeColors.Muted)
            }
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 10.dp)) {
                items(results, key = { it.id }) { person ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                            .pingGlass(RoundedCornerShape(22.dp), elevated = false)
                            .clickable(enabled = !groupMode) { onOpenPerson(person) }.padding(horizontal = 13.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AvatarBadge(person.displayName)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(person.displayName, color = PingThemeColors.Text, fontWeight = FontWeight.SemiBold)
                            Text("@${person.username}", color = PingThemeColors.Muted, fontSize = 12.sp)
                        }
                        if (groupMode) {
                            Checkbox(checked = person.id in selected, onCheckedChange = { checked ->
                                if (checked) selected.add(person.id) else selected.remove(person.id)
                            }, colors = CheckboxDefaults.colors(checkedColor = PingThemeColors.Purple))
                        } else Text("Message", color = PingThemeColors.PurpleBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        if (groupMode) {
            Button(
                onClick = { if (groupName.isNotBlank() && selected.isNotEmpty()) onCreateGroup(groupName, selected.toList()) },
                enabled = groupName.isNotBlank() && selected.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(18.dp).height(52.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = PingThemeColors.Purple)
            ) { Text("Create group (${selected.size})", color = PingThemeColors.OnAccent, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun UpdatesScreen(backend: PingBackend, currentUserId: String) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var statuses by remember { mutableStateOf<List<PingStatus>>(emptyList()) }
    var statusText by remember { mutableStateOf("") }
    var selectedImage by remember { mutableStateOf<Pair<ByteArray, String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val statusImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            runCatching { prepareStatusImage(context, uri) }
                .onSuccess { selectedImage = it }
                .onFailure { Toast.makeText(context, it.message ?: "Could not read image", Toast.LENGTH_LONG).show() }
        }
    }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        try { statuses = withContext(Dispatchers.IO) { backend.listStatuses() }; error = null }
        catch (e: Exception) { error = e.message ?: "Could not load updates." }
    }
    LaunchedEffect(currentUserId) { refresh() }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp)) {
        Text("Updates", color = PingThemeColors.Text, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold)
        Text("Short-lived status updates disappear after 24 hours.", color = PingThemeColors.Muted, fontSize = 12.sp)
        Spacer(Modifier.height(16.dp))
        Column(Modifier.fillMaxWidth().pingGlass(RoundedCornerShape(24.dp)).padding(14.dp)) {
            OutlinedTextField(
                value = statusText, onValueChange = { statusText = it.take(500) },
                modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4,
                placeholder = { Text("Share a quick update…", color = PingThemeColors.Muted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = PingThemeColors.Purple, unfocusedBorderColor = PingThemeColors.Border,
                    focusedTextColor = PingThemeColors.Text, unfocusedTextColor = PingThemeColors.Text,
                    focusedContainerColor = PingThemeColors.Surface, unfocusedContainerColor = PingThemeColors.Surface
                )
            )
            Spacer(Modifier.height(8.dp))
            if (selectedImage != null) {
                Text("Photo attached · ready to share", color = PingThemeColors.Mint, fontSize = 11.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { statusImagePicker.launch("image/*") }, enabled = !busy) { Text(if (selectedImage == null) "Add photo" else "Change photo", color = PingThemeColors.PurpleBright) }
                if (selectedImage != null) TextButton(onClick = { selectedImage = null }) { Text("Remove", color = PingThemeColors.Coral) }
                Button(onClick = {
                    scope.launch {
                        busy = true
                        try {
                            withContext(Dispatchers.IO) {
                                val image = selectedImage
                                if (image != null) backend.uploadStatusImageAndPublish(image.first, image.second, "status.jpg", statusText)
                                else backend.publishStatus(statusText)
                            }
                            statusText = ""; selectedImage = null; refresh()
                        }
                        catch (e: Exception) { Toast.makeText(context, e.message ?: "Could not publish update", Toast.LENGTH_LONG).show() }
                        finally { busy = false }
                    }
                }, enabled = !busy && (statusText.isNotBlank() || selectedImage != null), shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = PingThemeColors.Purple)) {
                    if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = PingThemeColors.OnAccent, strokeWidth = 2.dp)
                    else Icon(Icons.Default.Send, null, tint = PingThemeColors.OnAccent)
                    Spacer(Modifier.width(7.dp)); Text("Post update", color = PingThemeColors.OnAccent)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("RECENT UPDATES", color = PingThemeColors.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(8.dp))
        if (error != null) Text(error!!, color = PingThemeColors.Coral, fontSize = 12.sp)
        if (statuses.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("No updates yet. Share the first one.", color = PingThemeColors.Muted, fontSize = 13.sp)
            }
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
                items(statuses, key = { it.id }) { status ->
                    Column(Modifier.fillMaxWidth().pingGlass(RoundedCornerShape(20.dp), elevated = false).padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AvatarBadge(status.displayName, size = 34)
                            Spacer(Modifier.width(9.dp))
                            Column(Modifier.weight(1f)) {
                                Text(status.displayName, color = PingThemeColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text("@${status.username} · ${timeLabel(status.createdAt)}", color = PingThemeColors.Muted, fontSize = 10.sp)
                            }
                            if (status.userId == currentUserId) {
                                TextButton(onClick = {
                                    scope.launch {
                                        try { withContext(Dispatchers.IO) { backend.deleteStatus(status.id) }; refresh() }
                                        catch (e: Exception) { Toast.makeText(context, e.message ?: "Could not delete update", Toast.LENGTH_LONG).show() }
                                    }
                                }) { Text("Delete", color = PingThemeColors.Coral, fontSize = 11.sp) }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (status.mediaPath != null) {
                            val imageUrl by produceState<String?>(initialValue = null, key1 = status.mediaPath) {
                                value = runCatching { withContext(Dispatchers.IO) { backend.signedAttachmentUrl(status.mediaPath) } }.getOrNull()
                            }
                            if (imageUrl != null) AsyncImage(model = imageUrl, contentDescription = "Status image",
                                modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(RoundedCornerShape(14.dp)))
                        }
                        if (status.body.isNotBlank()) Text(status.body, color = PingThemeColors.Text, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileScreen(
    backend: PingBackend,
    profile: PingProfile,
    email: String,
    onSaved: (PingProfile) -> Unit,
    onSignOut: () -> Unit,
    onOpenConversation: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var exportJson by remember { mutableStateOf<String?>(null) }
    var dataBusy by remember { mutableStateOf(false) }
    var dataMessage by remember { mutableStateOf<String?>(null) }
    var showDeleteAccount by remember { mutableStateOf(false) }
    var deleteEmail by remember { mutableStateOf("") }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val payload = exportJson
        if (uri != null && payload != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                    ?: throw IllegalStateException("Could not open the selected destination")
            }.onSuccess { dataMessage = "Your Ping data export was saved." }
                .onFailure { dataMessage = it.message ?: "Could not save the export." }
        }
        exportJson = null
    }
    var display by remember(profile.id) { mutableStateOf(profile.displayName) }
    var about by remember(profile.id) { mutableStateOf(profile.about) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showSavedMessages by remember { mutableStateOf(false) }
    var savedMessages by remember { mutableStateOf<List<PingSavedMessage>>(emptyList()) }
    var savedLoading by remember { mutableStateOf(false) }
    var savedError by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(22.dp)) {
        Text("You", color = PingThemeColors.PurpleBright, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold)
        Text("Make this space yours.", color = PingThemeColors.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(20.dp))
        Column(
            Modifier.fillMaxWidth().pingGlass(RoundedCornerShape(28.dp)).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AvatarBadge(profile.displayName, size = 82)
            Spacer(Modifier.height(12.dp))
            Text(profile.displayName, color = PingThemeColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("@${profile.username}", color = PingThemeColors.Muted, fontSize = 12.sp)
            Text(email, color = PingThemeColors.Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(20.dp))
        Text("PROFILE", color = PingThemeColors.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
        Spacer(Modifier.height(8.dp))
        PingInput(display, { display = it.take(48) }, "Display name")
        Spacer(Modifier.height(10.dp))
        PingInput(about, { about = it.take(120) }, "About you")
        Spacer(Modifier.height(10.dp))
        if (error != null) Text(error!!, color = PingThemeColors.Coral, fontSize = 12.sp)
        Button(
            onClick = {
                scope.launch {
                    busy = true; error = null
                    try {
                        withContext(Dispatchers.IO) { backend.updateProfile(display, about) }
                        onSaved(profile.copy(displayName = display.trim(), about = about.trim()))
                    } catch (e: Exception) { error = e.message ?: "Could not update profile." }
                    finally { busy = false }
                }
            }, enabled = !busy && display.isNotBlank(), modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = PingThemeColors.Purple)
        ) { if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = PingThemeColors.OnAccent, strokeWidth = 2.dp) else Text("Save profile", color = PingThemeColors.OnAccent, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().pingGlass(RoundedCornerShape(22.dp), elevated = false)
            .clickable {
                showSavedMessages = true
                scope.launch {
                    savedLoading = true; savedError = null
                    try { savedMessages = withContext(Dispatchers.IO) { backend.listSavedMessages() } }
                    catch (e: Exception) { savedError = e.message ?: "Could not load saved messages." }
                    finally { savedLoading = false }
                }
            }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Star, null, tint = PingThemeColors.PurpleBright)
            Spacer(Modifier.width(12.dp))
            Text("Saved messages", color = PingThemeColors.Text, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        Text("YOUR DATA", color = PingThemeColors.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().pingGlass(RoundedCornerShape(22.dp), elevated = false)
            .clickable(enabled = !dataBusy) {
                scope.launch {
                    dataBusy = true; dataMessage = null
                    try {
                        exportJson = withContext(Dispatchers.IO) { backend.exportMyDataJson() }
                        exportLauncher.launch("ping-data-export.json")
                    } catch (e: Exception) { dataMessage = e.message ?: "Could not prepare your export." }
                    finally { dataBusy = false }
                }
            }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.FileDownload, null, tint = PingThemeColors.PurpleBright)
            Spacer(Modifier.width(12.dp))
            Text("Export my data (JSON)", color = PingThemeColors.Text, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (dataBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = PingThemeColors.Purple)
        }
        Spacer(Modifier.height(8.dp))
        if (dataMessage != null) Text(dataMessage!!, color = PingThemeColors.Mint, fontSize = 11.sp)
        Row(Modifier.fillMaxWidth().pingGlass(RoundedCornerShape(22.dp), elevated = false)
            .clickable(onClick = { showDeleteAccount = true }).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.DeleteForever, null, tint = PingThemeColors.Coral)
            Spacer(Modifier.width(12.dp))
            Text("Delete my account", color = PingThemeColors.Coral, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().pingGlass(RoundedCornerShape(22.dp), elevated = false)
            .clickable(onClick = onSignOut).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Logout, null, tint = PingThemeColors.Coral)
            Spacer(Modifier.width(12.dp))
            Text("Sign out", color = PingThemeColors.Text, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        Text("Ping stores session tokens encrypted with Android Keystore. Messages use Supabase access controls and HTTPS; this build does not claim end-to-end encryption.", color = PingThemeColors.Muted, fontSize = 10.sp, lineHeight = 14.sp)
    }
    if (showDeleteAccount) {
        AlertDialog(
            onDismissRequest = { if (!dataBusy) showDeleteAccount = false },
            title = { Text("Permanently delete your Ping account?", color = PingThemeColors.Text) },
            text = {
                Column {
                    Text("This permanently removes your account, profile, authored messages, saved data and media owned by this account. This cannot be undone. For safety, sign in again within 15 minutes before confirming deletion.", color = PingThemeColors.Muted)
                    Spacer(Modifier.height(12.dp))
                    PingInput(deleteEmail, { deleteEmail = it }, "Type your account email to confirm")
                    if (dataMessage != null) Text(dataMessage!!, color = PingThemeColors.Coral, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(enabled = !dataBusy && deleteEmail.trim().equals(email, ignoreCase = true), onClick = {
                    scope.launch {
                        dataBusy = true; dataMessage = null
                        try {
                            withContext(Dispatchers.IO) { backend.deleteMyAccount(deleteEmail) }
                            showDeleteAccount = false
                            onSignOut()
                        } catch (e: Exception) { dataMessage = e.message ?: "Account deletion failed." }
                        finally { dataBusy = false }
                    }
                }) { Text(if (dataBusy) "Deleting…" else "Delete permanently", color = PingThemeColors.Coral) }
            },
            dismissButton = { TextButton(onClick = { showDeleteAccount = false }) { Text("Cancel") } },
            containerColor = PingThemeColors.Surface2
        )
    }
    if (showSavedMessages) {
        AlertDialog(
            onDismissRequest = { showSavedMessages = false },
            title = { Text("Saved messages", color = PingThemeColors.Text) },
            text = {
                when {
                    savedLoading -> Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = PingThemeColors.Purple)
                    }
                    savedError != null -> Text(savedError!!, color = PingThemeColors.Coral)
                    savedMessages.isEmpty() -> Text("Messages you save from a chat will appear here.", color = PingThemeColors.Muted)
                    else -> LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(savedMessages, key = { it.messageId }) { saved ->
                            TextButton(
                                onClick = { showSavedMessages = false; onOpenConversation(saved.conversationId) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(
                                        saved.body.ifBlank { when (saved.type) { "image" -> "Photo"; "audio" -> "Voice note"; "video" -> "Video"; else -> "Attachment" } },
                                        color = PingThemeColors.Text, maxLines = 2
                                    )
                                    Text(timeLabel(saved.createdAt), color = PingThemeColors.Muted, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSavedMessages = false }) { Text("Close") } },
            containerColor = PingThemeColors.Surface2
        )
    }
}

@Composable
private fun PingBottomBar(tab: PingTab, onSelect: (PingTab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
            .pingGlass(RoundedCornerShape(28.dp)).padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        PingTab.values().forEach { item ->
            val selected = tab == item
            Column(
                Modifier.weight(1f).clip(CircleShape)
                    .background(if (selected) PingThemeColors.Purple.copy(alpha = 0.22f) else Color.Transparent)
                    .clickable { onSelect(item) }.padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (item) {
                    PingTab.Chats -> Icon(Icons.Default.ChatBubbleOutline, null, tint = if (selected) PingThemeColors.Purple else PingThemeColors.Muted)
                    PingTab.People -> Icon(Icons.Default.PeopleAlt, null, tint = if (selected) PingThemeColors.Purple else PingThemeColors.Muted)
                    PingTab.Updates -> Icon(Icons.Default.AutoAwesome, null, tint = if (selected) PingThemeColors.Purple else PingThemeColors.Muted)
                    PingTab.You -> Icon(Icons.Default.Person, null, tint = if (selected) PingThemeColors.Purple else PingThemeColors.Muted)
                }
                Spacer(Modifier.height(3.dp))
                Text(item.label, color = if (selected) PingThemeColors.PurpleBright else PingThemeColors.Muted, fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

private fun timeLabel(iso: String): String {
    if (iso.isBlank()) return ""
    return runCatching {
        val then = java.time.Instant.parse(iso).atZone(java.time.ZoneId.systemDefault())
        val now = java.time.ZonedDateTime.now()
        if (then.toLocalDate() == now.toLocalDate()) then.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))
        else then.format(java.time.format.DateTimeFormatter.ofPattern("dd MMM"))
    }.getOrDefault("")
}

private fun prepareStatusImage(context: android.content.Context, uri: Uri): Pair<ByteArray, String> {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri).use { input -> BitmapFactory.decodeStream(input, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Choose a valid image." }
    val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 1800)
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = context.contentResolver.openInputStream(uri).use { input -> BitmapFactory.decodeStream(input, null, options) }
        ?: throw IllegalArgumentException("Could not decode the selected image.")
    val ratio = minOf(1f, 1800f / maxOf(bitmap.width, bitmap.height))
    val resized = if (ratio < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * ratio).toInt().coerceAtLeast(1), (bitmap.height * ratio).toInt().coerceAtLeast(1), true) else bitmap
    val output = ByteArrayOutputStream()
    resized.compress(Bitmap.CompressFormat.JPEG, 84, output)
    if (resized !== bitmap) resized.recycle()
    bitmap.recycle()
    val bytes = output.toByteArray()
    require(bytes.size <= 12 * 1024 * 1024) { "Status image must be 12 MB or smaller." }
    return bytes to "image/jpeg"
}

