package com.family.messenger.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

class WebRtcCallManager(
    context: Context,
    private val onLocalIceCandidate: (sdpMid: String, sdpMLineIndex: Int, candidate: String) -> Unit,
    private val onCameraFacingChanged: (isFront: Boolean) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val lock = Any()

    val eglBase: EglBase = EglBase.create()

    private val peerConnectionFactory: PeerConnectionFactory
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var cameraCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null

    private val pendingRemoteIceCandidates = mutableListOf<IceCandidate>()
    private var hasRemoteDescription = false
    private var isDisposed = false

    private val _isFrontCamera = MutableStateFlow(true)
    val isFrontCamera: StateFlow<Boolean> = _isFrontCamera.asStateFlow()

    private val _hasRemoteVideo = MutableStateFlow(false)
    val hasRemoteVideo: StateFlow<Boolean> = _hasRemoteVideo.asStateFlow()

    private val _iceConnectionState = MutableStateFlow("connecting")
    val iceConnectionState: StateFlow<String> = _iceConnectionState.asStateFlow()

    init {
        ensureFactoryInitialized(appContext)

        val audioDeviceModule = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()

        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)

        peerConnectionFactory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioDeviceModule)
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()

        audioDeviceModule.release()
    }

    fun startSession(enableAudio: Boolean = true, enableVideo: Boolean = false) {
        synchronized(lock) {
            if (isDisposed || peerConnection != null) return

            val iceServers = listOf(
                PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
                PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
                PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer()
            )
            val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            }

            peerConnection = peerConnectionFactory.createPeerConnection(
                rtcConfig,
                object : PeerConnection.Observer {
                    override fun onSignalingChange(newState: PeerConnection.SignalingState?) = Unit
                    override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                        _iceConnectionState.value = when (newState) {
                            PeerConnection.IceConnectionState.CONNECTED,
                            PeerConnection.IceConnectionState.COMPLETED -> "connected"
                            PeerConnection.IceConnectionState.DISCONNECTED,
                            PeerConnection.IceConnectionState.FAILED,
                            PeerConnection.IceConnectionState.CLOSED -> "disconnected"
                            else -> "connecting"
                        }
                    }

                    override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
                    override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) = Unit

                    override fun onIceCandidate(candidate: IceCandidate?) {
                        if (candidate != null && !isDisposed) {
                            onLocalIceCandidate(
                                candidate.sdpMid ?: "0",
                                candidate.sdpMLineIndex,
                                candidate.sdp
                            )
                        }
                    }

                    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
                    override fun onAddStream(stream: MediaStream?) = Unit
                    override fun onRemoveStream(stream: MediaStream?) = Unit
                    override fun onDataChannel(channel: org.webrtc.DataChannel?) = Unit
                    override fun onRenegotiationNeeded() = Unit

                    override fun onAddTrack(
                        receiver: RtpReceiver?,
                        mediaStreams: Array<out MediaStream>?
                    ) {
                        val track = receiver?.track()
                        if (track is VideoTrack) {
                            synchronized(lock) {
                                if (isDisposed) return
                                remoteVideoTrack = track
                                remoteRenderer?.let { renderer ->
                                    try {
                                        track.addSink(renderer)
                                    } catch (e: Exception) {
                                        Log.w(TAG, "Error attaching remote sink", e)
                                    }
                                }
                                _hasRemoteVideo.value = true
                            }
                        }
                    }

                    override fun onTrack(transceiver: RtpTransceiver?) {
                        val track = transceiver?.receiver?.track()
                        if (track is VideoTrack) {
                            synchronized(lock) {
                                if (isDisposed) return
                                remoteVideoTrack = track
                                remoteRenderer?.let { renderer ->
                                    try {
                                        track.addSink(renderer)
                                    } catch (e: Exception) {
                                        Log.w(TAG, "Error attaching remote track sink", e)
                                    }
                                }
                                _hasRemoteVideo.value = true
                            }
                        }
                    }
                }
            )

            // Audio track (always ready for voice/video calls)
            val audioConstraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
            }
            audioSource = peerConnectionFactory.createAudioSource(audioConstraints)
            localAudioTrack = peerConnectionFactory.createAudioTrack("FAMILY_AUDIO_0", audioSource).apply {
                setEnabled(enableAudio)
            }
            peerConnection?.addTrack(localAudioTrack, listOf("FAMILY_STREAM"))

            // Video track (always added to SDP so voice->video mid-call upgrade works seamlessly)
            videoSource = peerConnectionFactory.createVideoSource(false)
            localVideoTrack = peerConnectionFactory.createVideoTrack("FAMILY_VIDEO_0", videoSource).apply {
                setEnabled(enableVideo)
            }
            val videoSender = peerConnection?.addTrack(localVideoTrack, listOf("FAMILY_STREAM"))
            videoSender?.let { sender ->
                try {
                    val params = sender.parameters
                    params.encodings.forEach { enc ->
                        enc.maxBitrateBps = 2_500_000
                        enc.maxFramerate = 30
                    }
                    sender.parameters = params
                } catch (e: Exception) {
                    Log.w(TAG, "Could not tune video sender bitrate", e)
                }
            }

            if (enableVideo) {
                startCameraCaptureInternal(preferFront = true)
                localRenderer?.let { renderer ->
                    localVideoTrack?.removeSink(renderer)
                    localVideoTrack?.addSink(renderer)
                }
            }
        }
    }

    fun createOffer(onOfferCreated: (String) -> Unit) {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null || isDisposed) return
                pc.setLocalDescription(object : SdpObserver {
                    override fun onCreateSuccess(p0: SessionDescription?) = Unit
                    override fun onSetSuccess() {
                        onOfferCreated(desc.description)
                    }
                    override fun onCreateFailure(err: String?) = Unit
                    override fun onSetFailure(err: String?) {
                        Log.w(TAG, "setLocalDescription offer failed: $err")
                    }
                }, desc)
            }

            override fun onSetSuccess() = Unit
            override fun onCreateFailure(err: String?) {
                Log.w(TAG, "createOffer failed: $err")
            }
            override fun onSetFailure(err: String?) = Unit
        }, constraints)
    }

    fun handleRemoteOfferAndCreateAnswer(
        offerSdp: String,
        onAnswerCreated: (String) -> Unit
    ) {
        val pc = peerConnection ?: return
        if (offerSdp.isBlank()) return
        val remoteOffer = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) = Unit
            override fun onSetSuccess() {
                synchronized(lock) {
                    hasRemoteDescription = true
                    flushPendingIceCandidatesLocked()
                }
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
                }
                pc.createAnswer(object : SdpObserver {
                    override fun onCreateSuccess(answerDesc: SessionDescription?) {
                        if (answerDesc == null || isDisposed) return
                        pc.setLocalDescription(object : SdpObserver {
                            override fun onCreateSuccess(p0: SessionDescription?) = Unit
                            override fun onSetSuccess() {
                                onAnswerCreated(answerDesc.description)
                            }
                            override fun onCreateFailure(err: String?) = Unit
                            override fun onSetFailure(err: String?) {
                                Log.w(TAG, "setLocalDescription answer failed: $err")
                            }
                        }, answerDesc)
                    }
                    override fun onSetSuccess() = Unit
                    override fun onCreateFailure(err: String?) {
                        Log.w(TAG, "createAnswer failed: $err")
                    }
                    override fun onSetFailure(err: String?) = Unit
                }, constraints)
            }

            override fun onCreateFailure(err: String?) = Unit
            override fun onSetFailure(err: String?) {
                Log.w(TAG, "setRemoteDescription offer failed: $err")
            }
        }, remoteOffer)
    }

    fun handleRemoteAnswer(answerSdp: String) {
        val pc = peerConnection ?: return
        if (answerSdp.isBlank() || hasRemoteDescription) return
        val remoteAnswer = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) = Unit
            override fun onSetSuccess() {
                synchronized(lock) {
                    hasRemoteDescription = true
                    flushPendingIceCandidatesLocked()
                }
            }
            override fun onCreateFailure(err: String?) = Unit
            override fun onSetFailure(err: String?) {
                Log.w(TAG, "setRemoteDescription answer failed: $err")
            }
        }, remoteAnswer)
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) {
        val ice = IceCandidate(sdpMid, sdpMLineIndex, candidate)
        synchronized(lock) {
            if (isDisposed) return
            if (hasRemoteDescription) {
                peerConnection?.addIceCandidate(ice)
            } else {
                pendingRemoteIceCandidates.add(ice)
            }
        }
    }

    private fun flushPendingIceCandidatesLocked() {
        val pc = peerConnection ?: return
        pendingRemoteIceCandidates.forEach { pc.addIceCandidate(it) }
        pendingRemoteIceCandidates.clear()
    }

    fun setAudioEnabled(enabled: Boolean) {
        synchronized(lock) {
            try {
                if (localAudioTrack?.state() == MediaStreamTrack.State.LIVE) {
                    localAudioTrack?.setEnabled(enabled)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to toggle audio track", e)
            }
        }
    }

    fun setVideoEnabled(enabled: Boolean) {
        synchronized(lock) {
            if (isDisposed) return
            try {
                if (localVideoTrack?.state() == MediaStreamTrack.State.LIVE) {
                    localVideoTrack?.setEnabled(enabled)
                }
                if (enabled) {
                    if (cameraCapturer == null) {
                        startCameraCaptureInternal(preferFront = _isFrontCamera.value)
                    }
                    localRenderer?.let { renderer ->
                        localVideoTrack?.removeSink(renderer)
                        localVideoTrack?.addSink(renderer)
                    }
                } else {
                    stopCameraCaptureInternal()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to toggle video track", e)
            }
        }
    }

    fun switchCamera() {
        val capturer = synchronized(lock) { cameraCapturer } ?: return
        try {
            capturer.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFront: Boolean) {
                    _isFrontCamera.value = isFront
                    localRenderer?.post {
                        try {
                            localRenderer?.setMirror(isFront)
                        } catch (_: Exception) {
                        }
                    }
                    onCameraFacingChanged(isFront)
                }

                override fun onCameraSwitchError(errorDescription: String?) {
                    Log.w(TAG, "Camera switch error: $errorDescription")
                }
            })
        } catch (e: Exception) {
            Log.w(TAG, "Exception switching camera", e)
        }
    }

    fun attachLocalRenderer(renderer: SurfaceViewRenderer) {
        synchronized(lock) {
            if (isDisposed) return
            if (localRenderer !== renderer) {
                localRenderer?.let { old ->
                    try {
                        localVideoTrack?.removeSink(old)
                    } catch (_: Exception) {
                    }
                }
                localRenderer = renderer
            }
            try {
                renderer.setMirror(_isFrontCamera.value)
                localVideoTrack?.removeSink(renderer)
                localVideoTrack?.addSink(renderer)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to attach local renderer", e)
            }
        }
    }

    fun detachLocalRenderer(renderer: SurfaceViewRenderer) {
        synchronized(lock) {
            try {
                localVideoTrack?.removeSink(renderer)
            } catch (_: Exception) {
            }
            if (localRenderer === renderer) {
                localRenderer = null
            }
        }
    }

    fun attachRemoteRenderer(renderer: SurfaceViewRenderer) {
        synchronized(lock) {
            if (isDisposed) return
            if (remoteRenderer !== renderer) {
                remoteRenderer?.let { old ->
                    try {
                        remoteVideoTrack?.removeSink(old)
                    } catch (_: Exception) {
                    }
                }
                remoteRenderer = renderer
            }
            try {
                remoteVideoTrack?.removeSink(renderer)
                remoteVideoTrack?.addSink(renderer)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to attach remote renderer", e)
            }
        }
    }

    fun detachRemoteRenderer(renderer: SurfaceViewRenderer) {
        synchronized(lock) {
            try {
                remoteVideoTrack?.removeSink(renderer)
            } catch (_: Exception) {
            }
            if (remoteRenderer === renderer) {
                remoteRenderer = null
            }
        }
    }

    private fun startCameraCaptureInternal(preferFront: Boolean) {
        val hasCameraPermission = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCameraPermission) {
            Log.w(TAG, "CAMERA permission not granted yet; skipping camera capture start")
            return
        }
        val vSource = videoSource ?: return
        try {
            val enumerator: CameraEnumerator = if (Camera2Enumerator.isSupported(appContext)) {
                Camera2Enumerator(appContext)
            } else {
                Camera1Enumerator(true)
            }
            val deviceNames = enumerator.deviceNames
            if (deviceNames.isEmpty()) {
                Log.w(TAG, "No camera devices available")
                return
            }

            val selectedName = if (preferFront) {
                deviceNames.firstOrNull { enumerator.isFrontFacing(it) } ?: deviceNames.first()
            } else {
                deviceNames.firstOrNull { enumerator.isBackFacing(it) } ?: deviceNames.first()
            }
            val actualFront = enumerator.isFrontFacing(selectedName)
            _isFrontCamera.value = actualFront

            val capturer = enumerator.createCapturer(selectedName, null) ?: return
            val textureHelper = SurfaceTextureHelper.create("FamilyCameraThread", eglBase.eglBaseContext)
            capturer.initialize(textureHelper, appContext, vSource.capturerObserver)
            capturer.startCapture(1280, 720, 30)

            cameraCapturer = capturer
            surfaceTextureHelper = textureHelper
            localRenderer?.post {
                try {
                    localRenderer?.setMirror(actualFront)
                } catch (_: Exception) {
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start camera capture", e)
        }
    }

    private fun stopCameraCaptureInternal() {
        try {
            cameraCapturer?.stopCapture()
        } catch (e: Exception) {
            Log.w(TAG, "stopCapture error", e)
        }
        try {
            cameraCapturer?.dispose()
        } catch (e: Exception) {
            Log.w(TAG, "cameraCapturer dispose error", e)
        }
        cameraCapturer = null
        try {
            surfaceTextureHelper?.dispose()
        } catch (e: Exception) {
            Log.w(TAG, "surfaceTextureHelper dispose error", e)
        }
        surfaceTextureHelper = null
    }

    fun dispose() {
        synchronized(lock) {
            if (isDisposed) return
            isDisposed = true
            try {
                localRenderer?.let { localVideoTrack?.removeSink(it) }
                remoteRenderer?.let { remoteVideoTrack?.removeSink(it) }
            } catch (_: Exception) {
            }
            localRenderer = null
            remoteRenderer = null
            stopCameraCaptureInternal()
            try {
                localAudioTrack?.dispose()
                audioSource?.dispose()
                localVideoTrack?.dispose()
                videoSource?.dispose()
            } catch (e: Exception) {
                Log.w(TAG, "Error disposing media tracks", e)
            }
            localAudioTrack = null
            audioSource = null
            localVideoTrack = null
            videoSource = null
            remoteVideoTrack = null
            try {
                peerConnection?.close()
                peerConnection?.dispose()
            } catch (e: Exception) {
                Log.w(TAG, "Error closing PeerConnection", e)
            }
            peerConnection = null
            try {
                peerConnectionFactory.dispose()
            } catch (e: Exception) {
                Log.w(TAG, "Error disposing PeerConnectionFactory", e)
            }
            try {
                eglBase.release()
            } catch (e: Exception) {
                Log.w(TAG, "Error releasing EglBase", e)
            }
        }
    }

    private companion object {
        const val TAG = "WebRtcCallManager"
        @Volatile
        private var factoryInitialized = false

        fun ensureFactoryInitialized(context: Context) {
            if (factoryInitialized) return
            synchronized(this) {
                if (!factoryInitialized) {
                    PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions.builder(context)
                            .setEnableInternalTracer(false)
                            .createInitializationOptions()
                    )
                    factoryInitialized = true
                }
            }
        }
    }
}
