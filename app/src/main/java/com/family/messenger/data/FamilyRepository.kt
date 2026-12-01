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
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest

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

    private fun isOfflineError(error: Throwable): Boolean {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError?.code == FirebaseFirestoreException.Code.UNAVAILABLE) return true
        val msg = error.message?.lowercase().orEmpty()
        return msg.contains("offline") || msg.contains("unavailable")
    }

    private suspend fun getDocumentResilient(docRef: com.google.firebase.firestore.DocumentReference): DocumentSnapshot? {
        try {
            withTimeoutOrNull(1500L) { db.enableNetwork().await() }
        } catch (_: Exception) {
        }

        // Attempt 1 & 2 (handles brief Wi-Fi/LTE handovers or cold gRPC start right after Google Sign-In)
        for (attempt in 0..1) {
            try {
                val snap = withTimeoutOrNull(3500L) { docRef.get().await() }
                if (snap != null) return snap
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isOfflineError(e)) {
                    handleFirestoreError(e, OperationType.GET, docRef.path)
                    throw e
                }
                if (attempt == 0) {
                    delay(700L)
                }
            }
        }

        // Offline fallback: read from local Firestore cache instead of failing login
        return try {
            docRef.get(Source.CACHE).await()
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveUserProfile(
        username: String,
        displayName: String = username,
        statusMessage: String = "متاح للعائلة ❤️",
        familyName: String = "عائلتي ❤️",
        notificationsEnabled: Boolean = true,
        seedStarterDataIfNew: Boolean = true
    ): Result<UserProfile> = runCatching {
        val uid = requireUserId()
        val cleanUsername = username.trim().take(40).let { if (it.length < 2) "${it}_1" else it }
        val cleanDisplay = displayName.trim().ifBlank { cleanUsername }.take(60)
        val cleanStatus = statusMessage.trim().ifBlank { "متاح للعائلة ❤️" }.take(120)
        val cleanFamily = familyName.trim().ifBlank { "عائلتي ❤️" }.take(60)

        try {
            withTimeoutOrNull(2500L) { auth.currentUser?.getIdToken(false)?.await() }
        } catch (_: Exception) {
        }

        val docRef = db.collection("users").document(uid)
        val existingSnap = getDocumentResilient(docRef)

        if (existingSnap == null || !existingSnap.exists()) {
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
                // Firestore queues writes locally immediately; await server ack with a bounded timeout so offline logins still succeed and auto-sync later
                val writeTask = docRef.set(createPayload)
                withTimeoutOrNull(4500L) { writeTask.await() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isOfflineError(e)) {
                    handleFirestoreError(e, OperationType.CREATE, docRef.path)
                    throw e
                }
            }

            if (seedStarterDataIfNew) {
                seedInitialFamilySpace(uid, cleanDisplay)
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
                val writeTask = docRef.update(updatePayload)
                withTimeoutOrNull(4500L) { writeTask.await() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isOfflineError(e)) {
                    handleFirestoreError(e, OperationType.UPDATE, docRef.path)
                    throw e
                }
            }
        }

        upsertDirectoryEntry(uid, cleanUsername, cleanDisplay)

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

    fun usernameLookupKey(username: String): String {
        val normalized = username.trim().lowercase()
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private suspend fun upsertDirectoryEntry(uid: String, username: String, displayName: String) {
        val cleanUser = username.trim().take(40)
        if (cleanUser.length < 2) return
        val key = usernameLookupKey(cleanUser)
        val docRef = db.collection("user_directory").document(key)
        try {
            val snap = getDocumentResilient(docRef)
            if (snap == null || !snap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "username" to cleanUser,
                    "displayName" to displayName.trim().ifBlank { cleanUser }.take(60),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val task = docRef.set(payload)
                withTimeoutOrNull(3000L) { task.await() }
            } else if (snap.getString("userId") == uid) {
                val payload = mapOf(
                    "username" to cleanUser,
                    "displayName" to displayName.trim().ifBlank { cleanUser }.take(60),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val task = docRef.update(payload)
                withTimeoutOrNull(3000L) { task.await() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
        }
    }

    suspend fun lookupUserByUsername(username: String): Result<UserDirectoryEntry?> = runCatching {
        requireUserId()
        val clean = username.trim().lowercase()
        if (clean.length < 2) return@runCatching null
        val docRef = db.collection("user_directory").document(usernameLookupKey(clean))
        try {
            val snap = docRef.get().await()
            if (snap.exists()) {
                snap.toObject(UserDirectoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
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

    private suspend fun seedInitialFamilySpace(uid: String, userDisplayName: String) {
        try {
            val existingMembers = withTimeoutOrNull(3000L) {
                db.collection("family_members")
                    .whereEqualTo("userId", uid)
                    .get()
                    .await()
            } ?: return
            if (!existingMembers.isEmpty) return

            // Add 2 approved starter family members and 1 pending request
            val starterMembers = listOf(
                mapOf(
                    "userId" to uid,
                    "username" to "mom_family",
                    "displayName" to "ست الحبايب (أمي)",
                    "relation" to "الأم",
                    "status" to "approved",
                    "isOnline" to true,
                    "avatarColor" to "#D81B60",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                mapOf(
                    "userId" to uid,
                    "username" to "dad_family",
                    "displayName" to "والدي الغالي (أبي)",
                    "relation" to "الأب",
                    "status" to "approved",
                    "isOnline" to true,
                    "avatarColor" to "#167C63",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                mapOf(
                    "userId" to uid,
                    "username" to "ahmed_bro",
                    "displayName" to "أحمد",
                    "relation" to "الأخ",
                    "status" to "pending",
                    "isOnline" to false,
                    "avatarColor" to "#1E88E5",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            for (member in starterMembers) {
                val task = db.collection("family_members").document().set(member)
                withTimeoutOrNull(1500L) { task.await() }
            }

            // Add welcome messages in Family Group
            val welcomeMessages = listOf(
                mapOf(
                    "userId" to uid,
                    "conversationId" to "family_group",
                    "conversationTitle" to "محادثة العائلة ❤️",
                    "senderName" to "ست الحبايب (أمي)",
                    "text" to "نورت بيتك وعائلتك يا $userDisplayName ❤️ طمنا عليك دايمًا!",
                    "isFromMe" to false,
                    "messageType" to "text",
                    "createdAt" to FieldValue.serverTimestamp()
                ),
                mapOf(
                    "userId" to uid,
                    "conversationId" to "family_group",
                    "conversationTitle" to "محادثة العائلة ❤️",
                    "senderName" to "والدي الغالي (أبي)",
                    "text" to "أهلاً بك في مساحة العائلة الخاصة. تجمعنا المودة والاطمئنان.",
                    "isFromMe" to false,
                    "messageType" to "checkin",
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            for (msg in welcomeMessages) {
                val task = db.collection("messages").document().set(msg)
                withTimeoutOrNull(1500L) { task.await() }
            }

            // Add starter family update & release info
            val starterUpdates = listOf(
                mapOf(
                    "userId" to uid,
                    "authorName" to "ست الحبايب (أمي)",
                    "title" to "تجمع الغداء العائلي يوم الجمعة",
                    "content" to "في انتظاركم جميعًا يوم الجمعة القادم بعد الصلاة، لا تتأخروا ❤️",
                    "category" to "occasion",
                    "likesCount" to 3L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                mapOf(
                    "userId" to uid,
                    "authorName" to "نظام Family",
                    "title" to "الإصدار 1.0.0 — متصل ومؤمّن",
                    "content" to "تم ربط حساب Google وقاعدة بيانات العائلة الفورية بنجاح مع حماية كاملة لأفراد الأسرة (بحد أقصى 5 أعضاء معتمدين).",
                    "category" to "release",
                    "likesCount" to 5L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            for (upd in starterUpdates) {
                val task = db.collection("updates").document().set(upd)
                withTimeoutOrNull(1500L) { task.await() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Non-fatal if seeding encounters an issue
            handleFirestoreError(e, OperationType.WRITE, "seedInitialFamilySpace")
        }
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

    fun observeCallSessions(userId: String = requireUserId()): Flow<List<CallSession>> = flow {
        val path = "call_sessions"
        emitAll(
            db.collection(path)
                .whereArrayContains("participantUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CallSession::class.java,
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

    fun observeCallSession(sessionId: String, userId: String = requireUserId()): Flow<CallSession?> = flow {
        val path = "call_sessions/$sessionId"
        emitAll(
            db.collection("call_sessions").document(sessionId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            CallSession::class.java,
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

    suspend fun createCallSession(
        callerName: String,
        callerUsername: String,
        calleeName: String,
        calleeUsername: String,
        memberRelation: String,
        callType: String
    ): Result<CallSession> = runCatching {
        val uid = requireUserId()
        val validCallType = if (callType == "video") "video" else "voice"
        val cleanCallerName = callerName.trim().ifBlank { "عضو العائلة" }.take(60)
        val cleanCallerUsername = callerUsername.trim().take(40)
        val cleanCalleeName = calleeName.trim().ifBlank { "أفراد العائلة" }.take(60)
        val cleanCalleeUsername = calleeUsername.trim().take(40)
        val cleanRelation = memberRelation.trim().ifBlank { "العائلة" }.take(40)

        val calleeUid = if (cleanCalleeUsername.length >= 2) {
            lookupUserByUsername(cleanCalleeUsername).getOrNull()?.userId.orEmpty().take(128)
        } else {
            ""
        }
        val participants = listOfNotNull(
            uid,
            calleeUid.takeIf { it.isNotBlank() && it != uid }
        ).distinct()

        val docRef = db.collection("call_sessions").document()
        val callerVideoOn = validCallType == "video"
        val payload = mapOf(
            "callerUid" to uid,
            "callerName" to cleanCallerName,
            "callerUsername" to cleanCallerUsername,
            "calleeUid" to calleeUid,
            "calleeName" to cleanCalleeName,
            "calleeUsername" to cleanCalleeUsername,
            "memberRelation" to cleanRelation,
            "participantUids" to participants,
            "callType" to validCallType,
            "status" to "ringing",
            "callerVideoEnabled" to callerVideoOn,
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
        try {
            docRef.set(payload).await()
            CallSession(
                id = docRef.id,
                callerUid = uid,
                callerName = cleanCallerName,
                callerUsername = cleanCallerUsername,
                calleeUid = calleeUid,
                calleeName = cleanCalleeName,
                calleeUsername = cleanCalleeUsername,
                memberRelation = cleanRelation,
                participantUids = participants,
                callType = validCallType,
                status = "ringing",
                callerVideoEnabled = callerVideoOn,
                calleeVideoEnabled = false,
                callerCameraFacing = "front",
                calleeCameraFacing = "front"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            throw e
        }
    }

    suspend fun updateCallSession(sessionId: String, updates: Map<String, Any>): Result<Unit> = runCatching {
        requireUserId()
        val docRef = db.collection("call_sessions").document(sessionId)
        val payload = updates.toMutableMap().apply {
            put("updatedAt", FieldValue.serverTimestamp())
        }
        try {
            docRef.update(payload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            throw e
        }
    }

    suspend fun endCallSession(
        sessionId: String,
        endedByName: String,
        rejected: Boolean = false
    ): Result<Unit> = runCatching {
        val uid = requireUserId()
        val docRef = db.collection("call_sessions").document(sessionId)
        val statusValue = if (rejected) "rejected" else "ended"
        val cleanName = endedByName.trim().ifBlank { "الطرف الآخر" }.take(60)
        val payload = mapOf(
            "status" to statusValue,
            "endedByUid" to uid,
            "endedByName" to cleanName,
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

    suspend fun sendIceCandidate(
        sessionId: String,
        participantUids: List<String>,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String
    ): Result<Unit> = runCatching {
        val uid = requireUserId()
        val participants = (participantUids + uid).filter { it.isNotBlank() }.distinct().take(2)
        val cleanCandidate = candidate.trim().take(2048)
        require(cleanCandidate.isNotEmpty()) { "ICE candidate empty" }
        val docRef = db.collection("call_sessions")
            .document(sessionId)
            .collection("ice_candidates")
            .document()
        val payload = mapOf(
            "senderUid" to uid,
            "participantUids" to participants,
            "sdpMid" to sdpMid.take(64),
            "sdpMLineIndex" to sdpMLineIndex.coerceIn(0, 16),
            "candidate" to cleanCandidate,
            "createdAt" to FieldValue.serverTimestamp()
        )
        try {
            docRef.set(payload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            throw e
        }
    }

    fun observeIceCandidates(sessionId: String, userId: String = requireUserId()): Flow<List<IceCandidateRecord>> = flow {
        val path = "call_sessions/$sessionId/ice_candidates"
        emitAll(
            db.collection("call_sessions")
                .document(sessionId)
                .collection("ice_candidates")
                .whereArrayContains("participantUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        IceCandidateRecord::class.java,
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
}
