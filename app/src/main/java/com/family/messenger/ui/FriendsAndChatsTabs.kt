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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AssistChip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.family.messenger.data.ChatMessage
import com.family.messenger.data.FamilyMember
import com.family.messenger.data.UserProfile
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

private val FamilyGreen = Color(0xFF167C63)

@Composable
fun FriendsTabContent(
    profile: UserProfile?,
    membersState: UiState<List<FamilyMember>>,
    onAddMember: (username: String, displayName: String, relation: String, asPending: Boolean) -> Unit,
    onApproveMember: (FamilyMember) -> Unit,
    onRemoveMember: (FamilyMember) -> Unit,
    onOpenChatWithMember: (FamilyMember) -> Unit,
    onStartCallWithMember: (FamilyMember, String) -> Unit
) {
    var newUsername by remember { mutableStateOf("") }
    var newDisplayName by remember { mutableStateOf("") }
    var selectedRelation by remember { mutableStateOf("الأخ") }
    val relations = listOf("الأم", "الأب", "الأخ", "الأخت", "الزوج/الزوجة", "الابن/الابنة")

    val members = (membersState as? UiState.Success)?.data ?: emptyList()
    val approvedMembers = members.filter { it.status == "approved" }
    val pendingMembers = members.filter { it.status == "pending" }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = profile?.familyName ?: "عائلتي ❤️",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = FamilyGreen
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "مرحباً @${profile?.username ?: ""} • ${profile?.statusMessage ?: "متاح للعائلة ❤️"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        color = FamilyGreen,
                        shape = RoundedCornerShape(50)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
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
                                text = "${approvedMembers.size} / 5 معتمدين",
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
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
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
                            imageVector = Icons.Default.PersonAdd,
                            contentDescription = null,
                            tint = FamilyGreen
                        )
                        Text(
                            text = "إضافة أو تفعيل فرد جديد في الأسرة",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = newUsername,
                            onValueChange = { newUsername = it },
                            label = { Text("اسم المستخدم") },
                            placeholder = { Text("sara_family") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_member_username_input")
                        )
                        OutlinedTextField(
                            value = newDisplayName,
                            onValueChange = { newDisplayName = it },
                            label = { Text("الاسم") },
                            placeholder = { Text("سارة") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_member_display_input")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        relations.forEach { rel ->
                            FilterChip(
                                selected = selectedRelation == rel,
                                onClick = { selectedRelation = rel },
                                label = { Text(rel) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                val u = newUsername.trim()
                                val d = newDisplayName.trim().ifBlank { u }
                                onAddMember(u, d, selectedRelation, false)
                                newUsername = ""
                                newDisplayName = ""
                            },
                            enabled = newUsername.trim().length >= 2 && approvedMembers.size < 5,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FamilyGreen),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("add_approved_member_button")
                        ) {
                            Icon(imageVector = Icons.Default.GroupAdd, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("إضافة مباشرة")
                        }

                        OutlinedButton(
                            onClick = {
                                val u = newUsername.trim()
                                val d = newDisplayName.trim().ifBlank { u }
                                onAddMember(u, d, selectedRelation, true)
                                newUsername = ""
                                newDisplayName = ""
                            },
                            enabled = newUsername.trim().length >= 2,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("request_activation_button")
                        ) {
                            Text("إرسال طلب تفعيل")
                        }
                    }
                }
            }
        }

        if (pendingMembers.isNotEmpty()) {
            item {
                Text(
                    text = "طلبات التفعيل المعلقة (${pendingMembers.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(pendingMembers, key = { it.id }) { member ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                    )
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
                                text = "${member.displayName} (${member.relation})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "@${member.username} • بانتظار موافقة الأسرة",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { onApproveMember(member) },
                                enabled = approvedMembers.size < 5,
                                colors = ButtonDefaults.buttonColors(containerColor = FamilyGreen),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("approve_member_${member.username}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "تفعيل",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("اعتماد")
                            }
                            IconButton(
                                onClick = { onRemoveMember(member) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "رفض الطلب",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "أفراد الأسرة المعتمدون (${approvedMembers.size})",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }

        if (approvedMembers.isEmpty()) {
            item {
                Text(
                    text = "لا يوجد أعضاء معتمدون حاليًا. أضف أفراد أسرتك من الأعلى للبدء.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(approvedMembers, key = { it.id }) { member ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenChatWithMember(member) },
                    shape = RoundedCornerShape(18.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(FamilyGreen.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = member.displayName.take(1).ifBlank { "ع" },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = FamilyGreen
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = member.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Surface(
                                    color = FamilyGreen.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(
                                        text = member.relation,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = FamilyGreen,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = "@${member.username} • متصل الآن",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(
                            onClick = { onOpenChatWithMember(member) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                contentDescription = "محادثة ${member.displayName}",
                                tint = FamilyGreen
                            )
                        }
                        IconButton(
                            onClick = { onStartCallWithMember(member, "voice") },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Call,
                                contentDescription = "اتصال صوتي بـ ${member.displayName}",
                                tint = FamilyGreen
                            )
                        }
                        IconButton(
                            onClick = { onStartCallWithMember(member, "video") },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Videocam,
                                contentDescription = "مكالمة فيديو مع ${member.displayName}",
                                tint = FamilyGreen
                            )
                        }
                        IconButton(
                            onClick = { onRemoveMember(member) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "إزالة من القائمة",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatsTabContent(
    members: List<FamilyMember>,
    messagesState: UiState<List<ChatMessage>>,
    selectedConversationId: String,
    selectedConversationTitle: String,
    onSelectConversation: (String, String) -> Unit,
    onSendMessage: (String, String) -> Unit,
    onStartCall: (memberName: String, memberRelation: String, callType: String, memberUsername: String) -> Unit,
    onBackToFriends: () -> Unit
) {
    BackHandler {
        if (selectedConversationId != "family_group") {
            onSelectConversation("family_group", "محادثة العائلة ❤️")
        } else {
            onBackToFriends()
        }
    }

    var inputText by remember { mutableStateOf("") }
    val allMessages = (messagesState as? UiState.Success)?.data ?: emptyList()
    val filteredMessages = remember(allMessages, selectedConversationId) {
        allMessages.filter { it.conversationId == selectedConversationId }
    }
    val approvedMembers = remember(members) { members.filter { it.status == "approved" } }
    val quickCheckIns = listOf(
        "❤️ طمئنونا عنكم",
        "🏠 أنا وصلت البيت بخير",
        "🚗 أنا في الطريق إليكم",
        "🍲 الغداء جاهز يا عائلة!"
    )

    Column(modifier = Modifier.fillMaxSize()) {
        // Conversation Selector Bar
        Surface(
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = selectedConversationId == "family_group",
                        onClick = { onSelectConversation("family_group", "محادثة العائلة ❤️") },
                        label = { Text("محادثة العائلة ❤️") }
                    )
                    approvedMembers.forEach { member ->
                        FilterChip(
                            selected = selectedConversationId == member.username,
                            onClick = { onSelectConversation(member.username, member.displayName) },
                            label = { Text(member.displayName) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = selectedConversationTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = FamilyGreen
                    )
                    Row {
                        val targetUsername = if (selectedConversationId == "family_group") "" else selectedConversationId
                        IconButton(
                            onClick = { onStartCall(selectedConversationTitle, "العائلة", "voice", targetUsername) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Call,
                                contentDescription = "مكالمة صوتية",
                                tint = FamilyGreen
                            )
                        }
                        IconButton(
                            onClick = { onStartCall(selectedConversationTitle, "العائلة", "video", targetUsername) },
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
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (filteredMessages.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "ابدأ المحادثة مع $selectedConversationTitle برسالة أو نبضة قلب ❤️",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(filteredMessages, key = { it.id }) { msg ->
                    MessageBubble(message = msg)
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
                    onClick = { onSendMessage("أرسلت نبضة حب واطمئنان للعائلة ❤️", "heart") },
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
                    placeholder = { Text("اكتب رسالة إلى $selectedConversationTitle...") },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_message_input")
                )

                Button(
                    onClick = {
                        if (inputText.trim().isNotEmpty()) {
                            onSendMessage(inputText, "text")
                            inputText = ""
                        }
                    },
                    enabled = inputText.trim().isNotEmpty(),
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FamilyGreen),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("send_message_button")
                ) {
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

@Composable
private fun MessageBubble(message: ChatMessage) {
    val isMe = message.isFromMe
    val bubbleColor = when {
        message.messageType == "heart" -> Color(0xFFFCE4EC)
        isMe -> FamilyGreen
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val textColor = when {
        message.messageType == "heart" -> Color(0xFF880E4F)
        isMe -> Color.White
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val timeText = remember(message.createdAt) {
        val ts = message.createdAt ?: Timestamp.now()
        SimpleDateFormat("hh:mm a", Locale.getDefault()).format(ts.toDate())
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isMe) Arrangement.Start else Arrangement.End
    ) {
        Surface(
            color = bubbleColor,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isMe) 4.dp else 18.dp,
                bottomEnd = if (isMe) 18.dp else 4.dp
            ),
            modifier = Modifier.widthIn(max = 310.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (!isMe) {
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
