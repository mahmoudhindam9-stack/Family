package com.family.messenger.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.family.messenger.MainActivity
import com.family.messenger.R
import com.family.messenger.data.CallSession
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

private const val TAG = "FamilyRealtimeService"
private const val FOREGROUND_CHANNEL_ID = "family_background_realtime_channel"
private const val FOREGROUND_NOTIFICATION_ID = 8801

/**
 * Persistent background foreground service that keeps Firestore real-time listeners alive
 * for incoming messages and incoming voice/video call sessions even when the user closes
 * or minimizes the Family app.
 */
class FamilyRealtimeListenerService : Service() {

    private var activeUserId: String? = null
    private var messagesListener: ListenerRegistration? = null
    private var callSessionsListener: ListenerRegistration? = null
    private val notifiedMessageIds = LinkedHashSet<String>()
    private val notifiedCallSessionIds = LinkedHashSet<String>()
    private var initialMessagesLoaded = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureForegroundChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_SERVICE) {
            stopRealtimeListeners()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        startAsForegroundService()

        val uid = intent?.getStringExtra(EXTRA_USER_ID)?.takeIf { it.isNotBlank() }
            ?: try {
                FirebaseAuth.getInstance().currentUser?.uid
            } catch (_: Exception) {
                null
            }

        if (!uid.isNullOrBlank() && uid != activeUserId) {
            attachRealtimeListeners(uid)
        }

        return START_STICKY
    }

    override fun onDestroy() {
        stopRealtimeListeners()
        super.onDestroy()
    }

    private fun startAsForegroundService() {
        ensureForegroundChannel()
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, FOREGROUND_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle("تطبيق Family متصل في الخلفية")
            .setContentText("جاهز لاستقبال الرسائل والمكالمات العائلية الفورية")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(pendingIntent)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    FOREGROUND_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(FOREGROUND_NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Foreground service start fallback: ${e.message}")
        }
    }

    private fun ensureForegroundChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            FOREGROUND_CHANNEL_ID,
            "الاتصال الفوري في الخلفية",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "يبقي تطبيق Family متصلاً لاستقبال الرسائل والمكالمات فورياً حتى عند إغلاق التطبيق"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(channel)
    }

    private fun attachRealtimeListeners(userId: String) {
        stopRealtimeListeners()
        activeUserId = userId
        initialMessagesLoaded = false

        val db = try {
            FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
        } catch (e: Exception) {
            Log.w(TAG, "Firestore unavailable in background service: ${e.message}")
            return
        }

        // 1. Real-time incoming call session listener (works when app is in background or screen is locked)
        callSessionsListener = db.collection("call_sessions")
            .whereArrayContains("participantUids", userId)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                val ringingForMe = snapshot.documents.mapNotNull { doc ->
                    val status = doc.getString("status") ?: ""
                    val calleeUid = doc.getString("calleeUid") ?: ""
                    if (status == "ringing" && calleeUid == userId) {
                        val participants = (doc.get("participantUids") as? List<*>)
                            ?.filterIsInstance<String>()
                            .orEmpty()
                        CallSession(
                            id = doc.id,
                            callerUid = doc.getString("callerUid") ?: "",
                            callerName = doc.getString("callerName") ?: "فرد من العائلة",
                            callerUsername = doc.getString("callerUsername") ?: "",
                            calleeUid = calleeUid,
                            calleeName = doc.getString("calleeName") ?: "",
                            calleeUsername = doc.getString("calleeUsername") ?: "",
                            memberRelation = doc.getString("memberRelation") ?: "العائلة",
                            participantUids = participants,
                            callType = doc.getString("callType") ?: "voice",
                            status = status,
                            callerVideoEnabled = doc.getBoolean("callerVideoEnabled") ?: false,
                            calleeVideoEnabled = doc.getBoolean("calleeVideoEnabled") ?: false,
                            callerCameraFacing = doc.getString("callerCameraFacing") ?: "front",
                            calleeCameraFacing = doc.getString("calleeCameraFacing") ?: "front",
                            offerSdp = doc.getString("offerSdp") ?: "",
                            answerSdp = doc.getString("answerSdp") ?: "",
                            endedByUid = doc.getString("endedByUid") ?: "",
                            endedByName = doc.getString("endedByName") ?: "",
                            createdAt = doc.getTimestamp("createdAt"),
                            updatedAt = doc.getTimestamp("updatedAt")
                        )
                    } else {
                        null
                    }
                }

                if (ringingForMe.isEmpty()) {
                    FamilyNotificationManager.cancelIncomingCallNotification(applicationContext)
                } else {
                    val latest = ringingForMe.first()
                    if (notifiedCallSessionIds.add(latest.id)) {
                        FamilyNotificationManager.showIncomingCallNotification(
                            context = applicationContext,
                            session = latest,
                            notificationsEnabled = true
                        )
                    }
                }
            }

        // 2. Real-time incoming private 1-to-1 messages listener (via /conversations)
        messagesListener = db.collection("conversations")
            .whereArrayContains("participantIds", userId)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener

                if (!initialMessagesLoaded) {
                    snapshot.documents.forEach { doc ->
                        val ts = doc.getTimestamp("lastMessageAt")?.seconds ?: 0L
                        val msg = doc.getString("lastMessage") ?: ""
                        notifiedMessageIds.add("${doc.id}:$ts:$msg")
                    }
                    initialMessagesLoaded = true
                    return@addSnapshotListener
                }

                for (change in snapshot.documentChanges) {
                    if (change.type == DocumentChange.Type.ADDED || change.type == DocumentChange.Type.MODIFIED) {
                        val doc = change.document
                        val lastSenderId = doc.getString("lastSenderId") ?: ""
                        val lastMessage = doc.getString("lastMessage") ?: ""
                        if (lastSenderId.isBlank() || lastSenderId == userId || lastMessage.isBlank()) continue

                        val ts = doc.getTimestamp("lastMessageAt")?.seconds ?: 0L
                        val dedupKey = "${doc.id}:$ts:$lastMessage"
                        if (!notifiedMessageIds.add(dedupKey)) continue

                        @Suppress("UNCHECKED_CAST")
                        val namesMap = doc.get("participantNames") as? Map<String, String>
                        val senderName = namesMap?.get(lastSenderId)?.takeIf { it.isNotBlank() } ?: "رسالة عائلية"
                        FamilyNotificationManager.showIncomingMessageNotification(
                            context = applicationContext,
                            conversationId = doc.id,
                            senderName = senderName,
                            messageText = lastMessage,
                            notificationsEnabled = true
                        )
                    }
                }
            }
    }

    private fun stopRealtimeListeners() {
        activeUserId = null
        try {
            callSessionsListener?.remove()
        } catch (_: Exception) {
        }
        callSessionsListener = null

        try {
            messagesListener?.remove()
        } catch (_: Exception) {
        }
        messagesListener = null
    }

    companion object {
        const val ACTION_START_SERVICE = "com.family.messenger.ACTION_START_REALTIME_SERVICE"
        const val ACTION_STOP_SERVICE = "com.family.messenger.ACTION_STOP_REALTIME_SERVICE"
        const val EXTRA_USER_ID = "extra_user_id"

        fun startForUser(context: Context, userId: String) {
            if (userId.isBlank()) return
            val appContext = context.applicationContext
            val intent = Intent(appContext, FamilyRealtimeListenerService::class.java).apply {
                action = ACTION_START_SERVICE
                putExtra(EXTRA_USER_ID, userId)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appContext.startForegroundService(intent)
                } else {
                    appContext.startService(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not start FamilyRealtimeListenerService: ${e.message}")
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, FamilyRealtimeListenerService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            try {
                appContext.stopService(intent)
            } catch (_: Exception) {
            }
        }
    }
}
