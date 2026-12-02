package com.family.messenger.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.family.messenger.data.Conversation
import com.family.messenger.data.DirectMessage
import com.family.messenger.data.FirestoreUiState
import com.family.messenger.data.PublicProfile
import com.family.messenger.media.FamilyMediaManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val PrimaryTeal = Color(0xFF167C63)
private val SoftBg = Color(0xFFF3F8F6)

@Composable
fun UserAvatar(
    name: String,
    photoUrl: String,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier
) {
    val decodedBitmap = remember(photoUrl) {
        if (photoUrl.startsWith("data:image/")) {
            FamilyMediaManager.decodeBase64BitmapIfDataUri(photoUrl)
        } else {
            null
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(PrimaryTeal.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        when {
            decodedBitmap != null -> {
                Image(
                    bitmap = decodedBitmap.asImageBitmap(),
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            photoUrl.startsWith("http://") || photoUrl.startsWith("https://") -> {
                AsyncImage(
                    model = photoUrl,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            else -> {
                Text(
                    text = name.trim().take(1).ifBlank { "ف" }.uppercase(),
                    color = PrimaryTeal,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun ChatsTabContent(
    currentUid: String,
    directoryState: FirestoreUiState<List<PublicProfile>>,
    conversationsState: FirestoreUiState<List<Conversation>>,
    onOpenPeerConversation: (PublicProfile) -> Unit,
    onOpenConversation: (Conversation) -> Unit,
    onStartVoiceCall: (peerUid: String, name: String) -> Unit,
    onStartVideoCall: (peerUid: String, name: String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }

    val allUsers = (directoryState as? FirestoreUiState.Success)?.data.orEmpty()
    val filteredUsers = remember(allUsers, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) allUsers else allUsers.filter {
            it.displayName.lowercase().contains(q) || it.statusMessage.lowercase().contains(q)
        }
    }

    val allConversations = (conversationsState as? FirestoreUiState.Success)?.data.orEmpty()
    val filteredConversations = remember(allConversations, searchQuery, currentUid) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) allConversations else allConversations.filter {
            it.peerName(currentUid).lowercase().contains(q) || it.lastMessage.lowercase().contains(q)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SoftBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("ابحث عن أي شخص مسجل أو محادثة...") },
                leadingIcon = {
                    Icon(imageVector = Icons.Default.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "مسح البحث")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("chats_search_input")
            )
        }

        // Registered Users Directory Strip (Immediate access to every signed-in Google user)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "المستخدمون المسجلون (${filteredUsers.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "اضغط لبدء محادثة فورية",
                        style = MaterialTheme.typography.labelSmall,
                        color = PrimaryTeal
                    )
                }

                when (directoryState) {
                    FirestoreUiState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), color = PrimaryTeal)
                        }
                    }
                    is FirestoreUiState.Error -> {
                        Text(
                            text = directoryState.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    is FirestoreUiState.Success -> {
                        if (filteredUsers.isEmpty()) {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.White),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "سيظهر هنا كل شخص يسجل دخوله بحساب Google تلقائياً وفوراً لبدء المحادثة والمكالمات معه.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        } else {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(vertical = 4.dp)
                            ) {
                                items(filteredUsers, key = { it.uid }) { user ->
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .width(78.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable { onOpenPeerConversation(user) }
                                            .padding(vertical = 6.dp, horizontal = 4.dp)
                                            .testTag("directory_user_${user.uid}")
                                    ) {
                                        UserAvatar(
                                            name = user.displayName,
                                            photoUrl = user.photoUrl,
                                            size = 58.dp
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = user.displayName,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Active Private 1-to-1 Conversations
        item {
            Text(
                text = "المحادثات الخاصة",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        when (conversationsState) {
            FirestoreUiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = PrimaryTeal)
                    }
                }
            }
            is FirestoreUiState.Error -> {
                item {
                    Text(
                        text = conversationsState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            is FirestoreUiState.Success -> {
                if (filteredConversations.isEmpty()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "لا توجد محادثات خاصة بعد",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "اختر أي شخص من قائمة المستخدمين المسجلين بالأعلى لبدء محادثة خاصة حقيقية في الوقت الفعلي.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    items(filteredConversations, key = { it.conversationId.ifBlank { it.id } }) { conv ->
                        val peerUid = conv.peerUid(currentUid)
                        val peerName = conv.peerName(currentUid)
                        val peerPhoto = conv.peerPhoto(currentUid)
                        val timeStr = conv.lastMessageAt?.toDate()?.let { formatShortTime(it) }.orEmpty()

                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenConversation(conv) }
                                .testTag("conversation_card_${conv.conversationId.ifBlank { conv.id }}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                UserAvatar(name = peerName, photoUrl = peerPhoto, size = 54.dp)

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = peerName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (timeStr.isNotBlank()) {
                                            Text(
                                                text = timeStr,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = conv.lastMessage.ifBlank { "ابدأ المحادثة الآن..." },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(
                                    onClick = { onStartVoiceCall(peerUid, peerName) },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Call,
                                        contentDescription = "مكالمة صوتية",
                                        tint = PrimaryTeal
                                    )
                                }
                                IconButton(
                                    onClick = { onStartVideoCall(peerUid, peerName) },
                                    modifier = Modifier.size(40.dp)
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
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivateConversationScreen(
    currentUid: String,
    conversation: Conversation,
    messagesState: FirestoreUiState<List<DirectMessage>>,
    isUploadingMedia: Boolean,
    onBack: () -> Unit,
    onSendText: (String) -> Unit,
    onSendHeart: () -> Unit,
    onSendAttachmentUri: (Uri, String?) -> Unit,
    onSendVoiceNote: (java.io.File, Long) -> Unit,
    onStartVoiceCall: (peerUid: String, peerName: String) -> Unit,
    onStartVideoCall: (peerUid: String, peerName: String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val peerUid = conversation.peerUid(currentUid)
    val peerName = conversation.peerName(currentUid)
    val peerPhoto = conversation.peerPhoto(currentUid)

    var messageInput by remember { mutableStateOf("") }
    var showAttachTray by remember { mutableStateOf(false) }
    var pendingCameraPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCameraVideoUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCameraAction by remember { mutableStateOf<String?>(null) }
    var isRecordingVoice by remember { mutableStateOf(false) }
    var recordingElapsedMs by remember { mutableLongStateOf(0L) }

    val playingMessageId by FamilyMediaManager.playingMessageId.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    val messages = (messagesState as? FirestoreUiState.Success)?.data.orEmpty()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    LaunchedEffect(isRecordingVoice) {
        if (isRecordingVoice) {
            recordingElapsedMs = 0L
            while (isRecordingVoice) {
                delay(250L)
                recordingElapsedMs += 250L
            }
        }
    }

    // Zero-permission Android Photo Picker for images & videos (Play Policy compliant)
    val visualMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            showAttachTray = false
            onSendAttachmentUri(uri, null)
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            showAttachTray = false
            onSendAttachmentUri(uri, "file")
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraPhotoUri
        pendingCameraPhotoUri = null
        if (success && uri != null) {
            showAttachTray = false
            onSendAttachmentUri(uri, "image")
        }
    }

    val captureVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        val uri = pendingCameraVideoUri
        pendingCameraVideoUri = null
        if (success && uri != null) {
            showAttachTray = false
            onSendAttachmentUri(uri, "video")
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingCameraAction
        pendingCameraAction = null
        if (granted) {
            if (action == "photo") {
                val uri = FamilyMediaManager.createCameraImageUri(context)
                pendingCameraPhotoUri = uri
                takePictureLauncher.launch(uri)
            } else if (action == "video") {
                val uri = FamilyMediaManager.createCameraVideoUri(context)
                pendingCameraVideoUri = uri
                captureVideoLauncher.launch(uri)
            }
        } else {
            onShowMessage("يلزم منح إذن الكاميرا لالتقاط الصور أو تسجيل الفيديو")
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val started = FamilyMediaManager.startVoiceNoteRecording(context)
            if (started.isSuccess) {
                isRecordingVoice = true
            } else {
                onShowMessage("تعذر بدء تسجيل الرسالة الصوتية")
            }
        } else {
            onShowMessage("يلزم منح إذن الميكروفون لتسجيل الرسائل الصوتية")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = PrimaryTeal,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("chat_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع"
                        )
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        UserAvatar(name = peerName, photoUrl = peerPhoto, size = 38.dp)
                        Column {
                            Text(
                                text = peerName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "محادثة خاصة فورية",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onStartVoiceCall(peerUid, peerName) },
                        modifier = Modifier.testTag("chat_voice_call_button")
                    ) {
                        Icon(imageVector = Icons.Default.Call, contentDescription = "مكالمة صوتية")
                    }
                    IconButton(
                        onClick = { onStartVideoCall(peerUid, peerName) },
                        modifier = Modifier.testTag("chat_video_call_button")
                    ) {
                        Icon(imageVector = Icons.Default.Videocam, contentDescription = "مكالمة فيديو")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .background(SoftBg)
        ) {
            if (isUploadingMedia) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = PrimaryTeal
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (messages.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "ابدأ المحادثة مع $peerName الآن 👋",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(messages, key = { it.id.ifBlank { it.messageId } }) { msg ->
                        val isMine = msg.senderId == currentUid
                        DirectMessageBubble(
                            message = msg,
                            isMine = isMine,
                            isPlayingAudio = playingMessageId == msg.id,
                            onToggleVoicePlay = {
                                scope.launch {
                                    FamilyMediaManager.toggleVoiceNotePlayback(
                                        context = context,
                                        messageId = msg.id,
                                        mediaUrl = msg.mediaUrl
                                    ).onFailure {
                                        onShowMessage("تعذر تشغيل الرسالة الصوتية")
                                    }
                                }
                            },
                            onOpenAttachment = {
                                scope.launch {
                                    FamilyMediaManager.downloadAndOpenAttachment(
                                        context = context,
                                        mediaUrl = msg.mediaUrl,
                                        fileName = msg.mediaFileName,
                                        mimeType = msg.mediaMimeType
                                    ).onFailure {
                                        onShowMessage("تعذر فتح المرفق")
                                    }
                                }
                            }
                        )
                    }
                }
            }

            if (showAttachTray) {
                Surface(
                    color = Color.White,
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        AttachOptionButton(
                            icon = Icons.Default.PhotoLibrary,
                            label = "صور/فيديو",
                            onClick = {
                                visualMediaPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            }
                        )
                        AttachOptionButton(
                            icon = Icons.Default.CameraAlt,
                            label = "التقاط صورة",
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    val uri = FamilyMediaManager.createCameraImageUri(context)
                                    pendingCameraPhotoUri = uri
                                    takePictureLauncher.launch(uri)
                                } else {
                                    pendingCameraAction = "photo"
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            }
                        )
                        AttachOptionButton(
                            icon = Icons.Default.Videocam,
                            label = "تسجيل فيديو",
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    val uri = FamilyMediaManager.createCameraVideoUri(context)
                                    pendingCameraVideoUri = uri
                                    captureVideoLauncher.launch(uri)
                                } else {
                                    pendingCameraAction = "video"
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            }
                        )
                        AttachOptionButton(
                            icon = Icons.AutoMirrored.Filled.InsertDriveFile,
                            label = "ملف",
                            onClick = { filePickerLauncher.launch(arrayOf("*/*")) }
                        )
                    }
                }
            }

            // Voice recording active banner OR text composer
            Surface(
                color = Color.White,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isRecordingVoice) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = {
                                FamilyMediaManager.cancelVoiceNoteRecording()
                                isRecordingVoice = false
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "إلغاء التسجيل",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            text = "جاري التسجيل... ${FamilyMediaManager.formatDuration(recordingElapsedMs)}",
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = {
                                isRecordingVoice = false
                                val recorded = FamilyMediaManager.stopVoiceNoteRecording()
                                if (recorded != null) {
                                    onSendVoiceNote(recorded.first, recorded.second)
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(PrimaryTeal)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "إرسال الرسالة الصوتية",
                                tint = Color.White
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = { showAttachTray = !showAttachTray },
                            modifier = Modifier.testTag("chat_attach_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.AttachFile,
                                contentDescription = "إرفاق وسائط أو ملف",
                                tint = PrimaryTeal
                            )
                        }

                        OutlinedTextField(
                            value = messageInput,
                            onValueChange = { messageInput = it },
                            placeholder = { Text("اكتب رسالتك...") },
                            maxLines = 4,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("chat_message_input")
                        )

                        if (messageInput.isBlank()) {
                            IconButton(
                                onClick = onSendHeart,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Favorite,
                                    contentDescription = "إرسال قلب",
                                    tint = Color(0xFFE53935)
                                )
                            }
                            IconButton(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        val started = FamilyMediaManager.startVoiceNoteRecording(context)
                                        if (started.isSuccess) {
                                            isRecordingVoice = true
                                        } else {
                                            onShowMessage("تعذر تشغيل المسجل الصوتي")
                                        }
                                    } else {
                                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(PrimaryTeal)
                                    .testTag("chat_voice_record_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Mic,
                                    contentDescription = "تسجيل رسالة صوتية",
                                    tint = Color.White
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    val toSend = messageInput.trim()
                                    if (toSend.isNotBlank()) {
                                        messageInput = ""
                                        onSendText(toSend)
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(PrimaryTeal)
                                    .testTag("chat_send_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "إرسال",
                                    tint = Color.White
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
private fun AttachOptionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(PrimaryTeal.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = PrimaryTeal)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun DirectMessageBubble(
    message: DirectMessage,
    isMine: Boolean,
    isPlayingAudio: Boolean,
    onToggleVoicePlay: () -> Unit,
    onOpenAttachment: () -> Unit
) {
    val bubbleColor = if (isMine) PrimaryTeal else Color.White
    val contentColor = if (isMine) Color.White else Color(0xFF1A1C1B)
    val alignment = if (isMine) Alignment.End else Alignment.Start
    val timeText = message.createdAt?.toDate()?.let { formatShortTime(it) }.orEmpty()

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = alignment
    ) {
        Surface(
            color = bubbleColor,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isMine) 18.dp else 4.dp,
                bottomEnd = if (isMine) 4.dp else 18.dp
            ),
            shadowElevation = 1.dp,
            modifier = Modifier.widthIn(max = 290.dp)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when (message.messageType) {
                    "image" -> {
                        val inlineBmp = remember(message.mediaUrl) {
                            FamilyMediaManager.decodeBase64BitmapIfDataUri(message.mediaUrl)
                        }
                        if (inlineBmp != null) {
                            Image(
                                bitmap = inlineBmp.asImageBitmap(),
                                contentDescription = message.mediaFileName.ifBlank { "صورة مرفقة" },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(onClick = onOpenAttachment)
                            )
                        } else if (message.mediaUrl.isNotBlank()) {
                            AsyncImage(
                                model = message.mediaUrl,
                                contentDescription = message.mediaFileName.ifBlank { "صورة مرفقة" },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(onClick = onOpenAttachment)
                            )
                        }
                        if (message.text.isNotBlank()) {
                            Text(text = message.text, color = contentColor)
                        }
                    }
                    "audio" -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = onToggleVoicePlay,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(contentColor.copy(alpha = 0.16f))
                            ) {
                                Icon(
                                    imageVector = if (isPlayingAudio) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlayingAudio) "إيقاف مؤقت" else "تشغيل الرسالة الصوتية",
                                    tint = contentColor
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "رسالة صوتية",
                                    color = contentColor,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = FamilyMediaManager.formatDuration(message.mediaDurationMs),
                                    color = contentColor.copy(alpha = 0.8f),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            IconButton(onClick = onOpenAttachment) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = "تنزيل الصوت",
                                    tint = contentColor
                                )
                            }
                        }
                    }
                    "video", "file" -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(contentColor.copy(alpha = 0.12f))
                                .clickable(onClick = onOpenAttachment)
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (message.messageType == "video") Icons.Default.Videocam else Icons.AutoMirrored.Filled.InsertDriveFile,
                                contentDescription = null,
                                tint = contentColor
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = message.mediaFileName.ifBlank { message.text },
                                    color = contentColor,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (message.messageType == "video") "اضغط لتشغيل/تنزيل الفيديو" else "اضغط لفتح الملف",
                                    color = contentColor.copy(alpha = 0.8f),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "تنزيل",
                                tint = contentColor
                            )
                        }
                    }
                    else -> {
                        Text(
                            text = message.text,
                            color = contentColor,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }

                if (timeText.isNotBlank()) {
                    Text(
                        text = timeText,
                        color = contentColor.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(Alignment.End)
                    )
                }
            }
        }
    }
}

private fun formatShortTime(date: Date): String {
    return SimpleDateFormat("hh:mm a", Locale("ar")).format(date)
}
