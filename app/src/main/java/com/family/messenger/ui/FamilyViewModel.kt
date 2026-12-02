package com.family.messenger.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.family.messenger.call.CallHardwareController
import com.family.messenger.call.WebRtcCallManager
import com.family.messenger.data.CallRecord
import com.family.messenger.data.CallSession
import com.family.messenger.data.Conversation
import com.family.messenger.data.DirectMessage
import com.family.messenger.data.FamilyDataSource
import com.family.messenger.data.FamilyRepository
import com.family.messenger.data.FamilyUpdate
import com.family.messenger.data.FirestoreUiState
import com.family.messenger.data.MediaAttachmentPayload
import com.family.messenger.data.PublicProfile
import com.family.messenger.data.UserProfile
import com.family.messenger.media.FamilyMediaManager
import com.family.messenger.notifications.FamilyNotificationManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "FamilyViewModel"

data class ActiveCallSession(
    val sessionId: String = "",
    val peerUid: String = "",
    val memberName: String = "",
    val memberRelation: String = "العائلة",
    val callType: String = "voice", // voice | video
    val status: String = "ringing", // ringing | connected | ended | rejected
    val isCaller: Boolean = true,
    val hasRemotePeer: Boolean = true,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isVideoEnabled: Boolean = false,
    val isRemoteVideoEnabled: Boolean = false,
    val isFrontCamera: Boolean = true,
    val elapsedSeconds: Long = 0L,
    val endedByName: String = ""
)

