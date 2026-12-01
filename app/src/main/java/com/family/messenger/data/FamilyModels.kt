package com.family.messenger.data

import android.util.Log
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String = "",
    val customPhotoRemoved: Boolean = false,
    val statusMessage: String = "متاح للعائلة ❤️",
    val familyName: String = "Family ❤️",
    val notificationsEnabled: Boolean = true,
    val notificationSoundUri: String = "",
    val callRingtoneUri: String = "",
    val fcmToken: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PublicProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val photoUrl: String = "",
    val statusMessage: String = "متاح للعائلة ❤️",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    @ServerTimestamp val lastSeen: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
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
    fun otherParticipantUid(myUid: String): String {
        return participantIds.firstOrNull { it != myUid } ?: myUid
    }

    fun otherParticipantName(myUid: String, directoryLookup: Map<String, PublicProfile> = emptyMap()): String {
        val otherUid = otherParticipantUid(myUid)
        return directoryLookup[otherUid]?.displayName?.takeIf { it.isNotBlank() }
            ?: participantNames[otherUid]?.takeIf { it.isNotBlank() }
            ?: "مستخدم Family"
    }

    fun otherParticipantPhoto(myUid: String, directoryLookup: Map<String, PublicProfile> = emptyMap()): String {
        val otherUid = otherParticipantUid(myUid)
        val dirProfile = directoryLookup[otherUid]
        if (dirProfile != null) {
            return dirProfile.photoUrl
        }
        return participantPhotos[otherUid].orEmpty()
    }
}

@Keep
@IgnoreExtraProperties
data class DirectMessage(
    @DocumentId val id: String = "",
    val messageId: String = "",
    val conversationId: String = "",
    val participantIds: List<String> = emptyList(),
    val senderId: String = "",
    val senderName: String = "",
    val text: String = "",
    val messageType: String = "text", // "text", "checkin", "heart", "image", "video", "audio", "file"
    val mediaUrl: String = "",
    val mediaFileName: String = "",
    val mediaMimeType: String = "",
    val mediaSizeBytes: Long = 0L,
    val mediaDurationMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallSignal(
    @DocumentId val id: String = "",
    val signalId: String = "",
    val callerId: String = "",
    val callerName: String = "",
    val callerPhoto: String = "",
    val calleeId: String = "",
    val calleeName: String = "",
    val callType: String = "voice", // "voice" or "video"
    val status: String = "ringing", // "ringing", "accepted", "declined", "ended"
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val peerUid: String = "",
    val memberName: String = "",
    val memberRelation: String = "",
    val callType: String = "voice", // "voice" or "video"
    val direction: String = "outgoing", // "outgoing", "incoming", "missed"
    val durationSeconds: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FamilyUpdate(
    @DocumentId val id: String = "",
    val userId: String = "",
    val authorName: String = "",
    val title: String = "",
    val content: String = "",
    val category: String = "family_news", // "family_news", "occasion", "release"
    val likesCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DataBackup(
    @DocumentId val id: String = "",
    val userId: String = "",
    val reason: String = "",
    val recordCount: Long = 0L,
    val backupDataJson: String = "{}",
    @ServerTimestamp val backedUpAt: Timestamp? = null
)

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

object ConversationIds {
    /**
     * Produces a deterministic 1-to-1 conversation ID from two Firebase Auth UIDs.
     * Prevents duplicate conversations between the same two registered users regardless
     * of who initiates the conversation.
     */
    fun forParticipants(uidA: String, uidB: String): String {
        val cleanA = uidA.trim()
        val cleanB = uidB.trim()
        require(cleanA.isNotEmpty() && cleanB.isNotEmpty()) { "Participant UIDs must not be blank." }
        require(cleanA != cleanB) { "Cannot create a one-to-one conversation with the same UID." }
        val sorted = listOf(cleanA, cleanB).sorted()
        return "${sorted[0]}__${sorted[1]}"
    }

    fun sortedParticipants(uidA: String, uidB: String): List<String> {
        return listOf(uidA.trim(), uidB.trim()).sorted()
    }
}

object DemoDataClassifier {
    private val SEEDED_MEMBER_USERNAMES = setOf("mom_family", "dad_family", "ahmed_bro")
    private val SEEDED_MEMBER_DISPLAY_NAMES = setOf(
        "ست الحبايب (أمي)",
        "والدي الغالي (أبي)"
    )
    private val SEEDED_MESSAGE_SENDERS = setOf(
        "ست الحبايب (أمي)",
        "والدي الغالي (أبي)"
    )
    private val SEEDED_MESSAGE_SNIPPETS = listOf(
        "نورت بيتك وعائلتك يا",
        "أهلاً بك في مساحة العائلة الخاصة. تجمعنا المودة والاطمئنان.",
        "حبيبي ربنا يحفظك ويبارك فيك ❤️",
        "الحمد لله، طمنتنا عليك يا غالي! ربنا يحميك ❤️",
        "وعليكم السلام ورحمة الله وبركاته يا حبيبي 🌹",
        "وصلت رسالتك يا"
    )
    private val SEEDED_UPDATE_TITLES = setOf(
        "تجمع الغداء العائلي يوم الجمعة",
        "الإصدار 1.0.0 — متصل ومؤمّن"
    )
    private val SEEDED_UPDATE_AUTHORS = setOf(
        "ست الحبايب (أمي)",
        "نظام Family"
    )

    fun isSeededFamilyMember(username: String?, displayName: String?): Boolean {
        val u = username?.trim().orEmpty()
        val d = displayName?.trim().orEmpty()
        return u in SEEDED_MEMBER_USERNAMES || d in SEEDED_MEMBER_DISPLAY_NAMES
    }

    fun isSeededMessage(senderName: String?, text: String?, isFromMe: Boolean?): Boolean {
        val s = senderName?.trim().orEmpty()
        val t = text?.trim().orEmpty()
        if (s in SEEDED_MESSAGE_SENDERS) return true
        if (isFromMe == false && SEEDED_MESSAGE_SNIPPETS.any { t.contains(it) }) return true
        return false
    }

    fun isSeededUpdate(authorName: String?, title: String?): Boolean {
        val a = authorName?.trim().orEmpty()
        val t = title?.trim().orEmpty()
        return t in SEEDED_UPDATE_TITLES || a in SEEDED_UPDATE_AUTHORS
    }
}

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val auth = try {
        FirebaseAuth.getInstance()
    } catch (_: Exception) {
        null
    }
    val currentUser = auth?.currentUser

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    try {
        Log.e("FirestoreError", "Firestore Error: $jsonString")
    } catch (_: Exception) {
        // Ignore Log calls in plain JVM unit test environments
    }
    return jsonString
}
