package com.family.messenger.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.family.messenger.data.CallRecord
import com.family.messenger.data.ChatMessage
import com.family.messenger.data.FamilyMember
import com.family.messenger.data.FamilyRepository
import com.family.messenger.data.FamilyUpdate
import com.family.messenger.data.UserProfile
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class ActiveCallSession(
    val memberName: String,
    val memberRelation: String,
    val callType: String, // "voice" or "video"
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = true,
    val isVideoEnabled: Boolean = true
)

class FamilyViewModel(
    private val repository: FamilyRepository,
    private val currentUserId: String,
    initialPendingUsername: String = ""
) : ViewModel() {

    val profileState: StateFlow<UiState<UserProfile?>> = repository.observeUserProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing profile", rootError)
            emit(UiState.Error(rootError.message ?: "تعذر تحميل الملف الشخصي"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val membersState: StateFlow<UiState<List<FamilyMember>>> = repository.observeFamilyMembers(currentUserId)
        .map<List<FamilyMember>, UiState<List<FamilyMember>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing family members", rootError)
            emit(UiState.Error(rootError.message ?: "تعذر تحميل قائمة الأسرة"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val messagesState: StateFlow<UiState<List<ChatMessage>>> = repository.observeMessages(currentUserId)
        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing messages", rootError)
            emit(UiState.Error(rootError.message ?: "تعذر تحميل المحادثات"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val callsState: StateFlow<UiState<List<CallRecord>>> = repository.observeCalls(currentUserId)
        .map<List<CallRecord>, UiState<List<CallRecord>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing calls", rootError)
            emit(UiState.Error(rootError.message ?: "تعذر تحميل سجل المكالمات"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val updatesState: StateFlow<UiState<List<FamilyUpdate>>> = repository.observeUpdates(currentUserId)
        .map<List<FamilyUpdate>, UiState<List<FamilyUpdate>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing updates", rootError)
            emit(UiState.Error(rootError.message ?: "تعذر تحميل التحديثات"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    private val _isSavingProfile = MutableStateFlow(false)
    val isSavingProfile: StateFlow<Boolean> = _isSavingProfile.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _selectedConversationId = MutableStateFlow("family_group")
    val selectedConversationId: StateFlow<String> = _selectedConversationId.asStateFlow()

    private val _selectedConversationTitle = MutableStateFlow("محادثة العائلة ❤️")
    val selectedConversationTitle: StateFlow<String> = _selectedConversationTitle.asStateFlow()

    private val _activeCall = MutableStateFlow<ActiveCallSession?>(null)
    val activeCall: StateFlow<ActiveCallSession?> = _activeCall.asStateFlow()

    init {
        if (initialPendingUsername.trim().length >= 2) {
            saveUsername(initialPendingUsername.trim(), initialPendingUsername.trim())
        }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun saveUsername(
        username: String,
        displayName: String,
        statusMessage: String = "متاح للعائلة ❤️",
        familyName: String = "عائلتي ❤️",
        notificationsEnabled: Boolean = true,
        onComplete: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isSavingProfile.value = true
            val result = repository.saveUserProfile(
                username = username,
                displayName = displayName,
                statusMessage = statusMessage,
                familyName = familyName,
                notificationsEnabled = notificationsEnabled
            )
            _isSavingProfile.value = false
            result.onSuccess {
                _statusBanner.value = "تم حفظ بيانات الحساب بنجاح ✓"
                onComplete()
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "حدث خطأ أثناء حفظ اسم المستخدم"
            }
        }
    }

    fun addMember(username: String, displayName: String, relation: String, asPending: Boolean) {
        viewModelScope.launch {
            val currentApprovedCount = (membersState.value as? UiState.Success)?.data
                ?.count { it.status == "approved" } ?: 0
            val targetStatus = if (asPending || currentApprovedCount >= 5) "pending" else "approved"

            repository.addFamilyMember(
                username = username,
                displayName = displayName,
                relation = relation,
                status = targetStatus
            ).onSuccess {
                _statusBanner.value = if (targetStatus == "approved") {
                    "تمت إضافة $displayName إلى العائلة المعتمدة ❤️"
                } else {
                    "تم إرسال طلب تفعيل $displayName (بانتظار الموافقة)"
                }
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "تعذر إضافة الفرد"
            }
        }
    }

    fun approveMember(member: FamilyMember) {
        viewModelScope.launch {
            val currentApprovedCount = (membersState.value as? UiState.Success)?.data
                ?.count { it.status == "approved" } ?: 0
            if (currentApprovedCount >= 5) {
                _statusBanner.value = "الحد الأقصى لمجموعة العائلة هو 5 أعضاء معتمدين"
                return@launch
            }
            repository.approveFamilyMember(member.id).onSuccess {
                _statusBanner.value = "تم اعتماد ${member.displayName} في العائلة ✓"
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "تعذر اعتماد الحساب"
            }
        }
    }

    fun removeMember(member: FamilyMember) {
        viewModelScope.launch {
            repository.deleteFamilyMember(member.id).onSuccess {
                _statusBanner.value = "تم حذف ${member.displayName} من القائمة"
            }
        }
    }

    fun selectConversation(conversationId: String, title: String) {
        _selectedConversationId.value = conversationId
        _selectedConversationTitle.value = title
    }

    fun sendMessage(text: String, messageType: String = "text") {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val senderName = (profileState.value as? UiState.Success)?.data?.displayName?.ifBlank { "أنا" } ?: "أنا"
        val convId = _selectedConversationId.value
        val convTitle = _selectedConversationTitle.value

        viewModelScope.launch {
            repository.sendMessage(
                conversationId = convId,
                conversationTitle = convTitle,
                senderName = senderName,
                text = clean,
                isFromMe = true,
                messageType = messageType
            ).onSuccess {
                // Trigger a warm interactive family response so the user can test two-way family chat
                delay(1200L)
                val replier = if (convId == "family_group") {
                    "ست الحبايب (أمي)"
                } else {
                    convTitle
                }
                val replyText = when {
                    messageType == "heart" || clean.contains("❤️") -> "حبيبي ربنا يحفظك ويبارك فيك ❤️"
                    messageType == "checkin" -> "الحمد لله، طمنتنا عليك يا غالي! ربنا يحميك ❤️"
                    clean.contains("سلام") -> "وعليكم السلام ورحمة الله وبركاته يا حبيبي 🌹"
                    else -> "وصلت رسالتك يا $senderName، ربنا يجمعنا دايمًا على خير ❤️"
                }
                repository.sendMessage(
                    conversationId = convId,
                    conversationTitle = convTitle,
                    senderName = replier,
                    text = replyText,
                    isFromMe = false,
                    messageType = "text"
                )
            }
        }
    }

    fun startCall(memberName: String, memberRelation: String, callType: String) {
        _activeCall.value = ActiveCallSession(
            memberName = memberName,
            memberRelation = memberRelation,
            callType = callType,
            isVideoEnabled = callType == "video"
        )
    }

    fun toggleCallMute() {
        _activeCall.value = _activeCall.value?.let { it.copy(isMuted = !it.isMuted) }
    }

    fun toggleCallSpeaker() {
        _activeCall.value = _activeCall.value?.let { it.copy(isSpeakerOn = !it.isSpeakerOn) }
    }

    fun toggleCallVideo() {
        _activeCall.value = _activeCall.value?.let { it.copy(isVideoEnabled = !it.isVideoEnabled) }
    }

    fun endCall(durationSeconds: Long) {
        val session = _activeCall.value ?: return
        _activeCall.value = null
        viewModelScope.launch {
            repository.logCall(
                memberName = session.memberName,
                memberRelation = session.memberRelation,
                callType = session.callType,
                direction = "outgoing",
                durationSeconds = durationSeconds.coerceAtLeast(1L)
            ).onSuccess {
                _statusBanner.value = "تم تسجيل المكالمة مع ${session.memberName}"
            }
        }
    }

    fun postUpdate(title: String, content: String, category: String) {
        val author = (profileState.value as? UiState.Success)?.data?.displayName?.ifBlank { "عضو العائلة" } ?: "عضو العائلة"
        viewModelScope.launch {
            repository.postFamilyUpdate(
                authorName = author,
                title = title,
                content = content,
                category = category
            ).onSuccess {
                _statusBanner.value = "تم نشر التحديث للعائلة ❤️"
            }
        }
    }

    fun likeUpdate(update: FamilyUpdate) {
        viewModelScope.launch {
            repository.likeFamilyUpdate(update.id, update.likesCount)
        }
    }

    private companion object {
        const val TAG = "FamilyViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
