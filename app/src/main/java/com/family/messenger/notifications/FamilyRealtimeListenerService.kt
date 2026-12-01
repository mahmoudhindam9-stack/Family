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
import com.family.messenger.data.CallSignal
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "FamilyRealtimeService"
private const val SYNC_CHANNEL_ID = "family_realtime_sync_channel"
private const val SYNC_NOTIFICATION_ID = 9001

/**
 * Lightweight real-time listener service that maintains Firestore snapshot listeners
 * for incoming messages and incoming calls even when the user closes or backgrounds the app UI.
 *
 * Ensures instant, live notifications in the Android status bar / notification shade
 * and immediate incoming-call ringing on the lock screen without relying solely on
 * external Cloud Function deployment.
 */
class FamilyRealtimeListenerService : Service() {

    private var activeUid: String? = null
    private var conversationsRegistration: ListenerRegistration? = null
    private var callSignalsRegistration: ListenerRegistration? = null

    private val observedConvSignatures = ConcurrentHashMap<String, String>()
    private var hasInitializedConversations = false
    private val notifiedRingingSignalIds = ConcurrentHashMap.newKeySet<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        FamilyNotificationManager.ensureNotificationChannels(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_SERVICE) {
            teardownListeners()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        promoteToForeground()

        val uid = intent?.getStringExtra(EXTRA_USER_ID)?.takeIf { it.isNotBlank() }
            ?: try {
                FirebaseAuth.getInstance().currentUser?.uid
            } catch (_: Exception) {
                null
            }

        if (!uid.isNullOrBlank()) {
            ensureListenersForUser(uid)
        }

        return START_STICKY
    }

    override fun onDestroy() {
        teardownListeners()
        super.onDestroy()
    }

    private fun promoteToForeground() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
                val channel = NotificationChannel(
                    SYNC_CHANNEL_ID,
                    "الاتصال اللحظي للعائلة",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "يبقي التطبيق متصلاً لاستقبال الرسائل والمكالمات الواردة فورياً"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_SECRET
                }
                nm.createNotificationChannel(channel)
            }

            val openIntent = Intent(this, MainActivity::class.java).apply {
                this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingOpen = PendingIntent.getActivity(
                this,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(this, SYNC_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle("Family متصل الآن")
                .setContentText("استقبال الرسائل والمكالمات العائلية الفورية نشط")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setOngoing(true)
                .setSilent(true)
                .setContentIntent(pendingOpen)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    SYNC_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(SYNC_NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Foreground promotion fallback: ${e.message}")
        }
    }

    private fun ensureListenersForUser(uid: String) {
        if (activeUid == uid && conversationsRegistration != null && callSignalsRegistration != null) {
            return
        }
        teardownListeners()
        activeUid = uid

        val db = try {
            FirebaseFirestore.getInstance(applicationContext.getString(R.string.firestore_database_id))
        } catch (e: Exception) {
            Log.w(TAG, "Unable to attach background Firestore listeners: ${e.message}")
            return
        }

        // 1. Real-time listener for incoming messages across all user conversations
        conversationsRegistration = db.collection("conversations")
            .whereArrayContains("participantIds", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener

                if (!hasInitializedConversations) {
                    for (doc in snapshot.documents) {
                        val lastSender = doc.getString("lastSenderId").orEmpty()
                        val lastMsg = doc.getString("lastMessage").orEmpty()
                        val ts = doc.getTimestamp("lastMessageAt")?.seconds ?: 0L
                        observedConvSignatures[doc.id] = "$lastSender:$ts:$lastMsg"
                    }
                    hasInitializedConversations = true
                    return@addSnapshotListener
                }

                for (doc in snapshot.documents) {
                    val convId = doc.id
                    val lastSender = doc.getString("lastSenderId").orEmpty()
                    val lastMsg = doc.getString("lastMessage").orEmpty()
                    val ts = doc.getTimestamp("lastMessageAt")?.seconds ?: 0L
                    val newSig = "$lastSender:$ts:$lastMsg"
                    val prevSig = observedConvSignatures.put(convId, newSig)

                    if (prevSig != null && prevSig != newSig && lastSender.isNotBlank() && lastSender != uid && lastMsg.isNotBlank()) {
                        // Do not duplicate notification if user is currently viewing this exact conversation in foreground
                        val activeForegroundPeer = FamilyNotificationManager.activeForegroundPeerUid
                        if (activeForegroundPeer == lastSender && FamilyNotificationManager.isAppInForeground) {
                            continue
                        }

                        @Suppress("UNCHECKED_CAST")
                        val namesMap = doc.get("participantNames") as? Map<String, String>
                        val senderName = namesMap?.get(lastSender)?.takeIf { it.isNotBlank() } ?: "رسالة عائلية جديدة"

                        FamilyNotificationManager.showIncomingMessageNotification(
                            context = applicationContext,
                            senderName = senderName,
                            messageText = lastMsg,
                            conversationId = convId,
                            dedupKey = "$convId:$ts:${lastMsg.hashCode()}"
                        )
                    }
                }
            }

        // 2. Real-time listener for incoming voice/video calls
        callSignalsRegistration = db.collection("call_signals")
            .whereEqualTo("calleeId", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener

                val activeRingingIds = mutableSetOf<String>()
                for (doc in snapshot.documents) {
                    val status = doc.getString("status").orEmpty()
                    val signalId = doc.id
                    if (status == "ringing") {
                        activeRingingIds.add(signalId)
                        if (notifiedRingingSignalIds.add(signalId)) {
                            val signal = CallSignal(
                                id = signalId,
                                signalId = signalId,
                                callerId = doc.getString("callerId").orEmpty(),
                                callerName = doc.getString("callerName").orEmpty().ifBlank { "عضو العائلة" },
                                callerPhoto = doc.getString("callerPhoto").orEmpty(),
                                calleeId = uid,
                                calleeName = doc.getString("calleeName").orEmpty(),
                                callType = doc.getString("callType").orEmpty().ifBlank { "voice" },
                                status = "ringing"
                            )
                            FamilyNotificationManager.showIncomingCallNotification(
                                context = applicationContext,
                                signal = signal
                            )
                        }
                    } else {
                        if (notifiedRingingSignalIds.remove(signalId)) {
                            FamilyNotificationManager.cancelCallNotification(applicationContext, signalId)
                        }
                    }
                }

                // Cancel notifications for any signals that are no longer ringing
                val staleIds = notifiedRingingSignalIds.filter { it !in activeRingingIds }
                for (staleId in staleIds) {
                    notifiedRingingSignalIds.remove(staleId)
                    FamilyNotificationManager.cancelCallNotification(applicationContext, staleId)
                }
            }
    }

    private fun teardownListeners() {
        activeUid = null
        hasInitializedConversations = false
        observedConvSignatures.clear()
        notifiedRingingSignalIds.clear()

        try {
            conversationsRegistration?.remove()
        } catch (_: Exception) {
        }
        conversationsRegistration = null

        try {
            callSignalsRegistration?.remove()
        } catch (_: Exception) {
        }
        callSignalsRegistration = null
    }

    companion object {
        const val ACTION_START_SERVICE = "com.family.messenger.ACTION_START_REALTIME_SYNC"
        const val ACTION_STOP_SERVICE = "com.family.messenger.ACTION_STOP_REALTIME_SYNC"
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
                try {
                    appContext.startService(intent)
                } catch (_: Exception) {
                }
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
