package com.family.messenger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.family.messenger.data.Conversation
import com.family.messenger.data.DirectMessage
import com.family.messenger.data.PublicProfile
import com.family.messenger.data.UserProfile
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

private val FamilyGreen = Color(0xFF167C63)

@Composable
fun UserAvatar(
    displayName: String,
    photoUrl: String,
    size: Dp = 52.dp,
    showOnlineBadge: Boolean = false
) {
    Box(contentAlignment = Alignment.BottomEnd) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(FamilyGreen.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = displayName.trim().take(1).ifBlank { "ع" }.uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = FamilyGreen
            )
            if (photoUrl.isNotBlank()) {
                AsyncImage(
                    model = photoUrl,
                    contentDescription = displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                )
            }
        }
        if (showOnlineBadge) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF2E7D32))
            )
        }
    }
}

@Composable
fun FriendsTabContent(
    currentUserId: String,
    profile: UserProfile?,
    directoryState: UiState<List<PublicProfile>>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSelectUserForChat: (PublicProfile) -> Unit,
    onStartCallWithUser: (PublicProfile, String) -> Unit
) {
    val allUsers = (directoryState as? UiState.Success)?.data ?: emptyList()
    val otherUsers = remember(allUsers, currentUserId) {
        allUsers.filter { it.uid.isNotBlank() && it.uid != currentUserId }
    }
    val filteredUsers = remember(otherUsers, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            otherUsers
        } else {
            otherUsers.filter { user ->
                user.displayName.contains(q, ignoreCase = true) ||
                    user.statusMessage.contains(q, ignoreCase = true)
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("directory_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = FamilyGreen.copy(alpha = 0.10f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        UserAvatar(
                            displayName = profile?.displayName ?: "أنا",
                            photoUrl = profile?.photoUrl.orEmpty(),
                            size = 54.dp,
                            showOnlineBadge = true
                        )
                        Column {
                            Text(
                                text = profile?.displayName?.ifBlank { "حسابي" } ?: "حسابي",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = FamilyGreen
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = profile?.statusMessage ?: "مسجل ومتصل عبر Google ✓",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Surface(
                        color = FamilyGreen,
                        shape = RoundedCornerShape(50)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${otherUsers.size + 1} مسجلين",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                label = { Text("ابحث بالاسم عن أي مستخدم مسجل...") },
                placeholder = { Text("اكتب الاسم للبحث الفوري") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "بحث"
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "مسح البحث"
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("directory_search_input")
            )
        }

        item {
            Text(
                text = "المستخدمون المسجلون في التطبيق (${filteredUsers.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        when (directoryState) {
            is UiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = FamilyGreen)
                    }
                }
            }

            is UiState.Error -> {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = directoryState.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            is UiState.Success -> {
                if (filteredUsers.isEmpty()) {
                    item {
                        EmptyDirectoryCard(hasSearchFilter = searchQuery.isNotBlank())
                    }
                } else {
                    items(filteredUsers, key = { it.uid }) { user ->
                        RegisteredUserCard(
                            user = user,
                            onOpenChat = { onSelectUserForChat(user) },
                            onVoiceCall = { onStartCallWithUser(user, "voice") },
                            onVideoCall = { onStartCallWithUser(user, "video") }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDirectoryCard(hasSearchFilter: Boolean) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("empty_directory_state"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Group,
                contentDescription = null,
                tint = FamilyGreen,
                modifier = Modifier.size(48.dp)
            )
            Text(
                text = if (hasSearchFilter) {
                    "لا يوجد مستخدم مسجل يطابق اسم البحث"
                } else {
                    "لا يوجد مستخدمون آخرون مسجلون حتى الآن"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (hasSearchFilter) {
                    "جرّب البحث باسم آخر أو امسح مربع البحث لعرض جميع المستخدمين المسجلين."
                } else {
                    "بمجرد قيام أي شخص بتحميل تطبيق Family وتسجيل الدخول بحساب Google، سيظهر اسمه وصورته هنا تلقائياً بدون أي موافقة يدوية أو دعوة."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun RegisteredUserCard(
    user: PublicProfile,
    onOpenChat: () -> Unit,
    onVoiceCall: () -> Unit,
    onVideoCall: () -> Unit
) {
    val lastSeenLabel = remember(user.lastSeen, user.updatedAt) {
        val ts = user.lastSeen ?: user.updatedAt
        if (ts != null) {
            "آخر ظهور: " + SimpleDateFormat("hh:mm a", Locale.getDefault()).format(ts.toDate())
        } else {
            "مسجل في Family"
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenChat() }
            .testTag("user_item_${user.uid}"),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            UserAvatar(
                displayName = user.displayName,
                photoUrl = user.photoUrl,
                size = 54.dp,
                showOnlineBadge = true
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = user.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = user.statusMessage.ifBlank { "متاح للمحادثة الخاصة" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = lastSeenLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = FamilyGreen
                )
            }

            IconButton(
                onClick = onOpenChat,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("chat_with_${user.uid}")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Chat,
                    contentDescription = "محادثة خاصة مع ${user.displayName}",
                    tint = FamilyGreen
                )
            }
            IconButton(
                onClick = onVoiceCall,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Call,
                    contentDescription = "اتصال صوتي مع ${user.displayName}",
                    tint = FamilyGreen
                )
            }
            IconButton(
                onClick = onVideoCall,
                modifier = Modifier.size(48.dp)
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

@Composable
fun ChatsTabContent(
    currentUserId: String,
    directoryState: UiState<List<PublicProfile>>,
    conversationsState: UiState<List<Conversation>>,
    activeMessagesState: UiState<List<DirectMessage>>,
    selectedPeer: PublicProfile?,
    searchQuery: String,
    isSendingMessage: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onSelectPeer: (PublicProfile) -> Unit,
    onSelectConversation: (Conversation) -> Unit,
    onCloseConversation: () -> Unit,
    onSendMessage: (String, String) -> Unit,
    onStartCall: (String, String, String, String) -> Unit,
    onBackToFriends: () -> Unit
) {
    if (selectedPeer != null) {
        PrivateConversationScreen(
            currentUserId = currentUserId,
            peer = selectedPeer,
            messagesState = activeMessagesState,
            isSending = isSendingMessage,
            onBack = onCloseConversation,
            onSendMessage = onSendMessage,
            onStartCall = { callType ->
                onStartCall(
                    selectedPeer.displayName,
                    "محادثة خاصة",
                    callType,
                    selectedPeer.uid
                )
            }
        )
    } else {
        BackHandler {
            onBackToFriends()
        }
        ChatsOverviewScreen(
            currentUserId = currentUserId,
            directoryState = directoryState,
            conversationsState = conversationsState,
            searchQuery = searchQuery,
            onSearchQueryChange = onSearchQueryChange,
            onSelectPeer = onSelectPeer,
            onSelectConversation = onSelectConversation
        )
    }
}

@Composable
private fun ChatsOverviewScreen(
    currentUserId: String,
    directoryState: UiState<List<PublicProfile>>,
    conversationsState: UiState<List<Conversation>>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSelectPeer: (PublicProfile) -> Unit,
    onSelectConversation: (Conversation) -> Unit
) {
    val allDirectoryUsers = (directoryState as? UiState.Success)?.data ?: emptyList()
    val directoryLookup = remember(allDirectoryUsers) {
        allDirectoryUsers.associateBy { it.uid }
    }
    val otherUsers = remember(allDirectoryUsers, currentUserId) {
        allDirectoryUsers.filter { it.uid.isNotBlank() && it.uid != currentUserId }
    }
    val filteredUsers = remember(otherUsers, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            otherUsers
        } else {
            otherUsers.filter { it.displayName.contains(q, ignoreCase = true) }
        }
    }

    val allConversations = (conversationsState as? UiState.Success)?.data ?: emptyList()
    val filteredConversations = remember(allConversations, searchQuery, directoryLookup, currentUserId) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            allConversations
        } else {
            allConversations.filter { conv ->
                val peerName = conv.otherParticipantName(currentUserId, directoryLookup)
                peerName.contains(q, ignoreCase = true) ||
                    conv.lastMessage.contains(q, ignoreCase = true)
            }
        }
    }
    val conversationByPeerUid = remember(allConversations, currentUserId) {
        allConversations.associateBy { it.otherParticipantUid(currentUserId) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("chats_overview_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Search bar by display name
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                label = { Text("ابحث عن مستخدم مسجل أو محادثة...") },
                placeholder = { Text("اكتب اسم المستخدم لبدء محادثة خاصة فوراً") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "بحث"
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "مسح"
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("chats_search_input")
            )
        }

        // 2. Horizontal Quick-Select Strip of Registered Users
        if (filteredUsers.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "بدء محادثة فورية مع المستخدمين المسجلين (${filteredUsers.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = FamilyGreen
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(filteredUsers, key = { "strip_${it.uid}" }) { user ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(76.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSelectPeer(user) }
                                    .padding(vertical = 6.dp)
                                    .testTag("quick_user_${user.uid}")
                            ) {
                                UserAvatar(
                                    displayName = user.displayName,
                                    photoUrl = user.photoUrl,
                                    size = 56.dp,
                                    showOnlineBadge = true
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

        // 3. Recent Private Conversations Section
        if (filteredConversations.isNotEmpty()) {
            item {
                Text(
                    text = "المحادثات الخاصة الأخيرة (${filteredConversations.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(filteredConversations, key = { "conv_${it.id.ifBlank { it.conversationId }}" }) { conv ->
                val peerUid = conv.otherParticipantUid(currentUserId)
                val peerName = conv.otherParticipantName(currentUserId, directoryLookup)
                val peerPhoto = conv.otherParticipantPhoto(currentUserId, directoryLookup)
                val timeLabel = remember(conv.lastMessageAt, conv.updatedAt) {
                    val ts = conv.lastMessageAt ?: conv.updatedAt
                    if (ts != null) {
                        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(ts.toDate())
                    } else {
                        ""
                    }
                }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectConversation(conv) }
                        .testTag("conversation_item_$peerUid"),
                    shape = RoundedCornerShape(18.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatar(
                            displayName = peerName,
                            photoUrl = peerPhoto,
                            size = 54.dp,
                            showOnlineBadge = true
                        )
                        Spacer(modifier = Modifier.width(12.dp))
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
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (timeLabel.isNotEmpty()) {
                                    Text(
                                        text = timeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = FamilyGreen
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = conv.lastMessage.ifBlank { "اضغط لإرسال أول رسالة..." },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 4. Full Registered Users Directory directly selectable on Chats page
        item {
            Text(
                text = "جميع المستخدمين المسجلين (${filteredUsers.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        when (directoryState) {
            is UiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = FamilyGreen)
                    }
                }
            }

            is UiState.Error -> {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = directoryState.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            is UiState.Success -> {
                if (filteredUsers.isEmpty()) {
                    item {
                        EmptyDirectoryCard(hasSearchFilter = searchQuery.isNotBlank())
                    }
                } else {
                    items(filteredUsers, key = { "dir_${it.uid}" }) { user ->
                        val existingConv = conversationByPeerUid[user.uid]
                        val lastPreview = existingConv?.lastMessage?.takeIf { it.isNotBlank() }
                            ?: "اضغط لبدء محادثة خاصة فورية"

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPeer(user) }
                                .testTag("chats_user_row_${user.uid}"),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(
                                    displayName = user.displayName,
                                    photoUrl = user.photoUrl,
                                    size = 52.dp,
                                    showOnlineBadge = true
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = user.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = lastPreview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Chat,
                                    contentDescription = "بدء المحادثة مع ${user.displayName}",
                                    tint = FamilyGreen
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
private fun PrivateConversationScreen(
    currentUserId: String,
    peer: PublicProfile,
    messagesState: UiState<List<DirectMessage>>,
    isSending: Boolean,
    onBack: () -> Unit,
    onSendMessage: (String, String) -> Unit,
    onStartCall: (String) -> Unit
) {
    BackHandler {
        onBack()
    }

    var inputText by remember { mutableStateOf("") }
    val quickCheckIns = listOf(
        "❤️ طمئنني عنك",
        "🏠 أنا وصلت بخير",
        "🚗 أنا في الطريق",
        "👋 السلام عليكم"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("private_conversation_screen")
    ) {
        // Conversation Header with Peer Avatar, Display Name, Back Button & Call Actions
        Surface(
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("back_to_chats_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "العودة إلى قائمة المحادثات"
                        )
                    }
                    UserAvatar(
                        displayName = peer.displayName,
                        photoUrl = peer.photoUrl,
                        size = 44.dp,
                        showOnlineBadge = true
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = peer.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = FamilyGreen,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "محادثة خاصة فورية",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row {
                    IconButton(
                        onClick = { onStartCall("voice") },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Call,
                            contentDescription = "مكالمة صوتية",
                            tint = FamilyGreen
                        )
                    }
                    IconButton(
                        onClick = { onStartCall("video") },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = "مكالمة فيديو",
                            tint = FamilyGreen
                        )
                    }
                }
            }
        }

        // Quick Check-in Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quickCheckIns.forEach { checkIn ->
                AssistChip(
                    onClick = { onSendMessage(checkIn, "checkin") },
                    label = { Text(checkIn) }
                )
            }
        }

        // Messages List
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (messagesState) {
                is UiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = FamilyGreen)
                    }
                }

                is UiState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = messagesState.message,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                is UiState.Success -> {
                    val messages = messagesState.data
                    if (messages.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "ابدأ المحادثة الخاصة مع ${peer.displayName} الآن.\nجميع الرسائل مشفرة ومحفوظة وتصل في الوقت الفعلي.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                        androidx.compose.runtime.LaunchedEffect(messages.size) {
                            if (messages.isNotEmpty()) {
                                listState.scrollToItem(messages.lastIndex)
                            }
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("messages_list"),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(messages, key = { it.id.ifBlank { it.messageId } }) { msg ->
                                DirectMessageBubble(
                                    message = msg,
                                    isFromMe = msg.senderId == currentUserId
                                )
                            }
                        }
                    }
                }
            }
        }

        // Message Input Bar
        Surface(
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = { onSendMessage("❤️", "heart") },
                    enabled = !isSending,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFD81B60).copy(alpha = 0.12f))
                        .testTag("send_heart_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = "إرسال قلب",
                        tint = Color(0xFFD81B60)
                    )
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("اكتب رسالة إلى ${peer.displayName}...") },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_message_input")
                )

                Button(
                    onClick = {
                        val trimmed = inputText.trim()
                        if (trimmed.isNotEmpty()) {
                            onSendMessage(trimmed, "text")
                            inputText = ""
                        }
                    },
                    enabled = inputText.trim().isNotEmpty() && !isSending,
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FamilyGreen),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("send_message_button")
                ) {
                    if (isSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "إرسال الرسالة",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DirectMessageBubble(
    message: DirectMessage,
    isFromMe: Boolean
) {
    val bubbleColor = when {
        message.messageType == "heart" -> Color(0xFFFCE4EC)
        isFromMe -> FamilyGreen
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val textColor = when {
        message.messageType == "heart" -> Color(0xFF880E4F)
        isFromMe -> Color.White
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val timeText = remember(message.createdAt) {
        val ts = message.createdAt ?: Timestamp.now()
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(ts.toDate())
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isFromMe) Arrangement.Start else Arrangement.End
    ) {
        Surface(
            color = bubbleColor,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isFromMe) 4.dp else 18.dp,
                bottomEnd = if (isFromMe) 18.dp else 4.dp
            ),
            modifier = Modifier.widthIn(max = 310.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (!isFromMe) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = FamilyGreen
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = textColor
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor.copy(alpha = 0.75f)
                )
            }
        }
    }
}
