package com.family.messenger

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.family.messenger.auth.SignInScreen
import com.family.messenger.auth.UsernameSetupScreen
import com.family.messenger.auth.authStateFlow
import com.family.messenger.auth.signOut
import com.family.messenger.data.FamilyRepository
import com.family.messenger.ui.ActiveCallOverlay
import com.family.messenger.ui.CallsTabContent
import com.family.messenger.ui.ChatsTabContent
import com.family.messenger.ui.FamilyViewModel
import com.family.messenger.ui.FriendsTabContent
import com.family.messenger.ui.IncomingCallOverlay
import com.family.messenger.ui.SettingsTabContent
import com.family.messenger.ui.UiState
import com.family.messenger.ui.UpdatesTabContent
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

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

private enum class FamilyTab(val title: String) {
    FRIENDS("الأصدقاء"),
    CHATS("المحادثات"),
    CALLS("المكالمات"),
    UPDATES("التحديثات"),
    SETTINGS("الإعدادات")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = FamilyColorScheme) {
                    FamilyAppRoot()
                }
            }
        }
    }
}

@Composable
fun FamilyAppRoot() {
    com.family.messenger.update.AutoUpdateStartupDialog()

    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    var pendingUsername by rememberSaveable { mutableStateOf("") }

    val user = currentUser
    if (user == null) {
        SignInScreen(
            pendingUsername = pendingUsername,
            onPendingUsernameChange = { pendingUsername = it },
            onAuthSuccess = {}
        )
    } else {
        key(user.uid) {
            AuthenticatedFamilyContainer(
                currentUser = user,
                initialPendingUsername = pendingUsername,
                onClearPendingUsername = { pendingUsername = "" }
            )
        }
    }
}

