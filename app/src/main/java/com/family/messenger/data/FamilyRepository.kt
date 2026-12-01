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

interface FamilyDataSource {
    fun observeUserProfile(userId: String): Flow<UserProfile?>
    fun observePublicDirectory(): Flow<List<PublicProfile>>
    fun observeConversations(userId: String): Flow<List<Conversation>>
    fun observeConversationMessages(conversationId: String, userId: String): Flow<List<DirectMessage>>
    fun observeCalls(userId: String): Flow<List<CallRecord>>
    fun observeUpdates(userId: String): Flow<List<FamilyUpdate>>

    suspend fun autoRegisterGoogleUser(
        uid: String,
        googleDisplayName: String?,
        googleEmail: String?,
        googlePhotoUrl: String?
    ): Result<UserProfile>

    suspend fun cleanupDemonstrationData(userId: String): Result<Int>

    suspend fun saveUserProfile(
        username: String,
        displayName: String,
        statusMessage: String = "متاح للعائلة ❤️",
        familyName: String = "Family ❤️",
        notificationsEnabled: Boolean = true,
        photoUrl: String? = null,
        email: String? = null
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
        messageType: String = "text"
    ): Result<DirectMessage>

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
                    snapshot.toObjects(
                        FamilyUpdate::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                        .filterNot { DemoDataClassifier.isSeededUpdate(it.authorName, it.title) }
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
     * Never requires a separate username form, administrator approval, or manual confirmation.
     * Never seeds fake contacts, fake messages, or demo posts.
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
        val resolvedPhotoUrl = googlePhotoUrl?.trim().orEmpty().take(1024)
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

        if (!existingUserSnap.exists()) {
            finalDisplayName = resolvedGoogleDisplayName.take(80)
            finalUsername = resolvedUsername.take(60)
            finalStatusMessage = "متاح للعائلة ❤️"
            finalFamilyName = "Family ❤️"
            finalNotificationsEnabled = true
            finalPhotoUrl = resolvedPhotoUrl

            val createPrivatePayload = mutableMapOf<String, Any>(
                "userId" to cleanUid,
                "username" to finalUsername,
                "displayName" to finalDisplayName,
                "photoUrl" to finalPhotoUrl,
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
            finalPhotoUrl = resolvedPhotoUrl.ifBlank { existingProfile?.photoUrl.orEmpty() }.take(1024)

            val updatePrivatePayload = mutableMapOf<String, Any>(
                "username" to finalUsername,
                "displayName" to finalDisplayName,
                "photoUrl" to finalPhotoUrl,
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
            statusMessage = finalStatusMessage,
            familyName = finalFamilyName,
            notificationsEnabled = finalNotificationsEnabled
        )
    }

    /**
     * Inspects the database for known demonstration records created by earlier app versions,
     * creates a backup record in `/users/{uid}/demo_cleanup_backups/{id}` before deletion,
     * and deletes only confirmed demonstration records while preserving real user content.
     */
    override suspend fun cleanupDemonstrationData(userId: String): Result<Int> = runCatching {
        val uid = userId.trim().ifBlank { requireUserId() }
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
                        summary = "Seeded member: username=$username, displayName=$displayName"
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
                        summary = "Seeded message: sender=$senderName, text=${text?.take(120)}"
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
                        summary = "Seeded update: author=$authorName, title=$title"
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
        email: String?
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
        val cleanPhoto = (photoUrl ?: authUser?.photoUrl?.toString()).orEmpty().trim().take(1024)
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

        if (!existingSnap.exists()) {
            val createPayload = mutableMapOf<String, Any>(
                "userId" to uid,
                "username" to cleanUsername,
                "displayName" to cleanDisplay,
                "photoUrl" to cleanPhoto,
                "statusMessage" to cleanStatus,
                "familyName" to cleanFamily,
                "notificationsEnabled" to notificationsEnabled,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cleanEmail.isNotEmpty()) {
                createPayload["email"] = cleanEmail
            }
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
                "statusMessage" to cleanStatus,
                "familyName" to cleanFamily,
                "notificationsEnabled" to notificationsEnabled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cleanEmail.isNotEmpty()) {
                updatePayload["email"] = cleanEmail
            }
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
            statusMessage = cleanStatus,
            familyName = cleanFamily,
            notificationsEnabled = notificationsEnabled
        )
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
        val participantPhotos = mapOf(
            myUid to currentUserPhoto.trim().take(1024),
            peerUid to peerProfile.photoUrl.trim().take(1024)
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
        messageType: String
    ): Result<DirectMessage> = runCatching {
        val myUid = currentUserId.trim().ifBlank { requireUserId() }
        val cleanPeerUid = peerUid.trim()
        require(cleanPeerUid.isNotEmpty() && cleanPeerUid != myUid) {
            "يرجى اختيار مستخدم مسجل لبدء المحادثة."
        }
        val cleanText = text.trim().take(2000)
        require(cleanText.isNotEmpty()) { "الرسالة فارغة" }

        val validType = if (messageType in listOf("text", "checkin", "heart")) messageType else "text"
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
        val participantPhotos = mapOf(
            myUid to currentUserPhoto.trim().take(1024),
            cleanPeerUid to peerPhoto.trim().take(1024)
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

        val msgPayload = mapOf(
            "messageId" to messageId,
            "conversationId" to conversationId,
            "participantIds" to participants,
            "senderId" to myUid,
            "senderName" to cleanMyName,
            "text" to cleanText,
            "messageType" to validType,
            "createdAt" to FieldValue.serverTimestamp()
        )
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
            messageType = validType
        )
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
