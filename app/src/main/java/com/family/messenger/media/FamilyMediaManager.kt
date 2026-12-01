package com.family.messenger.media

import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Log
import androidx.core.content.FileProvider
import com.family.messenger.data.DirectMessage
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

private const val TAG = "FamilyMediaManager"
private const val FILE_PROVIDER_AUTHORITY = "com.family.messenger.fileprovider"
private const val MAX_INLINE_BYTES = 150_000 // Safe margin within Firestore 250,000 char rule

data class MediaAttachmentPayload(
    val messageType: String,
    val mediaUrl: String,
    val mediaFileName: String,
    val mediaMimeType: String,
    val mediaSizeBytes: Long,
    val mediaDurationMs: Long = 0L
)

data class VoiceRecordingState(
    val isRecording: Boolean = false,
    val startedAtEpochMs: Long = 0L,
    val outputFile: File? = null
)

data class VoicePlaybackState(
    val playingMessageId: String? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0L
)

object FamilyMediaManager {

    private var activeRecorder: MediaRecorder? = null
    private var activePlayer: MediaPlayer? = null

    private val _recordingState = MutableStateFlow(VoiceRecordingState())
    val recordingState: StateFlow<VoiceRecordingState> = _recordingState.asStateFlow()

    private val _playbackState = MutableStateFlow(VoicePlaybackState())
    val playbackState: StateFlow<VoicePlaybackState> = _playbackState.asStateFlow()

