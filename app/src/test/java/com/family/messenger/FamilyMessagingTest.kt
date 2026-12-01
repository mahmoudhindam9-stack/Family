package com.family.messenger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.family.messenger.data.CallRecord
import com.family.messenger.data.CallSession
import com.family.messenger.data.ChatMessage
import com.family.messenger.data.FamilyMember
import com.family.messenger.data.FamilyUpdate
import com.family.messenger.data.IceCandidateRecord
import com.family.messenger.data.UserDirectoryEntry
import com.family.messenger.data.UserProfile
import com.family.messenger.notifications.FamilyNotificationManager
import com.google.common.truth.Truth.assertThat
import com.google.firebase.Timestamp
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FamilyMessagingTest {

    @Test
    fun familyModels_defaultsAndCallSessionSignalingFields_areValid() {
        val now = Timestamp.now()
        val profile = UserProfile(
            id = "uid_1",
            userId = "uid_1",
            username = "mahmoud_family",
            displayName = "محمود",
            createdAt = now,
            updatedAt = now
        )
        assertThat(profile.familyName).isEqualTo("عائلتي ❤️")
        assertThat(profile.notificationsEnabled).isTrue()

        val member = FamilyMember(
            id = "mem_1",
            userId = "uid_1",
            username = "sara_family",
            displayName = "سارة",
            relation = "الأخت"
        )
        assertThat(member.status).isEqualTo("approved")

        val msg = ChatMessage(
            id = "msg_1",
            userId = "uid_1",
            conversationId = "family_group",
            conversationTitle = "محادثة العائلة ❤️",
            senderName = "محمود",
            text = "السلام عليكم"
        )
        assertThat(msg.messageType).isEqualTo("text")
        assertThat(msg.isFromMe).isTrue()

        val session = CallSession(
            id = "sess_1",
            callerUid = "uid_1",
            callerName = "محمود",
            callerUsername = "mahmoud_family",
            calleeUid = "uid_2",
            calleeName = "سارة",
            calleeUsername = "sara_family",
            memberRelation = "الأخت",
            participantUids = listOf("uid_1", "uid_2"),
            callType = "video",
            status = "ringing",
            callerVideoEnabled = true,
            calleeVideoEnabled = false
        )
        assertThat(session.participantUids).containsExactly("uid_1", "uid_2")
        assertThat(session.callerCameraFacing).isEqualTo("front")
        assertThat(session.calleeCameraFacing).isEqualTo("front")

        val ice = IceCandidateRecord(
            id = "cand_1",
            senderUid = "uid_1",
            participantUids = listOf("uid_1", "uid_2"),
            sdpMid = "0",
            sdpMLineIndex = 0,
            candidate = "candidate:1 1 UDP 2122252543 192.168.1.1 54321 typ host"
        )
        assertThat(ice.senderUid).isEqualTo("uid_1")

        val callRec = CallRecord(
            id = "call_1",
            userId = "uid_1",
            memberName = "سارة",
            memberRelation = "الأخت",
            callType = "voice",
            direction = "outgoing",
            durationSeconds = 95L
        )
        assertThat(callRec.durationSeconds).isEqualTo(95L)

        val update = FamilyUpdate(
            id = "upd_1",
            userId = "uid_1",
            authorName = "محمود",
            title = "لقاء العائلة",
            content = "غداً إن شاء الله"
        )
        assertThat(update.category).isEqualTo("family_news")

        val dir = UserDirectoryEntry(
            id = "hash_1",
            userId = "uid_1",
            username = "mahmoud_family",
            displayName = "محمود"
        )
        assertThat(dir.username).isEqualTo("mahmoud_family")
    }

    @Test
    fun familyNotificationManager_channelsAndIncomingCallSessionNotifications_workCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        FamilyNotificationManager.ensureNotificationChannels(context)
        FamilyNotificationManager.saveSoundPreferences(
            context = context,
            notificationSoundKey = "CHIME_ALARM",
            callRingtoneKey = "RINGTONE_ALARM"
        )
        assertThat(FamilyNotificationManager.getSelectedNotificationSoundKey(context))
            .isEqualTo("CHIME_ALARM")
        assertThat(FamilyNotificationManager.getSelectedCallRingtoneKey(context))
            .isEqualTo("RINGTONE_ALARM")

        val incomingSession = CallSession(
            id = "sess_incoming_1",
            callerUid = "caller_1",
            callerName = "أحمد",
            callerUsername = "ahmed_bro",
            calleeUid = "callee_1",
            calleeName = "محمود",
            calleeUsername = "mahmoud_family",
            memberRelation = "الأخ",
            participantUids = listOf("caller_1", "callee_1"),
            callType = "voice",
            status = "ringing"
        )
        FamilyNotificationManager.showIncomingCallNotification(
            context = context,
            session = incomingSession,
            notificationsEnabled = true
        )
        FamilyNotificationManager.cancelIncomingCallNotification(context)

        FamilyNotificationManager.showIncomingMessageNotification(
            context = context,
            conversationId = "family_group",
            senderName = "أحمد",
            messageText = "مرحباً يا عائلة ❤️",
            notificationsEnabled = true
        )
        assertThat(FamilyNotificationManager.unreadBadgeCount.value).isAtLeast(1)
        FamilyNotificationManager.clearUnreadBadge(context)
        assertThat(FamilyNotificationManager.unreadBadgeCount.value).isEqualTo(0)
    }
}
