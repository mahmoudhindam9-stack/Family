package com.family.messenger.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.family.messenger.call.WebRtcCallManager
import com.family.messenger.data.CallSession
import java.util.Locale
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

private val CallGreen = Color(0xFF167C63)

@Composable
fun IncomingCallOverlay(
    incomingSession: CallSession,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    BackHandler { onReject() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF072D23), Color(0xFF115E4B), Color(0xFF062019))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 48.dp)
            ) {
                Surface(
                    color = Color.White.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(50)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (incomingSession.callType == "video") Icons.Default.Videocam else Icons.Default.Call,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (incomingSession.callType == "video") "مكالمة فيديو واردة" else "مكالمة صوتية واردة",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(36.dp))

                Box(
                    modifier = Modifier
                        .size(124.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = incomingSession.callerName.take(1).ifBlank { "❤️" },
                        style = MaterialTheme.typography.displayMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                Text(
                    text = incomingSession.callerName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "${incomingSession.memberRelation} • يطلب التحدث معك الآن",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 40.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = onReject,
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFE53935))
                            .testTag("reject_incoming_call_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = "رفض المكالمة",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("رفض", color = Color.White, fontWeight = FontWeight.SemiBold)
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = onAccept,
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF2E7D32))
                            .testTag("accept_incoming_call_button")
                    ) {
                        Icon(
                            imageVector = if (incomingSession.callType == "video") Icons.Default.Videocam else Icons.Default.Call,
                            contentDescription = "رد على المكالمة",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("رد", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun ActiveCallOverlay(
    session: ActiveCallSession,
    webRtcManager: WebRtcCallManager?,
    isProximityNear: Boolean,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleVideo: () -> Unit,
    onSwitchCamera: () -> Unit,
    onEndCall: (Long) -> Unit,
    onDismissEndedCall: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current

    val isCallRunning = session.status == "ringing" || session.status == "connected"
    val isEnded = session.status == "ended" || session.status == "rejected"

    DisposableEffect(view, isCallRunning, session.isSpeakerOn, session.isVideoEnabled) {
        view.keepScreenOn = isCallRunning && (session.isSpeakerOn || session.isVideoEnabled)
        onDispose {
            view.keepScreenOn = false
        }
    }

    LaunchedEffect(session.status) {
        if (isEnded) {
            delay(5000L)
            onDismissEndedCall()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onToggleVideo()
        }
    }

    BackHandler {
        if (isEnded) {
            onDismissEndedCall()
        } else {
            onEndCall(session.elapsedSeconds)
        }
    }

    val mins = session.elapsedSeconds / 60
    val secs = session.elapsedSeconds % 60
    val timerFormatted = String.format(Locale.US, "%02d:%02d", mins, secs)

    val hasRemoteVideo by (webRtcManager?.hasRemoteVideo?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(false) })
    val iceState by (webRtcManager?.iceConnectionState?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf("connecting") })

    val showRemoteVideo = isCallRunning && session.isRemoteVideoEnabled && webRtcManager != null && hasRemoteVideo
    val showLocalVideo = isCallRunning && session.isVideoEnabled && webRtcManager != null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A3D30), Color(0xFF167C63), Color(0xFF072820))
                )
            )
    ) {
        if (isEnded) {
            // Clear Call Ended notification screen when either party ends the call
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0E2C24)),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFE53935).copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CallEnd,
                                contentDescription = null,
                                tint = Color(0xFFFF6B6B),
                                modifier = Modifier.size(38.dp)
                            )
                        }
                        Text(
                            text = if (session.status == "rejected") "تم رفض المكالمة" else "انتهت المكالمة",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = if (session.status == "rejected") {
                                "اعتذر ${session.endedByName} عن الرد على المكالمة"
                            } else {
                                "قام ${session.endedByName} بإنهاء المكالمة"
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White.copy(alpha = 0.85f),
                            textAlign = TextAlign.Center
                        )
                        Surface(
                            color = Color.White.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = "مدة المكالمة: $timerFormatted",
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Button(
                            onClick = onDismissEndedCall,
                            colors = ButtonDefaults.buttonColors(containerColor = CallGreen),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("dismiss_ended_call_button")
                        ) {
                            Text("إغلاق", fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }
            }
        } else {
            // 1. Full-screen Video Layer (Remote video when active, or Local camera full-screen while remote video is off)
            if (showRemoteVideo && webRtcManager != null) {
                RemoteVideoSurface(
                    webRtcManager = webRtcManager,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (showLocalVideo && webRtcManager != null) {
                LocalVideoSurface(
                    webRtcManager = webRtcManager,
                    isFrontCamera = session.isFrontCamera,
                    isOverlay = false,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Subtle top & bottom gradient scrims for readability over live video
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = if (showRemoteVideo || showLocalVideo) 0.55f else 0.0f),
                                Color.Transparent,
                                Color.Black.copy(alpha = if (showRemoteVideo || showLocalVideo) 0.65f else 0.0f)
                            )
                        )
                    )
            )

            // 2. Main Foreground Call UI
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Info & Optional PiP Local Preview
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = if (showRemoteVideo && showLocalVideo) Alignment.Start else Alignment.CenterHorizontally
                    ) {
                        Surface(
                            color = Color.White.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = when {
                                    session.isVideoEnabled || session.isRemoteVideoEnabled -> "مكالمة فيديو مباشرة • HD"
                                    else -> "مكالمة صوتية مشفرة"
                                },
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }

                        if (!showRemoteVideo && !showLocalVideo) {
                            Spacer(modifier = Modifier.height(28.dp))
                            Box(
                                modifier = Modifier
                                    .size(116.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = session.memberName.take(1).ifBlank { "❤️" },
                                    style = MaterialTheme.typography.displayMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = session.memberName,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        val statusText = when {
                            session.status == "ringing" -> "${session.memberRelation} • جاري الرنين..."
                            !session.hasRemotePeer -> "${session.memberRelation} • متصل ($timerFormatted)"
                            iceState == "connected" -> "${session.memberRelation} • متصل مباشر ($timerFormatted)"
                            else -> "${session.memberRelation} • متصل ($timerFormatted)"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White.copy(alpha = 0.9f)
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Surface(
                            color = Color.Black.copy(alpha = 0.28f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = if (!session.isSpeakerOn) {
                                    "سماعة الأذن • تقفل الشاشة عند الاقتراب"
                                } else if (session.isVideoEnabled) {
                                    if (session.isFrontCamera) "الكاميرا الأمامية نشطة" else "الكاميرا الخلفية نشطة"
                                } else {
                                    "مكبر الصوت مفعّل"
                                },
                                color = Color.White.copy(alpha = 0.9f),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Local self-preview PiP when remote video is full-screen
                    if (showRemoteVideo && showLocalVideo && webRtcManager != null) {
                        Spacer(modifier = Modifier.width(12.dp))
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(2.dp, Color.White.copy(alpha = 0.7f)),
                            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                            modifier = Modifier.size(width = 112.dp, height = 156.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                LocalVideoSurface(
                                    webRtcManager = webRtcManager,
                                    isFrontCamera = session.isFrontCamera,
                                    isOverlay = true,
                                    modifier = Modifier.fillMaxSize()
                                )
                                IconButton(
                                    onClick = onSwitchCamera,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.55f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Cameraswitch,
                                        contentDescription = "تبديل الكاميرا",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom Call Action Controls
                Surface(
                    color = Color.Black.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(32.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Mute
                        IconButton(
                            onClick = onToggleMute,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(if (session.isMuted) Color.White else Color.White.copy(alpha = 0.2f))
                                .testTag("call_mute_button")
                        ) {
                            Icon(
                                imageVector = if (session.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = "كتم الصوت",
                                tint = if (session.isMuted) Color.Black else Color.White
                            )
                        }

                        // Speaker / Earpiece (arms proximity screen-off sensor when OFF)
                        IconButton(
                            onClick = onToggleSpeaker,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(if (session.isSpeakerOn) Color.White else Color.White.copy(alpha = 0.2f))
                                .testTag("call_speaker_button")
                        ) {
                            Icon(
                                imageVector = if (session.isSpeakerOn) {
                                    Icons.AutoMirrored.Filled.VolumeUp
                                } else {
                                    Icons.Default.PhoneInTalk
                                },
                                contentDescription = if (session.isSpeakerOn) "إيقاف مكبر الصوت" else "تشغيل مكبر الصوت",
                                tint = if (session.isSpeakerOn) Color.Black else Color.White
                            )
                        }

                        // Video Toggle (works during voice call too -> opens front camera immediately!)
                        IconButton(
                            onClick = {
                                if (!session.isVideoEnabled) {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.CAMERA
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        onToggleVideo()
                                    } else {
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                } else {
                                    onToggleVideo()
                                }
                            },
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(if (session.isVideoEnabled) Color.White else Color.White.copy(alpha = 0.2f))
                                .testTag("call_video_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (session.isVideoEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                                contentDescription = if (session.isVideoEnabled) "إيقاف الفيديو" else "تشغيل الفيديو",
                                tint = if (session.isVideoEnabled) Color.Black else Color.White
                            )
                        }

                        // Switch Front/Back Camera (visible whenever video is ON)
                        if (session.isVideoEnabled) {
                            IconButton(
                                onClick = onSwitchCamera,
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.2f))
                                    .testTag("switch_camera_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Cameraswitch,
                                    contentDescription = "تبديل الكاميرا الأمامية أو الخلفية",
                                    tint = Color.White
                                )
                            }
                        }

                        // End Call
                        IconButton(
                            onClick = { onEndCall(session.elapsedSeconds) },
                            modifier = Modifier
                                .size(60.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFE53935))
                                .testTag("end_call_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CallEnd,
                                contentDescription = "إنهاء المكالمة",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }
            }

            // 3. Proximity Sensor Blackout Shield when Speaker is OFF and sensor detects phone near ear
            if (isProximityNear && !session.isSpeakerOn) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent()
                                }
                            }
                        }
                )
            }
        }
    }
}

@Composable
private fun LocalVideoSurface(
    webRtcManager: WebRtcCallManager,
    isFrontCamera: Boolean,
    isOverlay: Boolean,
    modifier: Modifier = Modifier
) {
    val rendererRef = remember { mutableStateOf<SurfaceViewRenderer?>(null) }

    DisposableEffect(webRtcManager) {
        onDispose {
            rendererRef.value?.let { renderer ->
                webRtcManager.detachLocalRenderer(renderer)
                try {
                    renderer.release()
                } catch (_: Exception) {
                }
            }
            rendererRef.value = null
        }
    }

    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(webRtcManager.eglBase.eglBaseContext, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                setZOrderMediaOverlay(isOverlay)
                setMirror(isFrontCamera)
                rendererRef.value = this
                webRtcManager.attachLocalRenderer(this)
            }
        },
        update = { renderer ->
            renderer.setZOrderMediaOverlay(isOverlay)
            renderer.setMirror(isFrontCamera)
            webRtcManager.attachLocalRenderer(renderer)
        },
        modifier = modifier
    )
}

@Composable
private fun RemoteVideoSurface(
    webRtcManager: WebRtcCallManager,
    modifier: Modifier = Modifier
) {
    val rendererRef = remember { mutableStateOf<SurfaceViewRenderer?>(null) }

    DisposableEffect(webRtcManager) {
        onDispose {
            rendererRef.value?.let { renderer ->
                webRtcManager.detachRemoteRenderer(renderer)
                try {
                    renderer.release()
                } catch (_: Exception) {
                }
            }
            rendererRef.value = null
        }
    }

    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(webRtcManager.eglBase.eglBaseContext, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                setMirror(false)
                rendererRef.value = this
                webRtcManager.attachRemoteRenderer(this)
            }
        },
        update = { renderer ->
            webRtcManager.attachRemoteRenderer(renderer)
        },
        modifier = modifier
    )
}
