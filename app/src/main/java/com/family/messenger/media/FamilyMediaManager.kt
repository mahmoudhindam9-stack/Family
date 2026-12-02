package com.family.messenger.media

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Log
import androidx.core.content.FileProvider
import com.family.messenger.data.MediaAttachmentPayload
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val TAG = "FamilyMediaManager"
private const val FILE_PROVIDER_AUTHORITY = "com.family.messenger.fileprovider"
private const val MAX_INLINE_IMAGE_CHARS = 180_000
private const val MAX_INLINE_AUDIO_BYTES = 140_000

/**
 * Manages chat media attachments (photos, camera captures, recorded videos, files, voice notes)
 * and user profile photo uploads. Uses Firebase Storage when available with automatic compressed
 * data-URI fallback for small images/voice notes so attachments never silently break offline or
 * before Storage bucket provisioning.
 */
object FamilyMediaManager {

    private var activeRecorder: MediaRecorder? = null
    private var activeRecordingFile: File? = null
    private var recordingStartedAtMs: Long = 0L

    private var activePlayer: MediaPlayer? = null
    private val _playingMessageId = MutableStateFlow<String?>(null)
    val playingMessageId: StateFlow<String?> = _playingMessageId.asStateFlow()

    fun createCameraImageUri(context: Context): Uri {
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(dir, "photo_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file)
    }

    fun createCameraVideoUri(context: Context): Uri {
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(dir, "video_${System.currentTimeMillis()}.mp4")
        return FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file)
    }

    fun startVoiceNoteRecording(context: Context): Result<File> {
        return try {
            stopVoiceNotePlayback()
            cancelVoiceNoteRecording()
            val dir = File(context.cacheDir, "voice_notes").apply { mkdirs() }
            val outFile = File(dir, "voice_${System.currentTimeMillis()}.m4a")
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(64_000)
                setAudioSamplingRate(22_050)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            activeRecorder = recorder
            activeRecordingFile = outFile
            recordingStartedAtMs = System.currentTimeMillis()
            Result.success(outFile)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start voice note recording", e)
            cancelVoiceNoteRecording()
            Result.failure(e)
        }
    }

