package com.family.messenger.call

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Controls hardware proximity screen-off wake lock, proximity sensor monitoring,
 * audio routing (speakerphone vs earpiece + mic mute), and incoming call ringtone/vibration.
 */
class CallHardwareController(context: Context) {

    private val appContext = context.applicationContext
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val proximitySensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)

    private var proximityWakeLock: PowerManager.WakeLock? = null
    private var sensorListenerRegistered = false
    private var ringtone: Ringtone? = null
    private var isVibrating = false
    private var audioConfigured = false

    private val _isProximityNear = MutableStateFlow(false)
    val isProximityNear: StateFlow<Boolean> = _isProximityNear.asStateFlow()

    private val proximityListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type == Sensor.TYPE_PROXIMITY && event.values.isNotEmpty()) {
                val distance = event.values[0]
                val maxRange = proximitySensor?.maximumRange ?: 5f
                val near = distance < maxRange && distance < 5f
                _isProximityNear.value = near
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun updateCallState(
        isCallActive: Boolean,
        isSpeakerOn: Boolean,
        isMuted: Boolean
    ) {
        if (!isCallActive) {
            releaseCallHardware()
            return
        }

        configureAudio(isSpeakerOn = isSpeakerOn, isMuted = isMuted)

        if (!isSpeakerOn) {
            acquireProximityScreenOffLock()
        } else {
            releaseProximityScreenOffLock()
        }
    }

    private fun configureAudio(isSpeakerOn: Boolean, isMuted: Boolean) {
        try {
            if (!audioConfigured) {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                audioConfigured = true
            }
            audioManager.isMicrophoneMute = isMuted

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (isSpeakerOn) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val targetDevice = audioManager.availableCommunicationDevices
                    .firstOrNull { it.type == targetType }
                if (targetDevice != null) {
                    audioManager.setCommunicationDevice(targetDevice)
                }
            }
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = isSpeakerOn
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update audio routing", e)
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireProximityScreenOffLock() {
        try {
            if (powerManager.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
                if (proximityWakeLock == null) {
                    proximityWakeLock = powerManager.newWakeLock(
                        PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                        "$TAG:ProximityScreenOff"
                    ).apply {
                        setReferenceCounted(false)
                    }
                }
                if (proximityWakeLock?.isHeld == false) {
                    proximityWakeLock?.acquire()
                }
            }
            if (proximitySensor != null && !sensorListenerRegistered) {
                sensorManager?.registerListener(
                    proximityListener,
                    proximitySensor,
                    SensorManager.SENSOR_DELAY_NORMAL
                )
                sensorListenerRegistered = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to acquire proximity wake lock", e)
        }
    }

    private fun releaseProximityScreenOffLock() {
        try {
            if (sensorListenerRegistered) {
                sensorManager?.unregisterListener(proximityListener)
                sensorListenerRegistered = false
            }
            _isProximityNear.value = false
            proximityWakeLock?.let { lock ->
                if (lock.isHeld) {
                    lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to release proximity wake lock", e)
        }
    }

    fun startIncomingAlert() {
        try {
            if (ringtone == null) {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ringtone = RingtoneManager.getRingtone(appContext, uri)?.apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        isLooping = true
                    }
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                }
            }
            if (ringtone?.isPlaying == false) {
                ringtone?.play()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start incoming ringtone", e)
        }

        try {
            if (!isVibrating) {
                val pattern = longArrayOf(0L, 600L, 600L)
                val vibrator = getVibrator()
                if (vibrator?.hasVibrator() == true) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
                    isVibrating = true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start incoming vibration", e)
        }
    }

    fun stopIncomingAlert() {
        try {
            ringtone?.let {
                if (it.isPlaying) it.stop()
            }
            ringtone = null
        } catch (e: Exception) {
            Log.w(TAG, "Failed to stop incoming ringtone", e)
        }

        try {
            if (isVibrating) {
                getVibrator()?.cancel()
                isVibrating = false
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to cancel incoming vibration", e)
        }
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    fun releaseCallHardware() {
        stopIncomingAlert()
        releaseProximityScreenOffLock()
        try {
            if (audioConfigured) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    audioManager.clearCommunicationDevice()
                }
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
                audioManager.isMicrophoneMute = false
                audioManager.mode = AudioManager.MODE_NORMAL
                audioConfigured = false
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to reset audio mode", e)
        }
    }

    private companion object {
        const val TAG = "CallHardwareController"
    }
}
