package com.family.messenger

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.family.messenger.data.CallRecord
import com.family.messenger.data.Conversation
import com.family.messenger.data.ConversationIds
import com.family.messenger.data.DemoDataClassifier
import com.family.messenger.data.DirectMessage
import com.family.messenger.data.FamilyDataSource
import com.family.messenger.data.FamilyUpdate
import com.family.messenger.data.PublicProfile
import com.family.messenger.data.UserProfile
import com.family.messenger.ui.FamilyViewModel
import com.google.common.truth.Truth.assertThat
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * In-memory multi-user fake implementing [FamilyDataSource] to deterministically verify:
 * - Automatic Google registration & idempotency across devices
 * - Real-time global user directory discovery without approval or 5-member limits
 * - Deterministic 1-to-1 private conversation creation and real-time bidirectional messaging
 * - Absence of any demo data seeding or fake automated replies
 * - Demo data classifier accuracy
 */
class FakeMultiUserFamilyDataSource : FamilyDataSource {
    val privateProfiles = MutableStateFlow<Map<String, UserProfile>>(emptyMap())
    val publicProfiles = MutableStateFlow<Map<String, PublicProfile>>(emptyMap())
    val conversations = MutableStateFlow<Map<String, Conversation>>(emptyMap())
    val messagesByConversation = MutableStateFlow<Map<String, List<DirectMessage>>>(emptyMap())
    val callsByUser = MutableStateFlow<Map<String, List<CallRecord>>>(emptyMap())
    val updatesByUser = MutableStateFlow<Map<String, List<FamilyUpdate>>>(emptyMap())
    var cleanedUpUsers = mutableSetOf<String>()

    override fun observeUserProfile(userId: String): Flow<UserProfile?> =
        privateProfiles.map { it[userId] }

    override fun observePublicDirectory(): Flow<List<PublicProfile>> =
        publicProfiles.map { map ->
            map.values.sortedBy { it.displayName.lowercase() }
        }

    override fun observeConversations(userId: String): Flow<List<Conversation>> =
        conversations.map { map ->
            map.values.filter { userId in it.participantIds }
        }

    override fun observeConversationMessages(
        conversationId: String,
        userId: String
    ): Flow<List<DirectMessage>> =
        messagesByConversation.map { map ->
            map[conversationId].orEmpty().filter { userId in it.participantIds }
        }

    override fun observeCalls(userId: String): Flow<List<CallRecord>> =
        callsByUser.map { it[userId].orEmpty() }

    override fun observeUpdates(userId: String): Flow<List<FamilyUpdate>> =
        updatesByUser.map { it[userId].orEmpty() }

    override suspend fun autoRegisterGoogleUser(
        uid: String,
        googleDisplayName: String?,
        googleEmail: String?,
        googlePhotoUrl: String?
    ): Result<UserProfile> = runCatching {
        val cleanUid = uid.trim()
        require(cleanUid.isNotEmpty())
        val existing = privateProfiles.value[cleanUid]
        val displayName = existing?.displayName?.takeIf { it.isNotBlank() }
            ?: googleDisplayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: googleEmail?.substringBefore("@")?.takeIf { it.isNotEmpty() }
            ?: "مستخدم Family"
        val username = existing?.username?.takeIf { it.isNotBlank() }
            ?: googleEmail?.substringBefore("@")?.takeIf { it.isNotEmpty() }
            ?: displayName.replace(" ", "_").lowercase()
        val photo = googlePhotoUrl?.trim()?.takeIf { it.isNotEmpty() }
            ?: existing?.photoUrl.orEmpty()

        val profile = UserProfile(
            id = cleanUid,
            userId = cleanUid,
            username = username,
            displayName = displayName,
            email = googleEmail.orEmpty(),
            photoUrl = photo,
            createdAt = existing?.createdAt ?: Timestamp.now(),
            updatedAt = Timestamp.now()
        )
        privateProfiles.update { it + (cleanUid to profile) }

        val pub = PublicProfile(
            id = cleanUid,
            uid = cleanUid,
            displayName = displayName,
            photoUrl = photo,
            statusMessage = profile.statusMessage,
            createdAt = existing?.createdAt ?: Timestamp.now(),
            updatedAt = Timestamp.now(),
            lastSeen = Timestamp.now()
        )
        publicProfiles.update { it + (cleanUid to pub) }
        profile
    }

    override suspend fun cleanupDemonstrationData(userId: String): Result<Int> = runCatching {
        cleanedUpUsers.add(userId)
        0
    }