    fun stopVoiceNoteRecording(): Pair<File, Long>? {
        val recorder = activeRecorder ?: return null
        val file = activeRecordingFile
        val elapsedMs = (System.currentTimeMillis() - recordingStartedAtMs).coerceAtLeast(500L)
        activeRecorder = null
        activeRecordingFile = null
        recordingStartedAtMs = 0L
        return try {
            recorder.stop()
            recorder.release()
            if (file != null && file.exists() && file.length() > 0L) {
                file to elapsedMs
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping voice note recorder", e)
            try {
                recorder.release()
            } catch (_: Exception) {
            }
            file?.delete()
            null
        }
    }

    fun cancelVoiceNoteRecording() {
        try {
            activeRecorder?.stop()
        } catch (_: Exception) {
        }
        try {
            activeRecorder?.release()
        } catch (_: Exception) {
        }
        activeRecorder = null
        activeRecordingFile?.delete()
        activeRecordingFile = null
        recordingStartedAtMs = 0L
    }

    suspend fun uploadProfilePhoto(
        context: Context,
        userId: String,
        sourceUri: Uri
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val jpegBytes = compressImageToJpeg(context, sourceUri, maxDimension = 512, quality = 82)
                ?: return@withContext Result.failure(IllegalArgumentException("تعذر قراءة الصورة المختارة"))

            val storageUrl = tryUploadBytesToStorage(
                storagePath = "users/$userId/profile/avatar_${System.currentTimeMillis()}.jpg",
                bytes = jpegBytes,
                mimeType = "image/jpeg"
            )
            if (!storageUrl.isNullOrBlank()) {
                return@withContext Result.success(storageUrl)
            }

            // Fallback: compact base64 data URI within Firestore limits
            val compactBytes = compressImageToJpeg(context, sourceUri, maxDimension = 256, quality = 70)
                ?: jpegBytes
            val dataUri = "data:image/jpeg;base64,${Base64.encodeToString(compactBytes, Base64.NO_WRAP)}"
            if (dataUri.length <= MAX_INLINE_IMAGE_CHARS) {
                Result.success(dataUri)
            } else {
                Result.failure(IllegalStateException("الصورة كبيرة جداً للرفع حالياً"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "uploadProfilePhoto failed", e)
            Result.failure(e)
        }
    }

    suspend fun uploadChatAttachment(
        context: Context,
        conversationId: String,
        senderId: String,
        sourceUri: Uri,
        forcedType: String? = null
    ): Result<MediaAttachmentPayload> = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val detectedMime = resolver.getType(sourceUri) ?: when (forcedType) {
                "image" -> "image/jpeg"
                "video" -> "video/mp4"
                "audio" -> "audio/mp4"
                else -> "application/octet-stream"
            }
            val messageType = forcedType ?: when {
                detectedMime.startsWith("image/") -> "image"
                detectedMime.startsWith("video/") -> "video"
                detectedMime.startsWith("audio/") -> "audio"
                else -> "file"
            }

            val fileName = queryDisplayName(context, sourceUri) ?: when (messageType) {
                "image" -> "photo_${System.currentTimeMillis()}.jpg"
                "video" -> "video_${System.currentTimeMillis()}.mp4"
                "audio" -> "voice_${System.currentTimeMillis()}.m4a"
                else -> "file_${System.currentTimeMillis()}"
            }

            val bytes: ByteArray = if (messageType == "image") {
                compressImageToJpeg(context, sourceUri, maxDimension = 1280, quality = 82)
                    ?: resolver.openInputStream(sourceUri)?.use { it.readBytes() }
                    ?: return@withContext Result.failure(IllegalStateException("تعذر قراءة الصورة"))
            } else {
                resolver.openInputStream(sourceUri)?.use { it.readBytes() }
                    ?: return@withContext Result.failure(IllegalStateException("تعذر قراءة الملف المختار"))
            }

            val finalMime = if (messageType == "image") "image/jpeg" else detectedMime
            val durationMs = if (messageType == "video" || messageType == "audio") {
                extractMediaDurationMs(context, sourceUri)
            } else {
                0L
            }

            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_").take(80)
            val storagePath = "conversations/$conversationId/media/$senderId/${UUID.randomUUID()}_$safeName"

            val uploadedUrl = tryUploadBytesToStorage(
                storagePath = storagePath,
                bytes = bytes,
                mimeType = finalMime
            )

            val resolvedUrl = when {
                !uploadedUrl.isNullOrBlank() -> uploadedUrl
                messageType == "image" -> {
                    val compact = compressImageToJpeg(context, sourceUri, maxDimension = 420, quality = 65) ?: bytes
                    val encoded = "data:image/jpeg;base64,${Base64.encodeToString(compact, Base64.NO_WRAP)}"
                    if (encoded.length <= MAX_INLINE_IMAGE_CHARS) encoded else {
                        return@withContext Result.failure(
                            IllegalStateException("تعذر رفع الصورة إلى Firebase Storage. تأكد من الاتصال بالإنترنت.")
                        )
                    }
                }
                messageType == "audio" && bytes.size <= MAX_INLINE_AUDIO_BYTES -> {
                    "data:audio/mp4;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}"
                }
                else -> {
                    return@withContext Result.failure(
                        IllegalStateException("تعذر رفع المرفق إلى Firebase Storage. تحقق من الاتصال بالإنترنت.")
                    )
                }
            }

            val caption = when (messageType) {
                "image" -> "📷 صورة"
                "video" -> "🎥 فيديو"
                "audio" -> "🎤 رسالة صوتية"
                else -> "📎 $fileName"
            }

            Result.success(
                MediaAttachmentPayload(
                    messageType = messageType,
                    mediaUrl = resolvedUrl,
                    mediaFileName = fileName,
                    mediaMimeType = finalMime,
                    mediaSizeBytes = bytes.size.toLong(),
                    mediaDurationMs = durationMs,
                    fallbackCaption = caption
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "uploadChatAttachment failed", e)
            Result.failure(e)
        }
    }

    suspend fun uploadVoiceNoteFile(
        context: Context,
        conversationId: String,
        senderId: String,
        file: File,
        durationMs: Long
    ): Result<MediaAttachmentPayload> = withContext(Dispatchers.IO) {
        try {
            val bytes = file.readBytes()
            val fileName = file.name
            val storagePath = "conversations/$conversationId/media/$senderId/${UUID.randomUUID()}_$fileName"
            val uploadedUrl = tryUploadBytesToStorage(
                storagePath = storagePath,
                bytes = bytes,
                mimeType = "audio/mp4"
            )

            val resolvedUrl = when {
                !uploadedUrl.isNullOrBlank() -> uploadedUrl
                bytes.size <= MAX_INLINE_AUDIO_BYTES -> {
                    "data:audio/mp4;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}"
                }
                else -> {
                    return@withContext Result.failure(
                        IllegalStateException("الرسالة الصوتية طويلة وتعذر رفعها إلى Firebase Storage حالياً.")
                    )
                }
            }

            Result.success(
                MediaAttachmentPayload(
                    messageType = "audio",
                    mediaUrl = resolvedUrl,
                    mediaFileName = fileName,
                    mediaMimeType = "audio/mp4",
                    mediaSizeBytes = bytes.size.toLong(),
                    mediaDurationMs = durationMs,
                    fallbackCaption = "🎤 رسالة صوتية (${formatDuration(durationMs)})"
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "uploadVoiceNoteFile failed", e)
            Result.failure(e)
        }
    }

    suspend fun toggleVoiceNotePlayback(
        context: Context,
        messageId: String,
        mediaUrl: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (_playingMessageId.value == messageId) {
            stopVoiceNotePlayback()
            return@withContext Result.success(Unit)
        }
        stopVoiceNotePlayback()
        try {
            val localFile = downloadOrDecodeToCache(context, mediaUrl, "voice_${messageId.hashCode()}.m4a")
                ?: return@withContext Result.failure(IllegalStateException("تعذر تجهيز الملف الصوتي للتشغيل"))

            val player = MediaPlayer().apply {
                setDataSource(localFile.absolutePath)
                setOnCompletionListener {
                    stopVoiceNotePlayback()
                }
                setOnErrorListener { _, _, _ ->
                    stopVoiceNotePlayback()
                    true
                }
                prepare()
                start()
            }
            activePlayer = player
            _playingMessageId.value = messageId
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to play voice note", e)
            stopVoiceNotePlayback()
            Result.failure(e)
        }
    }

    fun stopVoiceNotePlayback() {
        try {
            activePlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            activePlayer?.release()
        } catch (_: Exception) {
        }
        activePlayer = null
        _playingMessageId.value = null
    }

    suspend fun downloadAndOpenAttachment(
        context: Context,
        mediaUrl: String,
        fileName: String,
        mimeType: String
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val safeName = fileName.ifBlank { "attachment_${System.currentTimeMillis()}" }
                .replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
            val cached = downloadOrDecodeToCache(context, mediaUrl, safeName)
                ?: return@withContext Result.failure(IllegalStateException("تعذر تنزيل المرفق"))

            val contentUri = FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, cached)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            withContext(Dispatchers.Main) {
                try {
                    context.startActivity(intent)
                } catch (_: Exception) {
                    val chooser = Intent.createChooser(intent, "فتح المرفق").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(chooser)
                }
            }
            Result.success(cached)
        } catch (e: Exception) {
            Log.e(TAG, "downloadAndOpenAttachment failed", e)
            Result.failure(e)
        }
    }