@OptIn(ExperimentalCoroutinesApi::class)
class FamilyViewModel(
    private val appContext: Context,
    private val repository: FamilyDataSource,
    private val currentUserId: String,
    private val initialFirebaseUser: FirebaseUser? = try {
        FirebaseAuth.getInstance().currentUser
    } catch (_: Exception) {
        null
    }
) : ViewModel() {

    private val hardwareController: CallHardwareController? = try {
        CallHardwareController(appContext)
    } catch (e: Exception) {
        Log.w(TAG, "Hardware controller unavailable (test/headless environment): ${e.message}")
        null
    }

    val isProximityNear: StateFlow<Boolean> =
        hardwareController?.isProximityNear ?: MutableStateFlow(false)

    private val _savedProfileOverride = MutableStateFlow<UserProfile?>(
        initialFirebaseUser?.let { u ->
            val fallbackName = u.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: u.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                ?: "مستخدم Family"
            UserProfile(
                id = currentUserId,
                userId = currentUserId,
                displayName = fallbackName,
                email = u.email.orEmpty(),
                photoUrl = u.photoUrl?.toString().orEmpty()
            )
        }
    )

    val profileState: StateFlow<FirestoreUiState<UserProfile?>> = combine(
        repository.observeUserProfile(currentUserId),
        _savedProfileOverride
    ) { remoteState, localOverride ->
        when (remoteState) {
            is FirestoreUiState.Success -> {
                val remote = remoteState.data
                if (remote != null) {
                    FirestoreUiState.Success(remote)
                } else if (localOverride != null) {
                    FirestoreUiState.Success(localOverride)
                } else {
                    FirestoreUiState.Success(null)
                }
            }
            is FirestoreUiState.Error -> {
                if (localOverride != null) FirestoreUiState.Success(localOverride) else remoteState
            }
            FirestoreUiState.Loading -> {
                if (localOverride != null) FirestoreUiState.Success(localOverride) else FirestoreUiState.Loading
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), FirestoreUiState.Loading)

    val publicDirectoryState: StateFlow<FirestoreUiState<List<PublicProfile>>> =
        repository.observePublicDirectory(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), FirestoreUiState.Loading)

    val conversationsState: StateFlow<FirestoreUiState<List<Conversation>>> =
        repository.observeConversations(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), FirestoreUiState.Loading)

    private val _activeConversation = MutableStateFlow<Conversation?>(null)
    val activeConversation: StateFlow<Conversation?> = _activeConversation.asStateFlow()

    val activeConversationMessagesState: StateFlow<FirestoreUiState<List<DirectMessage>>> =
        _activeConversation
            .flatMapLatest { conv ->
                val convId = conv?.conversationId?.ifBlank { conv.id }.orEmpty()
                if (convId.isBlank()) {
                    flowOf(FirestoreUiState.Success(emptyList()))
                } else {
                    repository.observeConversationMessages(convId)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), FirestoreUiState.Success(emptyList()))

    val callsState: StateFlow<FirestoreUiState<List<CallRecord>>> =
        repository.observeCalls(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), FirestoreUiState.Loading)

    val updatesState: StateFlow<FirestoreUiState<List<FamilyUpdate>>> =
        repository.observeUpdates()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), FirestoreUiState.Loading)

    private val _incomingCallSession = MutableStateFlow<CallSession?>(null)
    val incomingCallSession: StateFlow<CallSession?> = _incomingCallSession.asStateFlow()

    private val _activeCall = MutableStateFlow<ActiveCallSession?>(null)
    val activeCall: StateFlow<ActiveCallSession?> = _activeCall.asStateFlow()

    private val _webRtcManager = MutableStateFlow<WebRtcCallManager?>(null)
    val webRtcManager: StateFlow<WebRtcCallManager?> = _webRtcManager.asStateFlow()

    private val _isUploadingMedia = MutableStateFlow(false)
    val isUploadingMedia: StateFlow<Boolean> = _isUploadingMedia.asStateFlow()

    private val _isSavingSettings = MutableStateFlow(false)
    val isSavingSettings: StateFlow<Boolean> = _isSavingSettings.asStateFlow()

    private val _isBackingUp = MutableStateFlow(false)
    val isBackingUp: StateFlow<Boolean> = _isBackingUp.asStateFlow()

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    private var activeCallListenerJob: Job? = null
    private var iceCandidatesListenerJob: Job? = null
    private var callTimerJob: Job? = null
    private val handledRemoteIceIds = LinkedHashSet<String>()
    private var answerApplied = false
    private var offerHandled = false
    private var callLoggedForSessionId: String? = null

    init {
        if (initialFirebaseUser != null) {
            viewModelScope.launch {
                val reg = repository.autoRegisterGoogleUser(initialFirebaseUser)
                reg.onSuccess { profile ->
                    _savedProfileOverride.value = profile
                    try {
                        FamilyNotificationManager.saveSoundPreferences(
                            appContext,
                            profile.notificationSoundUri,
                            profile.callRingtoneUri
                        )
                    } catch (_: Exception) {
                    }
                }
            }
        }
        observeIncomingCalls()
    }

    fun currentProfileOrFallback(): UserProfile {
        val state = profileState.value
        if (state is FirestoreUiState.Success && state.data != null) {
            return state.data
        }
        return _savedProfileOverride.value ?: UserProfile(
            id = currentUserId,
            userId = currentUserId,
            displayName = initialFirebaseUser?.displayName?.takeIf { it.isNotBlank() } ?: "مستخدم Family",
            email = initialFirebaseUser?.email.orEmpty(),
            photoUrl = initialFirebaseUser?.photoUrl?.toString().orEmpty()
        )
    }

    fun clearActionMessage() {
        _actionMessage.value = null
    }

    fun showInfoMessage(message: String) {
        _actionMessage.value = message
    }

    // -------------------------------------------------------------------------
    // Private 1-to-1 Conversations & Real-Time Messaging
    // -------------------------------------------------------------------------

    fun openPrivateConversation(peer: PublicProfile) {
        viewModelScope.launch {
            val me = currentProfileOrFallback()
            val result = repository.ensurePrivateConversation(me, peer)
            result.onSuccess { conversation ->
                _activeConversation.value = conversation
                try {
                    FamilyNotificationManager.clearUnreadBadge(appContext)
                } catch (_: Exception) {
                }
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر فتح المحادثة الخاصة"
            }
        }
    }

    fun openExistingConversation(conversation: Conversation) {
        _activeConversation.value = conversation
        try {
            FamilyNotificationManager.clearUnreadBadge(appContext)
        } catch (_: Exception) {
        }
    }

    fun openConversationById(conversationId: String) {
        if (conversationId.isBlank()) return
        val convs = (conversationsState.value as? FirestoreUiState.Success)?.data.orEmpty()
        val existing = convs.firstOrNull { it.conversationId == conversationId || it.id == conversationId }
        if (existing != null) {
            openExistingConversation(existing)
        }
    }

    fun closePrivateConversation() {
        _activeConversation.value = null
        FamilyMediaManager.stopVoiceNotePlayback()
    }

    fun sendMessage(text: String, messageType: String = "text") {
        val conv = _activeConversation.value ?: return
        if (text.isBlank()) return
        viewModelScope.launch {
            val me = currentProfileOrFallback()
            repository.sendDirectMessage(
                conversation = conv,
                sender = me,
                text = text,
                messageType = messageType
            ).onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر إرسال الرسالة"
            }
        }
    }

    fun sendMediaAttachment(uri: Uri, forcedType: String? = null) {
        val conv = _activeConversation.value ?: return
        val convId = conv.conversationId.ifBlank { conv.id }
        viewModelScope.launch {
            _isUploadingMedia.value = true
            val uploadResult = FamilyMediaManager.uploadChatAttachment(
                context = appContext,
                conversationId = convId,
                senderId = currentUserId,
                sourceUri = uri,
                forcedType = forcedType
            )
            uploadResult.onSuccess { payload ->
                sendAttachmentPayload(conv, payload)
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر رفع المرفق"
            }
            _isUploadingMedia.value = false
        }
    }

    fun sendVoiceNoteFile(file: java.io.File, durationMs: Long) {
        val conv = _activeConversation.value ?: return
        val convId = conv.conversationId.ifBlank { conv.id }
        viewModelScope.launch {
            _isUploadingMedia.value = true
            val uploadResult = FamilyMediaManager.uploadVoiceNoteFile(
                context = appContext,
                conversationId = convId,
                senderId = currentUserId,
                file = file,
                durationMs = durationMs
            )
            uploadResult.onSuccess { payload ->
                sendAttachmentPayload(conv, payload)
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر إرسال الرسالة الصوتية"
            }
            _isUploadingMedia.value = false
        }
    }

    private suspend fun sendAttachmentPayload(
        conversation: Conversation,
        payload: MediaAttachmentPayload
    ) {
        val me = currentProfileOrFallback()
        repository.sendDirectMessage(
            conversation = conversation,
            sender = me,
            text = payload.fallbackCaption,
            messageType = payload.messageType,
            attachment = payload
        ).onFailure { err ->
            _actionMessage.value = err.localizedMessage ?: "تعذر حفظ الرسالة"
        }
    }

    // -------------------------------------------------------------------------
    // Profile, Settings, Sound Preferences & Manual Data Backup
    // -------------------------------------------------------------------------

    fun saveSettings(
        displayName: String,
        statusMessage: String,
        familyName: String,
        notificationsEnabled: Boolean,
        notificationSoundUri: String,
        callRingtoneUri: String
    ) {
        viewModelScope.launch {
            _isSavingSettings.value = true
            try {
                FamilyNotificationManager.saveSoundPreferences(
                    appContext,
                    notificationSoundUri,
                    callRingtoneUri
                )
            } catch (_: Exception) {
            }
            repository.saveUserProfile(
                displayName = displayName,
                statusMessage = statusMessage,
                familyName = familyName,
                notificationsEnabled = notificationsEnabled,
                notificationSoundUri = notificationSoundUri,
                callRingtoneUri = callRingtoneUri
            ).onSuccess {
                _savedProfileOverride.value = currentProfileOrFallback().copy(
                    displayName = displayName.trim().ifBlank { "مستخدم Family" },
                    statusMessage = statusMessage.trim().ifBlank { "متصل مع العائلة ❤️" },
                    familyName = familyName.trim().ifBlank { "عائلتي" },
                    notificationsEnabled = notificationsEnabled,
                    notificationSoundUri = notificationSoundUri,
                    callRingtoneUri = callRingtoneUri
                )
                _actionMessage.value = "تم حفظ الإعدادات ونغمات الإشعارات بنجاح"
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر حفظ الإعدادات"
            }
            _isSavingSettings.value = false
        }
    }

    fun updateProfilePhoto(uri: Uri) {
        viewModelScope.launch {
            _isSavingSettings.value = true
            val uploaded = FamilyMediaManager.uploadProfilePhoto(appContext, currentUserId, uri)
            uploaded.onSuccess { photoUrl ->
                repository.updateProfilePicture(photoUrl, customPhotoRemoved = false)
                    .onSuccess {
                        _savedProfileOverride.value = currentProfileOrFallback().copy(
                            photoUrl = photoUrl,
                            customPhotoRemoved = false
                        )
                        _actionMessage.value = "تم تحديث صورتك الشخصية بنجاح"
                    }
                    .onFailure { err ->
                        _actionMessage.value = err.localizedMessage ?: "تعذر حفظ الصورة الشخصية"
                    }
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر رفع الصورة الشخصية"
            }
            _isSavingSettings.value = false
        }
    }

    fun removeProfilePhoto() {
        viewModelScope.launch {
            _isSavingSettings.value = true
            repository.updateProfilePicture(photoUrl = "", customPhotoRemoved = true)
                .onSuccess {
                    _savedProfileOverride.value = currentProfileOrFallback().copy(
                        photoUrl = "",
                        customPhotoRemoved = true
                    )
                    _actionMessage.value = "تمت إزالة الصورة الشخصية"
                }
                .onFailure { err ->
                    _actionMessage.value = err.localizedMessage ?: "تعذر إزالة الصورة الشخصية"
                }
            _isSavingSettings.value = false
        }
    }

    fun createFullDataBackup() {
        viewModelScope.launch {
            _isBackingUp.value = true
            repository.createFullUserDataBackup("manual_backup")
                .onSuccess { backup ->
                    _actionMessage.value = "تم إنشاء نسخة احتياطية آمنة (${backup.recordCount} سجل)"
                }
                .onFailure { err ->
                    _actionMessage.value = err.localizedMessage ?: "تعذر إنشاء النسخة الاحتياطية"
                }
            _isBackingUp.value = false
        }
    }

    // -------------------------------------------------------------------------
    // Shared Family Updates Wall
    // -------------------------------------------------------------------------

    fun postUpdate(title: String, content: String, category: String = "family_news") {
        if (title.isBlank() || content.isBlank()) return
        viewModelScope.launch {
            val me = currentProfileOrFallback()
            repository.postFamilyUpdate(
                authorName = me.displayName,
                title = title,
                content = content,
                category = category
            ).onSuccess {
                _actionMessage.value = "تم نشر التحديث للعائلة بنجاح"
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر نشر التحديث"
            }
        }
    }

    fun likeUpdate(update: FamilyUpdate) {
        viewModelScope.launch {
            repository.likeFamilyUpdate(update.id, update.likesCount)
        }
    }

    // -------------------------------------------------------------------------
    // Live HD WebRTC Voice & Video Calling + Proximity + Two-Way Termination Sync
    // -------------------------------------------------------------------------

    private fun observeIncomingCalls() {
        viewModelScope.launch {
            repository.observeCallSessions(currentUserId).collect { sessions ->
                val currentActiveId = _activeCall.value?.sessionId
                val ringing = sessions.firstOrNull {
                    it.status == "ringing" &&
                        it.calleeUid == currentUserId &&
                        it.id != currentActiveId
                }
                val previousIncoming = _incomingCallSession.value
                _incomingCallSession.value = ringing

                if (ringing != null && previousIncoming?.id != ringing.id) {
                    hardwareController?.startIncomingAlert()
                } else if (ringing == null && previousIncoming != null) {
                    hardwareController?.stopIncomingAlert()
                    try {
                        FamilyNotificationManager.cancelIncomingCallNotification(appContext)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    fun startCall(
        memberName: String,
        memberRelation: String = "العائلة",
        callType: String = "voice",
        peerUid: String = ""
    ) {
        if (_activeCall.value != null) return
        val isVideo = callType == "video"
        val me = currentProfileOrFallback()

        viewModelScope.launch {
            val createResult = repository.createCallSession(
                callerProfile = me,
                peerUid = peerUid,
                calleeName = memberName,
                memberRelation = memberRelation,
                callType = callType
            )
            createResult.onSuccess { session ->
                val hasPeer = peerUid.isNotBlank() && peerUid != currentUserId
                val initial = ActiveCallSession(
                    sessionId = session.id,
                    peerUid = peerUid,
                    memberName = memberName,
                    memberRelation = memberRelation,
                    callType = if (isVideo) "video" else "voice",
                    status = if (hasPeer) "ringing" else "connected",
                    isCaller = true,
                    hasRemotePeer = hasPeer,
                    isMuted = false,
                    isSpeakerOn = isVideo,
                    isVideoEnabled = isVideo,
                    isRemoteVideoEnabled = false,
                    isFrontCamera = true,
                    elapsedSeconds = 0L
                )
                _activeCall.value = initial
                callLoggedForSessionId = null
                answerApplied = false
                offerHandled = false
                handledRemoteIceIds.clear()

                syncCallHardware(initial)
                val rtc = createWebRtcManager(session.id, session.participantUids)
                rtc.startSession(enableAudio = true, enableVideo = isVideo)

                if (hasPeer) {
                    rtc.createOffer { offerSdp ->
                        viewModelScope.launch {
                            repository.updateCallSession(
                                session.id,
                                mapOf("offerSdp" to offerSdp)
                            )
                        }
                    }
                } else {
                    startCallTimer()
                }

                attachActiveSessionObservers(session.id, isCaller = true)
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر بدء المكالمة"
            }
        }
    }

    fun acceptIncomingCall(sessionOverride: CallSession? = null) {
        val incoming = sessionOverride ?: _incomingCallSession.value ?: return
        _incomingCallSession.value = null
        hardwareController?.stopIncomingAlert()
        try {
            FamilyNotificationManager.cancelIncomingCallNotification(appContext)
        } catch (_: Exception) {
        }

        val isVideo = incoming.callType == "video"
        val initial = ActiveCallSession(
            sessionId = incoming.id,
            peerUid = incoming.callerUid,
            memberName = incoming.callerName,
            memberRelation = incoming.memberRelation,
            callType = incoming.callType,
            status = "connected",
            isCaller = false,
            hasRemotePeer = true,
            isMuted = false,
            isSpeakerOn = isVideo,
            isVideoEnabled = isVideo,
            isRemoteVideoEnabled = incoming.callerVideoEnabled,
            isFrontCamera = true,
            elapsedSeconds = 0L
        )
        _activeCall.value = initial
        callLoggedForSessionId = null
        answerApplied = false
        offerHandled = false
        handledRemoteIceIds.clear()

        syncCallHardware(initial)
        val rtc = createWebRtcManager(incoming.id, incoming.participantUids)
        rtc.startSession(enableAudio = true, enableVideo = isVideo)
        startCallTimer()

        viewModelScope.launch {
            repository.updateCallSession(
                incoming.id,
                mapOf(
                    "status" to "connected",
                    "calleeVideoEnabled" to isVideo,
                    "calleeCameraFacing" to "front"
                )
            )
            if (incoming.offerSdp.isNotBlank()) {
                offerHandled = true
                rtc.handleRemoteOfferAndCreateAnswer(incoming.offerSdp) { answerSdp ->
                    viewModelScope.launch {
                        repository.updateCallSession(
                            incoming.id,
                            mapOf("answerSdp" to answerSdp, "status" to "connected")
                        )
                    }
                }
            }
        }
        attachActiveSessionObservers(incoming.id, isCaller = false)
    }

    fun acceptIncomingCallById(sessionId: String) {
        if (sessionId.isBlank()) return
        val currentIncoming = _incomingCallSession.value
        if (currentIncoming != null && currentIncoming.id == sessionId) {
            acceptIncomingCall(currentIncoming)
            return
        }
        viewModelScope.launch {
            repository.observeCallSession(sessionId).collect { fetched ->
                if (fetched != null && fetched.status == "ringing") {
                    acceptIncomingCall(fetched)
                    return@collect
                }
            }
        }
    }

    fun rejectIncomingCall() {
        val incoming = _incomingCallSession.value ?: return
        _incomingCallSession.value = null
        hardwareController?.stopIncomingAlert()
        try {
            FamilyNotificationManager.cancelIncomingCallNotification(appContext)
        } catch (_: Exception) {
        }
        val me = currentProfileOrFallback()
        viewModelScope.launch {
            repository.endCallSession(
                sessionId = incoming.id,
                endedByName = me.displayName,
                status = "rejected"
            )
            repository.logCall(
                peerUid = incoming.callerUid,
                memberName = incoming.callerName,
                memberRelation = incoming.memberRelation,
                callType = incoming.callType,
                direction = "missed",
                durationSeconds = 0L
            )
        }
    }

    fun toggleCallMute() {
        val cur = _activeCall.value ?: return
        val nextMuted = !cur.isMuted
        val updated = cur.copy(isMuted = nextMuted)
        _activeCall.value = updated
        _webRtcManager.value?.setAudioEnabled(!nextMuted)
        syncCallHardware(updated)
    }

    fun toggleCallSpeaker() {
        val cur = _activeCall.value ?: return
        val nextSpeaker = !cur.isSpeakerOn
        val updated = cur.copy(isSpeakerOn = nextSpeaker)
        _activeCall.value = updated
        syncCallHardware(updated)
    }

    fun toggleCallVideo() {
        val cur = _activeCall.value ?: return
        val nextVideo = !cur.isVideoEnabled
        val nextSpeaker = if (nextVideo) true else cur.isSpeakerOn
        val updated = cur.copy(
            isVideoEnabled = nextVideo,
            isSpeakerOn = nextSpeaker,
            callType = if (nextVideo || cur.isRemoteVideoEnabled) "video" else "voice"
        )
        _activeCall.value = updated
        _webRtcManager.value?.setVideoEnabled(nextVideo)
        syncCallHardware(updated)

        val fieldKey = if (cur.isCaller) "callerVideoEnabled" else "calleeVideoEnabled"
        viewModelScope.launch {
            repository.updateCallSession(
                cur.sessionId,
                mapOf(
                    fieldKey to nextVideo,
                    "callType" to updated.callType
                )
            )
        }
    }

    fun switchCamera() {
        val cur = _activeCall.value ?: return
        if (!cur.isVideoEnabled) return
        _webRtcManager.value?.switchCamera()
    }

    fun endCall(finalSeconds: Long? = null) {
        val cur = _activeCall.value ?: return
        if (cur.status == "ended" || cur.status == "rejected") {
            dismissEndedCall()
            return
        }
        val seconds = finalSeconds ?: cur.elapsedSeconds
        val me = currentProfileOrFallback()

        releaseCallResourcesOnly()
        _activeCall.value = cur.copy(
            status = "ended",
            elapsedSeconds = seconds,
            endedByName = "أنت"
        )

        viewModelScope.launch {
            repository.endCallSession(
                sessionId = cur.sessionId,
                endedByName = me.displayName,
                status = "ended"
            )
            logCallOnce(cur, seconds)
        }
    }

    fun dismissEndedCall() {
        releaseCallResourcesOnly()
        _activeCall.value = null
    }

    private fun attachActiveSessionObservers(sessionId: String, isCaller: Boolean) {
        activeCallListenerJob?.cancel()
        iceCandidatesListenerJob?.cancel()

        activeCallListenerJob = viewModelScope.launch {
            repository.observeCallSession(sessionId).collect { remote ->
                val local = _activeCall.value ?: return@collect
                if (remote == null || local.sessionId != sessionId) return@collect

                val remoteVideo = if (isCaller) remote.calleeVideoEnabled else remote.callerVideoEnabled

                when (remote.status) {
                    "connected" -> {
                        if (local.status != "connected") {
                            startCallTimer()
                        }
                        if (isCaller && remote.answerSdp.isNotBlank() && !answerApplied) {
                            answerApplied = true
                            _webRtcManager.value?.handleRemoteAnswer(remote.answerSdp)
                        }
                        if (!isCaller && remote.offerSdp.isNotBlank() && !offerHandled) {
                            offerHandled = true
                            _webRtcManager.value?.handleRemoteOfferAndCreateAnswer(remote.offerSdp) { answerSdp ->
                                viewModelScope.launch {
                                    repository.updateCallSession(
                                        sessionId,
                                        mapOf("answerSdp" to answerSdp, "status" to "connected")
                                    )
                                }
                            }
                        }
                        val updated = local.copy(
                            status = "connected",
                            isRemoteVideoEnabled = remoteVideo,
                            callType = if (local.isVideoEnabled || remoteVideo) "video" else "voice"
                        )
                        _activeCall.value = updated
                        syncCallHardware(updated)
                    }
                    "ended", "rejected" -> {
                        val finalDuration = local.elapsedSeconds
                        val endedName = when {
                            remote.endedByUid == currentUserId -> "أنت"
                            remote.endedByName.isNotBlank() -> remote.endedByName
                            else -> local.memberName
                        }
                        releaseCallResourcesOnly()
                        _activeCall.value = local.copy(
                            status = remote.status,
                            elapsedSeconds = finalDuration,
                            endedByName = endedName
                        )
                        logCallOnce(local, finalDuration)
                    }
                    else -> {
                        // Still ringing; handle late offer on callee side if needed
                        if (!isCaller && remote.offerSdp.isNotBlank() && !offerHandled) {
                            offerHandled = true
                            _webRtcManager.value?.handleRemoteOfferAndCreateAnswer(remote.offerSdp) { answerSdp ->
                                viewModelScope.launch {
                                    repository.updateCallSession(
                                        sessionId,
                                        mapOf("answerSdp" to answerSdp, "status" to "connected")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        iceCandidatesListenerJob = viewModelScope.launch {
            repository.observeIceCandidates(sessionId, currentUserId).collect { candidates ->
                val rtc = _webRtcManager.value ?: return@collect
                for (c in candidates) {
                    if (handledRemoteIceIds.add(c.id)) {
                        rtc.addRemoteIceCandidate(c.sdpMid, c.sdpMLineIndex, c.candidate)
                    }
                }
            }
        }
    }

    private fun createWebRtcManager(sessionId: String, participantUids: List<String>): WebRtcCallManager {
        _webRtcManager.value?.dispose()
        val manager = WebRtcCallManager(
            context = appContext,
            onLocalIceCandidate = { sdpMid, mLine, sdp ->
                viewModelScope.launch {
                    repository.sendIceCandidate(
                        sessionId = sessionId,
                        participantUids = participantUids,
                        sdpMid = sdpMid,
                        sdpMLineIndex = mLine,
                        candidate = sdp
                    )
                }
            },
            onCameraFacingChanged = { isFront ->
                val cur = _activeCall.value
                if (cur != null && cur.sessionId == sessionId) {
                    _activeCall.value = cur.copy(isFrontCamera = isFront)
                    val field = if (cur.isCaller) "callerCameraFacing" else "calleeCameraFacing"
                    viewModelScope.launch {
                        repository.updateCallSession(
                            sessionId,
                            mapOf(field to if (isFront) "front" else "back")
                        )
                    }
                }
            }
        )
        _webRtcManager.value = manager
        return manager
    }

    private fun startCallTimer() {
        if (callTimerJob?.isActive == true) return
        callTimerJob = viewModelScope.launch {
            while (true) {
                delay(1_000L)
                val cur = _activeCall.value
                if (cur == null || cur.status == "ended" || cur.status == "rejected") {
                    break
                }
                if (cur.status == "connected") {
                    _activeCall.value = cur.copy(elapsedSeconds = cur.elapsedSeconds + 1L)
                }
            }
        }
    }

    private fun syncCallHardware(session: ActiveCallSession) {
        val running = session.status == "ringing" || session.status == "connected"
        val effectiveSpeaker = session.isSpeakerOn || session.isVideoEnabled
        hardwareController?.updateCallState(
            isCallActive = running,
            isSpeakerOn = effectiveSpeaker,
            isMuted = session.isMuted
        )
    }

    private fun releaseCallResourcesOnly() {
        callTimerJob?.cancel()
        callTimerJob = null
        activeCallListenerJob?.cancel()
        activeCallListenerJob = null
        iceCandidatesListenerJob?.cancel()
        iceCandidatesListenerJob = null
        _webRtcManager.value?.dispose()
        _webRtcManager.value = null
        hardwareController?.releaseCallHardware()
    }

    private suspend fun logCallOnce(session: ActiveCallSession, durationSeconds: Long) {
        if (callLoggedForSessionId == session.sessionId) return
        callLoggedForSessionId = session.sessionId
        val direction = when {
            session.isCaller -> "outgoing"
            session.status == "rejected" -> "missed"
            else -> "incoming"
        }
        repository.logCall(
            peerUid = session.peerUid,
            memberName = session.memberName,
            memberRelation = session.memberRelation,
            callType = session.callType,
            direction = direction,
            durationSeconds = durationSeconds
        )
    }

    override fun onCleared() {
        releaseCallResourcesOnly()
        FamilyMediaManager.stopVoiceNotePlayback()
        FamilyMediaManager.cancelVoiceNoteRecording()
        super.onCleared()
    }

    class Factory(
        private val context: Context,
        private val userId: String
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val appCtx = context.applicationContext
            return FamilyViewModel(
                appContext = appCtx,
                repository = FamilyRepository(appCtx),
                currentUserId = userId
            ) as T
        }
    }
}
