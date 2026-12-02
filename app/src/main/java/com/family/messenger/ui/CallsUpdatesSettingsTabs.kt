package com.family.messenger.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallMade
import androidx.compose.material.icons.filled.CallMissed
import androidx.compose.material.icons.filled.CallReceived
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RingVolume
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.family.messenger.data.CallRecord
import com.family.messenger.data.FamilyUpdate
import com.family.messenger.data.FirestoreUiState
import com.family.messenger.data.PublicProfile
import com.family.messenger.data.UserProfile
import com.family.messenger.notifications.FamilyNotificationManager
import com.family.messenger.update.GitHubReleaseUpdateCard
import java.text.SimpleDateFormat
import java.util.Locale

private val PrimaryTeal = Color(0xFF167C63)
private val SoftBg = Color(0xFFF3F8F6)

@Composable
fun CallsTabContent(
    directoryState: FirestoreUiState<List<PublicProfile>>,
    callsState: FirestoreUiState<List<CallRecord>>,
    onStartVoiceCall: (peerUid: String, name: String) -> Unit,
    onStartVideoCall: (peerUid: String, name: String) -> Unit
) {
    val users = (directoryState as? FirestoreUiState.Success)?.data.orEmpty()
    val calls = (callsState as? FirestoreUiState.Success)?.data.orEmpty()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SoftBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "اتصال مباشر بالأهل والأصدقاء",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (users.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "سيظهر هنا جميع المستخدمين المسجلين لإجراء مكالمات صوتية وفيديو مباشرة بجودة عالية HD.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(users, key = { "call_peer_${it.uid}" }) { user ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        UserAvatar(name = user.displayName, photoUrl = user.photoUrl, size = 48.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = user.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = user.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onStartVoiceCall(user.uid, user.displayName) },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(PrimaryTeal.copy(alpha = 0.14f))
                                .testTag("call_voice_${user.uid}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Call,
                                contentDescription = "مكالمة صوتية",
                                tint = PrimaryTeal
                            )
                        }
                        IconButton(
                            onClick = { onStartVideoCall(user.uid, user.displayName) },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(PrimaryTeal.copy(alpha = 0.14f))
                                .testTag("call_video_${user.uid}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Videocam,
                                contentDescription = "مكالمة فيديو",
                                tint = PrimaryTeal
                            )
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "سجل المكالمات",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (calls.isEmpty()) {
            item {
                Text(
                    text = "لا توجد مكالمات مسجلة حتى الآن.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(calls, key = { it.id }) { record ->
                val directionIcon = when (record.direction) {
                    "incoming" -> Icons.Default.CallReceived
                    "missed" -> Icons.Default.CallMissed
                    else -> Icons.Default.CallMade
                }
                val directionColor = if (record.direction == "missed") Color(0xFFE53935) else PrimaryTeal
                val mins = record.durationSeconds / 60
                val secs = record.durationSeconds % 60
                val durationLabel = "%02d:%02d".format(mins, secs)

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(directionColor.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = directionIcon,
                                contentDescription = null,
                                tint = directionColor
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = record.memberName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${if (record.callType == "video") "فيديو" else "صوتية"} • المدة: $durationLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (record.peerUid.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    if (record.callType == "video") {
                                        onStartVideoCall(record.peerUid, record.memberName)
                                    } else {
                                        onStartVoiceCall(record.peerUid, record.memberName)
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (record.callType == "video") Icons.Default.Videocam else Icons.Default.Call,
                                    contentDescription = "إعادة الاتصال",
                                    tint = PrimaryTeal
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun UpdatesTabContent(
    updatesState: FirestoreUiState<List<FamilyUpdate>>,
    onPostUpdate: (title: String, content: String, category: String) -> Unit,
    onLikeUpdate: (FamilyUpdate) -> Unit
) {
    var showNewUpdateDialog by remember { mutableStateOf(false) }
    val updates = (updatesState as? FirestoreUiState.Success)?.data.orEmpty()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SoftBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            GitHubReleaseUpdateCard()
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "أخبار ومناسبات العائلة",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Button(
                    onClick = { showNewUpdateDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryTeal),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("new_family_update_button")
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("نشر خبر")
                }
            }
        }

        if (updates.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "شارك أخبار العائلة ومناسباتها السعيدة هنا ليراها الجميع فورياً.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(updates, key = { it.id }) { upd ->
                val dateLabel = upd.createdAt?.toDate()?.let {
                    SimpleDateFormat("dd MMM • hh:mm a", Locale("ar")).format(it)
                }.orEmpty()
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = upd.authorName,
                                style = MaterialTheme.typography.labelLarge,
                                color = PrimaryTeal,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = dateLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = upd.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = upd.content,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TextButton(onClick = { onLikeUpdate(upd) }) {
                                Icon(
                                    imageVector = Icons.Default.Favorite,
                                    contentDescription = "إعجاب",
                                    tint = Color(0xFFE53935),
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

    if (showNewUpdateDialog) {
        var title by remember { mutableStateOf("") }
        var content by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("family_news") }

        AlertDialog(
            onDismissRequest = { showNewUpdateDialog = false },
            title = { Text("نشر خبر عائلي جديد", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("العنوان") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text("التفاصيل") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = category == "family_news",
                            onClick = { category = "family_news" },
                            label = { Text("أخبار") }
                        )
                        FilterChip(
                            selected = category == "occasion",
                            onClick = { category = "occasion" },
                            label = { Text("مناسبة") }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank() && content.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryTeal),
                    onClick = {
                        onPostUpdate(title, content, category)
                        showNewUpdateDialog = false
                    }
                ) {
                    Text("نشر")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewUpdateDialog = false }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
fun SettingsTabContent(
    profile: UserProfile,
    isSaving: Boolean,
    isBackingUp: Boolean,
    onSaveSettings: (
        displayName: String,
        statusMessage: String,
        familyName: String,
        notificationsEnabled: Boolean,
        notificationSoundUri: String,
        callRingtoneUri: String
    ) -> Unit,
    onUploadProfilePhoto: (Uri) -> Unit,
    onRemoveProfilePhoto: () -> Unit,
    onCreateBackup: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    var displayName by remember(profile.displayName) { mutableStateOf(profile.displayName) }
    var statusMessage by remember(profile.statusMessage) { mutableStateOf(profile.statusMessage) }
    var familyName by remember(profile.familyName) { mutableStateOf(profile.familyName) }
    var notificationsEnabled by remember(profile.notificationsEnabled) {
        mutableStateOf(profile.notificationsEnabled)
    }
    var selectedNotificationSound by remember(profile.notificationSoundUri) {
        mutableStateOf(
            profile.notificationSoundUri.ifBlank {
                FamilyNotificationManager.getSelectedNotificationSoundKey(context)
            }
        )
    }
    var selectedCallRingtone by remember(profile.callRingtoneUri) {
        mutableStateOf(
            profile.callRingtoneUri.ifBlank {
                FamilyNotificationManager.getSelectedCallRingtoneKey(context)
            }
        )
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onUploadProfilePhoto(uri)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SoftBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Profile Photo Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    UserAvatar(
                        name = profile.displayName,
                        photoUrl = profile.photoUrl,
                        size = 92.dp
                    )
                    Text(
                        text = profile.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    if (profile.email.isNotBlank()) {
                        Text(
                            text = profile.email,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isSaving,
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryTeal),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.testTag("change_profile_photo_button")
                        ) {
                            Icon(imageVector = Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("تغيير الصورة")
                        }
                        if (profile.photoUrl.isNotBlank()) {
                            OutlinedButton(
                                onClick = onRemoveProfilePhoto,
                                enabled = !isSaving,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.testTag("remove_profile_photo_button")
                            ) {
                                Icon(imageVector = Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("حذف")
                            }
                        }
                    }
                }
            }
        }

        // Profile Details & Notification Sounds
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "بيانات الحساب والتنبيهات",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text("الاسم الظاهر للجميع") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = statusMessage,
                        onValueChange = { statusMessage = it },
                        label = { Text("الحالة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = familyName,
                        onValueChange = { familyName = it },
                        label = { Text("اسم العائلة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(imageVector = Icons.Default.NotificationsActive, contentDescription = null, tint = PrimaryTeal)
                            Text("تفعيل إشعارات الرسائل والمكالمات")
                        }
                        Switch(
                            checked = notificationsEnabled,
                            onCheckedChange = { notificationsEnabled = it }
                        )
                    }

                    Text(
                        text = "نغمة إشعارات الرسائل",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    FamilyNotificationManager.notificationSoundPresets.forEach { preset ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = selectedNotificationSound == preset.key,
                                    onClick = { selectedNotificationSound = preset.key }
                                )
                                Text(preset.titleArabic, style = MaterialTheme.typography.bodyMedium)
                            }
                            IconButton(
                                onClick = {
                                    FamilyNotificationManager.previewSound(context, preset.key, isCall = false)
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "معاينة النغمة",
                                    tint = PrimaryTeal
                                )
                            }
                        }
                    }

                    Text(
                        text = "نغمة رنين المكالمات الواردة",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    FamilyNotificationManager.callRingtonePresets.forEach { preset ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = selectedCallRingtone == preset.key,
                                    onClick = { selectedCallRingtone = preset.key }
                                )
                                Text(preset.titleArabic, style = MaterialTheme.typography.bodyMedium)
                            }
                            IconButton(
                                onClick = {
                                    FamilyNotificationManager.previewSound(context, preset.key, isCall = true)
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RingVolume,
                                    contentDescription = "معاينة الرنين",
                                    tint = PrimaryTeal
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            onSaveSettings(
                                displayName,
                                statusMessage,
                                familyName,
                                notificationsEnabled,
                                selectedNotificationSound,
                                selectedCallRingtone
                            )
                        },
                        enabled = !isSaving,
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryTeal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("save_settings_button")
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Icon(imageVector = Icons.Default.Save, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("حفظ الإعدادات", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Data Protection & Manual Full Backup Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "حماية البيانات والنسخ الاحتياطي",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "لا يقوم تطبيق Family بحذف بياناتك تلقائياً أبداً. يمكنك إنشاء نسخة احتياطية كاملة لمحادثاتك وسجل مكالماتك في السحابة في أي وقت.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = onCreateBackup,
                        enabled = !isBackingUp,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("create_backup_button")
                    ) {
                        if (isBackingUp) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(imageVector = Icons.Default.Backup, contentDescription = null, tint = PrimaryTeal)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("إنشاء نسخة احتياطية الآن")
                        }
                    }
                }
            }
        }

        // Sign Out
        item {
            Surface(
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Logout,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "تسجيل الخروج",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