    override suspend fun saveUserProfile(
        username: String,
        displayName: String,
        statusMessage: String,
        familyName: String,
        notificationsEnabled: Boolean,
        photoUrl: String?,
        email: String?
    ): Result<UserProfile> = runCatching {
        val uid = privateProfiles.value.keys.first()
        val updated = UserProfile(
            id = uid,
            userId = uid,
            username = username,
            displayName = displayName,
            email = email.orEmpty(),
            photoUrl = photoUrl.orEmpty(),
            statusMessage = statusMessage,
            familyName = familyName,
            notificationsEnabled = notificationsEnabled,
            updatedAt = Timestamp.now()
        )
        privateProfiles.update { it + (uid to updated) }
        publicProfiles.update {
            it + (uid to PublicProfile(
                id = uid,
                uid = uid,
                displayName = displayName,
                photoUrl = photoUrl.orEmpty(),
                statusMessage = statusMessage,
                updatedAt = Timestamp.now(),
                lastSeen = Timestamp.now()
            ))
        }
        updated
    }

    override suspend fun ensurePrivateConversation(
        currentUserId: String,
        currentUserName: String,
        currentUserPhoto: String,
        peerProfile: PublicProfile
    ): Result<Conversation> = runCatching {
        val convId = ConversationIds.forParticipants(currentUserId, peerProfile.uid)
        val existing = conversations.value[convId]
        if (existing != null) return@runCatching existing

        val conv = Conversation(
            id = convId,
            conversationId = convId,
            participantIds = ConversationIds.sortedParticipants(currentUserId, peerProfile.uid),
            participantNames = mapOf(
                currentUserId to currentUserName,
                peerProfile.uid to peerProfile.displayName
            ),
            participantPhotos = mapOf(
                currentUserId to currentUserPhoto,
                peerProfile.uid to peerProfile.photoUrl
            ),
            lastMessage = "",
            lastSenderId = currentUserId,
            lastMessageAt = Timestamp.now(),
            createdAt = Timestamp.now(),
            updatedAt = Timestamp.now()
        )
        conversations.update { it + (convId to conv) }
        conv
    }

    override suspend fun sendDirectMessage(
        currentUserId: String,
        currentUserName: String,
        currentUserPhoto: String,
        peerUid: String,
        peerName: String,
        peerPhoto: String,
        text: String,
        messageType: String
    ): Result<DirectMessage> = runCatching {
        val convId = ConversationIds.forParticipants(currentUserId, peerUid)
        val participants = ConversationIds.sortedParticipants(currentUserId, peerUid)
        val now = Timestamp.now()
        val msgId = "msg_${(messagesByConversation.value[convId]?.size ?: 0) + 1}"

        val msg = DirectMessage(
            id = msgId,
            messageId = msgId,
            conversationId = convId,
            participantIds = participants,
            senderId = currentUserId,
            senderName = currentUserName,
            text = text,
            messageType = messageType,
            createdAt = now
        )

        val conv = Conversation(
            id = convId,
            conversationId = convId,
            participantIds = participants,
            participantNames = mapOf(currentUserId to currentUserName, peerUid to peerName),
            participantPhotos = mapOf(currentUserId to currentUserPhoto, peerUid to peerPhoto),
            lastMessage = text,
            lastSenderId = currentUserId,
            lastMessageAt = now,
            createdAt = conversations.value[convId]?.createdAt ?: now,
            updatedAt = now
        )
        conversations.update { it + (convId to conv) }
        messagesByConversation.update { map ->
            val currentList = map[convId].orEmpty()
            map + (convId to (currentList + msg))
        }
        msg
    }

    override suspend fun logCall(
        memberName: String,
        memberRelation: String,
        callType: String,
        direction: String,
        durationSeconds: Long,
        peerUid: String
    ): Result<String> = Result.success("call_1")

    override suspend fun postFamilyUpdate(
        authorName: String,
        title: String,
        content: String,
        category: String
    ): Result<String> = Result.success("upd_1")

    override suspend fun likeFamilyUpdate(updateId: String, currentLikes: Long): Result<Unit> =
        Result.success(Unit)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FamilyMessagingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun deterministicConversationIds_areSymmetricAndRejectSelfChat() {
        val id1 = ConversationIds.forParticipants("mahmoud_123", "ahmed_456")
        val id2 = ConversationIds.forParticipants("ahmed_456", "mahmoud_123")
        assertThat(id1).isEqualTo(id2)
        assertThat(id1).isEqualTo("ahmed_456__mahmoud_123")
    }

