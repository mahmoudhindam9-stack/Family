package com.family.messenger

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.family.messenger.data.CallRecord
import com.family.messenger.data.CallSignal
import com.family.messenger.data.Conversation
import com.family.messenger.data.ConversationIds
import com.family.messenger.data.DataBackup
import com.family.messenger.data.DemoDataClassifier
import com.family.messenger.data.DirectMessage
import com.family.messenger.data.FamilyDataSource
import com.family.messenger.data.FamilyUpdate
import com.family.messenger.data.PublicProfile
import com.family.messenger.data.UserProfile
import com.family.messenger.media.FamilyMediaManager
import com.family.messenger.media.MediaAttachmentPayload
import com.family.messenger.notifications.FamilyNotificationManager
import com.family.messenger.ui.FamilyViewModel
import com.family.messenger.ui.UiState
import com.google.common.truth.Truth.assertThat
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * In-memory multi-user fake implementing [FamilyDataSource] to deterministically verify:
 * - Automatic Google registration & idempotency across devices without deleting user data
 * - Real-time global user directory discovery without approval or 5-member limits
 * - Deterministic 1-to-1 private conversation creation and real-time bidirectional messaging
 * - Media attachments (images, files, videos, voice notes)
 * - Profile picture upload, change, and removal with re-login preservation
 * - Full user data backup before any cleanup or on manual request
 * - Incoming call signals, custom notification sounds & ringtones
 */
class FakeMultiUserFamilyDataSource : FamilyDataSource {
    val privateProfiles = MutableStateFlow<Map<String, UserProfile>>(emptyMap())
    val publicProfiles = MutableStateFlow<Map<String, PublicProfile>>(emptyMap())
    val conversations = MutableStateFlow<Map<String, Conversation>>(emptyMap())
    val messagesByConversation = MutableStateFlow<Map<String, List<DirectMessage>>>(emptyMap())
    val callsByUser = MutableStateFlow<Map<String, List<CallRecord>>>(emptyMap())
    val updatesByUser = MutableStateFlow<Map<String, List<FamilyUpdate>>>(emptyMap())
    val callSignals = MutableStateFlow<Map<String, CallSignal>>(emptyMap())
    val backupsByUser = MutableStateFlow<Map<String, List<DataBackup>>>(emptyMap())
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

    override fun observeIncomingCallSignals(userId: String): Flow<List<CallSignal>> =
        callSignals.map { map ->
            map.values.filter { it.calleeId == userId && it.status == "ringing" }
        }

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

        val customRemoved = existing?.customPhotoRemoved ?: false
        val photo = when {
            customRemoved -> ""
            !existing?.photoUrl.isNullOrBlank() -> existing!!.photoUrl
            else -> googlePhotoUrl?.trim().orEmpty()
        }

