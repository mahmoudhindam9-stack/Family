package com.family.messenger.data

import android.content.Context
import com.family.messenger.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

private const val MAX_PHOTO_URL_LENGTH = 250_000
private const val MAX_MEDIA_URL_LENGTH = 250_000

interface FamilyDataSource {
    fun observeUserProfile(userId: String): Flow<UserProfile?>
    fun observePublicDirectory(): Flow<List<PublicProfile>>
    fun observeConversations(userId: String): Flow<List<Conversation>>
    fun observeConversationMessages(conversationId: String, userId: String): Flow<List<DirectMessage>>
    fun observeCalls(userId: String): Flow<List<CallRecord>>
    fun observeUpdates(userId: String): Flow<List<FamilyUpdate>>
    fun observeIncomingCallSignals(userId: String): Flow<List<CallSignal>>

    suspend fun autoRegisterGoogleUser(
        uid: String,
        googleDisplayName: String?,
        googleEmail: String?,
        googlePhotoUrl: String?
    ): Result<UserProfile>

    suspend fun createFullUserDataBackup(
        userId: String,
        reason: String = "manual_full_backup"
    ): Result<DataBackup>

    suspend fun cleanupDemonstrationData(userId: String): Result<Int>

    suspend fun saveUserProfile(
        username: String,
        displayName: String,
        statusMessage: String = "متاح للعائلة ❤️",
        familyName: String = "Family ❤️",
        notificationsEnabled: Boolean = true,
        photoUrl: String? = null,
        email: String? = null,
        customPhotoRemoved: Boolean? = null,
        notificationSoundUri: String? = null,
        callRingtoneUri: String? = null,
        fcmToken: String? = null
    ): Result<UserProfile>

    suspend fun updateProfilePicture(
        photoUrl: String,
        removed: Boolean = false
    ): Result<UserProfile>

    suspend fun ensurePrivateConversation(
        currentUserId: String,
        currentUserName: String,
        currentUserPhoto: String,
        peerProfile: PublicProfile
    ): Result<Conversation>

    suspend fun sendDirectMessage(
        currentUserId: String,
        currentUserName: String,
        currentUserPhoto: String,
        peerUid: String,
        peerName: String,
        peerPhoto: String,
        text: String,
        messageType: String = "text",
        mediaUrl: String? = null,
        mediaFileName: String? = null,
        mediaMimeType: String? = null,
        mediaSizeBytes: Long? = null,
        mediaDurationMs: Long? = null
    ): Result<DirectMessage>

    suspend fun sendCallSignal(
        callerId: String,
        callerName: String,
        callerPhoto: String?,
        calleeId: String,
        calleeName: String,
        callType: String
    ): Result<CallSignal>

    suspend fun updateCallSignalStatus(
        signalId: String,
        status: String
    ): Result<Unit>

    suspend fun logCall(
        memberName: String,
        memberRelation: String,
        callType: String,
        direction: String = "outgoing",
        durationSeconds: Long = 0L,
        peerUid: String = ""
    ): Result<String>

    suspend fun postFamilyUpdate(
        authorName: String,
        title: String,
        content: String,
        category: String = "family_news"
    ): Result<String>

    suspend fun likeFamilyUpdate(updateId: String, currentLikes: Long): Result<Unit>
}

