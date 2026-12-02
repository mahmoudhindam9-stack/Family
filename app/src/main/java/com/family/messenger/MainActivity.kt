package com.family.messenger

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.family.messenger.auth.SignInScreen
import com.family.messenger.auth.authStateFlow
import com.family.messenger.auth.signOut
import com.family.messenger.notifications.EXTRA_CALL_SESSION_ID
import com.family.messenger.notifications.FamilyNotificationManager
import com.family.messenger.notifications.FamilyRealtimeListenerService
import com.family.messenger.ui.ActiveCallOverlay
import com.family.messenger.ui.CallsTabContent
import com.family.messenger.ui.ChatsTabContent
import com.family.messenger.ui.FamilyViewModel
import com.family.messenger.ui.IncomingCallOverlay
import com.family.messenger.ui.PrivateConversationScreen
import com.family.messenger.ui.SettingsTabContent
import com.family.messenger.ui.UpdatesTabContent
import com.family.messenger.update.AutoUpdateStartupDialog
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

private val FamilyColorScheme = lightColorScheme(
    primary = Color(0xFF167C63),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD2F1E7),
    onPrimaryContainer = Color(0xFF073B2E),
    secondary = Color(0xFF2E6B5E),
    background = Color(0xFFF3F8F6),
    surface = Color.White
)

class MainActivity : ComponentActivity() {

    private val pendingOpenConversationId = mutableStateOf<String?>(null)
    private val pendingAutoAnswerSessionId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        FamilyNotificationManager.ensureNotificationChannels(applicationContext)
        handleIncomingIntent(intent)

        setContent {
            MaterialTheme(colorScheme = FamilyColorScheme) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    FamilyRootApp(
                        pendingConversationId = pendingOpenConversationId.value,
                        onConsumedConversationId = { pendingOpenConversationId.value = null },
                        pendingCallSessionId = pendingAutoAnswerSessionId.value,
                        onConsumedCallSessionId = { pendingAutoAnswerSessionId.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val convId = intent?.getStringExtra("open_conversation_id")
        if (!convId.isNullOrBlank()) {
            pendingOpenConversationId.value = convId
        }
        val sessionId = intent?.getStringExtra(EXTRA_CALL_SESSION_ID)
        val autoAnswer = intent?.getBooleanExtra("auto_answer_call", false) == true
        if (!sessionId.isNullOrBlank() && autoAnswer) {
            pendingAutoAnswerSessionId.value = sessionId
        }
    }
}

@Composable
private fun FamilyRootApp(
    pendingConversationId: String?,
    onConsumedConversationId: () -> Unit,
    pendingCallSessionId: String?,
    onConsumedCallSessionId: () -> Unit
) {
    val authUser by remember { Firebase.auth.authStateFlow() }
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    if (authUser == null) {
        SignInScreen(onAuthSuccess = {})
    } else {
        AuthenticatedFamilyShell(
            userId = authUser!!.uid,
            pendingConversationId = pendingConversationId,
            onConsumedConversationId = onConsumedConversationId,
            pendingCallSessionId = pendingCallSessionId,
            onConsumedCallSessionId = onConsumedCallSessionId
        )
    }
}

private data class PendingOutgoingCall(
    val peerUid: String,
    val peerName: String,
    val callType: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedFamilyShell(
    userId: String,
    pendingConversationId: String?,
    onConsumedConversationId: () -> Unit,
    pendingCallSessionId: String?,
    onConsumedCallSessionId: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val vm: FamilyViewModel = viewModel(
        key = "family_vm_$userId",
        factory = FamilyViewModel.Factory(context, userId)
    )

    val profileState by vm.profileState.collectAsStateWithLifecycle()
    val directoryState by vm.publicDirectoryState.collectAsStateWithLifecycle()
    val conversationsState by vm.conversationsState.collectAsStateWithLifecycle()
    val activeConversation by vm.activeConversation.collectAsStateWithLifecycle()
    val activeMessagesState by vm.activeConversationMessagesState.collectAsStateWithLifecycle()
    val callsState by vm.callsState.collectAsStateWithLifecycle()
    val updatesState by vm.updatesState.collectAsStateWithLifecycle()
    val incomingCall by vm.incomingCallSession.collectAsStateWithLifecycle()
    val activeCall by vm.activeCall.collectAsStateWithLifecycle()
    val webRtcManager by vm.webRtcManager.collectAsStateWithLifecycle()
    val isProximityNear by vm.isProximityNear.collectAsStateWithLifecycle()
    val isUploadingMedia by vm.isUploadingMedia.collectAsStateWithLifecycle()
    val isSavingSettings by vm.isSavingSettings.collectAsStateWithLifecycle()
    val isBackingUp by vm.isBackingUp.collectAsStateWithLifecycle()
    val actionMessage by vm.actionMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by remember { mutableIntStateOf(0) }
    var pendingCall by remember { mutableStateOf<PendingOutgoingCall?>(null) }

    // Request POST_NOTIFICATIONS on Android 13+ so background messages & calls always ring in status bar
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        FamilyRealtimeListenerService.startForUser(context, userId)
    }

    val callPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val callReq = pendingCall
        pendingCall = null
        val audioOk = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (callReq != null && audioOk) {
            vm.startCall(
                memberName = callReq.peerName,
                memberRelation = "العائلة",
                callType = callReq.callType,
                peerUid = callReq.peerUid
            )
        } else if (callReq != null) {
            vm.showInfoMessage("يلزم منح إذن الميكروفون لإجراء المكالمة")
        }
    }

    fun requestAndStartCall(peerUid: String, peerName: String, callType: String) {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (callType == "video" &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.CAMERA)
        }
        if (needed.isEmpty()) {
            vm.startCall(
                memberName = peerName,
                memberRelation = "العائلة",
                callType = callType,
                peerUid = peerUid
            )
        } else {
            pendingCall = PendingOutgoingCall(peerUid, peerName, callType)
            callPermissionsLauncher.launch(needed.toTypedArray())
        }
    }

