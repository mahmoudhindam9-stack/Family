package com.family.messenger.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.family.messenger.MainActivity
import com.family.messenger.R
import com.family.messenger.data.CallSession
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "FamilyNotificationMgr"
private const val PREFS_NAME = "family_notification_prefs"
private const val KEY_NOTIFICATION_SOUND = "notification_sound_key"
private const val KEY_CALL_RINGTONE = "call_ringtone_key"
private const val KEY_UNREAD_BADGE_COUNT = "unread_badge_count"

const val ACTION_ANSWER_CALL = "com.family.messenger.ACTION_ANSWER_CALL"
const val ACTION_DECLINE_CALL = "com.family.messenger.ACTION_DECLINE_CALL"
const val EXTRA_CALL_SESSION_ID = "extra_call_session_id"
const val EXTRA_CALL_CALLER_ID = "extra_call_caller_id"
const val EXTRA_CALL_CALLER_NAME = "extra_call_caller_name"
const val EXTRA_CALL_TYPE = "extra_call_type"

data class SoundPreset(
    val key: String,
    val titleArabic: String,
    val type: Int
)

object FamilyNotificationManager {

    const val MESSAGE_CHANNEL_PREFIX = "family_messages_channel"
    const val CALL_CHANNEL_PREFIX = "family_calls_channel"
    const val INCOMING_CALL_NOTIFICATION_ID = 9901

    private var activeCallRingtone: Ringtone? = null

    private val _unreadBadgeCount = MutableStateFlow(0)
    val unreadBadgeCount: StateFlow<Int> = _unreadBadgeCount.asStateFlow()

    val notificationSoundPresets = listOf(
        SoundPreset("DEFAULT_NOTIFICATION", "نغمة الإشعارات الافتراضية", RingtoneManager.TYPE_NOTIFICATION),
        SoundPreset("CHIME_ALARM", "نغمة تنبيه عائلية مميزة", RingtoneManager.TYPE_ALARM),
        SoundPreset("SOFT_RINGTONE", "نغمة هادئة للرسائل", RingtoneManager.TYPE_RINGTONE)
    )

    val callRingtonePresets = listOf(
        SoundPreset("DEFAULT_RINGTONE", "رنين المكالمات الافتراضي", RingtoneManager.TYPE_RINGTONE),
        SoundPreset("RINGTONE_ALARM", "رنين مرتفع وواضح", RingtoneManager.TYPE_ALARM),
        SoundPreset("RINGTONE_GENTLE", "رنين عائلي هادئ", RingtoneManager.TYPE_NOTIFICATION)
    )

