package com.family.messenger.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.family.messenger.R
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val UpdateGreen = Color(0xFF167C63)

data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val versionCode: Long,
    val releaseTitle: String,
    val releaseNotes: String,
    val publishedAt: String,
    val htmlUrl: String,
    val apkFileName: String,
    val apkDownloadUrl: String,
    val apkSha256: String,
    val isUpdateAvailable: Boolean,
    val installedVersionName: String,
    val installedVersionCode: Long
)

data class ApkArchiveMetadata(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val signingCertSha256: Set<String>
)

class ApkVerificationException(message: String) : IllegalStateException(message)

sealed class InstallStatus {
    data object Idle : InstallStatus()
    data class PendingUserConfirmation(val message: String) : InstallStatus()
    data object CancelledByUser : InstallStatus()
    data class Failed(val errorMessage: String) : InstallStatus()
    data object Succeeded : InstallStatus()
}

sealed class InstallInitiationResult {
    data object LaunchedInstaller : InstallInitiationResult()
    data object PermissionRequired : InstallInitiationResult()
    data class Failed(val message: String) : InstallInitiationResult()
}

interface UpdateNetworkClient {
    fun isNetworkConnected(context: Context): Boolean
    fun performGet(url: String, headers: Map<String, String>): HttpResponseData
    fun openDownloadStream(url: String): DownloadStreamData
}

data class HttpResponseData(
    val statusCode: Int,
    val body: String,
    val etag: String? = null
)

data class DownloadStreamData(
    val statusCode: Int,
    val contentLength: Long,
    val inputStream: InputStream
)

object DefaultUpdateNetworkClient : UpdateNetworkClient {
    override fun isNetworkConnected(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val activeNetwork = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (e: Exception) {
            true
        }
    }

    override fun performGet(url: String, headers: Map<String, String>): HttpResponseData {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 12000
            instanceFollowRedirects = true
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        val code = connection.responseCode
        val etag = connection.getHeaderField("ETag")
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.let {
            BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() }
        }.orEmpty()
        return HttpResponseData(statusCode = code, body = body, etag = etag)
    }

    override fun openDownloadStream(url: String): DownloadStreamData {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("User-Agent", "Family-Android-Updater")
        }
        val code = connection.responseCode
        if (code !in 200..299) {
            throw IllegalStateException("تعذر تنزيل ملف التحديث من GitHub (كود الاستجابة: $code).")
        }
        val length = connection.contentLengthLong
        return DownloadStreamData(
            statusCode = code,
            contentLength = length,
            inputStream = BufferedInputStream(connection.inputStream)
        )
    }
}

object GitHubUpdateManager {
    const val OFFICIAL_REPO_SLUG = "mahmoudhindam9-stack/Family"
    const val EXPECTED_PACKAGE_NAME = "com.family.messenger"
    const val OFFICIAL_V1_0_14_CERT_SHA256 =
        "2ab2af72c0fb90737b97e60ee8cb6a7d0ae29672662ef447fb68c59893ccdca1"

    private const val PREFS_NAME = "family_github_update_prefs"
    private const val KEY_GITHUB_REPO = "github_repo_slug"
    private const val KEY_AUTO_CHECK = "auto_check_enabled"
    private const val KEY_LAST_CHECK_TIMESTAMP = "last_auto_check_timestamp"
    private const val KEY_CACHED_ETAG = "cached_release_etag"
    private const val KEY_CACHED_RELEASE_JSON = "cached_release_payload"

    const val AUTO_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L // 6 hours

    @Volatile
    var networkClient: UpdateNetworkClient = DefaultUpdateNetworkClient

    @Volatile
    var archiveInspectorOverride: ((Context, File) -> ApkArchiveMetadata?)? = null

    @Volatile
    var installedCertSha256Override: ((Context) -> Set<String>)? = null

    @Volatile
    var installedVersionOverride: ((Context) -> Pair<String, Long>)? = null

    @Volatile
    var canInstallUnknownAppsOverride: ((Context) -> Boolean)? = null

    @Volatile
    private var hasCheckedInCurrentProcess: Boolean = false

    private val _installStatus = MutableStateFlow<InstallStatus>(InstallStatus.Idle)
    val installStatus: StateFlow<InstallStatus> = _installStatus.asStateFlow()

    fun updateInstallStatus(status: InstallStatus) {
        _installStatus.value = status
    }

    fun resetSessionStateForTesting() {
        hasCheckedInCurrentProcess = false
        _installStatus.value = InstallStatus.Idle
        networkClient = DefaultUpdateNetworkClient
        archiveInspectorOverride = null
        installedCertSha256Override = null
        installedVersionOverride = null
        canInstallUnknownAppsOverride = null
    }

    fun getInstalledVersion(context: Context): Pair<String, Long> {
        installedVersionOverride?.let { return it(context) }
        return try {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            val vName = pkgInfo.versionName ?: "1.0.15"
            val vCode = pkgInfo.longVersionCode
            vName to vCode
        } catch (e: Exception) {
            "1.0.15" to 25L
        }
    }

