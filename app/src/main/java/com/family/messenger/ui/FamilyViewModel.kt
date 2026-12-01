package com.family.messenger.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.family.messenger.data.CallRecord
import com.family.messenger.data.CallSignal
import com.family.messenger.data.Conversation
import com.family.messenger.data.ConversationIds
import com.family.messenger.data.DataBackup
import com.family.messenger.data.DirectMessage
import com.family.messenger.data.FamilyDataSource
import com.family.messenger.data.FamilyUpdate
import com.family.messenger.data.PublicProfile
import com.family.messenger.data.UserProfile
import com.family.messenger.media.MediaAttachmentPayload
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class ActiveCallSession(
    val signalId: String = "",
    val peerUid: String = "",
    val memberName: String,
    val memberRelation: String,
    val callType: String, // "voice" or "video"
    val direction: String = "outgoing",
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = true,
    val isVideoEnabled: Boolean = true
)

class FamilyViewModel(
    private val repository: FamilyDataSource,
    val currentUserId: String,
    private val googleDisplayName: String? = null,
    private val googleEmail: String? = null,
    private val googlePhotoUrl: String? = null
) : ViewModel() {

    val profileState: StateFlow<UiState<UserProfile?>> = repository.observeUserProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            logWarn("Error observing profile", rootError)
            emit(UiState.Error(rootError.message ?: "تعذر تحميل الملف الشخصي"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val directoryState: StateFlow<UiState<List<PublicProfile>>> = repository.observePublicDirectory()
        .map<List<PublicProfile>, UiState<List<PublicProfile>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            logWarn("Error observing public user directory", rootError)
            emit(UiState.Error(rootError.message ?: "تعذر تحميل دليل المستخدمين المسجلين"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val conversationsState: StateFlow<UiState<List<Conversation>>> = repository.observeConversations(currentUserId)
        .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            logWarn("Error observing conversations", rootError)
            emit(UiState.Error(rootError.message ?: "تعذر تحميل المحادثات"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val incomingCallsState: StateFlow<List<CallSignal>> = repository.observeIncomingCallSignals(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            logWarn("Error observing incoming call signals", firestoreError ?: error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    private val _selectedPeer = MutableStateFlow<PublicProfile?>(null)
    val selectedPeer: StateFlow<PublicProfile?> = _selectedPeer.asStateFlow()

    private val _selectedConversationId = MutableStateFlow("")
    val selectedConversationId: StateFlow<String> = _selectedConversationId.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeMessagesState: StateFlow<UiState<List<DirectMessage>>> = _selectedConversationId
        .flatMapLatest { convId ->
            if (convId.isBlank()) {
                flowOf<UiState<List<DirectMessage>>>(UiState.Success(emptyList()))
            } else {
                repository.observeConversationMessages(convId, currentUserId)
                    .map<List<DirectMessage>, UiState<List<DirectMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        logWarn("Error observing messages for $convId", rootError)
                        emit(UiState.Error(rootError.message ?: "تعذر تحميل الرسائل"))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Success(emptyList())
        )

    val callsState: StateFlow<UiState<List<CallRecord>>> = repository.observeCalls(currentUserId)
        .map<List<CallRecord>, UiState<List<CallRecord>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            logWarn("Error observing calls", rootError)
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
            logWarn("Error observing updates", rootError)
            emit(UiState.Error(rootError.message ?: "تعذر تحميل التحديثات"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isSavingProfile = MutableStateFlow(false)
    val isSavingProfile: StateFlow<Boolean> = _isSavingProfile.asStateFlow()

    private val _isSendingMessage = MutableStateFlow(false)
    val isSendingMessage: StateFlow<Boolean> = _isSendingMessage.asStateFlow()

    private val _isCreatingBackup = MutableStateFlow(false)
    val isCreatingBackup: StateFlow<Boolean> = _isCreatingBackup.asStateFlow()

    private val _lastCreatedBackup = MutableStateFlow<DataBackup?>(null)
    val lastCreatedBackup: StateFlow<DataBackup?> = _lastCreatedBackup.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _activeCall = MutableStateFlow<ActiveCallSession?>(null)
    val activeCall: StateFlow<ActiveCallSession?> = _activeCall.asStateFlow()

    init {
        // Automatically register the signed-in Google user.
        // IMPORTANT DATA PROTECTION: Never delete demo or legacy user data automatically on login!
        if (currentUserId.isNotBlank()) {
            viewModelScope.launch {
                repository.autoRegisterGoogleUser(
                    uid = currentUserId,
                    googleDisplayName = googleDisplayName,
                    googleEmail = googleEmail,
                    googlePhotoUrl = googlePhotoUrl
                ).onFailure { err ->
                    logWarn("Auto registration failed", err)
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun showBannerMessage(message: String) {
        _statusBanner.value = message
    }

    private fun resolveMyCurrentDisplayName(): String {
        val myProfile = (profileState.value as? UiState.Success)?.data
        return myProfile?.displayName?.takeIf { it.isNotBlank() }
            ?: googleDisplayName?.takeIf { it.isNotBlank() }
            ?: "مستخدم Family"
    }

    private fun resolveMyCurrentPhotoUrl(): String {
        val myProfile = (profileState.value as? UiState.Success)?.data
        if (myProfile != null) {
            return if (myProfile.customPhotoRemoved) "" else myProfile.photoUrl
        }
        return googlePhotoUrl.orEmpty()
    }

    fun openPrivateConversation(peer: PublicProfile) {
        if (peer.uid.isBlank() || peer.uid == currentUserId) return
        val convId = ConversationIds.forParticipants(currentUserId, peer.uid)
        _selectedPeer.value = peer
        _selectedConversationId.value = convId

        val myName = resolveMyCurrentDisplayName()
        val myPhoto = resolveMyCurrentPhotoUrl()

        viewModelScope.launch {
            repository.ensurePrivateConversation(
                currentUserId = currentUserId,
                currentUserName = myName,
                currentUserPhoto = myPhoto,
                peerProfile = peer
            ).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "تعذر فتح المحادثة الخاصة"
            }
        }
    }

    fun openConversationFromSummary(conversation: Conversation) {
        val peerUid = conversation.otherParticipantUid(currentUserId)
        if (peerUid.isBlank() || peerUid == currentUserId) return
        val directoryUsers = (directoryState.value as? UiState.Success)?.data ?: emptyList()
        val lookup = directoryUsers.associateBy { it.uid }
        val peerProfile = lookup[peerUid] ?: PublicProfile(
            id = peerUid,
            uid = peerUid,
            displayName = conversation.otherParticipantName(currentUserId, lookup),
            photoUrl = conversation.otherParticipantPhoto(currentUserId, lookup)
        )
        openPrivateConversation(peerProfile)
    }

    fun closeActiveConversation() {
        _selectedPeer.value = null
        _selectedConversationId.value = ""
    }

    fun sendMessage(text: String, messageType: String = "text") {
        val clean = text.trim()
        val peer = _selectedPeer.value
        if (clean.isEmpty() || peer == null || peer.uid.isBlank() || peer.uid == currentUserId) return

        val senderName = resolveMyCurrentDisplayName()
        val senderPhoto = resolveMyCurrentPhotoUrl()

        viewModelScope.launch {
            _isSendingMessage.value = true
            val result = repository.sendDirectMessage(
                currentUserId = currentUserId,
                currentUserName = senderName,
                currentUserPhoto = senderPhoto,
                peerUid = peer.uid,
                peerName = peer.displayName,
                peerPhoto = peer.photoUrl,
                text = clean,
                messageType = messageType
            )
            _isSendingMessage.value = false
            result.onSuccess {
                _statusBanner.value = "تم إرسال الرسالة بنجاح ✓"
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "تعذر إرسال الرسالة"
            }
        }
    }

    fun sendMediaAttachment(
        payload: MediaAttachmentPayload,
        caption: String = ""
    ) {
        val peer = _selectedPeer.value
        if (peer == null || peer.uid.isBlank() || peer.uid == currentUserId) return

        val senderName = resolveMyCurrentDisplayName()
        val senderPhoto = resolveMyCurrentPhotoUrl()
        val messageText = caption.trim().ifBlank {
            when (payload.messageType) {
                "image" -> "📷 صورة: ${payload.mediaFileName}"
                "video" -> "🎥 فيديو: ${payload.mediaFileName}"
                "audio" -> "🎤 رسالة صوتية"
                else -> "📎 ملف: ${payload.mediaFileName}"
            }
        }

        viewModelScope.launch {
            _isSendingMessage.value = true
            val result = repository.sendDirectMessage(
                currentUserId = currentUserId,
                currentUserName = senderName,
                currentUserPhoto = senderPhoto,
                peerUid = peer.uid,
                peerName = peer.displayName,
                peerPhoto = peer.photoUrl,
                text = messageText,
                messageType = payload.messageType,
                mediaUrl = payload.mediaUrl,
                mediaFileName = payload.mediaFileName,
                mediaMimeType = payload.mediaMimeType,
                mediaSizeBytes = payload.mediaSizeBytes,
                mediaDurationMs = payload.mediaDurationMs
            )
            _isSendingMessage.value = false
            result.onSuccess {
                _statusBanner.value = "تم إرسال المرفق بنجاح ✓"
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "تعذر إرسال المرفق"
            }
        }
    }

    fun saveProfileSettings(
        username: String,
        displayName: String,
        statusMessage: String = "متاح للعائلة ❤️",
        familyName: String = "Family ❤️",
        notificationsEnabled: Boolean = true,
        notificationSoundUri: String? = null,
        callRingtoneUri: String? = null,
        onComplete: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isSavingProfile.value = true
            val myProfile = (profileState.value as? UiState.Success)?.data
            val currentPhoto = if (myProfile != null) {
                if (myProfile.customPhotoRemoved) "" else myProfile.photoUrl
            } else {
                googlePhotoUrl
            }
            val result = repository.saveUserProfile(
                username = username,
                displayName = displayName,
                statusMessage = statusMessage,
                familyName = familyName,
                notificationsEnabled = notificationsEnabled,
                photoUrl = currentPhoto,
                email = googleEmail,
                customPhotoRemoved = myProfile?.customPhotoRemoved,
                notificationSoundUri = notificationSoundUri ?: myProfile?.notificationSoundUri,
                callRingtoneUri = callRingtoneUri ?: myProfile?.callRingtoneUri
            )
            _isSavingProfile.value = false
            result.onSuccess {
                _statusBanner.value = "تم تحديث الملف الشخصي بنجاح ✓"
                onComplete()
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "حدث خطأ أثناء حفظ البيانات"
            }
        }
    }

    fun updateProfilePhoto(newPhotoUrl: String) {
        if (newPhotoUrl.isBlank()) return
        viewModelScope.launch {
            _isSavingProfile.value = true
            val result = repository.updateProfilePicture(photoUrl = newPhotoUrl, removed = false)
            _isSavingProfile.value = false
            result.onSuccess {
                _statusBanner.value = "تم تحديث الصورة الشخصية بنجاح ✓"
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "تعذر تحديث الصورة الشخصية"
            }
        }
    }

    fun removeProfilePhoto() {
        viewModelScope.launch {
            _isSavingProfile.value = true
            val result = repository.updateProfilePicture(photoUrl = "", removed = true)
            _isSavingProfile.value = false
            result.onSuccess {
                _statusBanner.value = "تمت إزالة الصورة الشخصية بنجاح ✓"
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "تعذر إزالة الصورة الشخصية"
            }
        }
    }

    fun updateSoundPreferences(
        notificationSoundKey: String,
        callRingtoneKey: String
    ) {
        val myProfile = (profileState.value as? UiState.Success)?.data
        saveProfileSettings(
            username = myProfile?.username ?: "",
            displayName = myProfile?.displayName ?: googleDisplayName.orEmpty(),
            statusMessage = myProfile?.statusMessage ?: "متاح للعائلة ❤️",
            familyName = myProfile?.familyName ?: "Family ❤️",
            notificationsEnabled = myProfile?.notificationsEnabled ?: true,
            notificationSoundUri = notificationSoundKey,
            callRingtoneUri = callRingtoneKey
        )
    }

    fun createFullDataBackup(reason: String = "manual_full_backup") {
        viewModelScope.launch {
            _isCreatingBackup.value = true
            val result = repository.createFullUserDataBackup(currentUserId, reason)
            _isCreatingBackup.value = false
            result.onSuccess { backup ->
                _lastCreatedBackup.value = backup
                _statusBanner.value = "تم إنشاء نسخة احتياطية كاملة (${backup.recordCount} عنصر) ✓"
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "تعذر إنشاء النسخة الاحتياطية"
            }
        }
    }

    fun startCall(
        memberName: String,
        memberRelation: String,
        callType: String,
        peerUid: String = ""
    ) {
        _activeCall.value = ActiveCallSession(
            peerUid = peerUid,
            memberName = memberName,
            memberRelation = memberRelation,
            callType = callType,
            direction = "outgoing",
            isVideoEnabled = callType == "video"
        )
        if (peerUid.isNotBlank() && peerUid != currentUserId) {
            viewModelScope.launch {
                repository.sendCallSignal(
                    callerId = currentUserId,
                    callerName = resolveMyCurrentDisplayName(),
                    callerPhoto = resolveMyCurrentPhotoUrl(),
                    calleeId = peerUid,
                    calleeName = memberName,
                    callType = callType
                ).onSuccess { signal ->
                    _activeCall.value = _activeCall.value?.copy(signalId = signal.id)
                }
            }
        }
    }

    fun answerIncomingCall(signal: CallSignal) {
        _activeCall.value = ActiveCallSession(
            signalId = signal.id,
            peerUid = signal.callerId,
            memberName = signal.callerName.ifBlank { "عضو العائلة" },
            memberRelation = "مكالمة واردة",
            callType = signal.callType,
            direction = "incoming",
            isVideoEnabled = signal.callType == "video"
        )
        viewModelScope.launch {
            repository.updateCallSignalStatus(signal.id, "accepted")
        }
    }

    fun declineIncomingCall(signal: CallSignal) {
        viewModelScope.launch {
            repository.updateCallSignalStatus(signal.id, "declined")
            repository.logCall(
                memberName = signal.callerName.ifBlank { "عضو العائلة" },
                memberRelation = "مكالمة فائتة",
                callType = signal.callType,
                direction = "missed",
                durationSeconds = 0L,
                peerUid = signal.callerId
            )
        }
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
            if (session.signalId.isNotBlank()) {
                repository.updateCallSignalStatus(session.signalId, "ended")
            }
            repository.logCall(
                memberName = session.memberName,
                memberRelation = session.memberRelation,
                callType = session.callType,
                direction = session.direction,
                durationSeconds = durationSeconds.coerceAtLeast(1L),
                peerUid = session.peerUid
            ).onSuccess {
                _statusBanner.value = "تم تسجيل المكالمة مع ${session.memberName}"
            }
        }
    }

    fun postUpdate(title: String, content: String, category: String) {
        val author = resolveMyCurrentDisplayName()
        viewModelScope.launch {
            repository.postFamilyUpdate(
                authorName = author,
                title = title,
                content = content,
                category = category
            ).onSuccess {
                _statusBanner.value = "تم نشر التحديث بنجاح ❤️"
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "تعذر نشر التحديث"
            }
        }
    }

    fun likeUpdate(update: FamilyUpdate) {
        viewModelScope.launch {
            repository.likeFamilyUpdate(update.id, update.likesCount)
        }
    }

    private fun logWarn(msg: String, t: Throwable) {
        try {
            Log.w(TAG, msg, t)
        } catch (_: Exception) {
            // Safe in pure unit test environments
        }
    }

    private companion object {
        const val TAG = "FamilyViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