    fun getSelectedNotificationSoundKey(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_NOTIFICATION_SOUND, "DEFAULT_NOTIFICATION") ?: "DEFAULT_NOTIFICATION"
    }

    fun getSelectedCallRingtoneKey(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_CALL_RINGTONE, "DEFAULT_RINGTONE") ?: "DEFAULT_RINGTONE"
    }

    fun saveSoundPreferences(
        context: Context,
        notificationSoundKey: String,
        callRingtoneKey: String
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_NOTIFICATION_SOUND, notificationSoundKey)
            .putString(KEY_CALL_RINGTONE, callRingtoneKey)
            .apply()
        ensureNotificationChannels(context)
    }

    fun resolveSoundUri(presetKey: String, isCall: Boolean): Uri {
        val list = if (isCall) callRingtonePresets else notificationSoundPresets
        val preset = list.firstOrNull { it.key == presetKey } ?: list.first()
        return RingtoneManager.getDefaultUri(preset.type)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: Uri.parse("content://settings/system/notification_sound")
    }

    fun currentMessageChannelId(context: Context): String {
        val key = getSelectedNotificationSoundKey(context).lowercase()
        return "${MESSAGE_CHANNEL_PREFIX}_$key"
    }

    fun currentCallChannelId(context: Context): String {
        val key = getSelectedCallRingtoneKey(context).lowercase()
        return "${CALL_CHANNEL_PREFIX}_$key"
    }

    fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val msgKey = getSelectedNotificationSoundKey(context)
        val msgChannelId = currentMessageChannelId(context)
        val msgSoundUri = resolveSoundUri(msgKey, isCall = false)
        val msgAudioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val messageChannel = NotificationChannel(
            msgChannelId,
            "رسائل العائلة الفورية",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "إشعارات الرسائل الخاصة والمرفقات الصوتية والصور في تطبيق Family"
            setShowBadge(true)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 120, 250)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setSound(msgSoundUri, msgAudioAttrs)
        }

        val callKey = getSelectedCallRingtoneKey(context)
        val callChannelId = currentCallChannelId(context)
        val callSoundUri = resolveSoundUri(callKey, isCall = true)
        val callAudioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val callChannel = NotificationChannel(
            callChannelId,
            "مكالمات العائلة الواردة",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "تنبيهات المكالمات الصوتية ومكالمات الفيديو الواردة على شاشة القفل"
            setShowBadge(true)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 600, 400, 600, 400, 600)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setSound(callSoundUri, callAudioAttrs)
        }

        nm.createNotificationChannel(messageChannel)
        nm.createNotificationChannel(callChannel)
    }

    fun previewSound(context: Context, presetKey: String, isCall: Boolean) {
        stopIncomingCallRingtone(context)
        try {
            val uri = resolveSoundUri(presetKey, isCall = isCall)
            val ringtone = RingtoneManager.getRingtone(context, uri)
            ringtone?.play()
            activeCallRingtone = ringtone
        } catch (e: Exception) {
            Log.w(TAG, "Unable to preview ringtone in current environment: ${e.message}")
        }
    }

    fun showIncomingMessageNotification(
        context: Context,
        conversationId: String,
        senderName: String,
        messageText: String,
        notificationsEnabled: Boolean = true
    ) {
        if (!notificationsEnabled) return
        ensureNotificationChannels(context)

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nextBadge = (prefs.getInt(KEY_UNREAD_BADGE_COUNT, 0) + 1).coerceAtLeast(1)
        prefs.edit().putInt(KEY_UNREAD_BADGE_COUNT, nextBadge).apply()
        _unreadBadgeCount.value = nextBadge

        if (!hasNotificationPermission(context)) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_conversation_id", conversationId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            conversationId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val senderPerson = Person.Builder()
            .setName(senderName.ifBlank { "فرد من العائلة" })
            .build()

        val messagingStyle = NotificationCompat.MessagingStyle(senderPerson)
            .setConversationTitle("محادثة عائلية خاصة")
            .addMessage(
                messageText.ifBlank { "رسالة جديدة" },
                System.currentTimeMillis(),
                senderPerson
            )

        val soundUri = resolveSoundUri(getSelectedNotificationSoundKey(context), isCall = false)
        val notification = NotificationCompat.Builder(context, currentMessageChannelId(context))
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(senderName.ifBlank { "رسالة جديدة في Family" })
            .setContentText(messageText.ifBlank { "لديك رسالة جديدة" })
            .setStyle(messagingStyle)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setNumber(nextBadge)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setSound(soundUri)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context)
                .notify(conversationId.hashCode(), notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification permission not granted", e)
        }
    }

    fun clearUnreadBadge(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_UNREAD_BADGE_COUNT, 0).apply()
        _unreadBadgeCount.value = 0
    }

    fun showIncomingCallNotification(
        context: Context,
        session: CallSession,
        notificationsEnabled: Boolean = true
    ) {
        if (!notificationsEnabled) return
        ensureNotificationChannels(context)
        startIncomingCallRingtone(context)

        if (!hasNotificationPermission(context)) return

        val fullScreenIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CALL_SESSION_ID, session.id)
            putExtra(EXTRA_CALL_CALLER_ID, session.callerUid)
            putExtra(EXTRA_CALL_CALLER_NAME, session.callerName)
            putExtra(EXTRA_CALL_TYPE, session.callType)
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            INCOMING_CALL_NOTIFICATION_ID,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val answerIntent = Intent(context, CallNotificationActionReceiver::class.java).apply {
            action = ACTION_ANSWER_CALL
            putExtra(EXTRA_CALL_SESSION_ID, session.id)
            putExtra(EXTRA_CALL_CALLER_ID, session.callerUid)
            putExtra(EXTRA_CALL_CALLER_NAME, session.callerName)
            putExtra(EXTRA_CALL_TYPE, session.callType)
        }
        val answerPendingIntent = PendingIntent.getBroadcast(
            context,
            INCOMING_CALL_NOTIFICATION_ID + 1,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(context, CallNotificationActionReceiver::class.java).apply {
            action = ACTION_DECLINE_CALL
            putExtra(EXTRA_CALL_SESSION_ID, session.id)
        }
        val declinePendingIntent = PendingIntent.getBroadcast(
            context,
            INCOMING_CALL_NOTIFICATION_ID + 2,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callTypeLabel = if (session.callType == "video") "مكالمة فيديو واردة 📹" else "مكالمة صوتية واردة 📞"
        val soundUri = resolveSoundUri(getSelectedCallRingtoneKey(context), isCall = true)

        val notification = NotificationCompat.Builder(context, currentCallChannelId(context))
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("${session.callerName} يتصل بك الآن")
            .setContentText(callTypeLabel)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSound(soundUri)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setContentIntent(fullScreenPendingIntent)
            .addAction(android.R.drawable.sym_call_incoming, "رد على المكالمة", answerPendingIntent)
            .addAction(android.R.drawable.sym_call_missed, "رفض", declinePendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context)
                .notify(INCOMING_CALL_NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing notification permission for incoming call", e)
        }
    }

    fun cancelIncomingCallNotification(context: Context) {
        stopIncomingCallRingtone(context)
        try {
            NotificationManagerCompat.from(context).cancel(INCOMING_CALL_NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }

    fun startIncomingCallRingtone(context: Context) {
        stopIncomingCallRingtone(context)
        try {
            val uri = resolveSoundUri(getSelectedCallRingtoneKey(context), isCall = true)
            val ringtone = RingtoneManager.getRingtone(context, uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ringtone?.isLooping = true
            }
            ringtone?.play()
            activeCallRingtone = ringtone
        } catch (e: Exception) {
            Log.w(TAG, "Ringtone play fallback: ${e.message}")
        }

        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0, 600, 400, 600), 0)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(longArrayOf(0, 600, 400, 600), 0)
            }
        } catch (_: Exception) {
        }
    }

    fun stopIncomingCallRingtone(context: Context? = null) {
        try {
            activeCallRingtone?.let {
                if (it.isPlaying) it.stop()
            }
        } catch (_: Exception) {
        }
        activeCallRingtone = null

        if (context != null) {
            try {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                vibrator?.cancel()
            } catch (_: Exception) {
            }
        }
    }

    private fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}

class CallNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val sessionId = intent.getStringExtra(EXTRA_CALL_SESSION_ID).orEmpty()
        FamilyNotificationManager.cancelIncomingCallNotification(context)

        when (action) {
            ACTION_ANSWER_CALL -> {
                val launchIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_CALL_SESSION_ID, sessionId)
                    putExtra(EXTRA_CALL_CALLER_ID, intent.getStringExtra(EXTRA_CALL_CALLER_ID))
                    putExtra(EXTRA_CALL_CALLER_NAME, intent.getStringExtra(EXTRA_CALL_CALLER_NAME))
                    putExtra(EXTRA_CALL_TYPE, intent.getStringExtra(EXTRA_CALL_TYPE))
                    putExtra("auto_answer_call", true)
                }
                context.startActivity(launchIntent)
            }
            ACTION_DECLINE_CALL -> {
                if (sessionId.isNotBlank()) {
                    try {
                        val db = FirebaseFirestore.getInstance(
                            context.getString(R.string.firestore_database_id)
                        )
                        val authUser = FirebaseAuth.getInstance().currentUser
                        val uid = authUser?.uid.orEmpty()
                        val name = authUser?.displayName?.takeIf { it.isNotBlank() } ?: "فرد من العائلة"
                        if (uid.isNotBlank()) {
                            db.collection("call_sessions")
                                .document(sessionId)
                                .update(
                                    mapOf(
                                        "status" to "rejected",
                                        "endedByUid" to uid,
                                        "endedByName" to name,
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                )
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to update declined call session", e)
                    }
                }
            }
        }
    }
}
