package com.family.messenger.data

import android.content.Context
import android.util.Log
import com.family.messenger.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.firestore
import com.google.firebase.messaging.FirebaseMessaging
import java.util.UUID
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "FamilyRepository"

/**
 * Contract for all Firestore data operations in Family so business logic can be
 * cleanly tested with fake repositories as well as backed by live Firestore.
 */
interface FamilyDataSource {
    fun currentUid(): String?
    suspend fun autoRegisterGoogleUser(user: FirebaseUser): Result<UserProfile>
    fun observeUserProfile(userId: String): Flow<FirestoreUiState<UserProfile?>>
    fun observePublicDirectory(excludeUid: String): Flow<FirestoreUiState<List<PublicProfile>>>
    fun observeConversations(userId: String): Flow<FirestoreUiState<List<Conversation>>>
    fun observeConversationMessages(conversationId: String): Flow<FirestoreUiState<List<DirectMessage>>>
    suspend fun ensurePrivateConversation(currentUser: UserProfile, peer: PublicProfile): Result<Conversation>
    suspend fun sendDirectMessage(
        conversation: Conversation,
        sender: UserProfile,
        text: String,
        messageType: String = "text",
        attachment: MediaAttachmentPayload? = null
    ): Result<DirectMessage>

    suspend fun saveUserProfile(
        displayName: String,
        statusMessage: String,
        familyName: String,
        notificationsEnabled: Boolean,
        notificationSoundUri: String,
        callRingtoneUri: String
    ): Result<Unit>

    suspend fun updateProfilePicture(photoUrl: String, customPhotoRemoved: Boolean): Result<Unit>
    suspend fun createFullUserDataBackup(reason: String = "manual_backup"): Result<DataBackup>

    // Real-time WebRTC Call Sessions & ICE Candidates
    fun observeCallSessions(userId: String): Flow<List<CallSession>>
    fun observeCallSession(sessionId: String): Flow<CallSession?>
    suspend fun createCallSession(
        callerProfile: UserProfile,
        peerUid: String,
        calleeName: String,
        memberRelation: String,
        callType: String
    ): Result<CallSession>

    suspend fun updateCallSession(sessionId: String, updates: Map<String, Any>): Result<Unit>
    suspend fun endCallSession(
        sessionId: String,
        endedByName: String,
        status: String = "ended"
    ): Result<Unit>

    suspend fun sendIceCandidate(
        sessionId: String,
        participantUids: List<String>,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String
    ): Result<Unit>

    fun observeIceCandidates(sessionId: String, currentUid: String): Flow<List<IceCandidateRecord>>

    // Call History & Family Updates Wall
    fun observeCalls(userId: String): Flow<FirestoreUiState<List<CallRecord>>>
    suspend fun logCall(
        peerUid: String,
        memberName: String,
        memberRelation: String,
        callType: String,
        direction: String,
        durationSeconds: Long
    ): Result<Unit>

    fun observeUpdates(): Flow<FirestoreUiState<List<FamilyUpdate>>>
    suspend fun postFamilyUpdate(
        authorName: String,
        title: String,
        content: String,
        category: String = "family_news"
    ): Result<Unit>

    suspend fun likeFamilyUpdate(updateId: String, currentLikes: Int): Result<Unit>
}

class FamilyRepository(context: Context) : FamilyDataSource {

    private val databaseId: String = context.getString(R.string.firestore_database_id)
    private val db: FirebaseFirestore = Firebase.firestore(databaseId)
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()

    override fun currentUid(): String? = auth.currentUser?.uid

