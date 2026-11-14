package com.family.messenger.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import com.family.messenger.data.CallRecord
import com.family.messenger.data.FamilyMember
import com.family.messenger.data.FamilyUpdate
import com.family.messenger.data.UserProfile
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.delay

private val FamilyGreen = Color(0xFF167C63)

@Composable
fun CallsTabContent(
    members: List<FamilyMember>,
    callsState: UiState<List<CallRecord>>,
    onStartCall: (memberName: String, memberRelation: String, callType: String) -> Unit,
    onBackToFriends: () -> Unit
) {
    BackHandler { onBackToFriends() }

    val context = LocalContext.current
    var pendingCallRequest by remember { mutableStateOf<Triple<String, String, String>?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        pendingCallRequest?.let { (name, rel, type) ->
            onStartCall(name, rel, type)
            pendingCallRequest = null
        }
    }

    fun triggerCallWithPermissions(name: String, relation: String, callType: String) {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (callType == "video") {
            needed.add(Manifest.permission.CAMERA)
        }
        val allGranted = needed.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (allGranted) {
            onStartCall(name, relation, callType)
        } else {
            pendingCallRequest = Triple(name, relation, callType)
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    val approvedMembers = remember(members) { members.filter { it.status == "approved" } }
    val calls = (callsState as? UiState.Success)?.data ?: emptyList()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGreen.copy(alpha = 0.10f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "مكالمة عائلية جماعية سريعة",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = FamilyGreen
                    )
                    Text(
                        text = "تواصل صوتياً أو بالفيديو مع أفراد الأسرة المعتمدين بضغطة واحدة.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                triggerCallWithPermissions("مكالمة العائلة الجماعية", "العائلة ❤️", "voice")
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FamilyGreen),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("start_group_voice_call_button")
                        ) {
                            Icon(imageVector = Icons.Default.Call, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("اتصال صوتي")
                        }
                        Button(
                            onClick = {
                                triggerCallWithPermissions("مكالمة العائلة الجماعية", "العائلة ❤️", "video")
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F5A47)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("start_group_video_call_button")
                        ) {
                            Icon(imageVector = Icons.Default.Videocam, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("مكالمة فيديو")
                        }
                    }
                }
            }
        }

        if (approvedMembers.isNotEmpty()) {
            item {
                Text(
                    text = "اتصال مباشر بأفراد الأسرة",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(approvedMembers, key = { it.id }) { member ->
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = member.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${member.relation} • جاهز للاتصال",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(
                                onClick = {
                                    triggerCallWithPermissions(member.displayName, member.relation, "voice")
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(FamilyGreen.copy(alpha = 0.12f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Call,
                                    contentDescription = "اتصال صوتي مع ${member.displayName}",
                                    tint = FamilyGreen
                                )
                            }
                            IconButton(
                                onClick = {
                                    triggerCallWithPermissions(member.displayName, member.relation, "video")
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(FamilyGreen.copy(alpha = 0.12f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Videocam,
                                    contentDescription = "مكالمة فيديو مع ${member.displayName}",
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
                    text = "لا توجد مكالمات مسجلة بعد. ابدأ أول مكالمة عائلية الآن!",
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
                                text = "${call.memberName} (${call.memberRelation})",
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
                                triggerCallWithPermissions(call.memberName, call.memberRelation, call.callType)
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
                        text = if (session.callType == "video") "مكالمة فيديو عائلية مشفرة" else "مكالمة صوتية عائلية مشفرة",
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
                    text = "${session.memberRelation} • متصل ($timerFormatted)",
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
    onBackToFriends: () -> Unit
) {
    BackHandler { onBackToFriends() }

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
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = FamilyGreen.copy(alpha = 0.10f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = FamilyGreen,
                        modifier = Modifier.size(36.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Family ❤️ — الإصدار 1.0.0",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = FamilyGreen
                        )
                        Text(
                            text = "التطبيق محدّث لأعلى إصدار ويعمل بكامل الخصائص (حساب Google + قاعدة بيانات Firestore السحابية).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = FamilyGreen
                    )
                }
            }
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
                        text = "نشر خبر أو مناسبة عائلية جديدة",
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
                        Text("نشر في حائط العائلة")
                    }
                }
            }
        }

        item {
            Text(
                text = "تحديثات وأخبار العائلة (${updates.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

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

@Composable
fun SettingsTabContent(
    profile: UserProfile?,
    googleEmail: String?,
    isSaving: Boolean,
    onSaveProfile: (username: String, displayName: String, statusMessage: String, familyName: String, notificationsEnabled: Boolean) -> Unit,
    onSignOut: () -> Unit,
    onBackToFriends: () -> Unit
) {
    BackHandler { onBackToFriends() }

    var username by remember(profile?.username) { mutableStateOf(profile?.username ?: "") }
    var displayName by remember(profile?.displayName) { mutableStateOf(profile?.displayName ?: "") }
    var statusMessage by remember(profile?.statusMessage) { mutableStateOf(profile?.statusMessage ?: "متاح للعائلة ❤️") }
    var familyName by remember(profile?.familyName) { mutableStateOf(profile?.familyName ?: "عائلتي ❤️") }
    var notificationsEnabled by remember(profile?.notificationsEnabled) {
        mutableStateOf(profile?.notificationsEnabled ?: true)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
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
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = FamilyGreen
                    )
                    Text(
                        text = "حساب Google المرتبط والملف الشخصي",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (!googleEmail.isNullOrBlank()) {
                    Text(
                        text = "البريد المرتبط: $googleEmail",
                        style = MaterialTheme.typography.bodyMedium,
                        color = FamilyGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("اسم المستخدم (Username)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_username_input")
                )

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("الاسم الظاهر للعائلة") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = statusMessage,
                    onValueChange = { statusMessage = it },
                    label = { Text("الحالة الشخصية") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = familyName,
                    onValueChange = { familyName = it },
                    label = { Text("اسم مجموعة الأسرة") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "تفعيل إشعارات الرسائل والمكالمات العائلية",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Switch(
                        checked = notificationsEnabled,
                        onCheckedChange = { notificationsEnabled = it }
                    )
                }

                Button(
                    onClick = {
                        onSaveProfile(username, displayName, statusMessage, familyName, notificationsEnabled)
                    },
                    enabled = username.trim().length >= 2 && !isSaving,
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
