package com.family.messenger.data

import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.ServerTimestamp

/**
 * Deterministic 1-to-1 private conversation ID builder.
 * Always produces the same sorted ID for any pair of user UIDs so both participants
 * share one canonical `/conversations/{uidA}__{uidB}` document and message stream.
 */
object ConversationIds {
    fun privateConversationId(uidA: String, uidB: String): String {
        val cleanA = uidA.trim()
        val cleanB = uidB.trim()
        require(cleanA.isNotEmpty() && cleanB.isNotEmpty()) { "User UIDs must not be blank" }
        require(cleanA != cleanB) { "Cannot create a private conversation with yourself" }
        return if (cleanA < cleanB) "${cleanA}__${cleanB}" else "${cleanB}__${cleanA}"
    }

    fun sortedParticipants(uidA: String, uidB: String): List<String> {
        val cleanA = uidA.trim()
        val cleanB = uidB.trim()
        return if (cleanA < cleanB) listOf(cleanA, cleanB) else listOf(cleanB, cleanA)
    }
}

/**
 * Private user profile stored at `/users/{userId}`.
 */
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String = "",
    val customPhotoRemoved: Boolean = false,
    val statusMessage: String = "متصل مع العائلة ❤️",
    val familyName: String = "عائلتي",
    val notificationsEnabled: Boolean = true,
    val notificationSoundUri: String = "DEFAULT_NOTIFICATION",
    val callRingtoneUri: String = "DEFAULT_RINGTONE",
    val fcmToken: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

/**
 * Public registered user directory entry stored at `/public_profiles/{uid}`.
 * Every user who signs in with Google is immediately registered here so anyone
 * in the app can start a real 1-to-1 conversation or call without invitations or approval.
 */
data class PublicProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val photoUrl: String = "",
    val statusMessage: String = "متصل مع العائلة ❤️",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    @ServerTimestamp val lastSeen: Timestamp? = null
)

/**
 * Private 1-to-1 conversation metadata stored at `/conversations/{conversationId}`.
 */
data class Conversation(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val participantIds: List<String> = emptyList(),
    val participantNames: Map<String, String> = emptyMap(),
    val participantPhotos: Map<String, String> = emptyMap(),
    val lastMessage: String = "",
    val lastSenderId: String = "",
    @ServerTimestamp val lastMessageAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun peerUid(currentUid: String): String =
        participantIds.firstOrNull { it != currentUid }.orEmpty()

    fun peerName(currentUid: String): String {
        val peer = peerUid(currentUid)
        return participantNames[peer]?.takeIf { it.isNotBlank() } ?: "فرد من العائلة"
    }

    fun peerPhoto(currentUid: String): String {
        val peer = peerUid(currentUid)
        return participantPhotos[peer].orEmpty()
    }
}

/**
 * Individual real-time message inside `/conversations/{conversationId}/messages/{messageId}`.
 * Supports text, check-ins, hearts, images, videos, voice notes (audio), and files.
 */
data class DirectMessage(
    @DocumentId val id: String = "",
    val messageId: String = "",
    val conversationId: String = "",
    val participantIds: List<String> = emptyList(),
    val senderId: String = "",
    val senderName: String = "",
    val text: String = "",
    val messageType: String = "text", // text | checkin | heart | image | video | audio | file
    val mediaUrl: String = "",
    val mediaFileName: String = "",
    val mediaMimeType: String = "",
    val mediaSizeBytes: Long = 0L,
    val mediaDurationMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

/**
 * Payload produced by FamilyMediaManager when attaching photos, videos, files, or voice notes.
 */
data class MediaAttachmentPayload(
    val messageType: String, // image | video | audio | file
    val mediaUrl: String,
    val mediaFileName: String,
    val mediaMimeType: String,
    val mediaSizeBytes: Long,
    val mediaDurationMs: Long = 0L,
    val fallbackCaption: String = ""
)

/**
 * Real-time synchronized WebRTC call session stored at `/call_sessions/{sessionId}`.
 * Handles incoming call ringing, mid-call voice→video upgrades, camera facing sync,
 * WebRTC SDP offer/answer exchange, and immediate two-way call termination sync.
 */
data class CallSession(
    @DocumentId val id: String = "",
    val callerUid: String = "",
    val callerName: String = "",
    val callerUsername: String = "",
    val callerPhoto: String = "",
    val calleeUid: String = "",
    val calleeName: String = "",
    val calleeUsername: String = "",
    val memberRelation: String = "العائلة",
    val participantUids: List<String> = emptyList(),
    val callType: String = "voice", // voice | video
    val status: String = "ringing", // ringing | connected | ended | rejected
    val callerVideoEnabled: Boolean = false,
    val calleeVideoEnabled: Boolean = false,
    val callerCameraFacing: String = "front",
    val calleeCameraFacing: String = "front",
    val offerSdp: String = "",
    val answerSdp: String = "",
    val endedByUid: String = "",
    val endedByName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

/**
 * WebRTC ICE candidate stored at `/call_sessions/{sessionId}/ice_candidates/{candidateId}`.
 */
data class IceCandidateRecord(
    @DocumentId val id: String = "",
    val senderUid: String = "",
    val participantUids: List<String> = emptyList(),
    val sdpMid: String = "",
    val sdpMLineIndex: Int = 0,
    val candidate: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

/**
 * Call history log stored at `/calls/{callId}`.
 */
data class CallRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val peerUid: String = "",
    val memberName: String = "",
    val memberRelation: String = "العائلة",
    val callType: String = "voice", // voice | video
    val direction: String = "outgoing", // outgoing | incoming | missed
    val durationSeconds: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

/**
 * Shared family updates / announcements post stored at `/updates/{updateId}`.
 */
data class FamilyUpdate(
    @DocumentId val id: String = "",
    val userId: String = "",
    val authorName: String = "",
    val title: String = "",
    val content: String = "",
    val category: String = "family_news", // family_news | occasion | release
    val likesCount: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

/**
 * Explicit user-initiated full data backup stored at `/user_backups/{backupId}`.
 */
data class DataBackup(
    @DocumentId val id: String = "",
    val userId: String = "",
    val reason: String = "manual_backup",
    val recordCount: Int = 0,
    val backupDataJson: String = "{}",
    @ServerTimestamp val backedUpAt: Timestamp? = null
)

/**
 * Normalized Firestore UI state wrapper.
 */
sealed interface FirestoreUiState<out T> {
    data object Loading : FirestoreUiState<Nothing>
    data class Success<T>(val data: T) : FirestoreUiState<T>
    data class Error(val message: String, val isPermissionDenied: Boolean = false) : FirestoreUiState<Nothing>
}

enum class OperationType { CREATE, UPDATE, DELETE, LIST, GET, WRITE }

fun handleFirestoreError(
    error: Throwable,
    operationType: OperationType,
    path: String?
): Exception {
    val auth = try {
        FirebaseAuth.getInstance()
    } catch (_: Exception) {
        null
    }
    val user = auth?.currentUser
    val errorInfo = """
        Firestore Error: ${error.message}
        Operation: $operationType
        Path: $path
        UID: ${user?.uid}
        Email: ${user?.email}
    """.trimIndent()
    Log.e("FirestoreError", errorInfo, error)
    return Exception(error.localizedMessage ?: "حدث خطأ أثناء الاتصال بقاعدة البيانات", error)
}