    fun getInstalledSigningCertSha256(context: Context): Set<String> {
        installedCertSha256Override?.let { return it(context) }
        return try {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES
                )
            }
            extractCertSha256FromPackageInfo(pkgInfo)
        } catch (e: Exception) {
            emptySet()
        }
    }

    fun extractCertSha256FromPackageInfo(pkgInfo: PackageInfo): Set<String> {
        val signatures = mutableListOf<Signature>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo
            if (signingInfo != null) {
                val apkSigners = if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
                if (apkSigners != null) {
                    signatures.addAll(apkSigners)
                }
            }
        }
        @Suppress("DEPRECATION")
        if (signatures.isEmpty() && pkgInfo.signatures != null) {
            signatures.addAll(pkgInfo.signatures!!)
        }
        return signatures.mapNotNull { sig ->
            val bytes = sig.toByteArray()
            if (bytes.isNotEmpty()) sha256Hex(bytes) else null
        }.toSet()
    }

    fun getConfiguredRepo(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_GITHUB_REPO, null)?.trim().orEmpty()
        if (saved.isNotEmpty()) {
            val normalized = normalizeRepoSlug(saved)
            if (normalized.equals(OFFICIAL_REPO_SLUG, ignoreCase = true)) {
                return OFFICIAL_REPO_SLUG
            }
        }
        val buildTimeDefault = try {
            context.getString(R.string.github_repo_default).trim()
        } catch (e: Exception) {
            ""
        }
        val normalizedDefault = normalizeRepoSlug(buildTimeDefault)
        return if (normalizedDefault.isNotEmpty()) normalizedDefault else OFFICIAL_REPO_SLUG
    }

    fun setConfiguredRepo(context: Context, repoInput: String) {
        val clean = normalizeRepoSlug(repoInput).ifBlank { OFFICIAL_REPO_SLUG }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GITHUB_REPO, clean)
            .apply()
    }

    fun isAutoCheckEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_CHECK, true)
    }

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_CHECK, enabled)
            .apply()
    }

    fun shouldPerformStartupCheck(context: Context, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!isAutoCheckEnabled(context)) return false
        if (hasCheckedInCurrentProcess) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastCheck = prefs.getLong(KEY_LAST_CHECK_TIMESTAMP, 0L)
        return (nowMillis - lastCheck) >= AUTO_CHECK_INTERVAL_MS
    }

    fun markStartupCheckCompleted(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        hasCheckedInCurrentProcess = true
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_CHECK_TIMESTAMP, nowMillis)
            .apply()
    }

    fun normalizeRepoSlug(input: String): String {
        var trimmed = input.trim()
        trimmed = trimmed.removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .removeSuffix(".git")
            .trim('/')
        val parts = trimmed.split("/").filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else trimmed
    }

    fun isTrustedDownloadUrl(url: String, repoSlug: String = OFFICIAL_REPO_SLUG): Boolean {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true)) return false
        return try {
            val parsed = URL(cleanUrl)
            val host = parsed.host.lowercase(Locale.US)
            val path = parsed.path
            when (host) {
                "github.com" -> path.startsWith("/$repoSlug/releases/download/", ignoreCase = true)
                "api.github.com" -> path.startsWith("/repos/$repoSlug/releases/assets/", ignoreCase = true)
                "objects.githubusercontent.com",
                "release-assets.githubusercontent.com" -> true
                else -> false
            }
        } catch (e: Exception) {
            false
        }
    }

    fun inferVersionCodeFromTagOrName(versionOrTag: String): Long {
        val clean = versionOrTag.trim().removePrefix("v").removePrefix("V")
        val parts = clean.split(".", "-").mapNotNull { it.toIntOrNull() }
        // In Family's CI numbering: versionName = 1.0.<runNumber>, versionCode = 10 + <runNumber>
        if (parts.size >= 3 && parts[0] == 1 && parts[1] == 0) {
            return 10L + parts[2].toLong()
        }
        return 0L
    }

    fun isUpdateAvailable(
        remoteVersionCode: Long,
        installedVersionCode: Long,
        remoteVersionName: String,
        installedVersionName: String
    ): Boolean {
        if (remoteVersionCode > 0L && installedVersionCode > 0L) {
            return remoteVersionCode > installedVersionCode
        }
        return isRemoteVersionNewer(remoteVersionName, installedVersionName)
    }

    fun isRemoteVersionNewer(remoteTag: String, installedVersionName: String): Boolean {
        val cleanRemote = remoteTag.trim().removePrefix("v").removePrefix("V")
        val cleanInstalled = installedVersionName.trim().removePrefix("v").removePrefix("V")
        if (cleanRemote == cleanInstalled) return false

        val remoteParts = cleanRemote.split(".", "-").mapNotNull { it.toIntOrNull() }
        val localParts = cleanInstalled.split(".", "-").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    suspend fun checkLatestRelease(
        context: Context,
        repoOverride: String? = null,
        forceRefresh: Boolean = true
    ): Result<GitHubReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            if (!networkClient.isNetworkConnected(context)) {
                throw IllegalStateException("لا يتوفر اتصال بالإنترنت حالياً. يرجى التحقق من الشبكة والمحاولة مرة أخرى.")
            }

            val repoSlug = normalizeRepoSlug(repoOverride ?: getConfiguredRepo(context))
                .ifBlank { OFFICIAL_REPO_SLUG }
            require(repoSlug.contains("/") && repoSlug.split("/").size == 2) {
                "يرجى إدخال اسم مستودع GitHub بالصيغة: username/repository"
            }

            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val (installedName, installedCode) = getInstalledVersion(context)
            val apiUrl = "https://api.github.com/repos/$repoSlug/releases/latest"

            val headers = mutableMapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to "Family-Android-Updater"
            )
            val cachedEtag = prefs.getString(KEY_CACHED_ETAG, null)
            val cachedJson = prefs.getString(KEY_CACHED_RELEASE_JSON, null)
            if (!forceRefresh && !cachedEtag.isNullOrBlank() && !cachedJson.isNullOrBlank()) {
                headers["If-None-Match"] = cachedEtag
            }

            val response = networkClient.performGet(apiUrl, headers)
            when (response.statusCode) {
                304 -> {
                    val bodyToParse = cachedJson
                        ?: throw IllegalStateException("تعذر قراءة بيانات الإصدار المخزنة مؤقتاً.")
                    return@runCatching parseReleaseResponse(
                        releaseJsonText = bodyToParse,
                        repoSlug = repoSlug,
                        installedName = installedName,
                        installedCode = installedCode
                    )
                }
                404 -> {
                    throw IllegalStateException("لم يتم العثور على إصدارات منشورة في المستودع الرسمي ($repoSlug).")
                }
                403, 429 -> {
                    throw IllegalStateException("تم تجاوز حد الطلبات لخدمة GitHub مؤقتاً (كود ${response.statusCode}). يرجى المحاولة لاحقاً.")
                }
                !in 200..299 -> {
                    throw IllegalStateException("تعذر الاتصال بخدمة GitHub Releases (كود الاستجابة: ${response.statusCode}).")
                }
            }

            if (response.body.isBlank()) {
                throw IllegalStateException("استجابة فارغة من خدمة GitHub Releases.")
            }

            prefs.edit().apply {
                if (!response.etag.isNullOrBlank()) {
                    putString(KEY_CACHED_ETAG, response.etag)
                }
                putString(KEY_CACHED_RELEASE_JSON, response.body)
                apply()
            }

            parseReleaseResponse(
                releaseJsonText = response.body,
                repoSlug = repoSlug,
                installedName = installedName,
                installedCode = installedCode
            )
        }
    }

    private fun parseReleaseResponse(
        releaseJsonText: String,
        repoSlug: String,
        installedName: String,
        installedCode: Long
    ): GitHubReleaseInfo {
        val json = JSONObject(releaseJsonText)
        val rawTagName = json.optString("tag_name", "").ifBlank { "v1.0.0" }
        val releaseTitle = json.optString("name", rawTagName).ifBlank { rawTagName }
        var releaseNotes = json.optString("body", "تحديث جديد لتطبيق Family ❤️")
        var publishedAt = json.optString("published_at", "").take(10)
        val htmlUrl = json.optString("html_url", "https://github.com/$repoSlug/releases")

        var apkUrl = ""
        var apkFileName = "family-latest.apk"
        var apkSha256 = ""
        var releaseJsonAssetUrl = ""

        val assets = json.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "")
                val downloadUrl = asset.optString("browser_download_url", "")
                val digest = asset.optString("digest", "")

                if (name.equals("release.json", ignoreCase = true) && downloadUrl.isNotBlank()) {
                    releaseJsonAssetUrl = downloadUrl
                } else if (name.endsWith(".apk", ignoreCase = true) && downloadUrl.isNotBlank()) {
                    val isPreferredLatest = name.equals("family-latest.apk", ignoreCase = true) ||
                        name.contains("latest", ignoreCase = true)
                    if (apkUrl.isBlank() || isPreferredLatest) {
                        apkUrl = downloadUrl
                        apkFileName = name
                        if (digest.startsWith("sha256:", ignoreCase = true)) {
                            apkSha256 = digest.substringAfter(":").trim().lowercase(Locale.US)
                        }
                    }
                }
            }
        }

        var metadataVersionName = rawTagName.removePrefix("v").removePrefix("V")
        var metadataVersionCode = inferVersionCodeFromTagOrName(rawTagName)
        var metadataTagName = rawTagName

        if (releaseJsonAssetUrl.isNotBlank() && isTrustedDownloadUrl(releaseJsonAssetUrl, repoSlug)) {
            runCatching {
                val metaResp = networkClient.performGet(
                    releaseJsonAssetUrl,
                    mapOf("Accept" to "application/json", "User-Agent" to "Family-Android-Updater")
                )
                if (metaResp.statusCode in 200..299 && metaResp.body.isNotBlank()) {
                    val metaJson = JSONObject(metaResp.body)
                    metadataVersionName = metaJson.optString("versionName", metadataVersionName)
                        .ifBlank { metadataVersionName }
                    val parsedCode = metaJson.optLong("versionCode", 0L)
                    if (parsedCode > 0L) {
                        metadataVersionCode = parsedCode
                    }
                    metadataTagName = metaJson.optString("tagName", metadataTagName)
                        .ifBlank { metadataTagName }
                    val metaPublished = metaJson.optString("publishedAt", "")
                    if (metaPublished.isNotBlank()) {
                        publishedAt = metaPublished.take(10)
                    }
                    val metaFileName = metaJson.optString("apkFileName", "")
                    if (metaFileName.isNotBlank()) {
                        apkFileName = metaFileName
                    }
                    val metaSha = metaJson.optString("apkSha256", "").trim().lowercase(Locale.US)
                    if (metaSha.length == 64) {
                        apkSha256 = metaSha
                    }
                    val metaNotes = metaJson.optString("releaseNotes", "")
                    if (metaNotes.isNotBlank()) {
                        releaseNotes = metaNotes
                    }
                    val metaDownloadUrl = metaJson.optString("downloadUrl", "")
                    if (metaDownloadUrl.isNotBlank() && isTrustedDownloadUrl(metaDownloadUrl, repoSlug)) {
                        apkUrl = metaDownloadUrl
                    }
                }
            }
        }

        if (apkSha256.isBlank()) {
            // Try extracting SHA-256 from release notes if formatted as 64-hex string
            val regex = Regex("\\b([a-fA-F0-9]{64})\\b")
            val match = regex.find(releaseNotes)
            if (match != null) {
                apkSha256 = match.groupValues[1].lowercase(Locale.US)
            }
        }

        val updateAvailable = isUpdateAvailable(
            remoteVersionCode = metadataVersionCode,
            installedVersionCode = installedCode,
            remoteVersionName = metadataVersionName,
            installedVersionName = installedName
        )

        return GitHubReleaseInfo(
            tagName = metadataTagName,
            versionName = metadataVersionName,
            versionCode = metadataVersionCode,
            releaseTitle = releaseTitle,
            releaseNotes = releaseNotes,
            publishedAt = publishedAt,
            htmlUrl = htmlUrl,
            apkFileName = apkFileName,
            apkDownloadUrl = apkUrl,
            apkSha256 = apkSha256,
            isUpdateAvailable = updateAvailable,
            installedVersionName = installedName,
            installedVersionCode = installedCode
        )
    }

    suspend fun downloadAndVerifyApk(
        context: Context,
        releaseInfo: GitHubReleaseInfo,
        onProgress: (Int) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!networkClient.isNetworkConnected(context)) {
                throw IllegalStateException("لا يتوفر اتصال بالإنترنت لتنزيل التحديث.")
            }

            val repoSlug = getConfiguredRepo(context)
            val downloadUrl = releaseInfo.apkDownloadUrl.trim()
            if (downloadUrl.isBlank() || !downloadUrl.endsWith(".apk", ignoreCase = true) && !downloadUrl.contains("/releases/download/", ignoreCase = true)) {
                throw ApkVerificationException("رابط تنزيل ملف APK غير صالح أو غير متوفر في هذا الإصدار.")
            }
            if (!isTrustedDownloadUrl(downloadUrl, repoSlug)) {
                throw ApkVerificationException("تم رفض رابط التنزيل لأنه لا ينتمي إلى مستودع GitHub الرسمي للتطبيق.")
            }

            val updatesDir = File(context.cacheDir, "updates").apply {
                if (!exists()) mkdirs()
            }
            val safeFileName = releaseInfo.apkFileName
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .ifBlank { "family-latest.apk" }
            val tempFile = File(updatesDir, "$safeFileName.part")
            val targetFile = File(updatesDir, safeFileName)

            if (tempFile.exists()) tempFile.delete()

            onProgress(0)
            val streamData = networkClient.openDownloadStream(downloadUrl)
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytesRead = 0L

            try {
                streamData.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            totalBytesRead += read
                            if (streamData.contentLength > 0L) {
                                val pct = ((totalBytesRead * 100L) / streamData.contentLength)
                                    .toInt()
                                    .coerceIn(0, 100)
                                onProgress(pct)
                            }
                        }
                        output.flush()
                    }
                }
            } catch (ce: CancellationException) {
                tempFile.delete()
                throw ce
            } catch (e: Exception) {
                tempFile.delete()
                throw IllegalStateException("انقطع تنزيل ملف التحديث قبل اكتماله: ${e.localizedMessage ?: "خطأ في الشبكة"}")
            }

            if (totalBytesRead <= 0L || !tempFile.exists() || tempFile.length() <= 0L) {
                tempFile.delete()
                throw ApkVerificationException("ملف التحديث الذي تم تنزيله فارغ أو غير مكتمل.")
            }
            if (streamData.contentLength > 0L && totalBytesRead != streamData.contentLength) {
                tempFile.delete()
                throw ApkVerificationException("لم يكتمل تنزيل ملف التحديث بالكامل ($totalBytesRead من ${streamData.contentLength} بايت).")
            }

            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            val expectedSha256 = releaseInfo.apkSha256.trim().lowercase(Locale.US)
            if (expectedSha256.isNotEmpty() && !actualSha256.equals(expectedSha256, ignoreCase = true)) {
                tempFile.delete()
                throw ApkVerificationException(
                    "فشل التحقق من البصمة الرقمية (SHA-256) لملف التحديث. قد يكون الملف تالفاً أو تم تعديله."
                )
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            try {
                verifyDownloadedApkArchive(
                    context = context,
                    apkFile = targetFile,
                    expectedSha256 = expectedSha256,
                    precalculatedSha256 = actualSha256
                )
            } catch (e: Exception) {
                targetFile.delete()
                throw e
            }

            onProgress(100)
            targetFile
        }
    }

    fun verifyDownloadedApkArchive(
        context: Context,
        apkFile: File,
        expectedSha256: String = "",
        precalculatedSha256: String? = null
    ): ApkArchiveMetadata {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            throw ApkVerificationException("ملف التحديث غير موجود أو تالف.")
        }

        val cleanExpectedSha = expectedSha256.trim().lowercase(Locale.US)
        if (cleanExpectedSha.isNotEmpty()) {
            val actualSha = (precalculatedSha256 ?: computeFileSha256(apkFile)).lowercase(Locale.US)
            if (actualSha != cleanExpectedSha) {
                throw ApkVerificationException(
                    "فشل التحقق من البصمة الرقمية (SHA-256) لملف التحديث. قد يكون الملف تالفاً."
                )
            }
        }

        val archiveMeta = inspectApkArchive(context, apkFile)
            ?: throw ApkVerificationException("ملف APK الذي تم تنزيله تالف ولا يمكن قراءة بياناته.")

        if (archiveMeta.packageName != EXPECTED_PACKAGE_NAME) {
            throw ApkVerificationException(
                "اسم الحزمة في ملف التحديث (${archiveMeta.packageName}) لا يطابق تطبيق Family الرسمي ($EXPECTED_PACKAGE_NAME)."
            )
        }

        val (_, installedVersionCode) = getInstalledVersion(context)
        if (archiveMeta.versionCode <= installedVersionCode) {
            throw ApkVerificationException(
                "رقم إصدار ملف التحديث (${archiveMeta.versionCode}) أقدم من أو يساوي الإصدار المثبت حالياً ($installedVersionCode)."
            )
        }

        val installedCerts = getInstalledSigningCertSha256(context)
            .map { it.lowercase(Locale.US) }
            .toSet()
        val archiveCerts = archiveMeta.signingCertSha256
            .map { it.lowercase(Locale.US) }
            .toSet()

        if (archiveCerts.isEmpty()) {
            throw ApkVerificationException("ملف التحديث غير موقّع بشهادة توقيع رقمي صالحة.")
        }

        if (installedCerts.isNotEmpty() && archiveCerts.intersect(installedCerts).isEmpty()) {
            throw ApkVerificationException(
                "شهادة التوقيع الرقمي لملف التحديث لا تطابق شهادة التطبيق المثبت حالياً. لا يمكن التثبيت فوق النسخة الحالية."
            )
        }

        return archiveMeta
    }

    @Suppress("DEPRECATION")
    fun inspectApkArchive(context: Context, apkFile: File): ApkArchiveMetadata? {
        archiveInspectorOverride?.let { return it(context, apkFile) }
        return try {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(flags.toLong())
                )
            } else {
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            } ?: return null

            val certs = extractCertSha256FromPackageInfo(pkgInfo)
            ApkArchiveMetadata(
                packageName = pkgInfo.packageName.orEmpty(),
                versionName = pkgInfo.versionName.orEmpty(),
                versionCode = pkgInfo.longVersionCode,
                signingCertSha256 = certs
            )
        } catch (e: Exception) {
            null
        }
    }

    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(16 * 1024)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    fun canInstallUnknownApps(context: Context): Boolean {
        canInstallUnknownAppsOverride?.let { return it(context) }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                context.packageManager.canRequestPackageInstalls()
            } catch (e: Exception) {
                false
            }
        } else {
            true
        }
    }

    fun createUnknownAppSourcesSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun openUnknownAppSourcesSettings(context: Context) {
        runCatching {
            context.startActivity(createUnknownAppSourcesSettingsIntent(context))
        }
    }

    fun initiateVerifiedApkInstallation(
        context: Context,
        apkFile: File
    ): InstallInitiationResult {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            val msg = "ملف التحديث غير موجود لتثبيته."
            _installStatus.value = InstallStatus.Failed(msg)
            return InstallInitiationResult.Failed(msg)
        }

        if (!canInstallUnknownApps(context)) {
            return InstallInitiationResult.PermissionRequired
        }

        return try {
            val apkUri = resolveApkContentUri(context, apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            _installStatus.value = InstallStatus.PendingUserConfirmation(
                "تم فتح مثبت حزم أندرويد. يرجى الضغط على «تحديث / تثبيت» في نافذة النظام لإكمال التحديث."
            )
            InstallInitiationResult.LaunchedInstaller
        } catch (e: Exception) {
            // Fallback to PackageInstaller Session API if direct FileProvider intent fails
            runCatching {
                launchPackageInstallerSession(context, apkFile)
                _installStatus.value = InstallStatus.PendingUserConfirmation(
                    "تم إرسال التحديث إلى مثبت أندرويد. يرجى تأكيد التثبيت."
                )
                InstallInitiationResult.LaunchedInstaller
            }.getOrElse { err ->
                val msg = "تعذر تشغيل مثبت حزم أندرويد: ${err.localizedMessage ?: e.localizedMessage}"
                _installStatus.value = InstallStatus.Failed(msg)
                InstallInitiationResult.Failed(msg)
            }
        }
    }

    private fun resolveApkContentUri(context: Context, apkFile: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        return try {
            FileProvider.getUriForFile(context, authority, apkFile)
        } catch (e: IllegalArgumentException) {
            runCatching {
                val cacheField = FileProvider::class.java.getDeclaredField("sCache")
                cacheField.isAccessible = true
                (cacheField.get(null) as? MutableMap<*, *>)?.clear()
            }
            FileProvider.getUriForFile(context, authority, apkFile)
        }
    }

    private fun launchPackageInstallerSession(context: Context, apkFile: File) {
        val packageInstaller = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(EXPECTED_PACKAGE_NAME)
        }
        val sessionId = packageInstaller.createSession(params)
        packageInstaller.openSession(sessionId).use { session ->
            session.openWrite("family_update.apk", 0, apkFile.length()).use { out ->
                apkFile.inputStream().use { input ->
                    input.copyTo(out)
                }
                session.fsync(out)
            }
            val callbackIntent = Intent(context, ApkInstallResultReceiver::class.java)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)
            session.commit(pendingIntent.intentSender)
        }
    }
}

class ApkInstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirmIntent)
                    GitHubUpdateManager.updateInstallStatus(
                        InstallStatus.PendingUserConfirmation("يرجى تأكيد تثبيت التحديث في نافذة نظام أندرويد.")
                    )
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                GitHubUpdateManager.updateInstallStatus(InstallStatus.Succeeded)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                GitHubUpdateManager.updateInstallStatus(InstallStatus.CancelledByUser)
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                GitHubUpdateManager.updateInstallStatus(
                    InstallStatus.Failed("فشل التثبيت بسبب تعارض في شهادة التوقيع الرقمي مع النسخة المثبتة.")
                )
            }
            PackageInstaller.STATUS_FAILURE_INVALID -> {
                GitHubUpdateManager.updateInstallStatus(
                    InstallStatus.Failed("ملف APK غير صالح أو غير متوافق مع جهازك.")
                )
            }
            else -> {
                val extraMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                GitHubUpdateManager.updateInstallStatus(
                    InstallStatus.Failed(
                        "تعذر إكمال تثبيت التحديث (كود: $status) ${if (extraMsg.isNotBlank()) "- $extraMsg" else ""}".trim()
                    )
                )
            }
        }
    }
}

@Composable
fun AutoUpdateStartupDialog() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var availableRelease by remember { mutableStateOf<GitHubReleaseInfo?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var verifiedApkFile by remember { mutableStateOf<File?>(null) }
    var needsInstallPermission by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val installStatus by GitHubUpdateManager.installStatus.collectAsState()

    // Resume installation automatically when user returns from Unknown App Sources settings
    DisposableEffect(lifecycleOwner, verifiedApkFile, needsInstallPermission) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && needsInstallPermission && verifiedApkFile != null) {
                if (GitHubUpdateManager.canInstallUnknownApps(context)) {
                    needsInstallPermission = false
                    GitHubUpdateManager.initiateVerifiedApkInstallation(context, verifiedApkFile!!)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        if (GitHubUpdateManager.shouldPerformStartupCheck(context)) {
            GitHubUpdateManager.markStartupCheckCompleted(context)
            GitHubUpdateManager.checkLatestRelease(
                context = context,
                repoOverride = GitHubUpdateManager.OFFICIAL_REPO_SLUG,
                forceRefresh = false
            ).onSuccess { info ->
                if (info.isUpdateAvailable) {
                    availableRelease = info
                }
            }
        }
    }

    val release = availableRelease
    if (release != null) {
        AlertDialog(
            onDismissRequest = {
                if (!isDownloading) {
                    availableRelease = null
                }
            },
            icon = {
                Icon(
                    imageVector = Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = UpdateGreen,
                    modifier = Modifier.size(36.dp)
                )
            },
            title = {
                Text(
                    text = "تحديث جديد متاح (${release.tagName})",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "الإصدار الحالي: v${release.installedVersionName} (بناء #${release.installedVersionCode})\n" +
                            "الإصدار الجديد: v${release.versionName} (بناء #${release.versionCode})",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        color = UpdateGreen.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "✓ يتم تنزيل التحديث والتحقق من البصمة الرقمية (SHA-256) وشهادة التوقيع داخل التطبيق مباشرةً بدون حذف بياناتك.",
                            style = MaterialTheme.typography.bodySmall,
                            color = UpdateGreen,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    if (release.releaseNotes.isNotBlank()) {
                        Text(
                            text = release.releaseNotes.take(280),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (isDownloading) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                progress = { downloadProgress / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("startup_update_progress_bar"),
                                color = UpdateGreen
                            )
                            Text(
                                text = "جاري تنزيل ملف التحديث والتحقق منه... $downloadProgress%",
                                style = MaterialTheme.typography.labelMedium,
                                color = UpdateGreen
                            )
                        }
                    }

                    if (needsInstallPermission) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "يتطلب نظام أندرويد السماح بتثبيت التحديثات من داخل تطبيق Family لإكمال الترقية.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                OutlinedButton(
                                    onClick = { GitHubUpdateManager.openUnknownAppSourcesSettings(context) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("open_install_permission_settings_button")
                                ) {
                                    Icon(imageVector = Icons.Default.Settings, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("فتح إعدادات السماح بالتثبيت")
                                }
                            }
                        }
                    }

                    when (val st = installStatus) {
                        is InstallStatus.PendingUserConfirmation -> {
                            Text(
                                text = st.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = UpdateGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        is InstallStatus.CancelledByUser -> {
                            Text(
                                text = "تم إلغاء تثبيت التحديث من قِبل المستخدم. يمكنك إعادة المحاولة في أي وقت.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        is InstallStatus.Failed -> {
                            Text(
                                text = st.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        is InstallStatus.Succeeded -> {
                            Text(
                                text = "تم تثبيت التحديث بنجاح ✓",
                                style = MaterialTheme.typography.bodySmall,
                                color = UpdateGreen,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        else -> {}
                    }

                    if (errorMessage != null) {
                        Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        errorMessage = null
                        GitHubUpdateManager.updateInstallStatus(InstallStatus.Idle)
                        val existingFile = verifiedApkFile
                        if (existingFile != null && existingFile.exists()) {
                            when (val res = GitHubUpdateManager.initiateVerifiedApkInstallation(context, existingFile)) {
                                is InstallInitiationResult.PermissionRequired -> {
                                    needsInstallPermission = true
                                }
                                is InstallInitiationResult.Failed -> {
                                    errorMessage = res.message
                                }
                                is InstallInitiationResult.LaunchedInstaller -> {
                                    needsInstallPermission = false
                                }
                            }
                        } else {
                            isDownloading = true
                            downloadProgress = 0
                            scope.launch {
                                GitHubUpdateManager.downloadAndVerifyApk(
                                    context = context,
                                    releaseInfo = release,
                                    onProgress = { pct -> downloadProgress = pct }
                                ).onSuccess { apkFile ->
                                    isDownloading = false
                                    verifiedApkFile = apkFile
                                    when (val res = GitHubUpdateManager.initiateVerifiedApkInstallation(context, apkFile)) {
                                        is InstallInitiationResult.PermissionRequired -> {
                                            needsInstallPermission = true
                                        }
                                        is InstallInitiationResult.Failed -> {
                                            errorMessage = res.message
                                        }
                                        is InstallInitiationResult.LaunchedInstaller -> {
                                            needsInstallPermission = false
                                        }
                                    }
                                }.onFailure { err ->
                                    isDownloading = false
                                    errorMessage = err.localizedMessage ?: "فشل تنزيل التحديث أو التحقق منه."
                                }
                            }
                        }
                    },
                    enabled = !isDownloading,
                    colors = ButtonDefaults.buttonColors(containerColor = UpdateGreen),
                    modifier = Modifier.testTag("startup_update_now_button")
                ) {
                    Icon(imageVector = Icons.Default.CloudDownload, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (verifiedApkFile != null) "تثبيت التحديث الآن" else "تحديث الآن")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { availableRelease = null },
                    enabled = !isDownloading,
                    modifier = Modifier.testTag("startup_update_later_button")
                ) {
                    Text("لاحقاً")
                }
            }
        )
    }
}

@Composable
fun GitHubReleaseUpdateCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val (installedName, installedCode) = remember { GitHubUpdateManager.getInstalledVersion(context) }

    var autoCheckEnabled by remember { mutableStateOf(GitHubUpdateManager.isAutoCheckEnabled(context)) }
    var isChecking by remember { mutableStateOf(false) }
    var releaseResult by remember { mutableStateOf<GitHubReleaseInfo?>(null) }
    var checkError by remember { mutableStateOf<String?>(null) }

    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var verifiedApkFile by remember { mutableStateOf<File?>(null) }
    var needsInstallPermission by remember { mutableStateOf(false) }
    var downloadOrVerifyError by remember { mutableStateOf<String?>(null) }
    val installStatus by GitHubUpdateManager.installStatus.collectAsState()

    fun triggerDownloadAndInstall(info: GitHubReleaseInfo) {
        downloadOrVerifyError = null
        GitHubUpdateManager.updateInstallStatus(InstallStatus.Idle)
        isDownloading = true
        downloadProgress = 0
        scope.launch {
            GitHubUpdateManager.downloadAndVerifyApk(
                context = context,
                releaseInfo = info,
                onProgress = { pct -> downloadProgress = pct }
            ).onSuccess { apkFile ->
                isDownloading = false
                verifiedApkFile = apkFile
                when (val res = GitHubUpdateManager.initiateVerifiedApkInstallation(context, apkFile)) {
                    is InstallInitiationResult.PermissionRequired -> {
                        needsInstallPermission = true
                    }
                    is InstallInitiationResult.Failed -> {
                        downloadOrVerifyError = res.message
                    }
                    is InstallInitiationResult.LaunchedInstaller -> {
                        needsInstallPermission = false
                    }
                }
            }.onFailure { err ->
                isDownloading = false
                downloadOrVerifyError = err.localizedMessage
                    ?: "فشل تنزيل التحديث أو التحقق من سلامته."
            }
        }
    }

    DisposableEffect(lifecycleOwner, verifiedApkFile, needsInstallPermission) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && needsInstallPermission && verifiedApkFile != null) {
                if (GitHubUpdateManager.canInstallUnknownApps(context)) {
                    needsInstallPermission = false
                    GitHubUpdateManager.initiateVerifiedApkInstallation(context, verifiedApkFile!!)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        isChecking = true
        GitHubUpdateManager.checkLatestRelease(
            context = context,
            repoOverride = GitHubUpdateManager.OFFICIAL_REPO_SLUG,
            forceRefresh = false
        ).onSuccess { releaseResult = it }
        isChecking = false
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("github_release_update_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = UpdateGreen.copy(alpha = 0.08f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = UpdateGreen,
                        modifier = Modifier.size(32.dp)
                    )
                    Column {
                        Text(
                            text = "تحديثات التطبيق الرسمية (GitHub Releases)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = UpdateGreen
                        )
                        Text(
                            text = "الإصدار المثبت حالياً: v$installedName (بناء #$installedCode)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "المستودع الرسمي: ${GitHubUpdateManager.OFFICIAL_REPO_SLUG}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    color = UpdateGreen,
                    shape = RoundedCornerShape(50)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Verified,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "توقيع موحّد",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "فحص التحديثات تلقائياً عند فتح التطبيق",
                    style = MaterialTheme.typography.bodyMedium
                )
                Switch(
                    checked = autoCheckEnabled,
                    onCheckedChange = {
                        autoCheckEnabled = it
                        GitHubUpdateManager.setAutoCheckEnabled(context, it)
                    },
                    modifier = Modifier.testTag("auto_update_check_switch")
                )
            }

            Button(
                onClick = {
                    checkError = null
                    downloadOrVerifyError = null
                    GitHubUpdateManager.updateInstallStatus(InstallStatus.Idle)
                    isChecking = true
                    scope.launch {
                        GitHubUpdateManager.checkLatestRelease(
                            context = context,
                            repoOverride = GitHubUpdateManager.OFFICIAL_REPO_SLUG,
                            forceRefresh = true
                        ).onSuccess { info ->
                            releaseResult = info
                        }.onFailure { err ->
                            checkError = err.localizedMessage ?: "تعذر التحقق من GitHub Releases"
                        }
                        isChecking = false
                    }
                },
                enabled = !isChecking && !isDownloading,
                colors = ButtonDefaults.buttonColors(containerColor = UpdateGreen),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("check_github_update_button")
            ) {
                if (isChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("جاري فحص التحديثات...")
                } else {
                    Icon(imageVector = Icons.Default.Refresh, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("فحص التحديثات الآن")
                }
            }

            if (checkError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = checkError!!,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.testTag("update_check_error_text")
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                checkError = null
                                isChecking = true
                                scope.launch {
                                    GitHubUpdateManager.checkLatestRelease(
                                        context = context,
                                        repoOverride = GitHubUpdateManager.OFFICIAL_REPO_SLUG,
                                        forceRefresh = true
                                    ).onSuccess { info ->
                                        releaseResult = info
                                    }.onFailure { err ->
                                        checkError = err.localizedMessage ?: "تعذر التحقق من GitHub Releases"
                                    }
                                    isChecking = false
                                }
                            },
                            enabled = !isChecking,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("retry_check_update_button")
                        ) {
                            Icon(imageVector = Icons.Default.Refresh, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("إعادة المحاولة")
                        }
                    }
                }
            }

            releaseResult?.let { info ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (info.isUpdateAvailable) Icons.Default.SystemUpdate else Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = UpdateGreen
                            )
                            Text(
                                text = if (info.isUpdateAvailable) {
                                    "يتوفر تحديث جديد: ${info.tagName} (بناء #${info.versionCode})"
                                } else {
                                    "أنت تستخدم أحدث إصدار منشور (${info.tagName})"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = UpdateGreen,
                                modifier = Modifier.testTag("release_status_title")
                            )
                        }

                        if (info.publishedAt.isNotBlank()) {
                            Text(
                                text = "تاريخ النشر: ${info.publishedAt}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (info.apkSha256.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Security,
                                    contentDescription = null,
                                    tint = UpdateGreen,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "SHA-256: ${info.apkSha256.take(16)}...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (info.releaseNotes.isNotBlank()) {
                            Text(
                                text = info.releaseNotes.take(260),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (isDownloading) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                LinearProgressIndicator(
                                    progress = { downloadProgress / 100f },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("update_download_progress_bar"),
                                    color = UpdateGreen
                                )
                                Text(
                                    text = "جاري تنزيل ملف APK والتحقق من التوقيع... $downloadProgress%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = UpdateGreen
                                )
                            }
                        }

                        if (needsInstallPermission) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "يرجى تفعيل صلاحية «تثبيت التطبيقات غير المعروفة» لتطبيق Family حتى يتمكن نظام أندرويد من تثبيت التحديث.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    OutlinedButton(
                                        onClick = { GitHubUpdateManager.openUnknownAppSourcesSettings(context) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("card_open_install_permission_button")
                                    ) {
                                        Icon(imageVector = Icons.Default.Settings, contentDescription = null)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("فتح إعدادات السماح بالتثبيت")
                                    }
                                }
                            }
                        }

                        if (downloadOrVerifyError != null) {
                            Text(
                                text = downloadOrVerifyError!!,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.testTag("update_download_error_text")
                            )
                        }

                        when (val st = installStatus) {
                            is InstallStatus.PendingUserConfirmation -> {
                                Text(
                                    text = st.message,
                                    color = UpdateGreen,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.testTag("install_pending_confirmation_text")
                                )
                            }
                            is InstallStatus.CancelledByUser -> {
                                Text(
                                    text = "تم إلغاء التثبيت من قِبل المستخدم.",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.testTag("install_cancelled_text")
                                )
                            }
                            is InstallStatus.Failed -> {
                                Text(
                                    text = st.errorMessage,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.testTag("install_failed_text")
                                )
                            }
                            is InstallStatus.Succeeded -> {
                                Text(
                                    text = "تم تثبيت التحديث بنجاح ✓",
                                    color = UpdateGreen,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.testTag("install_succeeded_text")
                                )
                            }
                            else -> {}
                        }

                        val showRetryButton = info.isUpdateAvailable && !isDownloading && (
                            downloadOrVerifyError != null ||
                                installStatus is InstallStatus.Failed ||
                                installStatus is InstallStatus.CancelledByUser
                            )

                        if (showRetryButton) {
                            OutlinedButton(
                                onClick = { triggerDownloadAndInstall(info) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("retry_update_button")
                            ) {
                                Icon(imageVector = Icons.Default.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("إعادة المحاولة")
                            }
                        }

                        if (info.isUpdateAvailable) {
                            Button(
                                onClick = { triggerDownloadAndInstall(info) },
                                enabled = !isDownloading,
                                colors = ButtonDefaults.buttonColors(containerColor = UpdateGreen),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("download_latest_apk_button")
                            ) {
                                Icon(imageVector = Icons.Default.CloudDownload, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("تحديث الآن (${info.tagName})")
                            }
                        }
                    }
                }
            }
        }
    }
}