class FamilyRepository(private val db: FirebaseFirestore) : FamilyDataSource {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("يجب تسجيل الدخول بحساب Google أولاً.")
    }

    override fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank." }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    override fun observePublicDirectory(): Flow<List<PublicProfile>> = flow {
        val currentUid = requireUserId()
        val path = "public_profiles"
        emitAll(
            db.collection(path)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        PublicProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                        .filter { it.uid.isNotBlank() }
                        .distinctBy { it.uid }
                        .sortedWith(
                            compareBy<PublicProfile> { it.uid == currentUid }
                                .thenBy { it.displayName.lowercase() }
                        )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == currentUid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override fun observeConversations(userId: String): Flow<List<Conversation>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank." }
        val path = "conversations"
        emitAll(
            db.collection(path)
                .whereArrayContains("participantIds", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Conversation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override fun observeConversationMessages(
        conversationId: String,
        userId: String
    ): Flow<List<DirectMessage>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank." }
        if (conversationId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "conversations/$conversationId/messages"
        emitAll(
            db.collection("conversations")
                .document(conversationId)
                .collection("messages")
                .whereArrayContains("participantIds", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DirectMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override fun observeCalls(userId: String): Flow<List<CallRecord>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank." }
        val path = "calls"
        emitAll(
            db.collection(path)
                .whereEqualTo("userId", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CallRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override fun observeUpdates(userId: String): Flow<List<FamilyUpdate>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank." }
        val path = "updates"
        emitAll(
            db.collection(path)
                .whereEqualTo("userId", userId)
                .snapshots()
                .map { snapshot ->
                    // Protect user data: never silently hide or delete user posts
                    snapshot.toObjects(
                        FamilyUpdate::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    override fun observeIncomingCallSignals(userId: String): Flow<List<CallSignal>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank." }
        val path = "call_signals"
        emitAll(
            db.collection(path)
                .whereEqualTo("calleeId", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CallSignal::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                        .filter { it.status == "ringing" }
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun autoRegisterFirebaseUser(firebaseUser: FirebaseUser): Result<UserProfile> {
        return autoRegisterGoogleUser(
            uid = firebaseUser.uid,
            googleDisplayName = firebaseUser.displayName,
            googleEmail = firebaseUser.email,
            googlePhotoUrl = firebaseUser.photoUrl?.toString()
        )
    }

    /**
     * Automatically and idempotently registers or updates a signed-in Google user in both:
     * 1. `/users/{uid}` (private account settings + private Google email)
     * 2. `/public_profiles/{uid}` (global user directory without email/PII)
     *
     * Protects user data:
     * - Never deletes any existing user content, messages, updates, or calls.
     * - Preserves custom profile pictures or explicitly removed profile pictures (`customPhotoRemoved == true`).
     */
    override suspend fun autoRegisterGoogleUser(
        uid: String,
        googleDisplayName: String?,
        googleEmail: String?,
        googlePhotoUrl: String?
    ): Result<UserProfile> = runCatching {
        val cleanUid = uid.trim().ifBlank { requireUserId() }
        val fallbackNameFromEmail = googleEmail?.substringBefore("@")?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedGoogleDisplayName = googleDisplayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackNameFromEmail
            ?: "مستخدم Family"
        val resolvedUsername = (fallbackNameFromEmail ?: resolvedGoogleDisplayName.replace(" ", "_").lowercase())
            .take(60)
            .ifBlank { "user_${cleanUid.take(6)}" }
        val resolvedPhotoUrl = googlePhotoUrl?.trim().orEmpty().take(MAX_PHOTO_URL_LENGTH)
        val resolvedEmail = googleEmail?.trim().orEmpty().take(160)

        val userDocRef = db.collection("users").document(cleanUid)
        val publicDocRef = db.collection("public_profiles").document(cleanUid)

        val existingUserSnap = try {
            userDocRef.get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, userDocRef.path)
            throw e
        }

        val finalDisplayName: String
        val finalUsername: String
        val finalStatusMessage: String
        val finalFamilyName: String
        val finalNotificationsEnabled: Boolean
        val finalPhotoUrl: String
        val finalCustomPhotoRemoved: Boolean
        val finalNotifSound: String?
        val finalCallRingtone: String?

        if (!existingUserSnap.exists()) {
            finalDisplayName = resolvedGoogleDisplayName.take(80)
            finalUsername = resolvedUsername.take(60)
            finalStatusMessage = "متاح للعائلة ❤️"
            finalFamilyName = "Family ❤️"
            finalNotificationsEnabled = true
            finalPhotoUrl = resolvedPhotoUrl
            finalCustomPhotoRemoved = false
            finalNotifSound = null
            finalCallRingtone = null

            val createPrivatePayload = mutableMapOf<String, Any>(
                "userId" to cleanUid,
                "username" to finalUsername,
                "displayName" to finalDisplayName,
                "photoUrl" to finalPhotoUrl,
                "customPhotoRemoved" to false,
                "statusMessage" to finalStatusMessage,
                "familyName" to finalFamilyName,
                "notificationsEnabled" to finalNotificationsEnabled,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (resolvedEmail.isNotEmpty()) {
                createPrivatePayload["email"] = resolvedEmail
            }

            try {
                userDocRef.set(createPrivatePayload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, userDocRef.path)
                throw e
            }
        } else {
            val existingProfile = existingUserSnap.toObject(
                UserProfile::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            finalDisplayName = existingProfile?.displayName?.trim()?.takeIf { it.isNotEmpty() }
                ?: resolvedGoogleDisplayName.take(80)
            finalUsername = existingProfile?.username?.trim()?.takeIf { it.isNotEmpty() }
                ?: resolvedUsername.take(60)
            finalStatusMessage = existingProfile?.statusMessage?.trim()?.takeIf { it.isNotEmpty() }
                ?: "متاح للعائلة ❤️"
            finalFamilyName = existingProfile?.familyName?.trim()?.takeIf { it.isNotEmpty() }
                ?: "Family ❤️"
            finalNotificationsEnabled = existingProfile?.notificationsEnabled ?: true
            finalCustomPhotoRemoved = existingProfile?.customPhotoRemoved ?: false
            finalNotifSound = existingProfile?.notificationSoundUri
            finalCallRingtone = existingProfile?.callRingtoneUri

            // Preserve custom photo or intentional removal on re-login
            finalPhotoUrl = when {
                finalCustomPhotoRemoved -> ""
                !existingProfile?.photoUrl.isNullOrBlank() -> existingProfile!!.photoUrl.take(MAX_PHOTO_URL_LENGTH)
                else -> resolvedPhotoUrl
            }

            val updatePrivatePayload = mutableMapOf<String, Any>(
                "username" to finalUsername,
                "displayName" to finalDisplayName,
                "photoUrl" to finalPhotoUrl,
                "customPhotoRemoved" to finalCustomPhotoRemoved,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (resolvedEmail.isNotEmpty()) {
                updatePrivatePayload["email"] = resolvedEmail
            }

            try {
                userDocRef.update(updatePrivatePayload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, userDocRef.path)
                throw e
            }
        }

        // Upsert into global user directory (/public_profiles/{uid}) without any email/PII
        val existingPublicSnap = try {
            publicDocRef.get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, publicDocRef.path)
            throw e
        }

        if (!existingPublicSnap.exists()) {
            val createPublicPayload = mapOf(
                "uid" to cleanUid,
                "displayName" to finalDisplayName,
                "photoUrl" to finalPhotoUrl,
                "statusMessage" to finalStatusMessage,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
                "lastSeen" to FieldValue.serverTimestamp()
            )
            try {
                publicDocRef.set(createPublicPayload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, publicDocRef.path)
                throw e
            }
        } else {
            val updatePublicPayload = mapOf(
                "displayName" to finalDisplayName,
                "photoUrl" to finalPhotoUrl,
                "statusMessage" to finalStatusMessage,
                "updatedAt" to FieldValue.serverTimestamp(),
                "lastSeen" to FieldValue.serverTimestamp()
            )
            try {
                publicDocRef.update(updatePublicPayload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, publicDocRef.path)
                throw e
            }
        }

        UserProfile(
            id = cleanUid,
            userId = cleanUid,
            username = finalUsername,
            displayName = finalDisplayName,
            email = resolvedEmail,
            photoUrl = finalPhotoUrl,
            customPhotoRemoved = finalCustomPhotoRemoved,
            statusMessage = finalStatusMessage,
            familyName = finalFamilyName,
            notificationsEnabled = finalNotificationsEnabled,
            notificationSoundUri = finalNotifSound.orEmpty(),
            callRingtoneUri = finalCallRingtone.orEmpty()
        )
    }

    /**
     * Creates a full snapshot backup of the user's profile, conversations, updates, and calls
     * in `/users/{userId}/data_backups/{backupId}` before any cleanup or migration, or upon user request.
     */
    override suspend fun createFullUserDataBackup(
        userId: String,
        reason: String
    ): Result<DataBackup> = runCatching {
        val uid = userId.trim().ifBlank { requireUserId() }
        val cleanReason = reason.trim().ifBlank { "manual_full_backup" }.take(120)

        val userSnap = try {
            db.collection("users").document(uid).get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        val conversationsSnap = try {
            db.collection("conversations")
                .whereArrayContains("participantIds", uid)
                .get()
                .await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        val updatesSnap = try {
            db.collection("updates")
                .whereEqualTo("userId", uid)
                .get()
                .await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        val callsSnap = try {
            db.collection("calls")
                .whereEqualTo("userId", uid)
                .get()
                .await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        val rootJson = JSONObject()
        rootJson.put("userId", uid)
        rootJson.put("reason", cleanReason)
        rootJson.put("timestampEpochMs", System.currentTimeMillis())

        val profileJson = JSONObject()
        userSnap?.data?.forEach { (k, v) ->
            if (k != "photoUrl" || v.toString().length < 2048) {
                profileJson.put(k, v?.toString() ?: "")
            }
        }
        rootJson.put("profile", profileJson)

        val convArray = JSONArray()
        conversationsSnap?.documents?.forEach { doc ->
            val obj = JSONObject()
            obj.put("id", doc.id)
            obj.put("lastMessage", doc.getString("lastMessage") ?: "")
            obj.put("lastSenderId", doc.getString("lastSenderId") ?: "")
            convArray.put(obj)
        }
        rootJson.put("conversations", convArray)

        val updatesArray = JSONArray()
        updatesSnap?.documents?.forEach { doc ->
            val obj = JSONObject()
            obj.put("id", doc.id)
            obj.put("authorName", doc.getString("authorName") ?: "")
            obj.put("title", doc.getString("title") ?: "")
            obj.put("content", doc.getString("content") ?: "")
            obj.put("category", doc.getString("category") ?: "")
            updatesArray.put(obj)
        }
        rootJson.put("updates", updatesArray)

        val callsArray = JSONArray()
        callsSnap?.documents?.forEach { doc ->
            val obj = JSONObject()
            obj.put("id", doc.id)
            obj.put("memberName", doc.getString("memberName") ?: "")
            obj.put("callType", doc.getString("callType") ?: "")
            obj.put("direction", doc.getString("direction") ?: "")
            obj.put("durationSeconds", doc.getLong("durationSeconds") ?: 0L)
            callsArray.put(obj)
        }
        rootJson.put("calls", callsArray)

        val itemCount = (if (userSnap?.exists() == true) 1L else 0L) +
            (conversationsSnap?.size()?.toLong() ?: 0L) +
            (updatesSnap?.size()?.toLong() ?: 0L) +
            (callsSnap?.size()?.toLong() ?: 0L)

        val payloadJsonString = rootJson.toString().take(480_000).ifBlank { "{}" }
        val backupRef = db.collection("users")
            .document(uid)
            .collection("data_backups")
            .document()

        val backupPayload = mapOf(
            "userId" to uid,
            "reason" to cleanReason,
            "recordCount" to itemCount,
            "backupDataJson" to payloadJsonString,
            "backedUpAt" to FieldValue.serverTimestamp()
        )

        try {
            backupRef.set(backupPayload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, backupRef.path)
            throw e
        }

        DataBackup(
            id = backupRef.id,
            userId = uid,
            reason = cleanReason,
            recordCount = itemCount,
            backupDataJson = payloadJsonString
        )
    }

    /**
     * Manual-only demonstration data cleanup:
     * NEVER called automatically during login or startup.
     * Creates a full user data backup in `/users/{uid}/data_backups/{id}` AND individual document
     * backups in `/users/{uid}/demo_cleanup_backups/{id}` before removing any confirmed demo document.
     */
    override suspend fun cleanupDemonstrationData(userId: String): Result<Int> = runCatching {
        val uid = userId.trim().ifBlank { requireUserId() }

        // Always create a full backup before any cleanup or migration
        createFullUserDataBackup(uid, reason = "pre_cleanup_full_backup").getOrThrow()

        var deletedCount = 0

        // 1. Inspect legacy /family_members for seeded fake accounts (mom_family, dad_family, ahmed_bro)
        val membersSnap = try {
            db.collection("family_members")
                .whereEqualTo("userId", uid)
                .get()
                .await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        if (membersSnap != null) {
            for (doc in membersSnap.documents) {
                val username = doc.getString("username")
                val displayName = doc.getString("displayName")
                if (DemoDataClassifier.isSeededFamilyMember(username, displayName)) {
                    backupAndRemoveDemoDoc(
                        uid = uid,
                        sourceCollection = "family_members",
                        doc = doc,
                        summary = JSONObject(doc.data ?: emptyMap<String, Any>()).toString()
                    )
                    deletedCount++
                }
            }
        }

        // 2. Inspect legacy /messages for seeded welcome messages and fake automated replies
        val legacyMessagesSnap = try {
            db.collection("messages")
                .whereEqualTo("userId", uid)
                .get()
                .await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        if (legacyMessagesSnap != null) {
            for (doc in legacyMessagesSnap.documents) {
                val senderName = doc.getString("senderName")
                val text = doc.getString("text")
                val isFromMe = doc.getBoolean("isFromMe")
                if (DemoDataClassifier.isSeededMessage(senderName, text, isFromMe)) {
                    backupAndRemoveDemoDoc(
                        uid = uid,
                        sourceCollection = "messages",
                        doc = doc,
                        summary = JSONObject(doc.data ?: emptyMap<String, Any>()).toString()
                    )
                    deletedCount++
                }
            }
        }

        // 3. Inspect /updates for seeded demonstration posts
        val updatesSnap = try {
            db.collection("updates")
                .whereEqualTo("userId", uid)
                .get()
                .await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        if (updatesSnap != null) {
            for (doc in updatesSnap.documents) {
                val authorName = doc.getString("authorName")
                val title = doc.getString("title")
                if (DemoDataClassifier.isSeededUpdate(authorName, title)) {
                    backupAndRemoveDemoDoc(
                        uid = uid,
                        sourceCollection = "updates",
                        doc = doc,
                        summary = JSONObject(doc.data ?: emptyMap<String, Any>()).toString()
                    )
                    deletedCount++
                }
            }
        }

        deletedCount
    }

    private suspend fun backupAndRemoveDemoDoc(
        uid: String,
        sourceCollection: String,
        doc: DocumentSnapshot,
        summary: String
    ) {
        val backupRef = db.collection("users")
            .document(uid)
            .collection("demo_cleanup_backups")
            .document("${sourceCollection}_${doc.id}".take(120))

        val backupPayload = mapOf(
            "userId" to uid,
            "sourceCollection" to sourceCollection.take(60),
            "originalDocId" to doc.id.take(128),
            "summary" to summary.take(2000),
            "backedUpAt" to FieldValue.serverTimestamp()
        )

        try {
            backupRef.set(backupPayload).await()
            doc.reference.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, doc.reference.path)
        }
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
        val uid = requireUserId()
        val authUser = auth.currentUser
        val cleanDisplay = displayName.trim()
            .ifBlank { authUser?.displayName?.trim().orEmpty() }
            .ifBlank { username.trim() }
            .ifBlank { "مستخدم Family" }
            .take(80)
        val cleanUsername = username.trim()
            .ifBlank { cleanDisplay.replace(" ", "_").lowercase() }
            .take(60)
            .ifBlank { "user_${uid.take(6)}" }
        val cleanStatus = statusMessage.trim().ifBlank { "متاح للعائلة ❤️" }.take(140)
        val cleanFamily = familyName.trim().ifBlank { "Family ❤️" }.take(80)
        val cleanEmail = (email ?: authUser?.email).orEmpty().trim().take(160)

        val userDocRef = db.collection("users").document(uid)
        val publicDocRef = db.collection("public_profiles").document(uid)

        val existingSnap = try {
            userDocRef.get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, userDocRef.path)
            throw e
        }

        val existingProfile = if (existingSnap.exists()) {
            existingSnap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } else null

        val resolvedRemoved = customPhotoRemoved ?: existingProfile?.customPhotoRemoved ?: false
        val cleanPhoto = when {
            resolvedRemoved -> ""
            photoUrl != null -> photoUrl.trim().take(MAX_PHOTO_URL_LENGTH)
            !existingProfile?.photoUrl.isNullOrBlank() -> existingProfile!!.photoUrl.take(MAX_PHOTO_URL_LENGTH)
            else -> authUser?.photoUrl?.toString().orEmpty().trim().take(MAX_PHOTO_URL_LENGTH)
        }

        val resolvedNotifSound = (notificationSoundUri ?: existingProfile?.notificationSoundUri)?.take(512)
        val resolvedCallRingtone = (callRingtoneUri ?: existingProfile?.callRingtoneUri)?.take(512)
        val resolvedFcmToken = (fcmToken ?: existingProfile?.fcmToken)?.take(512)

        if (!existingSnap.exists()) {
            val createPayload = mutableMapOf<String, Any>(
                "userId" to uid,
                "username" to cleanUsername,
                "displayName" to cleanDisplay,
                "photoUrl" to cleanPhoto,
                "customPhotoRemoved" to resolvedRemoved,
                "statusMessage" to cleanStatus,
                "familyName" to cleanFamily,
                "notificationsEnabled" to notificationsEnabled,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cleanEmail.isNotEmpty()) createPayload["email"] = cleanEmail
            if (!resolvedNotifSound.isNullOrBlank()) createPayload["notificationSoundUri"] = resolvedNotifSound
            if (!resolvedCallRingtone.isNullOrBlank()) createPayload["callRingtoneUri"] = resolvedCallRingtone
            if (!resolvedFcmToken.isNullOrBlank()) createPayload["fcmToken"] = resolvedFcmToken

            try {
                userDocRef.set(createPayload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, userDocRef.path)
                throw e
            }
        } else {
            val updatePayload = mutableMapOf<String, Any>(
                "username" to cleanUsername,
                "displayName" to cleanDisplay,
                "photoUrl" to cleanPhoto,
                "customPhotoRemoved" to resolvedRemoved,
                "statusMessage" to cleanStatus,
                "familyName" to cleanFamily,
                "notificationsEnabled" to notificationsEnabled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cleanEmail.isNotEmpty()) updatePayload["email"] = cleanEmail
            if (!resolvedNotifSound.isNullOrBlank()) updatePayload["notificationSoundUri"] = resolvedNotifSound
            if (!resolvedCallRingtone.isNullOrBlank()) updatePayload["callRingtoneUri"] = resolvedCallRingtone
            if (!resolvedFcmToken.isNullOrBlank()) updatePayload["fcmToken"] = resolvedFcmToken

            try {
                userDocRef.update(updatePayload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, userDocRef.path)
                throw e
            }
        }

        // Sync displayName, photoUrl, and statusMessage to global public_profiles directory
        val existingPublicSnap = try {
            publicDocRef.get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, publicDocRef.path)
            throw e
        }

        if (!existingPublicSnap.exists()) {
            val createPublic = mapOf(
                "uid" to uid,
                "displayName" to cleanDisplay,
                "photoUrl" to cleanPhoto,
                "statusMessage" to cleanStatus,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
                "lastSeen" to FieldValue.serverTimestamp()
            )
            try {
                publicDocRef.set(createPublic).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, publicDocRef.path)
                throw e
            }
        } else {
            val updatePublic = mapOf(
                "displayName" to cleanDisplay,
                "photoUrl" to cleanPhoto,
                "statusMessage" to cleanStatus,
                "updatedAt" to FieldValue.serverTimestamp(),
                "lastSeen" to FieldValue.serverTimestamp()
            )
            try {
                publicDocRef.update(updatePublic).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, publicDocRef.path)
                throw e
            }
        }

        UserProfile(
            id = uid,
            userId = uid,
            username = cleanUsername,
            displayName = cleanDisplay,
            email = cleanEmail,
            photoUrl = cleanPhoto,
            customPhotoRemoved = resolvedRemoved,
            statusMessage = cleanStatus,
            familyName = cleanFamily,
            notificationsEnabled = notificationsEnabled,
            notificationSoundUri = resolvedNotifSound.orEmpty(),
            callRingtoneUri = resolvedCallRingtone.orEmpty(),
            fcmToken = resolvedFcmToken.orEmpty()
        )
    }

    override suspend fun updateProfilePicture(
        photoUrl: String,
        removed: Boolean
    ): Result<UserProfile> = runCatching {
        val uid = requireUserId()
        val existingSnap = db.collection("users").document(uid).get().await()
        val existing = if (existingSnap.exists()) {
            existingSnap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        } else null

        val targetPhoto = if (removed) "" else photoUrl.trim().take(MAX_PHOTO_URL_LENGTH)
        saveUserProfile(
            username = existing?.username.orEmpty(),
            displayName = existing?.displayName.orEmpty(),
            statusMessage = existing?.statusMessage ?: "متاح للعائلة ❤️",
            familyName = existing?.familyName ?: "Family ❤️",
            notificationsEnabled = existing?.notificationsEnabled ?: true,
            photoUrl = targetPhoto,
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
        val myUid = currentUserId.trim().ifBlank { requireUserId() }
        val peerUid = peerProfile.uid.trim()
        require(peerUid.isNotEmpty() && peerUid != myUid) {
            "لا يمكن بدء محادثة خاصة مع نفس الحساب."
        }

        val conversationId = ConversationIds.forParticipants(myUid, peerUid)
        val participants = ConversationIds.sortedParticipants(myUid, peerUid)
        val convRef = db.collection("conversations").document(conversationId)

        val existingSnap = try {
            convRef.get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, convRef.path)
            throw e
        }

        val cleanMyName = currentUserName.trim().ifBlank { "مستخدم Family" }.take(80)
        val cleanPeerName = peerProfile.displayName.trim().ifBlank { "مستخدم Family" }.take(80)
        val participantNames = mapOf(
            myUid to cleanMyName,
            peerUid to cleanPeerName
        )
        // Keep conversation summary photo URLs lightweight
        val safeMyPhoto = currentUserPhoto.trim().let { if (it.length <= 2048) it else "" }
        val safePeerPhoto = peerProfile.photoUrl.trim().let { if (it.length <= 2048) it else "" }
        val participantPhotos = mapOf(
            myUid to safeMyPhoto,
            peerUid to safePeerPhoto
        )

        if (!existingSnap.exists()) {
            val createPayload = mapOf(
                "conversationId" to conversationId,
                "participantIds" to participants,
                "participantNames" to participantNames,
                "participantPhotos" to participantPhotos,
                "lastMessage" to "",
                "lastSenderId" to myUid,
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            try {
                convRef.set(createPayload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, convRef.path)
                throw e
            }
            Conversation(
                id = conversationId,
                conversationId = conversationId,
                participantIds = participants,
                participantNames = participantNames,
                participantPhotos = participantPhotos,
                lastMessage = "",
                lastSenderId = myUid
            )
        } else {
            val existingConv = existingSnap.toObject(
                Conversation::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            existingConv ?: Conversation(
                id = conversationId,
                conversationId = conversationId,
                participantIds = participants,
                participantNames = participantNames,
                participantPhotos = participantPhotos
            )
        }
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
        val myUid = currentUserId.trim().ifBlank { requireUserId() }
        val cleanPeerUid = peerUid.trim()
        require(cleanPeerUid.isNotEmpty() && cleanPeerUid != myUid) {
            "يرجى اختيار مستخدم مسجل لبدء المحادثة."
        }

        val allowedTypes = listOf("text", "checkin", "heart", "image", "video", "audio", "file")
        val validType = if (messageType in allowedTypes) messageType else "text"

        val defaultMediaLabel = when (validType) {
            "image" -> "📷 صورة"
            "video" -> "🎥 مقطع فيديو"
            "audio" -> "🎤 رسالة صوتية"
            "file" -> "📎 ملف: ${mediaFileName?.takeIf { it.isNotBlank() } ?: "مرفق"}"
            else -> ""
        }
        val cleanText = text.trim().ifBlank { defaultMediaLabel }.take(2000)
        require(cleanText.isNotEmpty()) { "الرسالة فارغة" }

        val cleanMyName = currentUserName.trim().ifBlank { "مستخدم Family" }.take(80)
        val cleanPeerName = peerName.trim().ifBlank { "مستخدم Family" }.take(80)

        val conversationId = ConversationIds.forParticipants(myUid, cleanPeerUid)
        val participants = ConversationIds.sortedParticipants(myUid, cleanPeerUid)
        val convRef = db.collection("conversations").document(conversationId)
        val msgRef = convRef.collection("messages").document()
        val messageId = msgRef.id

        val participantNames = mapOf(
            myUid to cleanMyName,
            cleanPeerUid to cleanPeerName
        )
        val safeMyPhoto = currentUserPhoto.trim().let { if (it.length <= 2048) it else "" }
        val safePeerPhoto = peerPhoto.trim().let { if (it.length <= 2048) it else "" }
        val participantPhotos = mapOf(
            myUid to safeMyPhoto,
            cleanPeerUid to safePeerPhoto
        )

        val existingConvSnap = try {
            convRef.get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, convRef.path)
            throw e
        }

        val batch = db.batch()
        if (!existingConvSnap.exists()) {
            val createConvPayload = mapOf(
                "conversationId" to conversationId,
                "participantIds" to participants,
                "participantNames" to participantNames,
                "participantPhotos" to participantPhotos,
                "lastMessage" to cleanText.take(1000),
                "lastSenderId" to myUid,
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            batch.set(convRef, createConvPayload)
        } else {
            val updateConvPayload = mapOf(
                "participantNames" to participantNames,
                "participantPhotos" to participantPhotos,
                "lastMessage" to cleanText.take(1000),
                "lastSenderId" to myUid,
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            batch.update(convRef, updateConvPayload)
        }

        val cleanMediaUrl = mediaUrl?.trim()?.take(MAX_MEDIA_URL_LENGTH)
        val cleanFileName = mediaFileName?.trim()?.take(255)
        val cleanMimeType = mediaMimeType?.trim()?.take(120)
        val cleanSizeBytes = mediaSizeBytes?.coerceIn(0L, 104_857_600L)
        val cleanDurationMs = mediaDurationMs?.coerceIn(0L, 3_600_000L)

        val msgPayload = mutableMapOf<String, Any>(
            "messageId" to messageId,
            "conversationId" to conversationId,
            "participantIds" to participants,
            "senderId" to myUid,
            "senderName" to cleanMyName,
            "text" to cleanText,
            "messageType" to validType,
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (!cleanMediaUrl.isNullOrBlank()) msgPayload["mediaUrl"] = cleanMediaUrl
        if (!cleanFileName.isNullOrBlank()) msgPayload["mediaFileName"] = cleanFileName
        if (!cleanMimeType.isNullOrBlank()) msgPayload["mediaMimeType"] = cleanMimeType
        if (cleanSizeBytes != null) msgPayload["mediaSizeBytes"] = cleanSizeBytes
        if (cleanDurationMs != null) msgPayload["mediaDurationMs"] = cleanDurationMs

        batch.set(msgRef, msgPayload)

        try {
            batch.commit().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, msgRef.path)
            throw e
        }

        DirectMessage(
            id = messageId,
            messageId = messageId,
            conversationId = conversationId,
            participantIds = participants,
            senderId = myUid,
            senderName = cleanMyName,
            text = cleanText,
            messageType = validType,
            mediaUrl = cleanMediaUrl.orEmpty(),
            mediaFileName = cleanFileName.orEmpty(),
            mediaMimeType = cleanMimeType.orEmpty(),
            mediaSizeBytes = cleanSizeBytes ?: 0L,
            mediaDurationMs = cleanDurationMs ?: 0L
        )
    }

    override suspend fun sendCallSignal(
        callerId: String,
        callerName: String,
        callerPhoto: String?,
        calleeId: String,
        calleeName: String,
        callType: String
    ): Result<CallSignal> = runCatching {
        val myUid = callerId.trim().ifBlank { requireUserId() }
        val cleanCalleeId = calleeId.trim()
        require(cleanCalleeId.isNotEmpty() && cleanCalleeId != myUid) {
            "يرجى اختيار عضو عائلة لإجراء المكالمة"
        }

        val validType = if (callType == "video") "video" else "voice"
        val cleanCallerName = callerName.trim().ifBlank { "مستخدم Family" }.take(80)
        val cleanCalleeName = calleeName.trim().ifBlank { "عضو العائلة" }.take(80)
        val cleanPhoto = callerPhoto?.trim()?.take(2048)

        val docRef = db.collection("call_signals").document()
        val payload = mutableMapOf<String, Any>(
            "signalId" to docRef.id,
            "callerId" to myUid,
            "callerName" to cleanCallerName,
            "calleeId" to cleanCalleeId,
            "calleeName" to cleanCalleeName,
            "callType" to validType,
            "status" to "ringing",
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (!cleanPhoto.isNullOrBlank()) {
            payload["callerPhoto"] = cleanPhoto
        }

        try {
            docRef.set(payload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            throw e
        }

        CallSignal(
            id = docRef.id,
            signalId = docRef.id,
            callerId = myUid,
            callerName = cleanCallerName,
            callerPhoto = cleanPhoto.orEmpty(),
            calleeId = cleanCalleeId,
            calleeName = cleanCalleeName,
            callType = validType,
            status = "ringing"
        )
    }

    override suspend fun updateCallSignalStatus(
        signalId: String,
        status: String
    ): Result<Unit> = runCatching {
        requireUserId()
        if (signalId.isBlank()) return@runCatching
        val normalizedStatus = if (status == "answered") "accepted" else status
        val validStatus = if (normalizedStatus in listOf("ringing", "accepted", "declined", "ended")) {
            normalizedStatus
        } else {
            "ended"
        }
        val docRef = db.collection("call_signals").document(signalId)
        try {
            docRef.update(
                mapOf(
                    "status" to validStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            throw e
        }
    }

    override suspend fun logCall(
        memberName: String,
        memberRelation: String,
        callType: String,
        direction: String,
        durationSeconds: Long,
        peerUid: String
    ): Result<String> = runCatching {
        val uid = requireUserId()
        val validCallType = if (callType == "video") "video" else "voice"
        val validDirection = if (direction in listOf("outgoing", "incoming", "missed")) direction else "outgoing"
        val validDuration = durationSeconds.coerceIn(0L, 86400L)

        val docRef = db.collection("calls").document()
        val payload = mutableMapOf<String, Any>(
            "userId" to uid,
            "memberName" to memberName.trim().ifBlank { "مستخدم Family" }.take(80),
            "memberRelation" to memberRelation.trim().ifBlank { "عضو مسجل" }.take(60),
            "callType" to validCallType,
            "direction" to validDirection,
            "durationSeconds" to validDuration,
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (peerUid.isNotBlank()) {
            payload["peerUid"] = peerUid.trim().take(128)
        }
        try {
            docRef.set(payload).await()
            docRef.id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            throw e
        }
    }

    override suspend fun postFamilyUpdate(
        authorName: String,
        title: String,
        content: String,
        category: String
    ): Result<String> = runCatching {
        val uid = requireUserId()
        val validCategory = if (category in listOf("family_news", "occasion", "release")) category else "family_news"

        val docRef = db.collection("updates").document()
        val payload = mapOf(
            "userId" to uid,
            "authorName" to authorName.trim().ifBlank { "مستخدم Family" }.take(80),
            "title" to title.trim().ifBlank { "تحديث عائلي" }.take(120),
            "content" to content.trim().ifBlank { "❤️" }.take(1000),
            "category" to validCategory,
            "likesCount" to 0L,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            docRef.set(payload).await()
            docRef.id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            throw e
        }
    }

    override suspend fun likeFamilyUpdate(updateId: String, currentLikes: Long): Result<Unit> = runCatching {
        requireUserId()
        val docRef = db.collection("updates").document(updateId)
        val nextLikes = (currentLikes + 1L).coerceIn(0L, 100000L)
        val payload = mapOf(
            "likesCount" to nextLikes,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            docRef.update(payload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            throw e
        }
    }
}
