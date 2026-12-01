package com.family.messenger.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.family.messenger.call.CallHardwareController
import com.family.messenger.call.WebRtcCallManager
import com.family.messenger.data.CallRecord
import com.family.messenger.data.CallSession
import com.family.messenger.data.ChatMessage
import com.family.messenger.data.FamilyMember
import com.family.messenger.data.FamilyRepository
import com.family.messenger.data.FamilyUpdate
import com.family.messenger.data.UserProfile
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
    val sessionId: String = "",
    val memberName: String,
    val memberUsername: String = "",
    val memberRelation: String,
    val callType: String, // "voice" or "video"
    val status: String = "ringing", // "ringing", "connected", "ended", "rejected"
    val isCaller: Boolean = true,
    val hasRemotePeer: Boolean = false,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isVideoEnabled: Boolean = false,
    val isRemoteVideoEnabled: Boolean = false,
    val isFrontCamera: Boolean = true,
    val endedByName: String = "",
    val endedByMe: Boolean = false,
    val elapsedSeconds: Long = 0L
)

class FamilyViewModel(
    private val appContext: Context,
    private val repository: FamilyRepository,
    private val currentUserId: String,
    initialPendingUsername: String = ""
) : ViewModel() {

    val hardwareController = CallHardwareController(appContext)
    val isProximityNear: StateFlow<Boolean> = hardwareController.isProximityNear

    private val _webRtcManager = MutableStateFlow<WebRtcCallManager?>(null)
    val webRtcManager: StateFlow<WebRtcCallManager?> = _webRtcManager.asStateFlow()

    private val _savedProfileOverride = MutableStateFlow<UserProfile?>(null)

    val profileState: StateFlow<UiState<UserProfile?>> = kotlinx.coroutines.flow.combine(
        repository.observeUserProfile(currentUserId)
            .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing profile", rootError)
                emit(UiState.Error(rootError.message ?: "تعذر تحميل الملف الشخصي"))
            },
        _savedProfileOverride
    ) { observed, localOverride ->
        when {
            observed is UiState.Success && observed.data != null -> observed
            localOverride != null -> UiState.Success(localOverride)
            else -> observed
        }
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

    private val _incomingCall = MutableStateFlow<CallSession?>(null)
    val incomingCall: StateFlow<CallSession?> = _incomingCall.asStateFlow()

    private var activeSessionJob: Job? = null
    private var iceCandidatesJob: Job? = null
    private var callTimerJob: Job? = null
    private var cameraFacingJob: Job? = null
    private var incomingCallsJob: Job? = null

    private val processedIceIds = mutableSetOf<String>()
    private val loggedSessionIds = mutableSetOf<String>()
    private var remoteOfferApplied = false
    private var remoteAnswerApplied = false

    init {
        if (initialPendingUsername.trim().length >= 2) {
            saveUsername(initialPendingUsername.trim(), initialPendingUsername.trim())
        }
        startObservingIncomingCalls()
    }

    private fun startObservingIncomingCalls() {
        incomingCallsJob?.cancel()
        incomingCallsJob = viewModelScope.launch {
            repository.observeCallSessions(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing incoming calls", error)
                }
                .collect { sessions ->
                    val now = System.currentTimeMillis()
                    val ringingForMe = sessions.firstOrNull { s ->
                        s.calleeUid == currentUserId &&
                            s.status == "ringing" &&
                            (s.createdAt == null || now - s.createdAt.toDate().time < 120_000L)
                    }

                    val currentActive = _activeCall.value
                    if (currentActive == null && ringingForMe != null) {
                        _incomingCall.value = ringingForMe
                        hardwareController.startIncomingAlert()
                    } else {
                        val currentIncoming = _incomingCall.value
                        if (currentIncoming != null) {
                            val updatedIncoming = sessions.firstOrNull { it.id == currentIncoming.id }
                            if (updatedIncoming == null || updatedIncoming.status != "ringing") {
                                _incomingCall.value = null
                                hardwareController.stopIncomingAlert()
                            } else {
                                _incomingCall.value = updatedIncoming
                            }
                        }
                    }
                }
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
            result.onSuccess { savedProfile ->
                _savedProfileOverride.value = savedProfile
                _statusBanner.value = "تم حفظ بيانات الحساب بنجاح ✓"
                onComplete()
            }.onFailure { err ->
                val raw = err.localizedMessage.orEmpty()
                _statusBanner.value = when {
                    raw.contains("offline", ignoreCase = true) || raw.contains("unavailable", ignoreCase = true) ->
                        "يرجى التأكد من اتصال الإنترنت ثم المحاولة مرة أخرى."
                    raw.contains("permission", ignoreCase = true) ->
                        "تعذر التحقق من صلاحيات الحساب، يرجى إعادة تسجيل الدخول."
                    raw.isNotBlank() -> raw
                    else -> "حدث خطأ أثناء حفظ اسم المستخدم"
                }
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

    private fun myDisplayName(): String {
        val profile = (profileState.value as? UiState.Success)?.data
        return profile?.displayName?.ifBlank { profile.username }?.ifBlank { "أنا" } ?: "أنا"
    }

    private fun myUsername(): String {
        val profile = (profileState.value as? UiState.Success)?.data
        return profile?.username?.trim().orEmpty()
    }

    fun startCall(
        memberName: String,
        memberRelation: String,
        callType: String,
        memberUsername: String = ""
    ) {
        if (_activeCall.value != null) return
        val isVideo = callType == "video"
        // Default: speaker ON for video calls, speaker OFF (earpiece + proximity lock) for voice calls
        val defaultSpeaker = isVideo

        cleanupCallResourcesOnly()
        remoteOfferApplied = false
        remoteAnswerApplied = false
        processedIceIds.clear()

        _activeCall.value = ActiveCallSession(
            sessionId = "",
            memberName = memberName,
            memberUsername = memberUsername,
            memberRelation = memberRelation,
            callType = callType,
            status = "ringing",
            isCaller = true,
            hasRemotePeer = false,
            isMuted = false,
            isSpeakerOn = defaultSpeaker,
            isVideoEnabled = isVideo,
            isRemoteVideoEnabled = false,
            isFrontCamera = true
        )

        hardwareController.updateCallState(
            isCallActive = true,
            isSpeakerOn = defaultSpeaker,
            isMuted = false
        )

        viewModelScope.launch {
            val sessionResult = repository.createCallSession(
                callerName = myDisplayName(),
                callerUsername = myUsername(),
                calleeName = memberName,
                calleeUsername = memberUsername,
                memberRelation = memberRelation,
                callType = callType
            )

            sessionResult.onFailure { err ->
                Log.w(TAG, "Failed to create Firestore call session, continuing local call", err)
                val rtc = createWebRtcManager(sessionId = "", participants = listOf(currentUserId))
                rtc.startSession(enableAudio = true, enableVideo = isVideo)
                _activeCall.value = _activeCall.value?.copy(status = "connected")
                startCallTimer()
            }.onSuccess { session ->
                val hasPeer = session.calleeUid.isNotBlank()
                _activeCall.value = _activeCall.value?.copy(
                    sessionId = session.id,
                    hasRemotePeer = hasPeer,
                    status = if (hasPeer) "ringing" else "connected"
                )
                if (!hasPeer) {
                    startCallTimer()
                }

                val rtc = createWebRtcManager(
                    sessionId = session.id,
                    participants = session.participantUids
                )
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
                }

                observeActiveCallSession(session.id, isCaller = true)
                observeSessionIceCandidates(session.id)
            }
        }
    }

    fun acceptIncomingCall() {
        val incoming = _incomingCall.value ?: return
        _incomingCall.value = null
        hardwareController.stopIncomingAlert()

        val isVideo = incoming.callType == "video"
        val defaultSpeaker = isVideo

        cleanupCallResourcesOnly()
        remoteOfferApplied = false
        remoteAnswerApplied = false
        processedIceIds.clear()

        _activeCall.value = ActiveCallSession(
            sessionId = incoming.id,
            memberName = incoming.callerName,
            memberUsername = incoming.callerUsername,
            memberRelation = incoming.memberRelation,
            callType = incoming.callType,
            status = "connected",
            isCaller = false,
            hasRemotePeer = true,
            isMuted = false,
            isSpeakerOn = defaultSpeaker,
            isVideoEnabled = isVideo,
            isRemoteVideoEnabled = incoming.callerVideoEnabled,
            isFrontCamera = true
        )

        hardwareController.updateCallState(
            isCallActive = true,
            isSpeakerOn = defaultSpeaker,
            isMuted = false
        )
        startCallTimer()

        val rtc = createWebRtcManager(
            sessionId = incoming.id,
            participants = incoming.participantUids
        )
        rtc.startSession(enableAudio = true, enableVideo = isVideo)

        viewModelScope.launch {
            repository.updateCallSession(
                incoming.id,
                mapOf(
                    "status" to "connected",
                    "calleeVideoEnabled" to isVideo
                )
            )
            if (incoming.offerSdp.isNotBlank()) {
                remoteOfferApplied = true
                rtc.handleRemoteOfferAndCreateAnswer(incoming.offerSdp) { answerSdp ->
                    viewModelScope.launch {
                        repository.updateCallSession(
                            incoming.id,
                            mapOf("answerSdp" to answerSdp)
                        )
                    }
                }
            }
            observeActiveCallSession(incoming.id, isCaller = false)
            observeSessionIceCandidates(incoming.id)
        }
    }

    fun rejectIncomingCall() {
        val incoming = _incomingCall.value ?: return
        _incomingCall.value = null
        hardwareController.stopIncomingAlert()
        viewModelScope.launch {
            repository.endCallSession(
                sessionId = incoming.id,
                endedByName = myDisplayName(),
                rejected = true
            )
            logCallOnce(
                sessionId = incoming.id,
                memberName = incoming.callerName,
                memberRelation = incoming.memberRelation,
                callType = incoming.callType,
                direction = "missed",
                durationSeconds = 0L
            )
        }
    }

    private fun createWebRtcManager(sessionId: String, participants: List<String>): WebRtcCallManager {
        val manager = WebRtcCallManager(
            context = appContext,
            onLocalIceCandidate = { sdpMid, sdpMLineIndex, candidate ->
                if (sessionId.isNotBlank()) {
                    viewModelScope.launch {
                        repository.sendIceCandidate(
                            sessionId = sessionId,
                            participantUids = participants,
                            sdpMid = sdpMid,
                            sdpMLineIndex = sdpMLineIndex,
                            candidate = candidate
                        )
                    }
                }
            },
            onCameraFacingChanged = { isFront ->
                _activeCall.value = _activeCall.value?.copy(isFrontCamera = isFront)
                val current = _activeCall.value
                if (current != null && current.sessionId.isNotBlank()) {
                    val field = if (current.isCaller) "callerCameraFacing" else "calleeCameraFacing"
                    viewModelScope.launch {
                        repository.updateCallSession(
                            current.sessionId,
                            mapOf(field to if (isFront) "front" else "back")
                        )
                    }
                }
            }
        )
        _webRtcManager.value = manager
        cameraFacingJob?.cancel()
        cameraFacingJob = viewModelScope.launch {
            manager.isFrontCamera.collect { isFront ->
                _activeCall.value = _activeCall.value?.copy(isFrontCamera = isFront)
            }
        }
        return manager
    }

    private fun observeActiveCallSession(sessionId: String, isCaller: Boolean) {
        activeSessionJob?.cancel()
        activeSessionJob = viewModelScope.launch {
            repository.observeCallSession(sessionId, currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing call session $sessionId", error)
                }
                .collect { remote ->
                    if (remote == null) return@collect
                    val current = _activeCall.value ?: return@collect
                    if (current.sessionId != sessionId) return@collect

                    val remoteVideo = if (isCaller) remote.calleeVideoEnabled else remote.callerVideoEnabled

                    when (remote.status) {
                        "connected" -> {
                            val wasRinging = current.status == "ringing"
                            _activeCall.value = current.copy(
                                status = "connected",
                                isRemoteVideoEnabled = remoteVideo
                            )
                            if (wasRinging) {
                                startCallTimer()
                            }
                            val rtc = _webRtcManager.value
                            if (isCaller && remote.answerSdp.isNotBlank() && !remoteAnswerApplied && rtc != null) {
                                remoteAnswerApplied = true
                                rtc.handleRemoteAnswer(remote.answerSdp)
                            } else if (!isCaller && remote.offerSdp.isNotBlank() && !remoteOfferApplied && rtc != null) {
                                remoteOfferApplied = true
                                rtc.handleRemoteOfferAndCreateAnswer(remote.offerSdp) { answerSdp ->
                                    viewModelScope.launch {
                                        repository.updateCallSession(
                                            sessionId,
                                            mapOf("answerSdp" to answerSdp)
                                        )
                                    }
                                }
                            }
                        }

                        "ended", "rejected" -> {
                            val endedByMe = remote.endedByUid == currentUserId
                            if (current.status != "ended" && current.status != "rejected") {
                                callTimerJob?.cancel()
                                cleanupCallResourcesOnly()
                                val finalSeconds = current.elapsedSeconds
                                val endedName = remote.endedByName.ifBlank { current.memberName }

                                logCallOnce(
                                    sessionId = sessionId,
                                    memberName = current.memberName,
                                    memberRelation = current.memberRelation,
                                    callType = current.callType,
                                    direction = if (isCaller) "outgoing" else "incoming",
                                    durationSeconds = finalSeconds
                                )

                                if (endedByMe) {
                                    _activeCall.value = null
                                } else {
                                    // Keep the screen briefly in "ended" state so the other party clearly sees who hung up
                                    _activeCall.value = current.copy(
                                        status = remote.status,
                                        endedByName = endedName,
                                        endedByMe = false,
                                        isVideoEnabled = false,
                                        isRemoteVideoEnabled = false
                                    )
                                }
                            }
                        }

                        else -> {
                            _activeCall.value = current.copy(isRemoteVideoEnabled = remoteVideo)
                        }
                    }
                }
        }
    }

    private fun observeSessionIceCandidates(sessionId: String) {
        iceCandidatesJob?.cancel()
        iceCandidatesJob = viewModelScope.launch {
            repository.observeIceCandidates(sessionId, currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing ICE candidates", error)
                }
                .collect { candidates ->
                    val rtc = _webRtcManager.value ?: return@collect
                    candidates.forEach { cand ->
                        if (cand.senderUid != currentUserId && processedIceIds.add(cand.id)) {
                            rtc.addRemoteIceCandidate(
                                cand.sdpMid,
                                cand.sdpMLineIndex,
                                cand.candidate
                            )
                        }
                    }
                }
        }
    }

    private fun startCallTimer() {
        if (callTimerJob?.isActive == true) return
        callTimerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                val current = _activeCall.value
                if (current == null || current.status == "ended" || current.status == "rejected") {
                    break
                }
                _activeCall.value = current.copy(elapsedSeconds = current.elapsedSeconds + 1L)
            }
        }
    }

    fun toggleCallMute() {
        val current = _activeCall.value ?: return
        if (current.status == "ended" || current.status == "rejected") return
        val nextMuted = !current.isMuted
        _activeCall.value = current.copy(isMuted = nextMuted)
        _webRtcManager.value?.setAudioEnabled(!nextMuted)
        hardwareController.updateCallState(
            isCallActive = true,
            isSpeakerOn = current.isSpeakerOn,
            isMuted = nextMuted
        )
    }

    fun toggleCallSpeaker() {
        val current = _activeCall.value ?: return
        if (current.status == "ended" || current.status == "rejected") return
        val nextSpeaker = !current.isSpeakerOn
        _activeCall.value = current.copy(isSpeakerOn = nextSpeaker)
        hardwareController.updateCallState(
            isCallActive = true,
            isSpeakerOn = nextSpeaker,
            isMuted = current.isMuted
        )
    }

    fun toggleCallVideo() {
        val current = _activeCall.value ?: return
        if (current.status == "ended" || current.status == "rejected") return
        val nextVideo = !current.isVideoEnabled
        // Automatically turn speaker ON when enabling video so user can view video without proximity screen-off
        val nextSpeaker = if (nextVideo) true else current.isSpeakerOn
        val nextCallType = if (nextVideo) "video" else current.callType

        _activeCall.value = current.copy(
            isVideoEnabled = nextVideo,
            isSpeakerOn = nextSpeaker,
            callType = nextCallType
        )

        _webRtcManager.value?.setVideoEnabled(nextVideo)
        hardwareController.updateCallState(
            isCallActive = true,
            isSpeakerOn = nextSpeaker,
            isMuted = current.isMuted
        )

        if (current.sessionId.isNotBlank()) {
            val videoField = if (current.isCaller) "callerVideoEnabled" else "calleeVideoEnabled"
            val updates = mutableMapOf<String, Any>(videoField to nextVideo)
            if (nextVideo) {
                updates["callType"] = "video"
            }
            viewModelScope.launch {
                repository.updateCallSession(current.sessionId, updates)
            }
        }
    }

    fun switchCamera() {
        val current = _activeCall.value ?: return
        if (!current.isVideoEnabled) return
        _webRtcManager.value?.switchCamera()
    }

    fun endCall(durationSeconds: Long = _activeCall.value?.elapsedSeconds ?: 0L) {
        val session = _activeCall.value ?: return
        val effectiveDuration = maxOf(durationSeconds, session.elapsedSeconds)

        if (session.status == "ended" || session.status == "rejected") {
            dismissEndedCall()
            return
        }

        callTimerJob?.cancel()
        cleanupCallResourcesOnly()
        _activeCall.value = null

        viewModelScope.launch {
            if (session.sessionId.isNotBlank()) {
                repository.endCallSession(
                    sessionId = session.sessionId,
                    endedByName = myDisplayName(),
                    rejected = false
                )
            }
            logCallOnce(
                sessionId = session.sessionId,
                memberName = session.memberName,
                memberRelation = session.memberRelation,
                callType = session.callType,
                direction = if (session.isCaller) "outgoing" else "incoming",
                durationSeconds = effectiveDuration
            )
            _statusBanner.value = "تم إنهاء المكالمة مع ${session.memberName}"
        }
    }

    fun dismissEndedCall() {
        callTimerJob?.cancel()
        cleanupCallResourcesOnly()
        _activeCall.value = null
    }

    private fun logCallOnce(
        sessionId: String,
        memberName: String,
        memberRelation: String,
        callType: String,
        direction: String,
        durationSeconds: Long
    ) {
        val dedupKey = sessionId.ifBlank { "${memberName}_${System.currentTimeMillis()}" }
        if (!loggedSessionIds.add(dedupKey)) return
        viewModelScope.launch {
            repository.logCall(
                memberName = memberName,
                memberRelation = memberRelation,
                callType = callType,
                direction = direction,
                durationSeconds = durationSeconds.coerceAtLeast(0L)
            )
        }
    }

    private fun cleanupCallResourcesOnly() {
        activeSessionJob?.cancel()
        iceCandidatesJob?.cancel()
        cameraFacingJob?.cancel()
        _webRtcManager.value?.dispose()
        _webRtcManager.value = null
        hardwareController.releaseCallHardware()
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

    override fun onCleared() {
        super.onCleared()
        incomingCallsJob?.cancel()
        callTimerJob?.cancel()
        cleanupCallResourcesOnly()
    }

    private companion object {
        const val TAG = "FamilyViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
