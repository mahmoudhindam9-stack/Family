package com.family.messenger.notifications

import android.Manifest
import android.app.Notification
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
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.family.messenger.MainActivity
import com.family.messenger.R
import com.family.messenger.data.CallSignal
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "FamilyNotifManager"
private const val PREFS_NAME = "family_notification_prefs"
private const val KEY_NOTIFICATION_SOUND = "notification_sound_key"
private const val KEY_CALL_RINGTONE = "call_ringtone_key"
private const val KEY_FCM_TOKEN = "fcm_token"
private const val KEY_BADGE_COUNT = "unread_badge_count"

data class SoundOption(
    val key: String,
    val labelAr: String
)

object FamilyNotificationManager {

    const val ACTION_ANSWER_CALL = "com.family.messenger.ACTION_ANSWER_CALL"
    const val ACTION_DECLINE_CALL = "com.family.messenger.ACTION_DECLINE_CALL"
    const val EXTRA_SIGNAL_ID = "extra_signal_id"
    const val EXTRA_CONVERSATION_ID = "extra_conversation_id"

    val notificationSoundOptions: List<SoundOption> = listOf(
        SoundOption("DEFAULT", "النغمة الافتراضية"),
        SoundOption("GENTLE_CHIME", "نغمة هادئة"),
        SoundOption("FAMILY_ALERT", "تنبيه العائلة المميز"),
        SoundOption("SILENT", "صامت (بدون صوت)")
    )

    val callRingtoneOptions: List<SoundOption> = listOf(
        SoundOption("DEFAULT_RING", "رنين الهاتف الافتراضي"),
        SoundOption("CLASSIC_RING", "رنين كلاسيكي"),
        SoundOption("SOFT_MELODY", "نغمة رنين ناعمة")
    )

    @Volatile
    var isAppInForeground: Boolean = false

    @Volatile
    var activeForegroundPeerUid: String? = null

    private var activeRingtone: Ringtone? = null
    private val recentMessageDedupKeys = ConcurrentHashMap<String, Long>()
    private val recentCallDedupKeys = ConcurrentHashMap<String, Long>()

    private val _pendingCallAction = MutableStateFlow<Pair<String, Boolean>?>(null)
    val pendingCallAction: StateFlow<Pair<String, Boolean>?> = _pendingCallAction.asStateFlow()

    fun consumePendingCallAction() {
        _pendingCallAction.value = null
    }

    internal fun recordCallActionFromNotification(signalId: String, answered: Boolean) {
        stopActiveRingtone()
        _pendingCallAction.value = signalId to answered
    }

