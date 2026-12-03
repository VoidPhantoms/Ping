package com.voidphantoms.ping

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.voidphantoms.ping.data.PingBackend
import com.voidphantoms.ping.data.PingProfile
import com.voidphantoms.ping.ui.AuthScreen
import com.voidphantoms.ping.ui.PingShell
import com.voidphantoms.ping.ui.PingTheme
import com.voidphantoms.ping.ui.PingThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val pendingAuthCallback = mutableStateOf<Uri?>(null)
    private val pendingConversationId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingAuthCallback.value = intent?.data
        pendingConversationId.value = intent?.getStringExtra("conversation_id")
            ?: intent?.getStringExtra("ping_conversation_id")
        window.statusBarColor = android.graphics.Color.rgb(10, 10, 10)
        window.navigationBarColor = android.graphics.Color.rgb(10, 10, 10)
        window.decorView.systemUiVisibility = 0
        val backend = PingBackend(this)
        setContent {
            PingTheme {
                PingRoot(
                    backend = backend,
                    authCallbackUri = pendingAuthCallback.value,
                    onAuthCallbackHandled = { pendingAuthCallback.value = null },
                    notificationConversationId = pendingConversationId.value,
                    onNotificationHandled = { pendingConversationId.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingAuthCallback.value = intent.data
        pendingConversationId.value = intent.getStringExtra("conversation_id")
            ?: intent.getStringExtra("ping_conversation_id")
    }
}

@Composable
private fun PingRoot(
    backend: PingBackend,
    authCallbackUri: Uri?,
    onAuthCallbackHandled: () -> Unit,
    notificationConversationId: String?,
    onNotificationHandled: () -> Unit
) {
    var session by remember { mutableStateOf(backend.currentSession()) }
    var profile by remember { mutableStateOf<PingProfile?>(null) }
    var loadingProfile by remember { mutableStateOf(false) }
    var profileError by remember { mutableStateOf<String?>(null) }
    var profileRetry by remember { mutableStateOf(0) }
    var handlingAuthCallback by remember { mutableStateOf(authCallbackUri != null) }
    var authCallbackError by remember { mutableStateOf<String?>(null) }
    val rootScope = rememberCoroutineScope()
    val signOut: () -> Unit = {
        rootScope.launch {
            runCatching { withContext(Dispatchers.IO) { backend.signOut() } }
            session = null
            authCallbackError = null
        }
        Unit
    }

    LaunchedEffect(authCallbackUri) {
        val callback = authCallbackUri ?: return@LaunchedEffect
        handlingAuthCallback = true
        authCallbackError = null
        try {
            withContext(Dispatchers.IO) { backend.completeAuthCallback(callback.toString()) }
            session = backend.currentSession()
        } catch (e: Exception) {
            authCallbackError = e.message ?: "Ping could not finish email verification. Request a new confirmation link."
        } finally {
            handlingAuthCallback = false
            onAuthCallbackHandled()
        }
    }

    LaunchedEffect(session?.userId, profileRetry) {
        if (session != null) {
            loadingProfile = true
            profileError = null
            try {
                profile = withContext(Dispatchers.IO) { backend.myProfile() }
            } catch (e: Exception) {
                profileError = e.message ?: "Could not load your profile."
            } finally {
                loadingProfile = false
            }
        } else {
            profile = null
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = PingThemeColors.Background) {
        when {
            !backend.isConfigured -> SetupRequiredScreen()
            handlingAuthCallback -> Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = PingThemeColors.Purple)
                    Spacer(Modifier.height(14.dp))
                    Text("Finishing your Ping sign-in…", color = PingThemeColors.Muted)
                }
            }
            session == null -> AuthScreen(
                backend = backend,
                onSignedIn = {
                    authCallbackError = null
                    session = backend.currentSession()
                },
                authCallbackError = authCallbackError
            )
            loadingProfile -> Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                CircularProgressIndicator(color = PingThemeColors.Purple)
            }
            profile != null -> PingShell(
                backend = backend,
                session = session!!,
                initialProfile = profile!!,
                onSignedOut = signOut,
                onProfileChanged = { profile = it },
                notificationConversationId = notificationConversationId,
                onNotificationHandled = onNotificationHandled
            )
            else -> ProfileRecoveryScreen(
                error = profileError,
                onRetry = {
                    profileRetry += 1
                    profileError = null
                },
                onSignOut = signOut
            )
        }
    }
}

@Composable
private fun SetupRequiredScreen() {
    Column(
        modifier = Modifier.fillMaxSize().background(PingThemeColors.Background).padding(28.dp),
        verticalArrangement = Arrangement.Center
    ) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(R.drawable.ping_logo),
            contentDescription = "Ping logo",
            modifier = Modifier.size(156.dp)
        )
        Spacer(Modifier.height(18.dp))
        Text("Connect Ping", style = MaterialTheme.typography.headlineLarge, color = Color.White)
        Spacer(Modifier.height(8.dp))
        Text(
            "The app build is ready, but it needs your own free Supabase project before accounts and messages can work.",
            color = PingThemeColors.Muted,
            style = MaterialTheme.typography.bodyLarge
        )
        Spacer(Modifier.height(18.dp))
        Text("Use only the root Project URL (https://your-project.supabase.co), not /rest/v1 or another endpoint. Add PING_SUPABASE_URL and PING_SUPABASE_PUBLISHABLE_KEY as GitHub Actions secrets, then build again.", color = Color.White)
        Spacer(Modifier.height(12.dp))
        Text("No service-role key belongs in this app.", color = PingThemeColors.Coral, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ProfileRecoveryScreen(error: String?, onRetry: () -> Unit, onSignOut: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(PingThemeColors.Background).padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("We couldn't load your Ping profile", color = Color.White, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(error ?: "Please try again.", color = PingThemeColors.Muted)
        Spacer(Modifier.height(18.dp))
        Button(onClick = onRetry) { Text("Try again") }
        TextButton(onClick = onSignOut) { Text("Sign out") }
    }
}