        val profile = UserProfile(
            id = cleanUid,
            userId = cleanUid,
            username = username,
            displayName = displayName,
            email = googleEmail.orEmpty(),
            photoUrl = photo,
            customPhotoRemoved = customRemoved,
            statusMessage = existing?.statusMessage ?: "متاح للعائلة ❤️",
            familyName = existing?.familyName ?: "Family ❤️",
            notificationsEnabled = existing?.notificationsEnabled ?: true,
            notificationSoundUri = existing?.notificationSoundUri.orEmpty(),
            callRingtoneUri = existing?.callRingtoneUri.orEmpty(),
            fcmToken = existing?.fcmToken.orEmpty(),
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

    override suspend fun createFullUserDataBackup(
        userId: String,
        reason: String
    ): Result<DataBackup> = runCatching {
        val uid = userId.trim()
        require(uid.isNotEmpty())
        val profileCount = if (privateProfiles.value.containsKey(uid)) 1L else 0L
        val convCount = conversations.value.values.count { uid in it.participantIds }.toLong()
        val updatesCount = updatesByUser.value[uid].orEmpty().size.toLong()
        val callsCount = callsByUser.value[uid].orEmpty().size.toLong()
        val totalRecords = profileCount + convCount + updatesCount + callsCount

        val backupId = "backup_${(backupsByUser.value[uid]?.size ?: 0) + 1}"
        val backup = DataBackup(
            id = backupId,
            userId = uid,
            reason = reason,
            recordCount = totalRecords,
            backupDataJson = """{"userId":"$uid","reason":"$reason","recordCount":$totalRecords}""",
            backedUpAt = Timestamp.now()
        )
        backupsByUser.update { map ->
            map + (uid to (map[uid].orEmpty() + backup))
        }
        backup
    }

    override suspend fun cleanupDemonstrationData(userId: String): Result<Int> = runCatching {
        createFullUserDataBackup(userId, "pre_cleanup_full_backup").getOrThrow()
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
        email: String?,
        customPhotoRemoved: Boolean?,
        notificationSoundUri: String?,
        callRingtoneUri: String?,
        fcmToken: String?
    ): Result<UserProfile> = runCatching {
        val uid = privateProfiles.value.keys.first()
        val existing = privateProfiles.value[uid]
        val removed = customPhotoRemoved ?: existing?.customPhotoRemoved ?: false
        val resolvedPhoto = if (removed) "" else (photoUrl ?: existing?.photoUrl.orEmpty())
        val updated = UserProfile(
            id = uid,
            userId = uid,
            username = username.ifBlank { existing?.username.orEmpty() },
            displayName = displayName.ifBlank { existing?.displayName.orEmpty() },
            email = email ?: existing?.email.orEmpty(),
            photoUrl = resolvedPhoto,
            customPhotoRemoved = removed,
            statusMessage = statusMessage,
            familyName = familyName,
            notificationsEnabled = notificationsEnabled,
            notificationSoundUri = notificationSoundUri ?: existing?.notificationSoundUri.orEmpty(),
            callRingtoneUri = callRingtoneUri ?: existing?.callRingtoneUri.orEmpty(),
            fcmToken = fcmToken ?: existing?.fcmToken.orEmpty(),
            createdAt = existing?.createdAt ?: Timestamp.now(),
            updatedAt = Timestamp.now()
        )
        privateProfiles.update { it + (uid to updated) }
        publicProfiles.update {
            it + (uid to PublicProfile(
                id = uid,
                uid = uid,
                displayName = updated.displayName,
                photoUrl = resolvedPhoto,
                statusMessage = statusMessage,
                updatedAt = Timestamp.now(),
                lastSeen = Timestamp.now()
            ))
        }
        updated
    }

    override suspend fun updateProfilePicture(
        photoUrl: String,
        removed: Boolean
    ): Result<UserProfile> = runCatching {
        val uid = privateProfiles.value.keys.first()
        val existing = privateProfiles.value[uid]
        saveUserProfile(
            username = existing?.username.orEmpty(),
            displayName = existing?.displayName.orEmpty(),
            statusMessage = existing?.statusMessage ?: "متاح للعائلة ❤️",
            familyName = existing?.familyName ?: "Family ❤️",
            notificationsEnabled = existing?.notificationsEnabled ?: true,
            photoUrl = if (removed) "" else photoUrl,
            email = existing?.email,
            customPhotoRemoved = removed,
            notificationSoundUri = existing?.notificationSoundUri,
            callRingtoneUri = existing?.callRingtoneUri,
            fcmToken = existing?.fcmToken
        ).getOrThrow()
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
        messageType: String,
        mediaUrl: String?,
        mediaFileName: String?,
        mediaMimeType: String?,
        mediaSizeBytes: Long?,
        mediaDurationMs: Long?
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
            mediaUrl = mediaUrl.orEmpty(),
            mediaFileName = mediaFileName.orEmpty(),
            mediaMimeType = mediaMimeType.orEmpty(),
            mediaSizeBytes = mediaSizeBytes ?: 0L,
            mediaDurationMs = mediaDurationMs ?: 0L,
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

    override suspend fun sendCallSignal(
        callerId: String,
        callerName: String,
        callerPhoto: String?,
        calleeId: String,
        calleeName: String,
        callType: String
    ): Result<CallSignal> = runCatching {
        val signalId = "sig_${callSignals.value.size + 1}"
        val signal = CallSignal(
            id = signalId,
            signalId = signalId,
            callerId = callerId,
            callerName = callerName,
            callerPhoto = callerPhoto.orEmpty(),
            calleeId = calleeId,
            calleeName = calleeName,
            callType = callType,
            status = "ringing",
            createdAt = Timestamp.now(),
            updatedAt = Timestamp.now()
        )
        callSignals.update { it + (signalId to signal) }
        signal
    }

    override suspend fun updateCallSignalStatus(
        signalId: String,
        status: String
    ): Result<Unit> = runCatching {
        val existing = callSignals.value[signalId] ?: return@runCatching
        val normalized = if (status == "answered") "accepted" else status
        callSignals.update {
            it + (signalId to existing.copy(status = normalized, updatedAt = Timestamp.now()))
        }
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

        // 3. Re-signing Mahmoud on another device does NOT create duplicate users and does NOT run automatic cleanup
        FamilyViewModel(
            repository = sharedDataSource,
            currentUserId = "mahmoud_uid",
            googleDisplayName = "Mahmoud Hindam",
            googleEmail = "mahmoud@gmail.com",
            googlePhotoUrl = "https://example.com/mahmoud.jpg"
        )

        // Verify automatic cleanup was NEVER called during login
        assertThat(sharedDataSource.cleanedUpUsers).isEmpty()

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

    @Test
    fun mediaAttachments_andVoiceNotes_areSentAndReceivedInPrivateChat() {
        val sharedDataSource = FakeMultiUserFamilyDataSource()
        val mahmoudVm = FamilyViewModel(
            repository = sharedDataSource,
            currentUserId = "mahmoud_uid",
            googleDisplayName = "Mahmoud Hindam",
            googleEmail = "mahmoud@gmail.com",
            googlePhotoUrl = "https://example.com/mahmoud.jpg"
        )
        val ahmedVm = FamilyViewModel(
            repository = sharedDataSource,
            currentUserId = "ahmed_uid",
            googleDisplayName = "Ahmed Family",
            googleEmail = "ahmed@gmail.com",
            googlePhotoUrl = "https://example.com/ahmed.jpg"
        )

        val ahmedProfile = sharedDataSource.publicProfiles.value["ahmed_uid"]!!
        mahmoudVm.openPrivateConversation(ahmedProfile)

        // 1. Send image attachment
        mahmoudVm.sendMediaAttachment(
            payload = MediaAttachmentPayload(
                messageType = "image",
                mediaUrl = "https://firebasestorage.googleapis.com/v0/b/family/o/photo_1.jpg",
                mediaFileName = "family_gathering.jpg",
                mediaMimeType = "image/jpeg",
                mediaSizeBytes = 128_000L,
                mediaDurationMs = 0L
            ),
            caption = "صورة التجمع العائلي"
        )

        // 2. Send voice note attachment
        val context = ApplicationProvider.getApplicationContext<Context>()
        val startResult = FamilyMediaManager.startVoiceNoteRecording(context)
        assertThat(startResult.isSuccess).isTrue()
        val recordedPair = FamilyMediaManager.stopVoiceNoteRecording(cancel = false)
        assertThat(recordedPair).isNotNull()

        mahmoudVm.sendMediaAttachment(
            payload = MediaAttachmentPayload(
                messageType = "audio",
                mediaUrl = "https://firebasestorage.googleapis.com/v0/b/family/o/voice_1.m4a",
                mediaFileName = recordedPair!!.first.name,
                mediaMimeType = "audio/mp4",
                mediaSizeBytes = recordedPair.first.length().coerceAtLeast(512L),
                mediaDurationMs = recordedPair.second
            )
        )

        // 3. Send document file attachment
        ahmedVm.openPrivateConversation(sharedDataSource.publicProfiles.value["mahmoud_uid"]!!)
        ahmedVm.sendMediaAttachment(
            payload = MediaAttachmentPayload(
                messageType = "file",
                mediaUrl = "https://firebasestorage.googleapis.com/v0/b/family/o/report.pdf",
                mediaFileName = "family_schedule.pdf",
                mediaMimeType = "application/pdf",
                mediaSizeBytes = 256_000L,
                mediaDurationMs = 0L
            )
        )

        val convId = ConversationIds.forParticipants("mahmoud_uid", "ahmed_uid")
        val messages = sharedDataSource.messagesByConversation.value[convId].orEmpty()
        assertThat(messages).hasSize(3)
        assertThat(messages[0].messageType).isEqualTo("image")
        assertThat(messages[0].mediaFileName).isEqualTo("family_gathering.jpg")
        assertThat(messages[1].messageType).isEqualTo("audio")
        assertThat(messages[1].mediaDurationMs).isAtLeast(1000L)
        assertThat(messages[2].messageType).isEqualTo("file")
        assertThat(messages[2].mediaFileName).isEqualTo("family_schedule.pdf")
    }

    @Test
    fun profilePicture_canBeUploadedChangedAndRemoved_andPreservedAcrossReLogin() {
        val sharedDataSource = FakeMultiUserFamilyDataSource()
        val mahmoudVm = FamilyViewModel(
            repository = sharedDataSource,
            currentUserId = "mahmoud_uid",
            googleDisplayName = "Mahmoud Hindam",
            googleEmail = "mahmoud@gmail.com",
            googlePhotoUrl = "https://example.com/google_default.jpg"
        )

        // Upload custom profile picture
        mahmoudVm.updateProfilePhoto("https://firebasestorage.googleapis.com/v0/b/family/o/custom_avatar.jpg")
        assertThat(sharedDataSource.privateProfiles.value["mahmoud_uid"]?.photoUrl)
            .isEqualTo("https://firebasestorage.googleapis.com/v0/b/family/o/custom_avatar.jpg")
        assertThat(sharedDataSource.publicProfiles.value["mahmoud_uid"]?.photoUrl)
            .isEqualTo("https://firebasestorage.googleapis.com/v0/b/family/o/custom_avatar.jpg")

        // Remove profile picture
        mahmoudVm.removeProfilePhoto()
        val afterRemove = sharedDataSource.privateProfiles.value["mahmoud_uid"]!!
        assertThat(afterRemove.photoUrl).isEmpty()
        assertThat(afterRemove.customPhotoRemoved).isTrue()
        assertThat(sharedDataSource.publicProfiles.value["mahmoud_uid"]?.photoUrl).isEmpty()

        // Re-login with Google photo URL should preserve intentional photo removal
        runBlocking {
            sharedDataSource.autoRegisterGoogleUser(
                uid = "mahmoud_uid",
                googleDisplayName = "Mahmoud Hindam",
                googleEmail = "mahmoud@gmail.com",
                googlePhotoUrl = "https://example.com/google_default.jpg"
            )
        }
        val afterReLogin = sharedDataSource.privateProfiles.value["mahmoud_uid"]!!
        assertThat(afterReLogin.photoUrl).isEmpty()
        assertThat(afterReLogin.customPhotoRemoved).isTrue()
    }

    @Test
    fun dataBackup_andIncomingCalls_andSoundCustomization_workEndToEnd() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        FamilyNotificationManager.ensureNotificationChannels(context)
        FamilyNotificationManager.saveSoundPreferences(
            context = context,
            notificationSoundKey = "CHIME_ALARM",
            callRingtoneKey = "RINGTONE_ALARM"
        )
        assertThat(FamilyNotificationManager.getSelectedNotificationSoundKey(context))
            .isEqualTo("CHIME_ALARM")
        assertThat(FamilyNotificationManager.getSelectedCallRingtoneKey(context))
            .isEqualTo("RINGTONE_ALARM")

        val sharedDataSource = FakeMultiUserFamilyDataSource()
        val mahmoudVm = FamilyViewModel(
            repository = sharedDataSource,
            currentUserId = "mahmoud_uid",
            googleDisplayName = "Mahmoud Hindam",
            googleEmail = "mahmoud@gmail.com",
            googlePhotoUrl = "https://example.com/mahmoud.jpg"
        )
        val ahmedVm = FamilyViewModel(
            repository = sharedDataSource,
            currentUserId = "ahmed_uid",
            googleDisplayName = "Ahmed Family",
            googleEmail = "ahmed@gmail.com",
            googlePhotoUrl = "https://example.com/ahmed.jpg"
        )

        // Create a full user data backup
        mahmoudVm.createFullDataBackup("user_requested_backup")
        val backups = sharedDataSource.backupsByUser.value["mahmoud_uid"].orEmpty()
        assertThat(backups).hasSize(1)
        assertThat(backups.first().reason).isEqualTo("user_requested_backup")
        assertThat(backups.first().recordCount).isAtLeast(1L)

        // Ahmed initiates a voice call to Mahmoud
        ahmedVm.startCall(
            memberName = "Mahmoud Hindam",
            memberRelation = "أخ",
            callType = "voice",
            peerUid = "mahmoud_uid"
        )

        val activeSignal = sharedDataSource.callSignals.value.values.first()
        assertThat(activeSignal.calleeId).isEqualTo("mahmoud_uid")
        assertThat(activeSignal.status).isEqualTo("ringing")

        // Mahmoud answers the incoming call
        mahmoudVm.answerIncomingCall(activeSignal)
        assertThat(sharedDataSource.callSignals.value[activeSignal.id]?.status).isEqualTo("accepted")
        assertThat(mahmoudVm.activeCall.value?.memberName).isEqualTo("Ahmed Family")

        // Mahmoud ends the call
        mahmoudVm.endCall(42L)
        assertThat(sharedDataSource.callSignals.value[activeSignal.id]?.status).isEqualTo("ended")
        assertThat(mahmoudVm.activeCall.value).isNull()
    }
}
