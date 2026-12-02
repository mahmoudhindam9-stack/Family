package com.family.messenger

import com.family.messenger.data.Conversation
import com.family.messenger.data.ConversationIds
import com.family.messenger.data.DirectMessage
import com.family.messenger.data.PublicProfile
import com.family.messenger.data.UserProfile
import com.family.messenger.media.FamilyMediaManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyMessagingTest {

    @Test
    fun deterministicConversationIdIsOrderIndependent() {
        val id1 = ConversationIds.privateConversationId("uid_alice", "uid_bob")
        val id2 = ConversationIds.privateConversationId("uid_bob", "uid_alice")
        assertEquals("uid_alice__uid_bob", id1)
        assertEquals(id1, id2)
    }

    @Test
    fun sortedParticipantsMatchesCanonicalOrder() {
        val participants = ConversationIds.sortedParticipants("uid_z", "uid_a")
        assertEquals(listOf("uid_a", "uid_z"), participants)
    }

    @Test(expected = IllegalArgumentException::class)
    fun selfConversationIsRejected() {
        ConversationIds.privateConversationId("uid_same", "uid_same")
    }

    @Test
    fun conversationResolvesPeerMetadataCorrectly() {
        val conv = Conversation(
            id = "uid_a__uid_b",
            conversationId = "uid_a__uid_b",
            participantIds = listOf("uid_a", "uid_b"),
            participantNames = mapOf("uid_a" to "محمود", "uid_b" to "أحمد"),
            participantPhotos = mapOf("uid_a" to "https://example.com/a.jpg", "uid_b" to "https://example.com/b.jpg")
        )
        assertEquals("uid_b", conv.peerUid("uid_a"))
        assertEquals("أحمد", conv.peerName("uid_a"))
        assertEquals("https://example.com/b.jpg", conv.peerPhoto("uid_a"))
        assertEquals("uid_a", conv.peerUid("uid_b"))
        assertEquals("محمود", conv.peerName("uid_b"))
    }

    @Test
    fun voiceNoteDurationFormattingWorks() {
        assertEquals("00:00", FamilyMediaManager.formatDuration(0L))
        assertEquals("00:09", FamilyMediaManager.formatDuration(9_000L))
        assertEquals("02:05", FamilyMediaManager.formatDuration(125_000L))
    }

    @Test
    fun profileDefaultsAreCleanAndNeverDeletedAutomatically() {
        val profile = UserProfile(userId = "uid_1", displayName = "محمود")
        assertTrue(profile.notificationsEnabled)
        assertEquals(false, profile.customPhotoRemoved)
        assertNotEquals("", profile.notificationSoundUri)
        assertNotEquals("", profile.callRingtoneUri)

        val pub = PublicProfile(uid = "uid_1", displayName = "محمود")
        assertEquals("uid_1", pub.uid)

        val msg = DirectMessage(messageId = "m1", conversationId = "a__b", senderId = "a", text = "مرحباً")
        assertEquals("text", msg.messageType)
    }
}
