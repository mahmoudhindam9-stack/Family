package com.family.messenger

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.messenger.auth.SignInScreen
import com.family.messenger.auth.authStateFlow
import com.family.messenger.auth.signOut
import com.family.messenger.calls.FamilyCallAudioEngine
import com.family.messenger.data.FamilyRepository
import com.family.messenger.notifications.FamilyNotificationManager
import com.family.messenger.notifications.FamilyRealtimeListenerService
import com.family.messenger.ui.ActiveCallOverlay
import com.family.messenger.ui.CallsTabContent
import com.family.messenger.ui.ChatsTabContent
import com.family.messenger.ui.FamilyViewModel
import com.family.messenger.ui.FriendsTabContent
import com.family.messenger.ui.IncomingCallAlertBanner
import com.family.messenger.ui.SettingsTabContent
import com.family.messenger.ui.UiState
import com.family.messenger.ui.UpdatesTabContent
import com.family.messenger.data.CallSignal
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.delay

private val FamilyGreen = Color(0xFF167C63)

private val FamilyColorScheme = lightColorScheme(
    primary = FamilyGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5F2EA),
    onPrimaryContainer = Color(0xFF06382C),
    secondary = Color(0xFF2B6959),
    background = Color(0xFFF7FBF9),
    surface = Color.White
)

private data class PendingCallRequest(val name: String, val relation: String, val peerUid: String, val type: String)

private enum class FamilyTab(val title: String, val tag: String) {
    CHATS("المحادثات", "nav_tab_chats"),
    FRIENDS("المستخدمون", "nav_tab_users"),
    CALLS("المكالمات", "nav_tab_calls"),
    UPDATES("التحديثات", "nav_tab_updates"),
    SETTINGS("الإعدادات", "nav_tab_settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        FamilyNotificationManager.ensureNotificationChannels(applicationContext)
        FamilyNotificationManager.clearUnreadBadgeCount(applicationContext)
        enableEdgeToEdge()
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = FamilyColorScheme) {
                    FamilyAppRoot()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        FamilyNotificationManager.isAppInForeground = true
        FamilyNotificationManager.clearUnreadBadgeCount(applicationContext)
    }

    override fun onPause() {
        FamilyNotificationManager.isAppInForeground = false
        super.onPause()
    }
}

@Composable
fun FamilyAppRoot() {
    com.family.messenger.update.AutoUpdateStartupDialog()

    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)

    val user = currentUser
    if (user == null) {
        SignInScreen(
            onAuthSuccess = {}
        )
    } else {
        key(user.uid) {
            AuthenticatedFamilyContainer(
                currentUser = user
            )
        }
    }
}