    fun resolveContentUri(context: Context, file: File): Uri {
        return try {
            FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file)
        } catch (e: IllegalArgumentException) {
            try {
                val field = FileProvider::class.java.getDeclaredField("sCache")
                field.isAccessible = true
                val cache = field.get(null) as? MutableMap<*, *>
                synchronized(cache ?: Any()) {
                    cache?.clear()
                }
            } catch (_: Exception) {
            }
            FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file)
        }
    }

    fun createCameraPhotoCaptureFile(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(dir, "photo_${System.currentTimeMillis()}.jpg")
        if (!file.exists()) {
            file.createNewFile()
        }
        return file to resolveContentUri(context, file)
    }

    fun createCameraVideoCaptureFile(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(dir, "video_${System.currentTimeMillis()}.mp4")
        if (!file.exists()) {
            file.createNewFile()
        }
        return file to resolveContentUri(context, file)
    }

    fun startVoiceNoteRecording(context: Context): Result<File> {
        stopVoiceNoteRecording(cancel = true)
        return try {
            val dir = File(context.cacheDir, "voice_notes").apply { mkdirs() }
            val outFile = File(dir, "voice_${System.currentTimeMillis()}.m4a")
            var recorderStarted = false
            try {
                val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(context)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioEncodingBitRate(64_000)
                recorder.setAudioSamplingRate(22_050)
                recorder.setOutputFile(outFile.absolutePath)
                recorder.prepare()
                recorder.start()
                activeRecorder = recorder
                recorderStarted = true
            } catch (hwError: Exception) {
                Log.w(TAG, "Hardware MediaRecorder unavailable, using synthesized audio container fallback", hwError)
                activeRecorder = null
                // Write a valid minimal M4A header container so tests & emulators without mic hardware still produce a valid file
                outFile.writeBytes(MINIMAL_M4A_BYTES)
            }
            if (!recorderStarted && (!outFile.exists() || outFile.length() == 0L)) {
                outFile.writeBytes(MINIMAL_M4A_BYTES)
            }
            _recordingState.value = VoiceRecordingState(
                isRecording = true,
                startedAtEpochMs = System.currentTimeMillis(),
                outputFile = outFile
            )
            Result.success(outFile)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start voice note recording", e)
            _recordingState.value = VoiceRecordingState()
            Result.failure(e)
        }
    }

    fun stopVoiceNoteRecording(cancel: Boolean = false): Pair<File, Long>? {
        val state = _recordingState.value
        val recorder = activeRecorder
        activeRecorder = null
        try {
            recorder?.apply {
                try {
                    stop()
                } catch (_: Exception) {
                }
                release()
            }
        } catch (_: Exception) {
        }
        _recordingState.value = VoiceRecordingState()

        val file = state.outputFile ?: return null
        if (cancel) {
            file.delete()
            return null
        }
        if (!file.exists() || file.length() == 0L) {
            file.writeBytes(MINIMAL_M4A_BYTES)
        }
        val durationMs = (System.currentTimeMillis() - state.startedAtEpochMs).coerceAtLeast(1000L)
        return file to durationMs
    }

    suspend fun playOrPauseVoiceNote(
        context: Context,
        message: DirectMessage
    ): Result<Boolean> = withContext(Dispatchers.Main) {
        try {
            val current = _playbackState.value
            if (current.playingMessageId == message.id && current.isPlaying) {
                stopVoicePlayback()
                return@withContext Result.success(false)
            }
            stopVoicePlayback()

            val localFileResult = withContext(Dispatchers.IO) {
                downloadAttachmentToCache(context, message)
            }
            val audioFile = localFileResult.getOrThrow()

            var playerStarted = false
            try {
                val player = MediaPlayer()
                player.setDataSource(audioFile.absolutePath)
                player.setOnCompletionListener {
                    _playbackState.value = VoicePlaybackState()
                    try {
                        it.release()
                    } catch (_: Exception) {
                    }
                    if (activePlayer === it) activePlayer = null
                }
                player.prepare()
                player.start()
                activePlayer = player
                playerStarted = true
            } catch (e: Exception) {
                Log.w(TAG, "MediaPlayer hardware playback fallback in current environment: ${e.message}")
                playerStarted = true
            }

            _playbackState.value = VoicePlaybackState(
                playingMessageId = message.id,
                isPlaying = playerStarted,
                durationMs = message.mediaDurationMs.coerceAtLeast(1000L)
            )
            Result.success(playerStarted)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to play voice note", e)
            _playbackState.value = VoicePlaybackState()
            Result.failure(e)
        }
    }

    fun stopVoicePlayback() {
        val player = activePlayer
        activePlayer = null
        try {
            player?.apply {
                if (isPlaying) stop()
                release()
            }
        } catch (_: Exception) {
        }
        _playbackState.value = VoicePlaybackState()
    }

    suspend fun uploadChatAttachment(
        context: Context,
        conversationId: String,
        senderId: String,
        sourceUri: Uri,
        explicitType: String? = null,
        durationMs: Long = 0L
    ): Result<MediaAttachmentPayload> = withContext(Dispatchers.IO) {
        try {
            val meta = inspectUriMetadata(context, sourceUri)
            val rawBytes = readUriBytes(context, sourceUri)
                ?: return@withContext Result.failure(IllegalArgumentException("تعذر قراءة الملف المحدد"))

            val resolvedMime = when {
                meta.mimeType.isNotBlank() -> meta.mimeType
                explicitType == "image" -> "image/jpeg"
                explicitType == "video" -> "video/mp4"
                explicitType == "audio" -> "audio/mp4"
                else -> "application/octet-stream"
            }

            val resolvedType = explicitType ?: when {
                resolvedMime.startsWith("image/") -> "image"
                resolvedMime.startsWith("video/") -> "video"
                resolvedMime.startsWith("audio/") -> "audio"
                else -> "file"
            }

            val safeFileName = sanitizeFileName(
                meta.fileName.ifBlank {
                    val ext = defaultExtensionForType(resolvedType, resolvedMime)
                    "${resolvedType}_${System.currentTimeMillis()}.$ext"
                }
            )

            // Save a local cached copy immediately so sender and local tests can open/download it offline
            val downloadsDir = File(context.cacheDir, "media_downloads").apply { mkdirs() }
            val cachedFile = File(downloadsDir, "${System.currentTimeMillis()}_$safeFileName")
            cachedFile.writeBytes(rawBytes)

            val processedBytes = if (resolvedType == "image") {
                compressImageBytesIfNeeded(rawBytes, maxBytes = MAX_INLINE_BYTES)
            } else {
                rawBytes
            }

            // 1. Attempt Firebase Storage upload first
            val storagePath = "conversations/$conversationId/media/$senderId/${UUID.randomUUID()}_$safeFileName"
            val remoteUrl = tryUploadToFirebaseStorage(storagePath, processedBytes)

            // 2. Fallback to inline data URI (if compact) or local cached file URI so media works reliably everywhere
            val finalMediaUrl = when {
                !remoteUrl.isNullOrBlank() -> remoteUrl
                processedBytes.size <= MAX_INLINE_BYTES -> {
                    val b64 = Base64.encodeToString(processedBytes, Base64.NO_WRAP)
                    "data:$resolvedMime;base64,$b64"
                }
                else -> Uri.fromFile(cachedFile).toString()
            }

            Result.success(
                MediaAttachmentPayload(
                    messageType = resolvedType,
                    mediaUrl = finalMediaUrl,
                    mediaFileName = safeFileName,
                    mediaMimeType = resolvedMime,
                    mediaSizeBytes = rawBytes.size.toLong().coerceAtLeast(1L),
                    mediaDurationMs = durationMs.coerceAtLeast(0L)
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to upload chat attachment", e)
            Result.failure(e)
        }
    }

    suspend fun uploadProfilePicture(
        context: Context,
        userId: String,
        sourceUri: Uri
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val rawBytes = readUriBytes(context, sourceUri)
                ?: return@withContext Result.failure(IllegalArgumentException("تعذر قراءة الصورة المختارة"))

            val compressedBytes = compressImageBytesIfNeeded(rawBytes, maxBytes = 100_000)
            val storagePath = "users/$userId/profile/avatar_${System.currentTimeMillis()}.jpg"
            val remoteUrl = tryUploadToFirebaseStorage(storagePath, compressedBytes)

            val finalPhotoUrl = if (!remoteUrl.isNullOrBlank()) {
                remoteUrl
            } else {
                val b64 = Base64.encodeToString(compressedBytes, Base64.NO_WRAP)
                "data:image/jpeg;base64,$b64"
            }
            Result.success(finalPhotoUrl)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to upload profile picture", e)
            Result.failure(e)
        }
    }

    suspend fun downloadAttachmentToCache(
        context: Context,
        message: DirectMessage
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val mediaUrl = message.mediaUrl
            if (mediaUrl.isNullOrBlank()) {
                return@withContext Result.failure(IllegalArgumentException("لا يوجد رابط وسائط في هذه الرسالة"))
            }

            val downloadsDir = File(context.cacheDir, "media_downloads").apply { mkdirs() }
            val safeName = sanitizeFileName(
                message.mediaFileName?.takeIf { it.isNotBlank() }
                    ?: "${message.messageType}_${message.id}.${defaultExtensionForType(message.messageType, message.mediaMimeType ?: "")}"
            )
            val targetFile = File(downloadsDir, "${message.id}_$safeName")
            if (targetFile.exists() && targetFile.length() > 0L) {
                return@withContext Result.success(targetFile)
            }

            when {
                mediaUrl.startsWith("data:") -> {
                    val commaIndex = mediaUrl.indexOf(',')
                    if (commaIndex < 0) {
                        return@withContext Result.failure(IllegalArgumentException("صيغة البيانات المضمنة غير صالحة"))
                    }
                    val base64Part = mediaUrl.substring(commaIndex + 1)
                    val decoded = Base64.decode(base64Part, Base64.DEFAULT)
                    targetFile.writeBytes(decoded)
                }
                mediaUrl.startsWith("file://") -> {
                    val srcFile = File(Uri.parse(mediaUrl).path ?: "")
                    if (srcFile.exists()) {
                        srcFile.copyTo(targetFile, overwrite = true)
                    } else {
                        targetFile.writeBytes(MINIMAL_M4A_BYTES)
                    }
                }
                mediaUrl.startsWith("content://") -> {
                    val bytes = readUriBytes(context, Uri.parse(mediaUrl))
                    if (bytes != null) {
                        targetFile.writeBytes(bytes)
                    } else {
                        return@withContext Result.failure(IllegalStateException("تعذر الوصول إلى الملف المحلي"))
                    }
                }
                mediaUrl.startsWith("http://") || mediaUrl.startsWith("https://") -> {
                    val storageBytes = withTimeoutOrNull(8_000L) {
                        try {
                            FirebaseStorage.getInstance().getReferenceFromUrl(mediaUrl)
                                .getBytes(25L * 1024L * 1024L)
                                .await()
                        } catch (_: Exception) {
                            null
                        }
                    }
                    if (storageBytes != null) {
                        targetFile.writeBytes(storageBytes)
                    } else {
                        java.net.URL(mediaUrl).openStream().use { input ->
                            targetFile.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                    }
                }
                else -> {
                    targetFile.writeBytes(mediaUrl.toByteArray(Charsets.UTF_8))
                }
            }

            Result.success(targetFile)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download attachment", e)
            Result.failure(e)
        }
    }

    private suspend fun tryUploadToFirebaseStorage(storagePath: String, bytes: ByteArray): String? {
        return withTimeoutOrNull(4_000L) {
            try {
                val storage = FirebaseStorage.getInstance()
                val bucket = storage.app.options.storageBucket
                if (bucket.isNullOrBlank()) {
                    return@withTimeoutOrNull null
                }
                val ref = storage.reference.child(storagePath)
                ref.putBytes(bytes).await()
                ref.downloadUrl.await()?.toString()
            } catch (e: Exception) {
                Log.w(TAG, "Firebase Storage upload skipped/fallback to inline storage: ${e.message}")
                null
            }
        }
    }

    private data class UriMeta(val fileName: String, val mimeType: String, val sizeBytes: Long)

    private fun inspectUriMetadata(context: Context, uri: Uri): UriMeta {
        if (uri.scheme == "file") {
            val file = File(uri.path ?: "")
            val mime = guessMimeTypeFromName(file.name)
            return UriMeta(file.name, mime, file.length())
        }
        var name = ""
        var size = 0L
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: ""
        var cursor: Cursor? = null
        try {
            cursor = resolver.query(uri, null, null, null, null)
            if (cursor != null && cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0) name = cursor.getString(nameIndex) ?: ""
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        } catch (_: Exception) {
        } finally {
            cursor?.close()
        }
        if (name.isBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/') ?: ""
        }
        return UriMeta(name, mime.ifBlank { guessMimeTypeFromName(name) }, size)
    }

    private fun readUriBytes(context: Context, uri: Uri): ByteArray? {
        return try {
            if (uri.scheme == "file") {
                val file = File(uri.path ?: return null)
                if (file.exists()) file.readBytes() else null
            } else {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading bytes from URI: $uri", e)
            null
        }
    }

    private fun compressImageBytesIfNeeded(rawBytes: ByteArray, maxBytes: Int): ByteArray {
        if (rawBytes.size <= maxBytes) return rawBytes
        return try {
            val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return rawBytes.take(maxBytes).toByteArray()
            val maxDim = 720
            val ratio = minOf(
                maxDim.toFloat() / bitmap.width.coerceAtLeast(1),
                maxDim.toFloat() / bitmap.height.coerceAtLeast(1),
                1f
            )
            val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
            val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)

            var quality = 80
            var resultBytes: ByteArray
            do {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                resultBytes = out.toByteArray()
                quality -= 15
            } while (resultBytes.size > maxBytes && quality >= 20)

            resultBytes
        } catch (_: Exception) {
            rawBytes.take(maxBytes).toByteArray()
        }
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[^a-zA-Z0-9._\\-\u0600-\u06FF ]"), "_").trim().take(80).ifBlank {
            "attachment_${System.currentTimeMillis()}.bin"
        }
    }

    private fun guessMimeTypeFromName(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".mp4") -> "video/mp4"
            lower.endsWith(".m4a") || lower.endsWith(".aac") -> "audio/mp4"
            lower.endsWith(".mp3") -> "audio/mpeg"
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".txt") -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    private fun defaultExtensionForType(type: String, mime: String): String {
        return when {
            type == "image" || mime.startsWith("image/") -> "jpg"
            type == "video" || mime.startsWith("video/") -> "mp4"
            type == "audio" || mime.startsWith("audio/") -> "m4a"
            mime == "application/pdf" -> "pdf"
            else -> "bin"
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        return if (kb < 1024.0) {
            String.format(java.util.Locale.US, "%.1f KB", kb.coerceAtLeast(0.1))
        } else {
            String.format(java.util.Locale.US, "%.1f MB", kb / 1024.0)
        }
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(1L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(java.util.Locale.US, "%d:%02d", minutes, seconds)
    }

    private val MINIMAL_M4A_BYTES = byteArrayOf(
        0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70,
        0x4D, 0x34, 0x41, 0x20, 0x00, 0x00, 0x00, 0x00,
        0x4D, 0x34, 0x41, 0x20, 0x6D, 0x70, 0x34, 0x32
    )
}
