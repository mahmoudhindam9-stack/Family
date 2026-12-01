package com.family.messenger.data

import com.family.messenger.base.FirestoreEmulatorTestBase
import com.google.common.truth.Truth.assertThat
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlin.test.assertFailsWith
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Test

class FamilyRepositoryRuleTest : FirestoreEmulatorTestBase() {

    @Test
    fun saveUserProfile_and_observeUserProfile_authenticatedOwner_succeeds() = runBlocking {
        val uid = signInTestUser(ALICE_EMAIL)
        val repository = FamilyRepository(firestore)

        val saveResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.saveUserProfile(
                username = "mahmoud_test",
                displayName = "محمود",
                seedStarterDataIfNew = false
            )
        }
        assertThat(saveResult.isSuccess).isTrue()

        val profile = withTimeout(FLOW_TIMEOUT_MS) {
            repository.observeUserProfile(uid).first { it != null && it.username == "mahmoud_test" }
        }
        assertThat(profile?.username).isEqualTo("mahmoud_test")
    }

    @Test
    fun addFamilyMember_sendMessage_logCall_postUpdate_authenticatedOwner_succeeds() = runBlocking {
        val uid = signInTestUser(ALICE_EMAIL)
        val repository = FamilyRepository(firestore)

        val memberId = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.addFamilyMember("sara_sis", "سارة", "الأخت").getOrThrow()
        }
        assertThat(memberId).isNotEmpty()

        val msgId = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.sendMessage("family_group", "محادثة العائلة ❤️", "محمود", "أهلاً بكم").getOrThrow()
        }
        assertThat(msgId).isNotEmpty()

        val callId = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.logCall("سارة", "الأخت", "voice", "outgoing", 60L).getOrThrow()
        }
        assertThat(callId).isNotEmpty()

        val updId = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.postFamilyUpdate("محمود", "خبر سار", "الحمد لله دائمًا", "family_news").getOrThrow()
        }
        assertThat(updId).isNotEmpty()

        val members = withTimeout(FLOW_TIMEOUT_MS) {
            repository.observeFamilyMembers(uid).first { list -> list.any { it.id == memberId } }
        }
        assertThat(members.map { it.id }).contains(memberId)
    }

    @Test
    fun crossUserRead_failsWithPermissionDenied() = runBlocking {
        val aliceUid = signInTestUser(ALICE_EMAIL)
        val aliceRepo = FamilyRepository(firestore)
        withTimeout(DEFAULT_TIMEOUT_MS) {
            aliceRepo.saveUserProfile(username = "alice_fam", seedStarterDataIfNew = false).getOrThrow()
        }

        signInTestUser(BOB_EMAIL)
        val exception = assertFailsWith<FirebaseFirestoreException> {
            withTimeout(DEFAULT_TIMEOUT_MS) {
                firestore.collection("users").document(aliceUid).get().await()
            }
        }
        assertThat(exception.code).isEqualTo(FirebaseFirestoreException.Code.PERMISSION_DENIED)
    }

    @Test
    fun observeMessages_unauthenticated_failsWithPermissionDenied() = runBlocking {
        auth.signOut()
        val repository = FamilyRepository(firestore)

        val exception = assertFailsWith<Exception> {
            withTimeout(FLOW_TIMEOUT_MS) {
                repository.observeMessages("any_uid").first()
            }
        }
        val firestoreException = checkNotNull(exception.unwrapFirestoreException()) {
            "Expected nested FirebaseFirestoreException, got $exception"
        }
        assertThat(firestoreException.code).isEqualTo(FirebaseFirestoreException.Code.PERMISSION_DENIED)
    }

    private companion object {
        const val ALICE_EMAIL = "alice_family@test.com"
        const val BOB_EMAIL = "bob_family@test.com"
        const val DEFAULT_TIMEOUT_MS = 5000L
        const val FLOW_TIMEOUT_MS = 3000L
    }
}
