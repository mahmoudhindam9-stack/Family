package com.family.messenger.notifications

import android.util.Log
import com.family.messenger.data.CallSignal
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

private const val TAG = "FamilyFCMService"
private const val DATABASE_ID = "ai-studio-android-family-b0b37794-9790-44ab-9c64-7eda5c978db2"

class FamilyFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        FamilyNotificationManager.saveFcmToken(applicationContext, token)
        try {
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
            val db = FirebaseFirestore.getInstance(DATABASE_ID)
            db.collection("users").document(uid)
                .set(mapOf("fcmToken" to token), SetOptions.merge())
        } catch (e: Exception) {
            Log.w(TAG, "Deferred FCM token sync until next authenticated session: ${e.message}")
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val eventType = data["type"] ?: "message"

        if (eventType == "call") {
            val signal = CallSignal(
                id = data["signalId"] ?: "fcm_call_${System.currentTimeMillis()}",
                callerId = data["callerId"] ?: "",
                callerName = data["callerName"] ?: message.notification?.title ?: "عضو العائلة",
                callerPhoto = data["callerPhoto"].orEmpty(),
                calleeId = data["calleeId"] ?: "",
                calleeName = data["calleeName"] ?: "",
                callType = data["callType"] ?: "voice",
                status = data["status"] ?: "ringing"
            )
            if (signal.status == "ringing") {
                FamilyNotificationManager.showIncomingCallNotification(applicationContext, signal)
            } else {
                FamilyNotificationManager.cancelCallNotification(applicationContext, signal.id)
            }
        } else {
            val senderName = data["senderName"]
                ?: message.notification?.title
                ?: "رسالة جديدة"
            val text = data["text"]
                ?: message.notification?.body
                ?: "لديك رسالة جديدة في تطبيق العائلة"
            val conversationId = data["conversationId"] ?: "general"

            FamilyNotificationManager.showIncomingMessageNotification(
                context = applicationContext,
                senderName = senderName,
                messageText = text,
                conversationId = conversationId
            )
        }
    }
}