    fun getSelectedNotificationSoundKey(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_NOTIFICATION_SOUND, "DEFAULT") ?: "DEFAULT"
    }

    fun getSelectedCallRingtoneKey(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_CALL_RINGTONE, "DEFAULT_RING") ?: "DEFAULT_RING"
    }

    fun saveSoundPreferences(
        context: Context,
        notificationSoundKey: String,
        callRingtoneKey: String
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_NOTIFICATION_SOUND, notificationSoundKey)
            .putString(KEY_CALL_RINGTONE, callRingtoneKey)
            .apply()
        ensureNotificationChannels(context)
    }

    fun saveFcmToken(context: Context, token: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FCM_TOKEN, token)
            .apply()
    }

    fun getSavedFcmToken(context: Context): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_FCM_TOKEN, null)
    }

    fun getUnreadBadgeCount(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_BADGE_COUNT, 0)
    }

    fun clearUnreadBadgeCount(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_BADGE_COUNT, 0)
            .apply()
    }

    fun resolveNotificationSoundUri(KeyOrUri: String): Uri? {
        return when (KeyOrUri) {
            "SILENT" -> null
            "DEFAULT" -> Settings.System.DEFAULT_NOTIFICATION_URI
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            "GENTLE_CHIME" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: Settings.System.DEFAULT_NOTIFICATION_URI
            "FAMILY_ALERT" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: Settings.System.DEFAULT_NOTIFICATION_URI
            else -> try {
                Uri.parse(KeyOrUri)
            } catch (_: Exception) {
                Settings.System.DEFAULT_NOTIFICATION_URI
            }
        }
    }

    fun resolveCallRingtoneUri(keyOrUri: String): Uri? {
        return when (keyOrUri) {
            "DEFAULT_RING" -> Settings.System.DEFAULT_RINGTONE_URI
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            "CLASSIC_RING" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: Settings.System.DEFAULT_RINGTONE_URI
            "SOFT_MELODY" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: Settings.System.DEFAULT_RINGTONE_URI
            else -> try {
                Uri.parse(keyOrUri)
            } catch (_: Exception) {
                Settings.System.DEFAULT_RINGTONE_URI
            }
        }
    }

    fun formatSoundLabel(keyOrUri: String, isRingtone: Boolean): String {
        val list = if (isRingtone) callRingtoneOptions else notificationSoundOptions
        list.firstOrNull { it.key == keyOrUri }?.let { return it.labelAr }
        return if (keyOrUri.startsWith("content://")) {
            "نغمة مخصصة من الجهاز"
        } else {
            keyOrUri
        }
    }

    fun previewSound(context: Context, keyOrUri: String, isRingtone: Boolean, loop: Boolean = false): Boolean {
        stopActiveRingtone()
        if (!isRingtone && keyOrUri == "SILENT") return true
        return try {
            val uri = if (isRingtone) {
                resolveCallRingtoneUri(keyOrUri)
            } else {
                resolveNotificationSoundUri(keyOrUri)
            } ?: return false
            val ringtone = RingtoneManager.getRingtone(context, uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && loop) {
                ringtone?.isLooping = true
            }
            if (isRingtone) {
                ringtone?.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            }
            activeRingtone = ringtone
            ringtone?.play()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Sound preview fallback in current environment: ${e.message}")
            true
        }
    }

    fun stopActiveRingtone() {
        val ring = activeRingtone
        activeRingtone = null
        try {
            if (ring?.isPlaying == true) {
                ring.stop()
            }
        } catch (_: Exception) {
        }
    }

    fun messageChannelId(soundKey: String): String {
        val sanitized = soundKey.hashCode().toUInt().toString(16)
        return "family_messages_v2_$sanitized"
    }

    fun callChannelId(ringtoneKey: String): String {
        val sanitized = ringtoneKey.hashCode().toUInt().toString(16)
        return "family_calls_v2_$sanitized"
    }

    fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val soundKey = getSelectedNotificationSoundKey(context)
        val msgChannelId = messageChannelId(soundKey)
        val msgSoundUri = resolveNotificationSoundUri(soundKey)

        val msgChannel = NotificationChannel(
            msgChannelId,
            "رسائل العائلة الفورية",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "إشعارات الرسائل الخاصة والمرفقات الجديدة في شريط الإشعارات"
            setShowBadge(true)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 250L, 120L, 250L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            if (soundKey == "SILENT" || msgSoundUri == null) {
                setSound(null, null)
            } else {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                setSound(msgSoundUri, attrs)
            }
        }
        nm.createNotificationChannel(msgChannel)

        val ringtoneKey = getSelectedCallRingtoneKey(context)
        val callChanId = callChannelId(ringtoneKey)
        val ringUri = resolveCallRingtoneUri(ringtoneKey)

        val callChannel = NotificationChannel(
            callChanId,
            "مكالمات العائلة الواردة",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "رنين وإشعارات المكالمات الصوتية والمرئية الواردة"
            setShowBadge(true)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 800L, 400L, 800L, 400L, 800L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            if (ringUri != null) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                setSound(ringUri, attrs)
            }
        }
        nm.createNotificationChannel(callChannel)
    }

    fun canPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun showIncomingMessageNotification(
        context: Context,
        senderName: String,
        messageText: String,
        conversationId: String,
        dedupKey: String? = null
    ): Int {
        val now = System.currentTimeMillis()
        val effectiveDedup = dedupKey ?: "$conversationId:$senderName:$messageText"
        val prevTime = recentMessageDedupKeys.put(effectiveDedup, now)
        if (prevTime != null && (now - prevTime) < 4000L) {
            return (conversationId.hashCode() and 0x7FFFFFFF).coerceAtLeast(1001)
        }

        ensureNotificationChannels(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val badgeCount = prefs.getInt(KEY_BADGE_COUNT, 0) + 1
        prefs.edit().putInt(KEY_BADGE_COUNT, badgeCount).apply()

        val soundKey = getSelectedNotificationSoundKey(context)
        val channelId = messageChannelId(soundKey)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CONVERSATION_ID, conversationId)
        }
        val pendingOpen = PendingIntent.getActivity(
            context,
            conversationId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cleanSender = senderName.ifBlank { "رسالة جديدة" }
        val cleanText = messageText.ifBlank { "أرسل إليك مرفقاً جديداً" }
        val senderPerson = Person.Builder()
            .setName(cleanSender)
            .build()
        val messagingStyle = NotificationCompat.MessagingStyle(senderPerson)
            .setConversationTitle("Family • $cleanSender")
            .addMessage(cleanText, now, senderPerson)

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setContentTitle(cleanSender)
            .setContentText(cleanText)
            .setTicker("$cleanSender: $cleanText")
            .setStyle(messagingStyle)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setDefaults(NotificationCompat.DEFAULT_VIBRATE or NotificationCompat.DEFAULT_LIGHTS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setNumber(badgeCount)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_SMALL)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setWhen(now)
            .setShowWhen(true)
            .setContentIntent(pendingOpen)

        val soundUri = resolveNotificationSoundUri(soundKey)
        if (soundKey == "SILENT" || soundUri == null) {
            builder.setSilent(true)
        } else {
            builder.setSound(soundUri)
        }

        val notificationId = (conversationId.hashCode() and 0x7FFFFFFF).coerceAtLeast(1001)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(notificationId, builder.build())
        return notificationId
    }

    fun showIncomingCallNotification(
        context: Context,
        signal: CallSignal
    ): Int {
        val now = System.currentTimeMillis()
        val prevTime = recentCallDedupKeys.put(signal.id, now)
        if (prevTime != null && (now - prevTime) < 3500L) {
            return (signal.id.hashCode() and 0x7FFFFFFF).coerceAtLeast(2001)
        }

        ensureNotificationChannels(context)
        val ringtoneKey = getSelectedCallRingtoneKey(context)
        val channelId = callChannelId(ringtoneKey)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_SIGNAL_ID, signal.id)
        }
        val fullScreenPending = PendingIntent.getActivity(
            context,
            signal.id.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val answerIntent = Intent(context, CallNotificationActionReceiver::class.java).apply {
            action = ACTION_ANSWER_CALL
            putExtra(EXTRA_SIGNAL_ID, signal.id)
        }
        val answerPending = PendingIntent.getBroadcast(
            context,
            signal.id.hashCode() + 1,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(context, CallNotificationActionReceiver::class.java).apply {
            action = ACTION_DECLINE_CALL
            putExtra(EXTRA_SIGNAL_ID, signal.id)
        }
        val declinePending = PendingIntent.getBroadcast(
            context,
            signal.id.hashCode() + 2,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callerTitle = signal.callerName.ifBlank { "عضو العائلة" }
        val callTypeLabel = if (signal.callType == "video") "مكالمة فيديو واردة الآن..." else "مكالمة صوتية واردة الآن..."
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("📞 $callerTitle")
            .setContentText(callTypeLabel)
            .setTicker("مكالمة واردة من $callerTitle")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_VIBRATE or NotificationCompat.DEFAULT_LIGHTS)
            .setFullScreenIntent(fullScreenPending, true)
            .setContentIntent(fullScreenPending)
            .addAction(android.R.drawable.sym_call_incoming, "رد على المكالمة", answerPending)
            .addAction(android.R.drawable.sym_call_missed, "رفض", declinePending)
            .build().apply {
                flags = flags or Notification.FLAG_INSISTENT or Notification.FLAG_ONGOING_EVENT
            }

        val notificationId = (signal.id.hashCode() and 0x7FFFFFFF).coerceAtLeast(2001)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(notificationId, notification)

        // Play audible looping ringtone immediately so user hears the call even if notification channel sound is muted
        previewSound(context, ringtoneKey, isRingtone = true, loop = true)
        return notificationId
    }

    fun cancelCallNotification(context: Context, signalId: String) {
        stopActiveRingtone()
        recentCallDedupKeys.remove(signalId)
        val notificationId = (signalId.hashCode() and 0x7FFFFFFF).coerceAtLeast(2001)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(notificationId)
    }
}

class CallNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val signalId = intent?.getStringExtra(FamilyNotificationManager.EXTRA_SIGNAL_ID) ?: return
        FamilyNotificationManager.cancelCallNotification(context, signalId)
        when (intent.action) {
            FamilyNotificationManager.ACTION_ANSWER_CALL -> {
                FamilyNotificationManager.recordCallActionFromNotification(signalId, answered = true)
                val openApp = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(FamilyNotificationManager.EXTRA_SIGNAL_ID, signalId)
                }
                try {
                    context.startActivity(openApp)
                } catch (_: Exception) {
                }
            }
            FamilyNotificationManager.ACTION_DECLINE_CALL -> {
                FamilyNotificationManager.recordCallActionFromNotification(signalId, answered = false)
                // Also update Firestore directly in case the app UI is completely closed
                try {
                    val db = FirebaseFirestore.getInstance(
                        context.applicationContext.getString(R.string.firestore_database_id)
                    )
                    db.collection("call_signals").document(signalId)
                        .update(
                            mapOf(
                                "status" to "declined",
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                } catch (_: Exception) {
                }
            }
        }
    }
}