@Composable
private fun AuthenticatedFamilyContainer(
    currentUser: FirebaseUser
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    var showPermissionSettings by remember { mutableStateOf(false) }
    val permissionPrefs = remember {
        context.getSharedPreferences("family_permission_prefs", android.content.Context.MODE_PRIVATE)
    }
    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) showPermissionSettings = true
    }

    LaunchedEffect(Unit) {
        FamilyNotificationManager.ensureNotificationChannels(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted && !permissionPrefs.getBoolean("notifications_permission_requested", false)) {
                permissionPrefs.edit().putBoolean("notifications_permission_requested", true).apply()
                try {
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } catch (_: Exception) {
                }
            }
        }
    }

    LaunchedEffect(currentUser.uid) {
        FamilyRealtimeListenerService.startForUser(context, currentUser.uid)
        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                if (token.isNotBlank()) {
                    FamilyNotificationManager.saveFcmToken(context, token)
                    FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
                        .collection("users").document(currentUser.uid)
                        .set(mapOf("fcmToken" to token), SetOptions.merge())
                }
            }
        } catch (_: Exception) {
        }
    }

    val viewModel: FamilyViewModel = viewModel(
        key = currentUser.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                FamilyViewModel(
                    repository = FamilyRepository(db),
                    currentUserId = currentUser.uid,
                    googleDisplayName = currentUser.displayName,
                    googleEmail = currentUser.email,
                    googlePhotoUrl = currentUser.photoUrl?.toString()
                )
            }
        }
    )

    FamilyMainScreen(
        viewModel = viewModel,
        googleDisplayName = currentUser.displayName,
        googleEmail = currentUser.email,
        googlePhotoUrl = currentUser.photoUrl?.toString(),
        onSignOut = {
            FamilyCallAudioEngine.stopCallSession(context)
            FamilyRealtimeListenerService.stop(context)
            signOut(credentialManager, coroutineScope)
        }
    )

    if (showPermissionSettings) {
        AlertDialog(
            onDismissRequest = { showPermissionSettings = false },
            title = { Text("تفعيل صلاحيات Family") },
            text = { Text("إذا رفضت الصلاحية، يمكنك تفعيل الإشعارات أو الكاميرا والميكروفون من إعدادات الهاتف: معلومات التطبيق ← الأذونات.") },
            confirmButton = {
                TextButton(onClick = {
                    showPermissionSettings = false
                    val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    context.startActivity(settingsIntent)
                }) { Text("فتح إعدادات التطبيق") }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionSettings = false }) { Text("لاحقاً") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FamilyMainScreen(
    viewModel: FamilyViewModel,
    googleDisplayName: String?,
    googleEmail: String?,
    googlePhotoUrl: String?,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableStateOf(FamilyTab.CHATS) }
    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val directoryState by viewModel.directoryState.collectAsStateWithLifecycle()
    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val activeMessagesState by viewModel.activeMessagesState.collectAsStateWithLifecycle()
    val incomingCalls by viewModel.incomingCallsState.collectAsStateWithLifecycle()
    val selectedPeer by viewModel.selectedPeer.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val callsState by viewModel.callsState.collectAsStateWithLifecycle()
    val updatesState by viewModel.updatesState.collectAsStateWithLifecycle()
    val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()
    val isSavingProfile by viewModel.isSavingProfile.collectAsStateWithLifecycle()
    val isSendingMessage by viewModel.isSendingMessage.collectAsStateWithLifecycle()
    val isCreatingBackup by viewModel.isCreatingBackup.collectAsStateWithLifecycle()
    val lastCreatedBackup by viewModel.lastCreatedBackup.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val pendingCallAction by FamilyNotificationManager.pendingCallAction.collectAsStateWithLifecycle()

    var pendingCallRequest by remember { mutableStateOf<PendingCallRequest?>(null) }
    val callPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val request = pendingCallRequest
        pendingCallRequest = null
        val granted = request != null && grants.values.all { it } &&
            (request.type != "video" || ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        if (request != null && granted) {
            viewModel.startCall(request.name, request.relation, request.type, request.peerUid)
        } else if (request != null) {
            viewModel.showBannerMessage("يلزم السماح بالميكروفون والكاميرا لإجراء المكالمة. فعّل الصلاحيات من إعدادات التطبيق.")
        }
    }
    val requestStartCall: (String, String, String, String) -> Unit = { name, relation, type, peerUid ->
        val needed = if (type == "video") {
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        } else {
            arrayOf(Manifest.permission.RECORD_AUDIO)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            viewModel.startCall(name, relation, type, peerUid)
        } else {
            pendingCallRequest = PendingCallRequest(name, relation, peerUid, type)
            callPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    var pendingAnswerSignal by remember { mutableStateOf<CallSignal?>(null) }
    val answerPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val sig = pendingAnswerSignal
        pendingAnswerSignal = null
        if (sig != null) {
            FamilyNotificationManager.cancelCallNotification(context, sig.id)
            viewModel.answerIncomingCall(sig)
        }
    }
    val requestAnswerCall: (CallSignal) -> Unit = { signal ->
        val needed = if (signal.callType == "video") {
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        } else {
            arrayOf(Manifest.permission.RECORD_AUDIO)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            FamilyNotificationManager.cancelCallNotification(context, signal.id)
            viewModel.answerIncomingCall(signal)
        } else {
            pendingAnswerSignal = signal
            answerPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusBanner) {
        statusBanner?.let {
            if (it.startsWith("تم إرسال")) {
                val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
                tone.startTone(ToneGenerator.TONE_PROP_ACK, 140)
                delay(180L)
                tone.release()
            }
            snackbarHostState.showSnackbar(it)
            viewModel.clearBanner()
        }
    }

    val profile = (profileState as? UiState.Success)?.data
    val directoryUsers = (directoryState as? UiState.Success)?.data ?: emptyList()

    // Trigger system notification for newly received messages from other users
    val observedConvMessageSignatures = remember { mutableStateMapOf<String, String>() }
    var hasInitializedConversations by remember { mutableStateOf(false) }
    val conversationsList = (conversationsState as? UiState.Success)?.data
    LaunchedEffect(conversationsList, profile?.notificationsEnabled) {
        val list = conversationsList ?: return@LaunchedEffect
        if (!hasInitializedConversations) {
            list.forEach { conv ->
                val cid = conv.id.ifBlank { conv.conversationId }
                observedConvMessageSignatures[cid] = "${conv.lastSenderId}:${conv.lastMessage}"
            }
            hasInitializedConversations = true
            return@LaunchedEffect
        }
        val notificationsEnabled = profile?.notificationsEnabled ?: true
        val dirLookup = directoryUsers.associateBy { it.uid }
        list.forEach { conv ->
            val cid = conv.id.ifBlank { conv.conversationId }
            val sig = "${conv.lastSenderId}:${conv.lastMessage}"
            val prevSig = observedConvMessageSignatures[cid]
            observedConvMessageSignatures[cid] = sig
            if (prevSig != null && prevSig != sig && conv.lastSenderId != viewModel.currentUserId && conv.lastMessage.isNotBlank()) {
                val activePeerUid = selectedPeer?.uid
                val peerUid = conv.otherParticipantUid(viewModel.currentUserId)
                if (notificationsEnabled && activePeerUid != peerUid) {
                    val senderName = conv.otherParticipantName(viewModel.currentUserId, dirLookup)
                    FamilyNotificationManager.showIncomingMessageNotification(
                        context = context,
                        senderName = senderName,
                        messageText = conv.lastMessage,
                        conversationId = cid
                    )
                }
            }
        }
    }

    // Trigger incoming call notification & ringtone when a ringing CallSignal arrives
    val topIncomingCall = incomingCalls.firstOrNull()
    var lastNotifiedSignalId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(topIncomingCall?.id) {
        if (topIncomingCall != null && topIncomingCall.id != lastNotifiedSignalId) {
            lastNotifiedSignalId = topIncomingCall.id
            if (profile?.notificationsEnabled != false) {
                FamilyNotificationManager.showIncomingCallNotification(context, topIncomingCall)
            }
        } else if (topIncomingCall == null && lastNotifiedSignalId != null) {
            FamilyNotificationManager.cancelCallNotification(context, lastNotifiedSignalId!!)
            lastNotifiedSignalId = null
        }
    }

    LaunchedEffect(selectedPeer?.uid) {
        FamilyNotificationManager.activeForegroundPeerUid = selectedPeer?.uid
    }

    // Start/stop real-time two-way call audio engine whenever an active call session changes
    LaunchedEffect(activeCall?.signalId, activeCall != null) {
        val session = activeCall
        if (session == null) {
            FamilyCallAudioEngine.stopCallSession(context)
        } else if (session.signalId.isNotBlank()) {
            FamilyNotificationManager.stopActiveRingtone()
            FamilyCallAudioEngine.startCallSession(
                context = context,
                signalId = session.signalId,
                currentUserId = viewModel.currentUserId,
                isOutgoing = session.direction == "outgoing",
                initialMuted = session.isMuted,
                initialSpeakerOn = session.isSpeakerOn
            )
        }
    }

    LaunchedEffect(activeCall?.isMuted) {
        activeCall?.let { FamilyCallAudioEngine.setMuted(it.isMuted) }
    }

    LaunchedEffect(activeCall?.isSpeakerOn) {
        activeCall?.let { FamilyCallAudioEngine.setSpeakerphone(context, it.isSpeakerOn) }
    }

    // Handle Answer/Decline actions clicked from the notification shade or lock screen
    LaunchedEffect(pendingCallAction, incomingCalls) {
        val (signalId, answered) = pendingCallAction ?: return@LaunchedEffect
        val matching = incomingCalls.firstOrNull { it.id == signalId }
        if (matching != null) {
            FamilyNotificationManager.consumePendingCallAction()
            if (answered) {
                requestAnswerCall(matching)
            } else {
                viewModel.declineIncomingCall(matching)
            }
        }
    }

    val visibleHeaderName = profile?.displayName?.takeIf { it.isNotBlank() }
        ?: googleDisplayName?.takeIf { it.isNotBlank() }
        ?: googleEmail?.substringBefore("@")
        ?: ""

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "Family ❤️",
                                fontWeight = FontWeight.Bold
                            )
                            if (visibleHeaderName.isNotEmpty()) {
                                Text(
                                    text = visibleHeaderName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            bottomBar = {
                NavigationBar {
                    FamilyTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = selectedTab == tab,
                            onClick = {
                                if (tab != FamilyTab.CHATS) {
                                    viewModel.closeActiveConversation()
                                }
                                selectedTab = tab
                            },
                            icon = {
                                Icon(
                                    imageVector = when (tab) {
                                        FamilyTab.CHATS -> Icons.AutoMirrored.Filled.Chat
                                        FamilyTab.FRIENDS -> Icons.Default.Group
                                        FamilyTab.CALLS -> Icons.Default.Call
                                        FamilyTab.UPDATES -> Icons.Default.SystemUpdate
                                        FamilyTab.SETTINGS -> Icons.Default.Settings
                                    },
                                    contentDescription = tab.title
                                )
                            },
                            label = { Text(tab.title) },
                            modifier = Modifier.testTag(tab.tag)
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (topIncomingCall != null && activeCall == null) {
                    IncomingCallAlertBanner(
                        signal = topIncomingCall,
                        onAnswer = { signal ->
                            requestAnswerCall(signal)
                        },
                        onDecline = { signal ->
                            FamilyNotificationManager.cancelCallNotification(context, signal.id)
                            viewModel.declineIncomingCall(signal)
                        }
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (selectedTab) {
                        FamilyTab.CHATS -> ChatsTabContent(
                            currentUserId = viewModel.currentUserId,
                            directoryState = directoryState,
                            conversationsState = conversationsState,
                            activeMessagesState = activeMessagesState,
                            selectedPeer = selectedPeer,
                            searchQuery = searchQuery,
                            isSendingMessage = isSendingMessage,
                            onSearchQueryChange = { viewModel.updateSearchQuery(it) },
                            onSelectPeer = { peer ->
                                viewModel.openPrivateConversation(peer)
                            },
                            onSelectConversation = { conv ->
                                viewModel.openConversationFromSummary(conv)
                            },
                            onCloseConversation = {
                                viewModel.closeActiveConversation()
                            },
                            onSendMessage = { text, type ->
                                viewModel.sendMessage(text, type)
                            },
                            onSendAttachment = { payload, caption ->
                                viewModel.sendMediaAttachment(payload, caption)
                            },
                            onBannerMessage = { msg ->
                                viewModel.showBannerMessage(msg)
                            },
                            onStartCall = { name, rel, type, peerUid ->
                                requestStartCall(name, rel, type, peerUid)
                            },
                            onBackToFriends = {
                                selectedTab = FamilyTab.FRIENDS
                            }
                        )

                        FamilyTab.FRIENDS -> FriendsTabContent(
                            currentUserId = viewModel.currentUserId,
                            profile = profile,
                            directoryState = directoryState,
                            searchQuery = searchQuery,
                            onSearchQueryChange = { viewModel.updateSearchQuery(it) },
                            onSelectUserForChat = { peer ->
                                viewModel.openPrivateConversation(peer)
                                selectedTab = FamilyTab.CHATS
                            },
                            onStartCallWithUser = { peer, callType ->
                                requestStartCall(
                                    peer.displayName,
                                    "محادثة خاصة",
                                    callType,
                                    peer.uid
                                )
                            }
                        )

                        FamilyTab.CALLS -> CallsTabContent(
                            currentUserId = viewModel.currentUserId,
                            directoryUsers = directoryUsers,
                            callsState = callsState,
                            onStartCall = { name, rel, type, peerUid ->
                                requestStartCall(name, rel, type, peerUid)
                            },
                            onBackToChats = { selectedTab = FamilyTab.CHATS }
                        )

                        FamilyTab.UPDATES -> UpdatesTabContent(
                            updatesState = updatesState,
                            onPostUpdate = { title, content, cat ->
                                viewModel.postUpdate(title, content, cat)
                            },
                            onLikeUpdate = { viewModel.likeUpdate(it) },
                            onBackToChats = { selectedTab = FamilyTab.CHATS }
                        )

                        FamilyTab.SETTINGS -> SettingsTabContent(
                            currentUserId = viewModel.currentUserId,
                            profile = profile,
                            googleDisplayName = googleDisplayName,
                            googleEmail = googleEmail,
                            googlePhotoUrl = googlePhotoUrl,
                            isSaving = isSavingProfile,
                            isCreatingBackup = isCreatingBackup,
                            lastCreatedBackup = lastCreatedBackup,
                            onSaveProfile = { user, display, status, family, notif ->
                                viewModel.saveProfileSettings(
                                    username = user,
                                    displayName = display,
                                    statusMessage = status,
                                    familyName = family,
                                    notificationsEnabled = notif
                                )
                            },
                            onUpdateProfilePhoto = { newPhotoUrl ->
                                viewModel.updateProfilePhoto(newPhotoUrl)
                            },
                            onRemoveProfilePhoto = {
                                viewModel.removeProfilePhoto()
                            },
                            onUpdateSoundPreferences = { notifSoundKey, ringtoneKey ->
                                viewModel.updateSoundPreferences(notifSoundKey, ringtoneKey)
                            },
                            onCreateFullBackup = {
                                viewModel.createFullDataBackup("manual_full_backup")
                            },
                            onBannerMessage = { msg ->
                                viewModel.showBannerMessage(msg)
                            },
                            onSignOut = onSignOut,
                            onBackToChats = { selectedTab = FamilyTab.CHATS }
                        )
                    }
                }
            }
        }

        activeCall?.let { session ->
            ActiveCallOverlay(
                session = session,
                onToggleMute = { viewModel.toggleCallMute() },
                onToggleSpeaker = { viewModel.toggleCallSpeaker() },
                onToggleVideo = { viewModel.toggleCallVideo() },
                onEndCall = { duration -> viewModel.endCall(duration) }
            )
        }
    }
}