    /**
     * Automatically registers or refreshes the signed-in Google user in `/users/{uid}` and
     * `/public_profiles/{uid}` without ever deleting existing user content or requiring manual approval.
     * Fully offline-resilient: never fails login when Firestore starts momentarily offline.
     */
    override suspend fun autoRegisterGoogleUser(user: FirebaseUser): Result<UserProfile> {
        val uid = user.uid
        val googleName = user.displayName?.trim()?.takeIf { it.isNotBlank() }
            ?: user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
            ?: "مستخدم Family"
        val googleEmail = user.email.orEmpty()
        val googlePhoto = user.photoUrl?.toString().orEmpty()
        val derivedUsername = googleEmail.substringBefore("@")
            .lowercase()
            .replace(Regex("[^a-z0-9_\\-]"), "_")
            .ifBlank { "user_${uid.take(6)}" }
            .take(40)

        try {
            db.enableNetwork()
        } catch (_: Exception) {
        }

        val userRef = db.collection("users").document(uid)
        val publicRef = db.collection("public_profiles").document(uid)

        // Read existing profile with bounded timeout + cache fallback so offline startup never blocks sign-in
        var existingSnap = withTimeoutOrNull(4_000L) {
            try {
                userRef.get().await()
            } catch (e: Exception) {
                Log.w(TAG, "Server get for profile failed, retrying cache: ${e.message}")
                null
            }
        }
        if (existingSnap == null) {
            existingSnap = try {
                userRef.get(Source.CACHE).await()
            } catch (_: Exception) {
                null
            }
        }

        val existingProfile = existingSnap?.takeIf { it.exists() }?.toObject(UserProfile::class.java)
        val customPhotoRemoved = existingProfile?.customPhotoRemoved ?: false
        val finalDisplayName = existingProfile?.displayName?.takeIf { it.isNotBlank() } ?: googleName
        val finalUsername = existingProfile?.username?.takeIf { it.isNotBlank() } ?: derivedUsername
        val finalPhotoUrl = when {
            customPhotoRemoved -> ""
            !existingProfile?.photoUrl.isNullOrBlank() -> existingProfile!!.photoUrl
            else -> googlePhoto
        }
        val finalStatus = existingProfile?.statusMessage?.takeIf { it.isNotBlank() } ?: "متصل مع العائلة ❤️"
        val finalFamilyName = existingProfile?.familyName?.takeIf { it.isNotBlank() } ?: "عائلتي"
        val notificationsEnabled = existingProfile?.notificationsEnabled ?: true
        val notificationSoundUri = existingProfile?.notificationSoundUri?.takeIf { it.isNotBlank() }
            ?: "DEFAULT_NOTIFICATION"
        val callRingtoneUri = existingProfile?.callRingtoneUri?.takeIf { it.isNotBlank() }
            ?: "DEFAULT_RINGTONE"

        val fcmToken = withTimeoutOrNull(2_000L) {
            try {
                FirebaseMessaging.getInstance().token.await()
            } catch (_: Exception) {
                null
            }
        } ?: existingProfile?.fcmToken.orEmpty()

        val userPayload = mutableMapOf<String, Any>(
            "userId" to uid,
            "username" to finalUsername,
            "displayName" to finalDisplayName.take(80),
            "email" to googleEmail.take(160),
            "photoUrl" to finalPhotoUrl,
            "customPhotoRemoved" to customPhotoRemoved,
            "statusMessage" to finalStatus.take(160),
            "familyName" to finalFamilyName.take(80),
            "notificationsEnabled" to notificationsEnabled,
            "notificationSoundUri" to notificationSoundUri,
            "callRingtoneUri" to callRingtoneUri,
            "fcmToken" to fcmToken,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (existingProfile?.createdAt == null) {
            userPayload["createdAt"] = FieldValue.serverTimestamp()
        }

        val publicPayload = mutableMapOf<String, Any>(
            "uid" to uid,
            "displayName" to finalDisplayName.take(80),
            "photoUrl" to finalPhotoUrl,
            "statusMessage" to finalStatus.take(160),
            "updatedAt" to FieldValue.serverTimestamp(),
            "lastSeen" to FieldValue.serverTimestamp()
        )
        if (existingProfile?.createdAt == null) {
            publicPayload["createdAt"] = FieldValue.serverTimestamp()
        }

        // Queue Firestore batch write (succeeds immediately into local persistence even if momentarily offline)
        val writeTask = db.runBatch { batch ->
            batch.set(userRef, userPayload, SetOptions.merge())
            batch.set(publicRef, publicPayload, SetOptions.merge())
        }
        withTimeoutOrNull(5_000L) {
            try {
                writeTask.await()
            } catch (e: Exception) {
                Log.w(TAG, "Auto-register batch awaiting server sync: ${e.message}")
            }
        }

        val resolved = UserProfile(
            id = uid,
            userId = uid,
            username = finalUsername,
            displayName = finalDisplayName,
            email = googleEmail,
            photoUrl = finalPhotoUrl,
            customPhotoRemoved = customPhotoRemoved,
            statusMessage = finalStatus,
            familyName = finalFamilyName,
            notificationsEnabled = notificationsEnabled,
            notificationSoundUri = notificationSoundUri,
            callRingtoneUri = callRingtoneUri,
            fcmToken = fcmToken
        )
        return Result.success(resolved)
    }

    override fun observeUserProfile(userId: String): Flow<FirestoreUiState<UserProfile?>> = callbackFlow {
        if (userId.isBlank()) {
            trySend(FirestoreUiState.Success(null))
            awaitClose { }
            return@callbackFlow
        }
        val listener = db.collection("users").document(userId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.GET, "users/$userId")
                    trySend(
                        FirestoreUiState.Error(
                            error.localizedMessage ?: "تعذر تحميل الملف الشخصي",
                            error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                        )
                    )
                    return@addSnapshotListener
                }
                val profile = snapshot?.takeIf { it.exists() }?.toObject(UserProfile::class.java)
                trySend(FirestoreUiState.Success(profile))
            }
        awaitClose { listener.remove() }
    }

    override fun observePublicDirectory(excludeUid: String): Flow<FirestoreUiState<List<PublicProfile>>> = callbackFlow {
        val listener = db.collection("public_profiles")
            .orderBy("displayName", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "public_profiles")
                    trySend(
                        FirestoreUiState.Error(
                            error.localizedMessage ?: "تعذر تحميل دليل المستخدمين",
                            error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                        )
                    )
                    return@addSnapshotListener
                }
                val users = snapshot?.documents
                    ?.mapNotNull { it.toObject(PublicProfile::class.java) }
                    ?.filter { it.uid.isNotBlank() && it.uid != excludeUid }
                    ?: emptyList()
                trySend(FirestoreUiState.Success(users))
            }
        awaitClose { listener.remove() }
    }

    override fun observeConversations(userId: String): Flow<FirestoreUiState<List<Conversation>>> = callbackFlow {
        if (userId.isBlank()) {
            trySend(FirestoreUiState.Success(emptyList()))
            awaitClose { }
            return@callbackFlow
        }
        val listener = db.collection("conversations")
            .whereArrayContains("participantIds", userId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "conversations")
                    trySend(
                        FirestoreUiState.Error(
                            error.localizedMessage ?: "تعذر تحميل المحادثات",
                            error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                        )
                    )
                    return@addSnapshotListener
                }
                val list = snapshot?.documents
                    ?.mapNotNull { it.toObject(Conversation::class.java) }
                    ?.sortedByDescending { it.lastMessageAt?.seconds ?: it.updatedAt?.seconds ?: 0L }
                    ?: emptyList()
                trySend(FirestoreUiState.Success(list))
            }
        awaitClose { listener.remove() }
    }

    override fun observeConversationMessages(conversationId: String): Flow<FirestoreUiState<List<DirectMessage>>> = callbackFlow {
        if (conversationId.isBlank()) {
            trySend(FirestoreUiState.Success(emptyList()))
            awaitClose { }
            return@callbackFlow
        }
        val listener = db.collection("conversations")
            .document(conversationId)
            .collection("messages")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "conversations/$conversationId/messages")
                    trySend(
                        FirestoreUiState.Error(
                            error.localizedMessage ?: "تعذر تحميل الرسائل",
                            error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                        )
                    )
                    return@addSnapshotListener
                }
                val list = snapshot?.documents
                    ?.mapNotNull { it.toObject(DirectMessage::class.java) }
                    ?: emptyList()
                trySend(FirestoreUiState.Success(list))
            }
        awaitClose { listener.remove() }
    }

    override suspend fun ensurePrivateConversation(
        currentUser: UserProfile,
        peer: PublicProfile
    ): Result<Conversation> {
        val myUid = currentUid() ?: currentUser.userId
        if (myUid.isBlank() || peer.uid.isBlank() || myUid == peer.uid) {
            return Result.failure(IllegalArgumentException("مستخدم غير صالح لبدء محادثة"))
        }
        val convId = ConversationIds.privateConversationId(myUid, peer.uid)
        val sortedIds = ConversationIds.sortedParticipants(myUid, peer.uid)
        val names = mapOf(
            myUid to currentUser.displayName.ifBlank { "أنا" },
            peer.uid to peer.displayName.ifBlank { "فرد من العائلة" }
        )
        val photos = mapOf(
            myUid to currentUser.photoUrl,
            peer.uid to peer.photoUrl
        )

        val ref = db.collection("conversations").document(convId)
        return try {
            val existing = withTimeoutOrNull(3_000L) {
                try {
                    ref.get().await()
                } catch (_: Exception) {
                    null
                }
            }
            if (existing != null && existing.exists()) {
                val existingConv = existing.toObject(Conversation::class.java)
                val updateData = mapOf(
                    "conversationId" to convId,
                    "participantIds" to sortedIds,
                    "participantNames" to names,
                    "participantPhotos" to photos,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                withTimeoutOrNull(3_000L) {
                    try {
                        ref.set(updateData, SetOptions.merge()).await()
                    } catch (_: Exception) {
                    }
                }
                Result.success(
                    existingConv?.copy(
                        participantNames = names,
                        participantPhotos = photos
                    ) ?: Conversation(
                        id = convId,
                        conversationId = convId,
                        participantIds = sortedIds,
                        participantNames = names,
                        participantPhotos = photos
                    )
                )
            } else {
                val createData = mapOf(
                    "conversationId" to convId,
                    "participantIds" to sortedIds,
                    "participantNames" to names,
                    "participantPhotos" to photos,
                    "lastMessage" to "",
                    "lastSenderId" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                withTimeoutOrNull(4_000L) {
                    ref.set(createData).await()
                }
                Result.success(
                    Conversation(
                        id = convId,
                        conversationId = convId,
                        participantIds = sortedIds,
                        participantNames = names,
                        participantPhotos = photos
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.WRITE, "conversations/$convId"))
        }
    }

    override suspend fun sendDirectMessage(
        conversation: Conversation,
        sender: UserProfile,
        text: String,
        messageType: String,
        attachment: MediaAttachmentPayload?
    ): Result<DirectMessage> {
        val myUid = currentUid() ?: sender.userId
        if (myUid.isBlank()) return Result.failure(IllegalStateException("يجب تسجيل الدخول أولاً"))

        val convId = conversation.conversationId.ifBlank { conversation.id }
        val cleanText = text.trim()
        val effectiveType = attachment?.messageType ?: messageType
        val previewText = when {
            cleanText.isNotBlank() -> cleanText
            attachment != null -> attachment.fallbackCaption.ifBlank { "مرفق" }
            else -> return Result.failure(IllegalArgumentException("الرسالة فارغة"))
        }

        val messageId = "msg_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val convRef = db.collection("conversations").document(convId)
        val msgRef = convRef.collection("messages").document(messageId)

        val msgPayload = mutableMapOf<String, Any>(
            "messageId" to messageId,
            "conversationId" to convId,
            "participantIds" to conversation.participantIds,
            "senderId" to myUid,
            "senderName" to sender.displayName.ifBlank { "فرد من العائلة" }.take(80),
            "text" to cleanText.take(2000),
            "messageType" to effectiveType,
            "mediaUrl" to (attachment?.mediaUrl ?: ""),
            "mediaFileName" to (attachment?.mediaFileName ?: "").take(160),
            "mediaMimeType" to (attachment?.mediaMimeType ?: "").take(120),
            "mediaSizeBytes" to (attachment?.mediaSizeBytes ?: 0L),
            "mediaDurationMs" to (attachment?.mediaDurationMs ?: 0L),
            "createdAt" to FieldValue.serverTimestamp()
        )

        val convUpdate = mapOf(
            "conversationId" to convId,
            "participantIds" to conversation.participantIds,
            "participantNames" to conversation.participantNames,
            "participantPhotos" to conversation.participantPhotos,
            "lastMessage" to previewText.take(1000),
            "lastSenderId" to myUid,
            "lastMessageAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        return try {
            db.runBatch { batch ->
                batch.set(convRef, convUpdate, SetOptions.merge())
                batch.set(msgRef, msgPayload)
            }.await()

            Result.success(
                DirectMessage(
                    id = messageId,
                    messageId = messageId,
                    conversationId = convId,
                    participantIds = conversation.participantIds,
                    senderId = myUid,
                    senderName = sender.displayName,
                    text = cleanText,
                    messageType = effectiveType,
                    mediaUrl = attachment?.mediaUrl.orEmpty(),
                    mediaFileName = attachment?.mediaFileName.orEmpty(),
                    mediaMimeType = attachment?.mediaMimeType.orEmpty(),
                    mediaSizeBytes = attachment?.mediaSizeBytes ?: 0L,
                    mediaDurationMs = attachment?.mediaDurationMs ?: 0L
                )
            )
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.CREATE, "conversations/$convId/messages/$messageId"))
        }
    }

    override suspend fun saveUserProfile(
        displayName: String,
        statusMessage: String,
        familyName: String,
        notificationsEnabled: Boolean,
        notificationSoundUri: String,
        callRingtoneUri: String
    ): Result<Unit> {
        val uid = currentUid() ?: return Result.failure(IllegalStateException("يجب تسجيل الدخول أولاً"))
        val cleanName = displayName.trim().ifBlank { "مستخدم Family" }.take(80)
        val cleanStatus = statusMessage.trim().ifBlank { "متصل مع العائلة ❤️" }.take(160)
        val cleanFamily = familyName.trim().ifBlank { "عائلتي" }.take(80)

        return try {
            val userRef = db.collection("users").document(uid)
            val publicRef = db.collection("public_profiles").document(uid)
            db.runBatch { batch ->
                batch.set(
                    userRef,
                    mapOf(
                        "userId" to uid,
                        "displayName" to cleanName,
                        "statusMessage" to cleanStatus,
                        "familyName" to cleanFamily,
                        "notificationsEnabled" to notificationsEnabled,
                        "notificationSoundUri" to notificationSoundUri,
                        "callRingtoneUri" to callRingtoneUri,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
                batch.set(
                    publicRef,
                    mapOf(
                        "uid" to uid,
                        "displayName" to cleanName,
                        "statusMessage" to cleanStatus,
                        "updatedAt" to FieldValue.serverTimestamp(),
                        "lastSeen" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.UPDATE, "users/$uid"))
        }
    }

    override suspend fun updateProfilePicture(photoUrl: String, customPhotoRemoved: Boolean): Result<Unit> {
        val uid = currentUid() ?: return Result.failure(IllegalStateException("يجب تسجيل الدخول أولاً"))
        return try {
            val userRef = db.collection("users").document(uid)
            val publicRef = db.collection("public_profiles").document(uid)
            val snap = withTimeoutOrNull(3_000L) {
                try { userRef.get().await() } catch (_: Exception) { null }
            }
            val currentName = snap?.getString("displayName")?.takeIf { it.isNotBlank() }
                ?: auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
                ?: "مستخدم Family"

            db.runBatch { batch ->
                batch.set(
                    userRef,
                    mapOf(
                        "userId" to uid,
                        "displayName" to currentName,
                        "photoUrl" to photoUrl,
                        "customPhotoRemoved" to customPhotoRemoved,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
                batch.set(
                    publicRef,
                    mapOf(
                        "uid" to uid,
                        "displayName" to currentName,
                        "photoUrl" to photoUrl,
                        "updatedAt" to FieldValue.serverTimestamp(),
                        "lastSeen" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.UPDATE, "users/$uid"))
        }
    }

    override suspend fun createFullUserDataBackup(reason: String): Result<DataBackup> {
        val uid = currentUid() ?: return Result.failure(IllegalStateException("يجب تسجيل الدخول أولاً"))
        return try {
            val profileDoc = db.collection("users").document(uid).get().await()
            val convsSnap = db.collection("conversations").whereArrayContains("participantIds", uid).get().await()
            val callsSnap = db.collection("calls").whereEqualTo("userId", uid).get().await()

            val convArray = JSONArray()
            for (doc in convsSnap.documents) {
                convArray.put(
                    JSONObject().apply {
                        put("id", doc.id)
                        put("lastMessage", doc.getString("lastMessage") ?: "")
                        put("lastSenderId", doc.getString("lastSenderId") ?: "")
                    }
                )
            }
            val callsArray = JSONArray()
            for (doc in callsSnap.documents) {
                callsArray.put(
                    JSONObject().apply {
                        put("memberName", doc.getString("memberName") ?: "")
                        put("callType", doc.getString("callType") ?: "voice")
                        put("durationSeconds", doc.getLong("durationSeconds") ?: 0L)
                    }
                )
            }

            val rootJson = JSONObject().apply {
                put("userId", uid)
                put("displayName", profileDoc.getString("displayName") ?: "")
                put("statusMessage", profileDoc.getString("statusMessage") ?: "")
                put("conversations", convArray)
                put("calls", callsArray)
            }.toString().take(190_000)

            val recordCount = 1 + convsSnap.size() + callsSnap.size()
            val backupId = "backup_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            db.collection("user_backups").document(backupId).set(
                mapOf(
                    "userId" to uid,
                    "reason" to reason.take(80),
                    "recordCount" to recordCount,
                    "backupDataJson" to rootJson,
                    "backedUpAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(
                DataBackup(
                    id = backupId,
                    userId = uid,
                    reason = reason,
                    recordCount = recordCount,
                    backupDataJson = rootJson
                )
            )
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.CREATE, "user_backups"))
        }
    }

    override fun observeCallSessions(userId: String): Flow<List<CallSession>> = callbackFlow {
        if (userId.isBlank()) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val listener = db.collection("call_sessions")
            .whereArrayContains("participantUids", userId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "call_sessions")
                    return@addSnapshotListener
                }
                val list = snapshot?.documents
                    ?.mapNotNull { it.toObject(CallSession::class.java) }
                    ?.sortedByDescending { it.updatedAt?.seconds ?: it.createdAt?.seconds ?: 0L }
                    ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    override fun observeCallSession(sessionId: String): Flow<CallSession?> = callbackFlow {
        if (sessionId.isBlank()) {
            trySend(null)
            awaitClose { }
            return@callbackFlow
        }
        val listener = db.collection("call_sessions").document(sessionId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.GET, "call_sessions/$sessionId")
                    return@addSnapshotListener
                }
                trySend(snapshot?.takeIf { it.exists() }?.toObject(CallSession::class.java))
            }
        awaitClose { listener.remove() }
    }

    override suspend fun createCallSession(
        callerProfile: UserProfile,
        peerUid: String,
        calleeName: String,
        memberRelation: String,
        callType: String
    ): Result<CallSession> {
        val callerUid = currentUid() ?: callerProfile.userId
        if (callerUid.isBlank()) return Result.failure(IllegalStateException("يجب تسجيل الدخول أولاً"))

        val sessionId = "call_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val isVideo = callType == "video"
        val participants = if (peerUid.isNotBlank() && peerUid != callerUid) {
            listOf(callerUid, peerUid)
        } else {
            listOf(callerUid)
        }

        val payload = mapOf(
            "callerUid" to callerUid,
            "callerName" to callerProfile.displayName.ifBlank { "فرد من العائلة" }.take(80),
            "callerUsername" to callerProfile.username.take(60),
            "callerPhoto" to callerProfile.photoUrl,
            "calleeUid" to peerUid.take(128),
            "calleeName" to calleeName.ifBlank { "فرد من العائلة" }.take(80),
            "calleeUsername" to "",
            "memberRelation" to memberRelation.ifBlank { "العائلة" }.take(40),
            "participantUids" to participants,
            "callType" to if (isVideo) "video" else "voice",
            "status" to "ringing",
            "callerVideoEnabled" to isVideo,
            "calleeVideoEnabled" to false,
            "callerCameraFacing" to "front",
            "calleeCameraFacing" to "front",
            "offerSdp" to "",
            "answerSdp" to "",
            "endedByUid" to "",
            "endedByName" to "",
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        return try {
            db.collection("call_sessions").document(sessionId).set(payload).await()
            Result.success(
                CallSession(
                    id = sessionId,
                    callerUid = callerUid,
                    callerName = callerProfile.displayName.ifBlank { "فرد من العائلة" },
                    callerUsername = callerProfile.username,
                    callerPhoto = callerProfile.photoUrl,
                    calleeUid = peerUid,
                    calleeName = calleeName,
                    memberRelation = memberRelation,
                    participantUids = participants,
                    callType = if (isVideo) "video" else "voice",
                    status = "ringing",
                    callerVideoEnabled = isVideo
                )
            )
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.CREATE, "call_sessions/$sessionId"))
        }
    }

    override suspend fun updateCallSession(sessionId: String, updates: Map<String, Any>): Result<Unit> {
        if (sessionId.isBlank()) return Result.success(Unit)
        val merged = updates.toMutableMap().apply {
            put("updatedAt", FieldValue.serverTimestamp())
        }
        return try {
            db.collection("call_sessions").document(sessionId).update(merged).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.UPDATE, "call_sessions/$sessionId"))
        }
    }

    override suspend fun endCallSession(
        sessionId: String,
        endedByName: String,
        status: String
    ): Result<Unit> {
        val uid = currentUid() ?: return Result.success(Unit)
        if (sessionId.isBlank()) return Result.success(Unit)
        return updateCallSession(
            sessionId = sessionId,
            updates = mapOf(
                "status" to status,
                "endedByUid" to uid,
                "endedByName" to endedByName.ifBlank { "فرد من العائلة" }.take(80)
            )
        )
    }

    override suspend fun sendIceCandidate(
        sessionId: String,
        participantUids: List<String>,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String
    ): Result<Unit> {
        val uid = currentUid() ?: return Result.success(Unit)
        if (sessionId.isBlank() || candidate.isBlank()) return Result.success(Unit)
        val candidateId = "ice_${UUID.randomUUID().toString().replace("-", "").take(18)}"
        val payload = mapOf(
            "senderUid" to uid,
            "participantUids" to participantUids,
            "sdpMid" to sdpMid.take(64),
            "sdpMLineIndex" to sdpMLineIndex.coerceIn(0, 16),
            "candidate" to candidate.take(2048),
            "createdAt" to FieldValue.serverTimestamp()
        )
        return try {
            db.collection("call_sessions")
                .document(sessionId)
                .collection("ice_candidates")
                .document(candidateId)
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.CREATE, "call_sessions/$sessionId/ice_candidates"))
        }
    }

    override fun observeIceCandidates(sessionId: String, currentUid: String): Flow<List<IceCandidateRecord>> = callbackFlow {
        if (sessionId.isBlank() || currentUid.isBlank()) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val listener = db.collection("call_sessions")
            .document(sessionId)
            .collection("ice_candidates")
            .whereArrayContains("participantUids", currentUid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "call_sessions/$sessionId/ice_candidates")
                    return@addSnapshotListener
                }
                val list = snapshot?.documents
                    ?.mapNotNull { it.toObject(IceCandidateRecord::class.java) }
                    ?.filter { it.senderUid != currentUid }
                    ?: emptyList()
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    override fun observeCalls(userId: String): Flow<FirestoreUiState<List<CallRecord>>> = callbackFlow {
        if (userId.isBlank()) {
            trySend(FirestoreUiState.Success(emptyList()))
            awaitClose { }
            return@callbackFlow
        }
        val listener = db.collection("calls")
            .whereEqualTo("userId", userId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "calls")
                    trySend(
                        FirestoreUiState.Error(
                            error.localizedMessage ?: "تعذر تحميل سجل المكالمات",
                            error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                        )
                    )
                    return@addSnapshotListener
                }
                val list = snapshot?.documents
                    ?.mapNotNull { it.toObject(CallRecord::class.java) }
                    ?.sortedByDescending { it.createdAt?.seconds ?: 0L }
                    ?: emptyList()
                trySend(FirestoreUiState.Success(list))
            }
        awaitClose { listener.remove() }
    }

    override suspend fun logCall(
        peerUid: String,
        memberName: String,
        memberRelation: String,
        callType: String,
        direction: String,
        durationSeconds: Long
    ): Result<Unit> {
        val uid = currentUid() ?: return Result.success(Unit)
        val callId = "calllog_${UUID.randomUUID().toString().replace("-", "").take(18)}"
        return try {
            db.collection("calls").document(callId).set(
                mapOf(
                    "userId" to uid,
                    "peerUid" to peerUid.take(128),
                    "memberName" to memberName.ifBlank { "فرد من العائلة" }.take(80),
                    "memberRelation" to memberRelation.ifBlank { "العائلة" }.take(40),
                    "callType" to if (callType == "video") "video" else "voice",
                    "direction" to direction,
                    "durationSeconds" to durationSeconds.coerceIn(0L, 86_400L),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.CREATE, "calls/$callId"))
        }
    }

    override fun observeUpdates(): Flow<FirestoreUiState<List<FamilyUpdate>>> = callbackFlow {
        val listener = db.collection("updates")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "updates")
                    trySend(
                        FirestoreUiState.Error(
                            error.localizedMessage ?: "تعذر تحميل التحديثات",
                            error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                        )
                    )
                    return@addSnapshotListener
                }
                val list = snapshot?.documents
                    ?.mapNotNull { it.toObject(FamilyUpdate::class.java) }
                    ?: emptyList()
                trySend(FirestoreUiState.Success(list))
            }
        awaitClose { listener.remove() }
    }

    override suspend fun postFamilyUpdate(
        authorName: String,
        title: String,
        content: String,
        category: String
    ): Result<Unit> {
        val uid = currentUid() ?: return Result.failure(IllegalStateException("يجب تسجيل الدخول أولاً"))
        val updateId = "upd_${UUID.randomUUID().toString().replace("-", "").take(18)}"
        return try {
            db.collection("updates").document(updateId).set(
                mapOf(
                    "userId" to uid,
                    "authorName" to authorName.ifBlank { "فرد من العائلة" }.take(80),
                    "title" to title.trim().take(120),
                    "content" to content.trim().take(1000),
                    "category" to category,
                    "likesCount" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.CREATE, "updates/$updateId"))
        }
    }

    override suspend fun likeFamilyUpdate(updateId: String, currentLikes: Int): Result<Unit> {
        if (updateId.isBlank()) return Result.success(Unit)
        return try {
            db.collection("updates").document(updateId).update(
                mapOf(
                    "likesCount" to (currentLikes + 1).coerceAtMost(100_000),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(handleFirestoreError(e, OperationType.UPDATE, "updates/$updateId"))
        }
    }
}
