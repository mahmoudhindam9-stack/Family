package com.family.messenger.notifications

import android.util.Log
import com.family.messenger.R
import com.family.messenger.data.CallSession
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

private const val TAG = "FamilyFCMService"

/**
 * Handles background and lock-screen Firebase Cloud Messaging payloads for:
 * 1. Incoming private/family chat messages (`type = "message"`).
 * 2. Incoming voice and video calls (`type = "call"`).
 */
class FamilyFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val uid = try {
            FirebaseAuth.getInstance().currentUser?.uid
        } catch (_: Exception) {
            null
        } ?: return

        try {
            val db = FirebaseFirestore.getInstance(
                applicationContext.getString(R.string.firestore_database_id)
            )
            db.collection("users")
                .document(uid)
                .update(
                    mapOf(
                        "fcmToken" to token,
                        "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
                    )
                )
        } catch (e: Exception) {
            Log.w(TAG, "Could not persist FCM token right now", e)
        }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val data = remoteMessage.data
        val type = data["type"] ?: if (remoteMessage.notification != null) "message" else return

        when (type) {
            "call" -> {
                val sessionId = data["sessionId"] ?: data["signalId"] ?: "fcm_call_${System.currentTimeMillis()}"
                val callerUid = data["callerUid"] ?: data["callerId"] ?: ""
                val callerName = data["callerName"] ?: remoteMessage.notification?.title ?: "فرد من العائلة"
                val callType = data["callType"] ?: "voice"
                val session = CallSession(
                    id = sessionId,
                    callerUid = callerUid,
                    callerName = callerName,
                    callType = callType,
                    status = "ringing"
                )
                FamilyNotificationManager.showIncomingCallNotification(
                    context = applicationContext,
                    session = session,
                    notificationsEnabled = true
                )
            }
            else -> {
                val conversationId = data["conversationId"] ?: "family_group"
                val senderName = data["senderName"] ?: remoteMessage.notification?.title ?: "رسالة عائلية"
                val text = data["text"] ?: remoteMessage.notification?.body ?: "لديك رسالة جديدة"
                FamilyNotificationManager.showIncomingMessageNotification(
                    context = applicationContext,
                    conversationId = conversationId,
                    senderName = senderName,
                    messageText = text,
                    notificationsEnabled = true
                )
            }
        }
    }
}