    fun decodeBase64BitmapIfDataUri(url: String): Bitmap? {
        if (!url.startsWith("data:image/") || !url.contains(";base64,")) return null
        return try {
            val b64 = url.substringAfter(";base64,")
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val mins = totalSeconds / 60
        val secs = totalSeconds % 60
        return "%02d:%02d".format(mins, secs)
    }

    private suspend fun tryUploadBytesToStorage(
        storagePath: String,
        bytes: ByteArray,
        mimeType: String
    ): String? {
        return try {
            withTimeout(15_000L) {
                val ref = FirebaseStorage.getInstance().reference.child(storagePath)
                val metadata = StorageMetadata.Builder()
                    .setContentType(mimeType)
                    .build()
                ref.putBytes(bytes, metadata).await()
                ref.downloadUrl.await().toString()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Firebase Storage upload skipped/fallback: ${e.message}")
            null
        }
    }

    private fun downloadOrDecodeToCache(context: Context, mediaUrl: String, fileName: String): File? {
        val dir = File(context.cacheDir, "media_downloads").apply { mkdirs() }
        val target = File(dir, fileName)
        if (target.exists() && target.length() > 0L) return target

        return try {
            if (mediaUrl.startsWith("data:") && mediaUrl.contains(";base64,")) {
                val bytes = Base64.decode(mediaUrl.substringAfter(";base64,"), Base64.DEFAULT)
                FileOutputStream(target).use { it.write(bytes) }
                target
            } else {
                val conn = (URL(mediaUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                }
                conn.inputStream.use { input ->
                    FileOutputStream(target).use { output ->
                        input.copyTo(output)
                    }
                }
                conn.disconnect()
                target
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to cache attachment: ${e.message}")
            target.delete()
            null
        }
    }

    private fun compressImageToJpeg(
        context: Context,
        uri: Uri,
        maxDimension: Int,
        quality: Int
    ): ByteArray? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDimension * 2 ||
                bounds.outHeight / sampleSize > maxDimension * 2
            ) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val rawBitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null

            val ratio = minOf(
                maxDimension.toFloat() / rawBitmap.width.coerceAtLeast(1),
                maxDimension.toFloat() / rawBitmap.height.coerceAtLeast(1),
                1f
            )
            val scaled = if (ratio < 1f) {
                Bitmap.createScaledBitmap(
                    rawBitmap,
                    (rawBitmap.width * ratio).toInt().coerceAtLeast(1),
                    (rawBitmap.height * ratio).toInt().coerceAtLeast(1),
                    true
                ).also { rawBitmap.recycle() }
            } else {
                rawBitmap
            }

            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            scaled.recycle()
            out.toByteArray()
        } catch (e: Exception) {
            Log.w(TAG, "Image compression failed: ${e.message}")
            null
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractMediaDurationMs(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }
}