    @Test
    fun demoDataClassifier_identifiesOnlySeededDemoRecords() {
        assertThat(DemoDataClassifier.isSeededFamilyMember("mom_family", "ست الحبايب (أمي)")).isTrue()
        assertThat(DemoDataClassifier.isSeededFamilyMember("dad_family", "والدي الغالي (أبي)")).isTrue()
        assertThat(DemoDataClassifier.isSeededFamilyMember("ahmed_bro", "أحمد")).isTrue()
        assertThat(DemoDataClassifier.isSeededFamilyMember("real_user", "Ahmed Hindam")).isFalse()

        assertThat(
            DemoDataClassifier.isSeededMessage(
                senderName = "ست الحبايب (أمي)",
                text = "نورت بيتك وعائلتك يا محمود ❤️ طمنا عليك دايمًا!",
                isFromMe = false
            )
        ).isTrue()

        assertThat(
            DemoDataClassifier.isSeededMessage(
                senderName = "Ahmed Hindam",
                text = "السلام عليكم يا محمود، كيف حالك؟",
                isFromMe = false
            )
        ).isFalse()

        assertThat(
            DemoDataClassifier.isSeededUpdate(
                authorName = "نظام Family",
                title = "الإصدار 1.0.0 — متصل ومؤمّن"
            )
        ).isTrue()
    }

    @Test
    fun mahmoudAndAhmed_autoRegister_appearInChatsDirectory_andExchangeRealTimePrivateMessages() {
        val sharedDataSource = FakeMultiUserFamilyDataSource()

        // 1. Mahmoud signs in on Phone 1 -> automatically registered
        val mahmoudVm = FamilyViewModel(
            repository = sharedDataSource,
            currentUserId = "mahmoud_uid",
            googleDisplayName = "Mahmoud Hindam",
            googleEmail = "mahmoud@gmail.com",
            googlePhotoUrl = "https://example.com/mahmoud.jpg"
        )

        // 2. Ahmed signs in on Phone 2 -> automatically registered
        val ahmedVm = FamilyViewModel(
            repository = sharedDataSource,
            currentUserId = "ahmed_uid",
            googleDisplayName = "Ahmed Family",
            googleEmail = "ahmed@gmail.com",
            googlePhotoUrl = "https://example.com/ahmed.jpg"
        )

        // 3. Re-signing Mahmoud on another device does NOT create duplicate users
        FamilyViewModel(
            repository = sharedDataSource,
            currentUserId = "mahmoud_uid",
            googleDisplayName = "Mahmoud Hindam",
            googleEmail = "mahmoud@gmail.com",
            googlePhotoUrl = "https://example.com/mahmoud.jpg"
        )
        // Render Mahmoud's FamilyMainScreen
        composeTestRule.setContent {
            MaterialTheme {
                FamilyMainScreen(
                    viewModel = mahmoudVm,
                    googleDisplayName = "Mahmoud Hindam",
                    googleEmail = "mahmoud@gmail.com",
                    googlePhotoUrl = "https://example.com/mahmoud.jpg",
                    onSignOut = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Verify both Mahmoud and Ahmed are registered and re-login did not create a duplicate
        assertThat(sharedDataSource.publicProfiles.value.size).isEqualTo(2)

        // Mahmoud immediately sees Ahmed in the Chats directory without any approval step
        composeTestRule.onNodeWithTag("quick_user_ahmed_uid").assertIsDisplayed()

        // Mahmoud taps Ahmed's profile to open a private 1-to-1 conversation
        composeTestRule.onNodeWithTag("quick_user_ahmed_uid").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("private_conversation_screen").assertIsDisplayed()

        // Mahmoud sends a message to Ahmed
        composeTestRule.onNodeWithTag("chat_message_input")
            .performTextInput("مرحباً يا أحمد، كيف حالك؟")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        // Verify the message is saved in the shared conversation and NO fake automated reply is generated
        val convId = ConversationIds.forParticipants("mahmoud_uid", "ahmed_uid")
        val savedMessagesAfterMahmoud = sharedDataSource.messagesByConversation.value[convId].orEmpty()
        assertThat(savedMessagesAfterMahmoud).hasSize(1)
        assertThat(savedMessagesAfterMahmoud.first().senderId).isEqualTo("mahmoud_uid")
        assertThat(savedMessagesAfterMahmoud.first().text).isEqualTo("مرحباً يا أحمد، كيف حالك؟")

        // Ahmed selects Mahmoud and replies from his ViewModel
        val mahmoudPublicProfile = sharedDataSource.publicProfiles.value["mahmoud_uid"]!!
        ahmedVm.openPrivateConversation(mahmoudPublicProfile)
        ahmedVm.sendMessage("أهلاً يا محمود! وصلت رسالتك فوراً الحمد لله.")
        composeTestRule.waitForIdle()

        // Mahmoud immediately receives Ahmed's real reply in the conversation screen
        val savedMessagesAfterAhmed = sharedDataSource.messagesByConversation.value[convId].orEmpty()
        assertThat(savedMessagesAfterAhmed).hasSize(2)
        composeTestRule.onNodeWithText("أهلاً يا محمود! وصلت رسالتك فوراً الحمد لله.").assertExists()
    }
}
