package com.family.messenger.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RingVolume
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.family.messenger.calls.FamilyCallAudioEngine
import com.family.messenger.data.CallRecord
import com.family.messenger.data.CallSignal
import com.family.messenger.data.DataBackup
import com.family.messenger.data.FamilyUpdate
import com.family.messenger.data.PublicProfile
import com.family.messenger.data.UserProfile
import com.family.messenger.media.FamilyMediaManager
import com.family.messenger.notifications.FamilyNotificationManager
import com.google.firebase.Timestamp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

private val FamilyGreen = Color(0xFF167C63)

@Composable
fun CallsTabContent(
    currentUserId: String,
    directoryUsers: List<PublicProfile>,
    callsState: UiState<List<CallRecord>>,
    onStartCall: (memberName: String, memberRelation: String, callType: String, peerUid: String) -> Unit,
    onBackToChats: () -> Unit
) {
    BackHandler { onBackToChats() }

    val context = LocalContext.current
    var pendingCallRequest by remember { mutableStateOf<ActiveCallSession?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        pendingCallRequest?.let { req ->
            onStartCall(req.memberName, req.memberRelation, req.callType, req.peerUid)
            pendingCallRequest = null
        }
    }

    fun triggerCallWithPermissions(name: String, relation: String, callType: String, peerUid: String = "") {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (callType == "video") {
            needed.add(Manifest.permission.CAMERA)
        }
        val allGranted = needed.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (allGranted) {
            onStartCall(name, relation, callType, peerUid)
        } else {
            pendingCallRequest = ActiveCallSession(
                peerUid = peerUid,
                memberName = name,
                memberRelation = relation,
                callType = callType
            )
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    val otherUsers = remember(directoryUsers, currentUserId) {
        directoryUsers.filter { it.uid.isNotBlank() && it.uid != currentUserId }
    }
    val calls = (callsState as? UiState.Success)?.data ?: emptyList()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "اتصال مباشر بالمستخدمين المسجلين (${otherUsers.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (otherUsers.isEmpty()) {
            item {
                Text(
                    text = "لا يوجد مستخدمون آخرون مسجلون حالياً لإجراء مكالمة.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(otherUsers, key = { it.uid }) { user ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            UserAvatar(
                                displayName = user.displayName,
                                photoUrl = user.photoUrl,
                                size = 48.dp,
                                showOnlineBadge = true
                            )
                            Column {
                                Text(
                                    text = user.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = user.statusMessage.ifBlank { "مسجل وجاهز للاتصال" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(
                                onClick = {
                                    triggerCallWithPermissions(
                                        user.displayName,
                                        "مكالمة مباشرة",
                                        "voice",
                                        user.uid
                                    )
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(FamilyGreen.copy(alpha = 0.12f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Call,
                                    contentDescription = "اتصال صوتي مع ${user.displayName}",
                                    tint = FamilyGreen
                                )
                            }
                            IconButton(
                                onClick = {
                                    triggerCallWithPermissions(
                                        user.displayName,
                                        "مكالمة مباشرة",
                                        "video",
                                        user.uid
                                    )
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(FamilyGreen.copy(alpha = 0.12f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Videocam,
                                    contentDescription = "مكالمة فيديو مع ${user.displayName}",
                                    tint = FamilyGreen
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "سجل المكالمات الأخيرة (${calls.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (calls.isEmpty()) {
            item {
                Text(
                    text = "لا توجد مكالمات مسجلة بعد.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(calls, key = { it.id }) { call ->
                val timeStr = remember(call.createdAt) {
                    val ts = call.createdAt ?: Timestamp.now()
                    SimpleDateFormat("dd/MM hh:mm a", Locale.getDefault()).format(ts.toDate())
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (call.callType == "video") Icons.Default.Videocam else Icons.AutoMirrored.Filled.CallMade,
                            contentDescription = null,
                            tint = FamilyGreen,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = call.memberName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${if (call.callType == "video") "مكالمة فيديو" else "مكالمة صوتية"} • المدة: ${call.durationSeconds} ثانية • $timeStr",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                triggerCallWithPermissions(
                                    call.memberName,
                                    call.memberRelation,
                                    call.callType,
                                    call.peerUid
                                )
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Call,
                                contentDescription = "إعادة الاتصال",
                                tint = FamilyGreen
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun IncomingCallAlertBanner(
    signal: CallSignal,
    onAnswer: (CallSignal) -> Unit,
    onDecline: (CallSignal) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .testTag("incoming_call_banner"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0A3D30)),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                UserAvatar(
                    displayName = signal.callerName,
                    photoUrl = signal.callerPhoto.orEmpty(),
                    size = 54.dp,
                    showOnlineBadge = true
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = signal.callerName.ifBlank { "عضو العائلة" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = if (signal.callType == "video") "مكالمة فيديو واردة..." else "مكالمة صوتية واردة...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = { onAnswer(signal) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("answer_incoming_call_button")
                ) {
                    Icon(imageVector = Icons.Default.Call, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("رد على المكالمة", fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = { onDecline(signal) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("decline_incoming_call_button")
                ) {
                    Icon(imageVector = Icons.Default.CallEnd, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("رفض", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun ActiveCallOverlay(
    session: ActiveCallSession,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleVideo: () -> Unit,
    onEndCall: (Long) -> Unit
) {
    var secondsElapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(session) {
        secondsElapsed = 0L
        while (true) {
            delay(1000L)
            secondsElapsed += 1L
        }
    }

    BackHandler {
        onEndCall(secondsElapsed)
    }

    val mins = secondsElapsed / 60
    val secs = secondsElapsed % 60
    val timerFormatted = String.format(Locale.US, "%02d:%02d", mins, secs)
    val callAudioStatus by FamilyCallAudioEngine.callAudioStatus.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A3D30), Color(0xFF167C63), Color(0xFF072820))
                )
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 36.dp)
            ) {
                Surface(
                    color = Color.White.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = if (session.callType == "video") "مكالمة فيديو مشفرة" else "مكالمة صوتية مشفرة",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
                Spacer(modifier = Modifier.height(28.dp))
                Box(
                    modifier = Modifier
                        .size(116.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = session.memberName.take(1).ifBlank { "❤️" },
                        style = MaterialTheme.typography.displayMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = session.memberName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "${session.memberRelation} • $callAudioStatus ($timerFormatted)",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 32.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onToggleMute,
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(if (session.isMuted) Color.White else Color.White.copy(alpha = 0.2f))
                ) {
                    Icon(
                        imageVector = if (session.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                        contentDescription = "كتم الصوت",
                        tint = if (session.isMuted) Color.Black else Color.White
                    )
                }

                IconButton(
                    onClick = onToggleSpeaker,
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(if (session.isSpeakerOn) Color.White else Color.White.copy(alpha = 0.2f))
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "مكبر الصوت",
                        tint = if (session.isSpeakerOn) Color.Black else Color.White
                    )
                }

                if (session.callType == "video") {
                    IconButton(
                        onClick = onToggleVideo,
                        modifier = Modifier
                            .size(60.dp)
                            .clip(CircleShape)
                            .background(if (!session.isVideoEnabled) Color.White else Color.White.copy(alpha = 0.2f))
                    ) {
                        Icon(
                            imageVector = if (session.isVideoEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                            contentDescription = "الكاميرا",
                            tint = if (!session.isVideoEnabled) Color.Black else Color.White
                        )
                    }
                }

                IconButton(
                    onClick = { onEndCall(secondsElapsed) },
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFE53935))
                        .testTag("end_call_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.CallEnd,
                        contentDescription = "إنهاء المكالمة",
                        tint = Color.White,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun UpdatesTabContent(
    updatesState: UiState<List<FamilyUpdate>>,
    onPostUpdate: (title: String, content: String, category: String) -> Unit,
    onLikeUpdate: (FamilyUpdate) -> Unit,
    onBackToChats: () -> Unit
) {
    BackHandler { onBackToChats() }

    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("family_news") }

    val updates = (updatesState as? UiState.Success)?.data ?: emptyList()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            com.family.messenger.update.GitHubReleaseUpdateCard()
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "نشر خبر أو مناسبة جديدة",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = category == "family_news",
                            onClick = { category = "family_news" },
                            label = { Text("خبر عائلي") }
                        )
                        FilterChip(
                            selected = category == "occasion",
                            onClick = { category = "occasion" },
                            label = { Text("مناسبة سعيدة 🎉") }
                        )
                    }
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("عنوان الخبر أو المناسبة") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("update_title_input")
                    )
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text("التفاصيل...") },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("update_content_input")
                    )
                    Button(
                        onClick = {
                            onPostUpdate(title, content, category)
                            title = ""
                            content = ""
                        },
                        enabled = title.trim().isNotEmpty() && content.trim().isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = FamilyGreen),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("post_update_button")
                    ) {
                        Text("نشر التحديث")
                    }
                }
            }
        }

        item {
            Text(
                text = "المنشورات والتحديثات (${updates.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (updates.isEmpty()) {
            item {
                Text(
                    text = "لا توجد منشورات بعد.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(updates, key = { it.id }) { upd ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = upd.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                color = FamilyGreen.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = when (upd.category) {
                                        "occasion" -> "مناسبة 🎉"
                                        "release" -> "تحديث النظام"
                                        else -> "خبر عائلي"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FamilyGreen,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Text(
                            text = upd.content,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "بواسطة: ${upd.authorName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = { onLikeUpdate(upd) },
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Favorite,
                                    contentDescription = "إعجاب",
                                    tint = Color(0xFFD81B60),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("${upd.likesCount}")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsTabContent(
    currentUserId: String = "",
    profile: UserProfile?,
    googleDisplayName: String?,
    googleEmail: String?,
    googlePhotoUrl: String?,
    isSaving: Boolean,
    isCreatingBackup: Boolean = false,
    lastCreatedBackup: DataBackup? = null,
    onSaveProfile: (username: String, displayName: String, statusMessage: String, familyName: String, notificationsEnabled: Boolean) -> Unit,
    onUpdateProfilePhoto: (String) -> Unit = {},
    onRemoveProfilePhoto: () -> Unit = {},
    onUpdateSoundPreferences: (notificationSoundKey: String, callRingtoneKey: String) -> Unit = { _, _ -> },
    onCreateFullBackup: () -> Unit = {},
    onBannerMessage: (String) -> Unit = {},
    onSignOut: () -> Unit,
    onBackToChats: () -> Unit
) {
    BackHandler { onBackToChats() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val resolvedDisplayName = profile?.displayName?.ifBlank { googleDisplayName.orEmpty() }
        ?: googleDisplayName
        ?: ""
    val resolvedUsername = profile?.username?.ifBlank {
        googleEmail?.substringBefore("@") ?: resolvedDisplayName.replace(" ", "_").lowercase()
    } ?: ""

    var displayName by remember(resolvedDisplayName) { mutableStateOf(resolvedDisplayName) }
    var statusMessage by remember(profile?.statusMessage) {
        mutableStateOf(profile?.statusMessage ?: "متاح للعائلة ❤️")
    }
    var familyName by remember(profile?.familyName) {
        mutableStateOf(profile?.familyName ?: "Family ❤️")
    }
    var notificationsEnabled by remember(profile?.notificationsEnabled) {
        mutableStateOf(profile?.notificationsEnabled ?: true)
    }

    val effectivePhotoUrl = when {
        profile?.customPhotoRemoved == true -> ""
        !profile?.photoUrl.isNullOrBlank() -> profile!!.photoUrl
        else -> googlePhotoUrl.orEmpty()
    }

    var isUploadingAvatar by remember { mutableStateOf(false) }
    var pendingCameraAvatarFile by remember { mutableStateOf<File?>(null) }

    fun uploadNewAvatar(uri: Uri) {
        val uid = currentUserId.ifBlank { profile?.userId.orEmpty() }
        if (uid.isBlank()) return
        scope.launch {
            isUploadingAvatar = true
            FamilyMediaManager.uploadProfilePicture(context, uid, uri)
                .onSuccess { uploadedUrl ->
                    onUpdateProfilePhoto(uploadedUrl)
                }
                .onFailure { err ->
                    onBannerMessage(err.localizedMessage ?: "تعذر رفع الصورة الشخصية")
                }
            isUploadingAvatar = false
        }
    }

    val avatarGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            uploadNewAvatar(uri)
        }
    }

    val avatarCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val file = pendingCameraAvatarFile
        pendingCameraAvatarFile = null
        if (success && file != null && file.exists()) {
            uploadNewAvatar(Uri.fromFile(file))
        }
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val (file, uri) = FamilyMediaManager.createCameraPhotoCaptureFile(context)
            pendingCameraAvatarFile = file
            avatarCameraLauncher.launch(uri)
        } else {
            onBannerMessage("يلزم منح إذن الكاميرا لالتقاط صورة شخصية")
        }
    }

    var selectedNotifSound by remember(profile?.notificationSoundUri) {
        mutableStateOf(
            profile?.notificationSoundUri?.takeIf { it.isNotBlank() }
                ?: FamilyNotificationManager.getSelectedNotificationSoundKey(context)
        )
    }
    var selectedCallRingtone by remember(profile?.callRingtoneUri) {
        mutableStateOf(
            profile?.callRingtoneUri?.takeIf { it.isNotBlank() }
                ?: FamilyNotificationManager.getSelectedCallRingtoneKey(context)
        )
    }

    val systemNotifRingtonePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        }
        val key = pickedUri?.toString() ?: "SILENT"
        selectedNotifSound = key
        FamilyNotificationManager.saveSoundPreferences(context, selectedNotifSound, selectedCallRingtone)
        onUpdateSoundPreferences(selectedNotifSound, selectedCallRingtone)
    }

    val systemCallRingtonePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        }
        if (pickedUri != null) {
            selectedCallRingtone = pickedUri.toString()
            FamilyNotificationManager.saveSoundPreferences(context, selectedNotifSound, selectedCallRingtone)
            onUpdateSoundPreferences(selectedNotifSound, selectedCallRingtone)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Profile & Personalization Card (Upload, Change, Remove Profile Picture)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    UserAvatar(
                        displayName = displayName.ifBlank { "حسابي" },
                        photoUrl = effectivePhotoUrl,
                        size = 64.dp,
                        showOnlineBadge = true
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = FamilyGreen,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "الملف الشخصي والصورة الرمزية",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (!googleEmail.isNullOrBlank()) {
                            Text(
                                text = "البريد الخاص (لا يظهر للآخرين): $googleEmail",
                                style = MaterialTheme.typography.bodySmall,
                                color = FamilyGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Upload / Change / Remove Profile Picture buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            avatarGalleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !isSaving && !isUploadingAvatar,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("upload_profile_photo_button")
                    ) {
                        Icon(imageVector = Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("تغيير الصورة")
                    }

                    OutlinedButton(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                val (file, uri) = FamilyMediaManager.createCameraPhotoCaptureFile(context)
                                pendingCameraAvatarFile = file
                                avatarCameraLauncher.launch(uri)
                            } else {
                                cameraPermLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        enabled = !isSaving && !isUploadingAvatar,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("camera_profile_photo_button")
                    ) {
                        Icon(imageVector = Icons.Default.CameraAlt, contentDescription = "التقاط صورة شخصية", modifier = Modifier.size(18.dp))
                    }

                    if (effectivePhotoUrl.isNotBlank()) {
                        OutlinedButton(
                            onClick = { onRemoveProfilePhoto() },
                            enabled = !isSaving && !isUploadingAvatar,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("remove_profile_photo_button")
                        ) {
                            Icon(imageVector = Icons.Default.Delete, contentDescription = "إزالة الصورة الشخصية", modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("إزالة")
                        }
                    }
                }

                if (isUploadingAvatar) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = FamilyGreen, strokeWidth = 2.dp)
                        Text("جارٍ رفع وتحديث الصورة الشخصية...", style = MaterialTheme.typography.labelMedium, color = FamilyGreen)
                    }
                }

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("الاسم الظاهر للمستخدمين") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_display_name_input")
                )

                OutlinedTextField(
                    value = statusMessage,
                    onValueChange = { statusMessage = it },
                    label = { Text("الحالة الشخصية") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_status_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "تفعيل إشعارات الرسائل والمكالمات",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Switch(
                        checked = notificationsEnabled,
                        onCheckedChange = { notificationsEnabled = it }
                    )
                }

                Button(
                    onClick = {
                        FamilyNotificationManager.saveSoundPreferences(
                            context,
                            selectedNotifSound,
                            selectedCallRingtone
                        )
                        onSaveProfile(
                            resolvedUsername.ifBlank { displayName.trim().replace(" ", "_").lowercase() },
                            displayName.trim(),
                            statusMessage.trim(),
                            familyName.trim(),
                            notificationsEnabled
                        )
                    },
                    enabled = displayName.trim().isNotEmpty() && !isSaving,
                    colors = ButtonDefaults.buttonColors(containerColor = FamilyGreen),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("save_settings_button")
                ) {
                    Icon(imageVector = Icons.Default.Save, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("حفظ التعديلات")
                }
            }
        }

        // 2. Notification Sounds & Incoming Call Ringtones Customization Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        tint = FamilyGreen
                    )
                    Text(
                        text = "نغمات الإشعارات ورنين المكالمات",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "صوت إشعارات الرسائل: ${FamilyNotificationManager.formatSoundLabel(selectedNotifSound, isRingtone = false)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FamilyNotificationManager.notificationSoundOptions.forEach { option ->
                        FilterChip(
                            selected = selectedNotifSound == option.key,
                            onClick = {
                                selectedNotifSound = option.key
                                FamilyNotificationManager.saveSoundPreferences(
                                    context,
                                    selectedNotifSound,
                                    selectedCallRingtone
                                )
                                onUpdateSoundPreferences(selectedNotifSound, selectedCallRingtone)
                            },
                            label = { Text(option.labelAr) },
                            modifier = Modifier.testTag("notif_sound_chip_${option.key}")
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            FamilyNotificationManager.previewSound(
                                context,
                                selectedNotifSound,
                                isRingtone = false
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("preview_notification_sound_button")
                    ) {
                        Icon(imageVector = Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("معاينة صوت الإشعار")
                    }

                    OutlinedButton(
                        onClick = {
                            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "اختر نغمة إشعار الرسائل")
                            }
                            try {
                                systemNotifRingtonePicker.launch(intent)
                            } catch (_: Exception) {
                                onBannerMessage("مستعرض النغمات غير متاح في هذا الجهاز")
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("نغمة من الجهاز")
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "نغمة رنين المكالمات الواردة: ${FamilyNotificationManager.formatSoundLabel(selectedCallRingtone, isRingtone = true)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FamilyNotificationManager.callRingtoneOptions.forEach { option ->
                        FilterChip(
                            selected = selectedCallRingtone == option.key,
                            onClick = {
                                selectedCallRingtone = option.key
                                FamilyNotificationManager.saveSoundPreferences(
                                    context,
                                    selectedNotifSound,
                                    selectedCallRingtone
                                )
                                onUpdateSoundPreferences(selectedNotifSound, selectedCallRingtone)
                            },
                            label = { Text(option.labelAr) },
                            modifier = Modifier.testTag("call_ringtone_chip_${option.key}")
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            FamilyNotificationManager.previewSound(
                                context,
                                selectedCallRingtone,
                                isRingtone = true
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("preview_ringtone_button")
                    ) {
                        Icon(imageVector = Icons.Default.RingVolume, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("معاينة الرنين")
                    }

                    OutlinedButton(
                        onClick = {
                            FamilyNotificationManager.stopActiveRingtone()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("stop_ringtone_preview_button")
                    ) {
                        Text("إيقاف")
                    }

                    OutlinedButton(
                        onClick = {
                            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "اختر نغمة رنين المكالمات")
                            }
                            try {
                                systemCallRingtonePicker.launch(intent)
                            } catch (_: Exception) {
                                onBannerMessage("مستعرض النغمات غير متاح في هذا الجهاز")
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("رنين من الجهاز")
                    }
                }
            }
        }

        // 3. Data Protection & Full Cloud Backup Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Backup,
                        contentDescription = null,
                        tint = FamilyGreen
                    )
                    Text(
                        text = "حماية البيانات والنسخ الاحتياطي الكامل",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "بياناتك ومحادثاتك ومنشوراتك محمية دائماً ولا يتم حذف أي محتوى تلقائياً عند تسجيل الدخول أو التحديث. يمكنك إنشاء نسخة احتياطية سحابية كاملة لبياناتك في أي وقت.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (lastCreatedBackup != null) {
                    Surface(
                        color = FamilyGreen.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backup_status_card")
                    ) {
                        Text(
                            text = "آخر نسخة احتياطية محفوظة: ${lastCreatedBackup.id.take(12)} (${lastCreatedBackup.recordCount} عنصر)",
                            style = MaterialTheme.typography.labelMedium,
                            color = FamilyGreen,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Button(
                    onClick = onCreateFullBackup,
                    enabled = !isCreatingBackup,
                    colors = ButtonDefaults.buttonColors(containerColor = FamilyGreen),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("create_full_backup_button")
                ) {
                    if (isCreatingBackup) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    } else {
                        Icon(imageVector = Icons.Default.Backup, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("إنشاء نسخة احتياطية كاملة لبياناتي")
                }
            }
        }

        com.family.messenger.update.GitHubReleaseUpdateCard()

        OutlinedButton(
            onClick = onSignOut,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("sign_out_button")
        ) {
            Icon(imageVector = Icons.AutoMirrored.Filled.Logout, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("تسجيل الخروج من الحساب", fontWeight = FontWeight.Bold)
        }
    }
}