    LaunchedEffect(userId) {
        FamilyRealtimeListenerService.startForUser(context, userId)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(actionMessage) {
        val msg = actionMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.clearActionMessage()
        }
    }

    LaunchedEffect(pendingConversationId, conversationsState) {
        if (!pendingConversationId.isNullOrBlank()) {
            vm.openConversationById(pendingConversationId)
            onConsumedConversationId()
        }
    }

    LaunchedEffect(pendingCallSessionId) {
        if (!pendingCallSessionId.isNullOrBlank()) {
            vm.acceptIncomingCallById(pendingCallSessionId)
            onConsumedCallSessionId()
        }
    }

    AutoUpdateStartupDialog()

    Box(modifier = Modifier.fillMaxSize()) {
        val currentConv = activeConversation
        if (currentConv != null) {
            PrivateConversationScreen(
                currentUid = userId,
                conversation = currentConv,
                messagesState = activeMessagesState,
                isUploadingMedia = isUploadingMedia,
                onBack = { vm.closePrivateConversation() },
                onSendText = { text -> vm.sendMessage(text, "text") },
                onSendHeart = { vm.sendMessage("❤️", "heart") },
                onSendAttachmentUri = { uri, type -> vm.sendMediaAttachment(uri, type) },
                onSendVoiceNote = { file, duration -> vm.sendVoiceNoteFile(file, duration) },
                onStartVoiceCall = { peerUid, peerName -> requestAndStartCall(peerUid, peerName, "voice") },
                onStartVideoCall = { peerUid, peerName -> requestAndStartCall(peerUid, peerName, "video") },
                onShowMessage = { vm.showInfoMessage(it) }
            )
        } else {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color(0xFF167C63),
                            titleContentColor = Color.White
                        ),
                        title = {
                            Text(
                                text = when (selectedTab) {
                                    0 -> stringResource(R.string.family_title)
                                    1 -> "المكالمات المباشرة"
                                    2 -> "التحديثات والأخبار"
                                    else -> "الإعدادات والحساب"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    )
                },
                bottomBar = {
                    NavigationBar(containerColor = Color.White) {
                        NavigationBarItem(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            icon = { Icon(Icons.Default.Chat, contentDescription = "المحادثات") },
                            label = { Text("المحادثات") },
                            modifier = Modifier.testTag("nav_tab_chats")
                        )
                        NavigationBarItem(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            icon = { Icon(Icons.Default.Call, contentDescription = "المكالمات") },
                            label = { Text("المكالمات") },
                            modifier = Modifier.testTag("nav_tab_calls")
                        )
                        NavigationBarItem(
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                            icon = { Icon(Icons.Default.SystemUpdate, contentDescription = "التحديثات") },
                            label = { Text("التحديثات") },
                            modifier = Modifier.testTag("nav_tab_updates")
                        )
                        NavigationBarItem(
                            selected = selectedTab == 3,
                            onClick = { selectedTab = 3 },
                            icon = { Icon(Icons.Default.Settings, contentDescription = "الإعدادات") },
                            label = { Text("الإعدادات") },
                            modifier = Modifier.testTag("nav_tab_settings")
                        )
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (selectedTab) {
                        0 -> ChatsTabContent(
                            currentUid = userId,
                            directoryState = directoryState,
                            conversationsState = conversationsState,
                            onOpenPeerConversation = { peer -> vm.openPrivateConversation(peer) },
                            onOpenConversation = { conv -> vm.openExistingConversation(conv) },
                            onStartVoiceCall = { peerUid, name -> requestAndStartCall(peerUid, name, "voice") },
                            onStartVideoCall = { peerUid, name -> requestAndStartCall(peerUid, name, "video") }
                        )
                        1 -> CallsTabContent(
                            directoryState = directoryState,
                            callsState = callsState,
                            onStartVoiceCall = { peerUid, name -> requestAndStartCall(peerUid, name, "voice") },
                            onStartVideoCall = { peerUid, name -> requestAndStartCall(peerUid, name, "video") }
                        )
                        2 -> UpdatesTabContent(
                            updatesState = updatesState,
                            onPostUpdate = { title, content, category ->
                                vm.postUpdate(title, content, category)
                            },
                            onLikeUpdate = { upd -> vm.likeUpdate(upd) }
                        )
                        else -> SettingsTabContent(
                            profile = vm.currentProfileOrFallback(),
                            isSaving = isSavingSettings,
                            isBackingUp = isBackingUp,
                            onSaveSettings = { name, status, fam, notif, notifSound, ringtone ->
                                vm.saveSettings(name, status, fam, notif, notifSound, ringtone)
                            },
                            onUploadProfilePhoto = { uri -> vm.updateProfilePhoto(uri) },
                            onRemoveProfilePhoto = { vm.removeProfilePhoto() },
                            onCreateBackup = { vm.createFullDataBackup() },
                            onSignOut = {
                                FamilyRealtimeListenerService.stop(context)
                                signOut(credentialManager, scope)
                            }
                        )
                    }
                }
            }
        }

        // Full-screen Incoming Call Overlay
        val incoming = incomingCall
        if (incoming != null && activeCall == null) {
            IncomingCallOverlay(
                incomingSession = incoming,
                onAccept = { vm.acceptIncomingCall() },
                onReject = { vm.rejectIncomingCall() }
            )
        }

        // Full-screen Active Voice/Video WebRTC Call Overlay (with Proximity Shield & Call Ended screen)
        val runningCall = activeCall
        if (runningCall != null) {
            ActiveCallOverlay(
                session = runningCall,
                webRtcManager = webRtcManager,
                isProximityNear = isProximityNear,
                onToggleMute = { vm.toggleCallMute() },
                onToggleSpeaker = { vm.toggleCallSpeaker() },
                onToggleVideo = { vm.toggleCallVideo() },
                onSwitchCamera = { vm.switchCamera() },
                onEndCall = { seconds -> vm.endCall(seconds) },
                onDismissEndedCall = { vm.dismissEndedCall() }
            )
        }
    }
}
