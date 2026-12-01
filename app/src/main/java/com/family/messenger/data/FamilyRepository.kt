package com.family.messenger.data

import android.content.Context
import com.family.messenger.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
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

class FamilyRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("يجب تسجيل الدخول بحساب Google أولاً.")
    }

    fun observeUserProfile(userId: String = requireUserId()): Flow<UserProfile?> = flow {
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

    fun observeFamilyMembers(userId: String = requireUserId()): Flow<List<FamilyMember>> = flow {
        val path = "family_members"
        emitAll(
            db.collection(path)
                .whereEqualTo("userId", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FamilyMember::class.java,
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

    fun observeMessages(userId: String = requireUserId()): Flow<List<ChatMessage>> = flow {
        val path = "messages"
        emitAll(
            db.collection(path)
                .whereEqualTo("userId", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatMessage::class.java,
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

    fun observeCalls(userId: String = requireUserId()): Flow<List<CallRecord>> = flow {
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

    fun observeUpdates(userId: String = requireUserId()): Flow<List<FamilyUpdate>> = flow {
        val path = "updates"
        emitAll(
            db.collection(path)
                .whereEqualTo("userId", userId)
                .snapshots()
                .map { snapshot ->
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

    suspend fun getUserProfile(userId: String = requireUserId()): Result<UserProfile?> = runCatching {
        val docRef = db.collection("users").document(userId)
        try {
            val snap = docRef.get().await()
            if (snap.exists()) {
                snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
            throw e
        }
    }

    suspend fun saveUserProfile(
        username: String,
        displayName: String = username,
        statusMessage: String = "متاح للعائلة ❤️",
        familyName: String = "عائلتي ❤️",
        notificationsEnabled: Boolean = true,
        seedStarterDataIfNew: Boolean = false
    ): Result<UserProfile> = runCatching {
        val uid = requireUserId()
        val cleanUsername = username.trim().take(40).let { if (it.length < 2) "${it}_1" else it }
        val cleanDisplay = displayName.trim().ifBlank { cleanUsername }.take(60)
        val cleanStatus = statusMessage.trim().ifBlank { "متاح للعائلة ❤️" }.take(120)
        val cleanFamily = familyName.trim().ifBlank { "عائلتي ❤️" }.take(60)

        val docRef = db.collection("users").document(uid)
        val existingSnap = try {
            docRef.get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
            throw e
        }

        if (!existingSnap.exists()) {
            val createPayload = mapOf(
                "userId" to uid,
                "username" to cleanUsername,
                "displayName" to cleanDisplay,
                "statusMessage" to cleanStatus,
                "familyName" to cleanFamily,
                "notificationsEnabled" to notificationsEnabled,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            try {
                docRef.set(createPayload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, docRef.path)
                throw e
            }
} else {
            val updatePayload = mapOf(
                "username" to cleanUsername,
                "displayName" to cleanDisplay,
                "statusMessage" to cleanStatus,
                "familyName" to cleanFamily,
                "notificationsEnabled" to notificationsEnabled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            try {
                docRef.update(updatePayload).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, docRef.path)
                throw e
            }
        }

        UserProfile(
            id = uid,
            userId = uid,
            username = cleanUsername,
            displayName = cleanDisplay,
            statusMessage = cleanStatus,
            familyName = cleanFamily,
            notificationsEnabled = notificationsEnabled
        )
    }

    suspend fun addFamilyMember(
        username: String,
        displayName: String,
        relation: String,
        status: String = "approved"
    ): Result<String> = runCatching {
        val uid = requireUserId()
        val cleanUser = username.trim().take(40).let { if (it.length < 2) "${it}_m" else it }
        val cleanDisplay = displayName.trim().ifBlank { cleanUser }.take(60)
        val cleanRelation = relation.trim().ifBlank { "عضو العائلة" }.take(40)
        val validStatus = if (status == "pending") "pending" else "approved"

        val colors = listOf("#167C63", "#D81B60", "#1E88E5", "#8E24AA", "#F4511E")
        val avatarColor = colors[kotlin.math.abs(cleanUser.hashCode()) % colors.size]

        val docRef = db.collection("family_members").document()
        val payload = mapOf(
            "userId" to uid,
            "username" to cleanUser,
            "displayName" to cleanDisplay,
            "relation" to cleanRelation,
            "status" to validStatus,
            "isOnline" to true,
            "avatarColor" to avatarColor,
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

    suspend fun approveFamilyMember(memberId: String): Result<Unit> = runCatching {
        requireUserId()
        val docRef = db.collection("family_members").document(memberId)
        val payload = mapOf(
            "status" to "approved",
            "isOnline" to true,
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

    suspend fun deleteFamilyMember(memberId: String): Result<Unit> = runCatching {
        requireUserId()
        val docRef = db.collection("family_members").document(memberId)
        try {
            docRef.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            throw e
        }
    }

    suspend fun sendMessage(
        conversationId: String,
        conversationTitle: String,
        senderName: String,
        text: String,
        isFromMe: Boolean = true,
        messageType: String = "text"
    ): Result<String> = runCatching {
        val uid = requireUserId()
        val cleanText = text.trim().take(1000)
        require(cleanText.isNotEmpty()) { "الرسالة فارغة" }
        val validType = if (messageType in listOf("text", "checkin", "heart")) messageType else "text"

        val docRef = db.collection("messages").document()
        val payload = mapOf(
            "userId" to uid,
            "conversationId" to conversationId.trim().ifBlank { "family_group" }.take(80),
            "conversationTitle" to conversationTitle.trim().ifBlank { "محادثة العائلة ❤️" }.take(60),
            "senderName" to senderName.trim().ifBlank { "أنا" }.take(60),
            "text" to cleanText,
            "isFromMe" to isFromMe,
            "messageType" to validType,
            "createdAt" to FieldValue.serverTimestamp()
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

    suspend fun logCall(
        memberName: String,
        memberRelation: String,
        callType: String,
        direction: String = "outgoing",
        durationSeconds: Long = 0L
    ): Result<String> = runCatching {
        val uid = requireUserId()
        val validCallType = if (callType == "video") "video" else "voice"
        val validDirection = if (direction in listOf("outgoing", "incoming", "missed")) direction else "outgoing"
        val validDuration = durationSeconds.coerceIn(0L, 86400L)

        val docRef = db.collection("calls").document()
        val payload = mapOf(
            "userId" to uid,
            "memberName" to memberName.trim().ifBlank { "أفراد العائلة" }.take(60),
            "memberRelation" to memberRelation.trim().ifBlank { "العائلة" }.take(40),
            "callType" to validCallType,
            "direction" to validDirection,
            "durationSeconds" to validDuration,
            "createdAt" to FieldValue.serverTimestamp()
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

    suspend fun postFamilyUpdate(
        authorName: String,
        title: String,
        content: String,
        category: String = "family_news"
    ): Result<String> = runCatching {
        val uid = requireUserId()
        val validCategory = if (category in listOf("family_news", "occasion", "release")) category else "family_news"

        val docRef = db.collection("updates").document()
        val payload = mapOf(
            "userId" to uid,
            "authorName" to authorName.trim().ifBlank { "عضو العائلة" }.take(60),
            "title" to title.trim().ifBlank { "تحديث عائلي" }.take(100),
            "content" to content.trim().ifBlank { "❤️" }.take(500),
            "category" to validCategory,
            "likesCount" to 1L,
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

    suspend fun likeFamilyUpdate(updateId: String, currentLikes: Long): Result<Unit> = runCatching {
        requireUserId()
        val docRef = db.collection("updates").document(updateId)
        val nextLikes = (currentLikes + 1L).coerceIn(0L, 10000L)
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