@Composable
private fun AuthenticatedFamilyContainer(
    currentUser: FirebaseUser,
    initialPendingUsername: String,
    onClearPendingUsername: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        com.family.messenger.notifications.FamilyRealtimeListenerService.startForUser(context, currentUser.uid)
    }

    LaunchedEffect(currentUser.uid) {
        com.family.messenger.notifications.FamilyNotificationManager.ensureNotificationChannels(context)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            com.family.messenger.notifications.FamilyRealtimeListenerService.startForUser(context, currentUser.uid)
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
                    appContext = app.applicationContext,
                    repository = FamilyRepository(db),
                    currentUserId = currentUser.uid,
                    initialPendingUsername = initialPendingUsername
                )
            }
        }
    )

    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val isSavingProfile by viewModel.isSavingProfile.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    when (val state = profileState) {
        is UiState.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = FamilyGreen)
            }
        }
        is UiState.Error -> {
            UsernameSetupScreen(
                currentUser = currentUser,
                initialUsername = initialPendingUsername,
                isSaving = isSavingProfile,
                errorMessage = state.message,
                onConfirmUsername = { username, display ->
                    viewModel.saveUsername(username, display) {
                        onClearPendingUsername()
                    }
                },
                onSignOut = {
                    signOut(credentialManager, coroutineScope)
                }
            )
        }
        is UiState.Success -> {
            val profile = state.data
            if (profile == null || profile.username.isBlank()) {
                UsernameSetupScreen(
                    currentUser = currentUser,
                    initialUsername = initialPendingUsername,
                    isSaving = isSavingProfile,
                    errorMessage = statusBanner,
                    onConfirmUsername = { username, display ->
                        viewModel.saveUsername(username, display) {
                            onClearPendingUsername()
                        }
                    },
                    onSignOut = {
                        signOut(credentialManager, coroutineScope)
                    }
                )
            } else {
                FamilyMainScreen(
                    viewModel = viewModel,
                    googleEmail = currentUser.email,
                    onSignOut = {
                        signOut(credentialManager, coroutineScope)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FamilyMainScreen(
    viewModel: FamilyViewModel,
    googleEmail: String?,
    onSignOut: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(FamilyTab.FRIENDS) }
    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val membersState by viewModel.membersState.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val callsState by viewModel.callsState.collectAsStateWithLifecycle()
    val updatesState by viewModel.updatesState.collectAsStateWithLifecycle()
    val selectedConversationId by viewModel.selectedConversationId.collectAsStateWithLifecycle()
    val selectedConversationTitle by viewModel.selectedConversationTitle.collectAsStateWithLifecycle()
    val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()
    val incomingCall by viewModel.incomingCall.collectAsStateWithLifecycle()
    val webRtcManager by viewModel.webRtcManager.collectAsStateWithLifecycle()
    val isProximityNear by viewModel.isProximityNear.collectAsStateWithLifecycle()
    val isSavingProfile by viewModel.isSavingProfile.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var pendingOutgoingCall by remember { mutableStateOf<List<String>?>(null) }
    var pendingAcceptIncoming by remember { mutableStateOf(false) }

    val callPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        pendingOutgoingCall?.let { args ->
            if (args.size == 4) {
                viewModel.startCall(
                    memberName = args[0],
                    memberRelation = args[1],
                    callType = args[2],
                    memberUsername = args[3]
                )
            }
            pendingOutgoingCall = null
        }
        if (pendingAcceptIncoming) {
            pendingAcceptIncoming = false
            viewModel.acceptIncomingCall()
        }
    }

    fun launchCallWithPermissions(
        memberName: String,
        memberRelation: String,
        callType: String,
        memberUsername: String
    ) {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (callType == "video") {
            needed.add(Manifest.permission.CAMERA)
        }
        val allGranted = needed.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (allGranted) {
            viewModel.startCall(memberName, memberRelation, callType, memberUsername)
        } else {
            pendingOutgoingCall = listOf(memberName, memberRelation, callType, memberUsername)
            callPermissionLauncher.launch(needed.toTypedArray())
        }
    }

    fun acceptIncomingWithPermissions(callType: String) {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (callType == "video") {
            needed.add(Manifest.permission.CAMERA)
        }
        val allGranted = needed.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (allGranted) {
            viewModel.acceptIncomingCall()
        } else {
            pendingAcceptIncoming = true
            callPermissionLauncher.launch(needed.toTypedArray())
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusBanner) {
        statusBanner?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearBanner()
        }
    }

    val profile = (profileState as? UiState.Success)?.data
    val members = (membersState as? UiState.Success)?.data ?: emptyList()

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
                            if (profile != null) {
                                Text(
                                    text = "@${profile.username}",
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
                            onClick = { selectedTab = tab },
                            icon = {
                                Icon(
                                    imageVector = when (tab) {
                                        FamilyTab.FRIENDS -> Icons.Default.Group
                                        FamilyTab.CHATS -> Icons.AutoMirrored.Filled.Chat
                                        FamilyTab.CALLS -> Icons.Default.Call
                                        FamilyTab.UPDATES -> Icons.Default.SystemUpdate
                                        FamilyTab.SETTINGS -> Icons.Default.Settings
                                    },
                                    contentDescription = tab.title
                                )
                            },
                            label = { Text(tab.title) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (selectedTab) {
                    FamilyTab.FRIENDS -> FriendsTabContent(
                        profile = profile,
                        membersState = membersState,
                        onAddMember = { username, display, rel, asPending ->
                            viewModel.addMember(username, display, rel, asPending)
                        },
                        onApproveMember = { viewModel.approveMember(it) },
                        onRemoveMember = { viewModel.removeMember(it) },
                        onOpenChatWithMember = { member ->
                            viewModel.selectConversation(member.username, member.displayName)
                            selectedTab = FamilyTab.CHATS
                        },
                        onStartCallWithMember = { member, callType ->
                            launchCallWithPermissions(
                                memberName = member.displayName,
                                memberRelation = member.relation,
                                callType = callType,
                                memberUsername = member.username
                            )
                        }
                    )

                    FamilyTab.CHATS -> ChatsTabContent(
                        members = members,
                        messagesState = messagesState,
                        selectedConversationId = selectedConversationId,
                        selectedConversationTitle = selectedConversationTitle,
                        onSelectConversation = { id, title ->
                            viewModel.selectConversation(id, title)
                        },
                        onSendMessage = { text, type ->
                            viewModel.sendMessage(text, type)
                        },
                        onStartCall = { name, rel, type, username ->
                            launchCallWithPermissions(name, rel, type, username)
                        },
                        onBackToFriends = { selectedTab = FamilyTab.FRIENDS }
                    )

                    FamilyTab.CALLS -> CallsTabContent(
                        members = members,
                        callsState = callsState,
                        onStartCall = { name, rel, type, username ->
                            launchCallWithPermissions(name, rel, type, username)
                        },
                        onBackToFriends = { selectedTab = FamilyTab.FRIENDS }
                    )

                    FamilyTab.UPDATES -> UpdatesTabContent(
                        updatesState = updatesState,
                        onPostUpdate = { title, content, cat ->
                            viewModel.postUpdate(title, content, cat)
                        },
                        onLikeUpdate = { viewModel.likeUpdate(it) },
                        onBackToFriends = { selectedTab = FamilyTab.FRIENDS }
                    )

                    FamilyTab.SETTINGS -> SettingsTabContent(
                        profile = profile,
                        googleEmail = googleEmail,
                        isSaving = isSavingProfile,
                        onSaveProfile = { user, display, status, family, notif ->
                            viewModel.saveUsername(
                                username = user,
                                displayName = display,
                                statusMessage = status,
                                familyName = family,
                                notificationsEnabled = notif
                            )
                        },
                        onSignOut = onSignOut,
                        onBackToFriends = { selectedTab = FamilyTab.FRIENDS }
                    )
                }
            }
        }

        // Incoming Call Overlay
        if (activeCall == null) {
            incomingCall?.let { incoming ->
                IncomingCallOverlay(
                    incomingSession = incoming,
                    onAccept = { acceptIncomingWithPermissions(incoming.callType) },
                    onReject = { viewModel.rejectIncomingCall() }
                )
            }
        }

        // Full-screen Active Call Overlay when in a voice or video call
        activeCall?.let { session ->
            ActiveCallOverlay(
                session = session,
                webRtcManager = webRtcManager,
                isProximityNear = isProximityNear,
                onToggleMute = { viewModel.toggleCallMute() },
                onToggleSpeaker = { viewModel.toggleCallSpeaker() },
                onToggleVideo = { viewModel.toggleCallVideo() },
                onSwitchCamera = { viewModel.switchCamera() },
                onEndCall = { duration -> viewModel.endCall(duration) },
                onDismissEndedCall = { viewModel.dismissEndedCall() }
            )
        }
    }
}
