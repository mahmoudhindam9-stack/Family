package com.family.messenger.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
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
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.family.messenger.BuildConfig
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val TAG = "GitHubUpdateManager"
private const val FILE_PROVIDER_AUTHORITY = "com.family.messenger.fileprovider"
private const val DEFAULT_GITHUB_REPO = "mahmoudhindam9-stack/Family"

data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val versionCode: Int,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSha256: String,
    val publishedAt: String,
    val htmlUrl: String
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val release: GitHubReleaseInfo) : UpdateCheckResult
    data class UpToDate(val currentVersionName: String, val currentVersionCode: Int) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

sealed interface ApkInstallStatus {
    data object Idle : ApkInstallStatus
    data class ReadyToInstall(val apkFile: File) : ApkInstallStatus
    data class NeedsUnknownSourcesPermission(val apkFile: File) : ApkInstallStatus
    data class Success(val message: String) : ApkInstallStatus
    data class Failure(val message: String) : ApkInstallStatus
}

object GitHubUpdateManager {

    private val _installStatus = MutableStateFlow<ApkInstallStatus>(ApkInstallStatus.Idle)
    val installStatus: StateFlow<ApkInstallStatus> = _installStatus.asStateFlow()

    fun updateInstallStatus(status: ApkInstallStatus) {
        _installStatus.value = status
    }

    fun getConfiguredRepo(): String {
        return BuildConfig.GITHUB_REPO.trim().ifBlank { DEFAULT_GITHUB_REPO }
    }

    fun parseReleaseFromGitHubJson(
        releaseJsonBody: String,
        metadataJsonBody: String? = null
    ): GitHubReleaseInfo? {
        return try {
            val root = JSONObject(releaseJsonBody)
            val tagName = root.optString("tag_name").trim()
            val htmlUrl = root.optString("html_url").trim()
            val bodyNotes = root.optString("body").trim()
            val publishedAt = root.optString("published_at").trim()
            val assets = root.optJSONArray("assets")

            var apkUrl = ""
            var apkName = ""
            var assetDigestSha256 = ""

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    val url = asset.optString("browser_download_url")
                    val digest = asset.optString("digest")
                    if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                        // Prefer family-latest.apk when multiple APKs exist
                        if (apkUrl.isBlank() || name.equals("family-latest.apk", ignoreCase = true)) {
                            apkUrl = url
                            apkName = name
                            assetDigestSha256 = normalizeSha256(digest)
                        }
                    }
                }
            }

            var metaVersionName = tagName.removePrefix("v").removePrefix("V")
            var metaVersionCode = parseVersionCodeFromTag(tagName)
            var metaNotes = bodyNotes
            var metaSha256 = assetDigestSha256

            if (!metadataJsonBody.isNullOrBlank()) {
                val meta = JSONObject(metadataJsonBody)
                meta.optString("versionName").takeIf { it.isNotBlank() }?.let { metaVersionName = it }
                val code = meta.optInt("versionCode", -1)
                if (code > 0) metaVersionCode = code
                meta.optString("releaseNotes").takeIf { it.isNotBlank() }?.let { metaNotes = it }
                val sha = normalizeSha256(meta.optString("apkSha256"))
                if (sha.length == 64) metaSha256 = sha
                meta.optString("downloadUrl").takeIf { it.isNotBlank() }?.let {
                    if (apkUrl.isBlank()) apkUrl = it
                }
                meta.optString("apkFileName").takeIf { it.isNotBlank() }?.let {
                    if (apkName.isBlank()) apkName = it
                }
            }

            if (tagName.isBlank() || apkUrl.isBlank()) return null

            GitHubReleaseInfo(
                tagName = tagName,
                versionName = metaVersionName.ifBlank { tagName },
                versionCode = metaVersionCode,
                releaseNotes = metaNotes.ifBlank { "تحسينات جديدة واستقرار أعلى لتطبيق Family." },
                apkDownloadUrl = apkUrl,
                apkFileName = apkName.ifBlank { "family-latest.apk" },
                apkSha256 = metaSha256,
                publishedAt = publishedAt,
                htmlUrl = htmlUrl
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse GitHub release JSON", e)
            null
        }
    }

    fun isNewerRelease(
        remoteVersionName: String,
        remoteVersionCode: Int,
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentVersionCode: Int = BuildConfig.VERSION_CODE
    ): Boolean {
        if (remoteVersionCode > 0 && currentVersionCode > 0) {
            if (remoteVersionCode != currentVersionCode) {
                return remoteVersionCode > currentVersionCode
            }
        }
        return compareSemVer(remoteVersionName, currentVersionName) > 0
    }

    fun compareSemVer(remote: String, current: String): Int {
        val rParts = remote.removePrefix("v").removePrefix("V")
            .split(".")
            .map { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val cParts = current.removePrefix("v").removePrefix("V")
            .split(".")
            .map { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val rv = rParts.getOrElse(i) { 0 }
            val cv = cParts.getOrElse(i) { 0 }
            if (rv != cv) return rv.compareTo(cv)
        }
        return 0
    }

    fun normalizeSha256(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim()
            .removePrefix("sha256:")
            .removePrefix("SHA256:")
            .replace(":", "")
            .lowercase()
    }

    private fun parseVersionCodeFromTag(tag: String): Int {
        val clean = tag.removePrefix("v").removePrefix("V")
        val parts = clean.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size == 3) {
            return parts[0] * 10000 + parts[1] * 100 + parts[2]
        }
        return 0
    }

    suspend fun checkForUpdate(
        repo: String = getConfiguredRepo(),
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentVersionCode: Int = BuildConfig.VERSION_CODE
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
            val releaseBody = fetchHttpText(apiUrl)
                ?: return@withContext UpdateCheckResult.Error("تعذر الاتصال بـ GitHub للتحقق من التحديثات")

            // Try to fetch companion release.json asset for exact versionCode & SHA-256
            val root = JSONObject(releaseBody)
            val assets = root.optJSONArray("assets")
            var releaseMetaUrl: String? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    if (asset.optString("name").equals("release.json", ignoreCase = true)) {
                        releaseMetaUrl = asset.optString("browser_download_url")
                        break
                    }
                }
            }
            val metaBody = releaseMetaUrl?.takeIf { it.isNotBlank() }?.let { fetchHttpText(it) }

            val info = parseReleaseFromGitHubJson(releaseBody, metaBody)
                ?: return@withContext UpdateCheckResult.Error("لا يوجد ملف APK متاح في أحدث إصدار على GitHub")

            if (isNewerRelease(info.versionName, info.versionCode, currentVersionName, currentVersionCode)) {
                UpdateCheckResult.UpdateAvailable(info)
            } else {
                UpdateCheckResult.UpToDate(currentVersionName, currentVersionCode)
            }
        } catch (e: Exception) {
            Log.e(TAG, "checkForUpdate failed", e)
            UpdateCheckResult.Error(e.localizedMessage ?: "فشل التحقق من التحديثات")
        }
    }

    suspend fun downloadAndVerifyApk(
        context: Context,
        release: GitHubReleaseInfo,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Clean previous cached APKs
            updatesDir.listFiles()?.forEach { old ->
                if (old.name.endsWith(".apk")) old.delete()
            }
            val apkFile = File(updatesDir, "family_${release.versionName}.apk")

            val conn = (URL(release.apkDownloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Family-Android/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", "application/octet-stream")
            }

            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return@withContext Result.failure(
                    IllegalStateException("فشل تنزيل التحديث (HTTP ${conn.responseCode})")
                )
            }

            val totalBytes = conn.contentLengthLong
            var downloaded = 0L

            conn.inputStream.use { input ->
                FileOutputStream(apkFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0) {
                            onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            conn.disconnect()

            if (!apkFile.exists() || apkFile.length() < 100_000L) {
                apkFile.delete()
                return@withContext Result.failure(IllegalStateException("ملف APK الذي تم تنزيله غير مكتمل"))
            }

            // 1. Verify SHA-256 checksum if provided by release.json or GitHub asset digest
            if (release.apkSha256.length == 64) {
                val actualSha256 = computeSha256Hex(apkFile)
                if (!actualSha256.equals(release.apkSha256, ignoreCase = true)) {
                    apkFile.delete()
                    return@withContext Result.failure(
                        SecurityException("فشل التحقق من بصمة SHA-256 لملف التحديث. تم إلغاء التثبيت حفاظاً على أمانك.")
                    )
                }
            }

            // 2. Validate package name and signing certificate match currently installed app (so upgrade keeps all data)
            val validationError = validateApkPackageAndSignature(context, apkFile)
            if (validationError != null) {
                apkFile.delete()
                return@withContext Result.failure(SecurityException(validationError))
            }

            onProgress(1f)
            Result.success(apkFile)
        } catch (e: Exception) {
            Log.e(TAG, "downloadAndVerifyApk failed", e)
            Result.failure(e)
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): ApkInstallStatus {
        if (!apkFile.exists()) {
            val fail = ApkInstallStatus.Failure("ملف التحديث غير موجود. أعد المحاولة.")
            _installStatus.value = fail
            return fail
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val status = ApkInstallStatus.NeedsUnknownSourcesPermission(apkFile)
            _installStatus.value = status
            try {
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(settingsIntent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to open unknown sources settings", e)
            }
            return status
        }

        return try {
            val contentUri = FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            val status = ApkInstallStatus.ReadyToInstall(apkFile)
            _installStatus.value = status
            status
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch APK installer", e)
            val fail = ApkInstallStatus.Failure(e.localizedMessage ?: "تعذر فتح مثبت التحديثات")
            _installStatus.value = fail
            fail
        }
    }

    fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun validateApkPackageAndSignature(context: Context, apkFile: File): String? {
        return try {
            val pm = context.packageManager
            val archiveInfo: PackageInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNATURES)
            }
            if (archiveInfo == null) {
                return "تعذر قراءة حزمة APK. قد يكون الملف تالفاً."
            }
            if (archiveInfo.packageName != context.packageName) {
                return "معرّف الحزمة غير متطابق (${archiveInfo.packageName}). لا يمكن الترقية فوق التطبيق الحالي."
            }

            val installedCerts = getPackageCertSha256List(context, context.packageName)
            val archiveCerts = extractCertSha256List(archiveInfo)
            if (installedCerts.isNotEmpty() && archiveCerts.isNotEmpty()) {
                val matches = installedCerts.any { it in archiveCerts }
                if (!matches) {
                    return "شهادة التوقيع لا تتطابق مع النسخة المثبتة حالياً. لحماية بياناتك تم إلغاء التثبيت."
                }
            }
            null
        } catch (e: Exception) {
            Log.w(TAG, "Signature check warning: ${e.message}")
            null
        }
    }

    private fun getPackageCertSha256List(context: Context, packageName: String): Set<String> {
        return try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
            }
            extractCertSha256List(info)
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun extractCertSha256List(info: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
                ?: info.signingInfo?.signingCertificateHistory
                ?: emptyArray()
        } else {
            @Suppress("DEPRECATION")
            info.signatures ?: emptyArray()
        }
        return sigs.mapNotNull { sig ->
            try {
                val md = MessageDigest.getInstance("SHA-256")
                md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            } catch (_: Exception) {
                null
            }
        }.toSet()
    }

    private fun fetchHttpText(urlString: String): String? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Family-Android/${BuildConfig.VERSION_NAME}")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }
}

class ApkInstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val status = intent?.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            ?: PackageInstaller.STATUS_FAILURE
        val message = intent?.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent?.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirmIntent)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                GitHubUpdateManager.updateInstallStatus(
                    ApkInstallStatus.Success("تم تثبيت التحديث بنجاح")
                )
            }
            else -> {
                GitHubUpdateManager.updateInstallStatus(
                    ApkInstallStatus.Failure(message.ifBlank { "تعذر إكمال تثبيت التحديث" })
                )
            }
        }
    }
}

@Composable
fun AutoUpdateStartupDialog() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var availableRelease by remember { mutableStateOf<GitHubReleaseInfo?>(null) }
    var dismissed by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var statusError by remember { mutableStateOf<String?>(null) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(Unit) {
        val check = GitHubUpdateManager.checkForUpdate()
        if (check is UpdateCheckResult.UpdateAvailable) {
            availableRelease = check.release
        }
    }

    val release = availableRelease
    if (release == null || dismissed) return

    AlertDialog(
        onDismissRequest = { if (!isDownloading) dismissed = true },
        icon = {
            Icon(
                imageVector = Icons.Default.SystemUpdate,
                contentDescription = null,
                tint = Color(0xFF167C63)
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
                    text = "الإصدار الحالي: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\nالإصدار الجديد: ${release.tagName} (${release.versionCode})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = release.releaseNotes,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (isDownloading) {
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "جاري تنزيل التحديث والتحقق من التوقيع (${(downloadProgress * 100).toInt()}%)...",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (statusError != null) {
                    Text(
                        text = statusError!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isDownloading,
                onClick = {
                    val readyFile = downloadedApk
                    if (readyFile != null && readyFile.exists()) {
                        val res = GitHubUpdateManager.launchApkInstaller(context, readyFile)
                        if (res is ApkInstallStatus.Failure) {
                            statusError = res.message
                        } else if (res is ApkInstallStatus.NeedsUnknownSourcesPermission) {
                            statusError = "يرجى السماح لتطبيق Family بتثبيت التحديثات ثم الضغط على تثبيت مجدداً."
                        }
                        return@Button
                    }

                    statusError = null
                    isDownloading = true
                    downloadProgress = 0f
                    scope.launch {
                        val res = GitHubUpdateManager.downloadAndVerifyApk(
                            context = context,
                            release = release,
                            onProgress = { downloadProgress = it }
                        )
                        isDownloading = false
                        res.onSuccess { file ->
                            downloadedApk = file
                            val installRes = GitHubUpdateManager.launchApkInstaller(context, file)
                            if (installRes is ApkInstallStatus.Failure) {
                                statusError = installRes.message
                            } else if (installRes is ApkInstallStatus.NeedsUnknownSourcesPermission) {
                                statusError = "فعّل إذن تثبيت التطبيقات من هذا المصدر ثم اضغط تثبيت الآن."
                            }
                        }.onFailure { err ->
                            statusError = err.localizedMessage ?: "فشل تنزيل التحديث"
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF167C63))
            ) {
                Text(if (downloadedApk != null) "تثبيت الآن" else "تحديث الآن")
            }
        },
        dismissButton = {
            if (!isDownloading) {
                TextButton(onClick = { dismissed = true }) {
                    Text("لاحقاً")
                }
            }
        }
    )
}

@Composable
fun GitHubReleaseUpdateCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isChecking by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<UpdateCheckResult?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        isChecking = true
        checkResult = GitHubUpdateManager.checkForUpdate()
        isChecking = false
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = Color(0xFF167C63),
                        modifier = Modifier.size(28.dp)
                    )
                    Column {
                        Text(
                            text = "التحديث التلقائي عبر GitHub",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "الإصدار المثبت: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        statusText = null
                        downloadedApk = null
                        scope.launch {
                            isChecking = true
                            checkResult = GitHubUpdateManager.checkForUpdate()
                            isChecking = false
                        }
                    },
                    enabled = !isChecking && !isDownloading,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("check_github_update_button")
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "فحص التحديثات",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("فحص")
                }
            }

            when (val res = checkResult) {
                is UpdateCheckResult.UpToDate -> {
                    Surface(
                        color = Color(0xFF167C63).copy(alpha = 0.1f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Verified,
                                contentDescription = null,
                                tint = Color(0xFF167C63),
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "أنت تستخدم أحدث إصدار متاح من تطبيق Family.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF0E5341),
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
                is UpdateCheckResult.UpdateAvailable -> {
                    val release = res.release
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "إصدار جديد جاهز: ${release.tagName} (Build ${release.versionCode})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = release.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Security,
                                    contentDescription = null,
                                    tint = Color(0xFF167C63),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "تحقق تلقائي من SHA-256 وتوقيع الحزمة قبل التثبيت دون حذف بياناتك.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (isDownloading) {
                                LinearProgressIndicator(
                                    progress = { downloadProgress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "جاري التنزيل والتحقق (${(downloadProgress * 100).toInt()}%)...",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }

                            Button(
                                onClick = {
                                    val cached = downloadedApk
                                    if (cached != null && cached.exists()) {
                                        val installRes = GitHubUpdateManager.launchApkInstaller(context, cached)
                                        statusText = when (installRes) {
                                            is ApkInstallStatus.NeedsUnknownSourcesPermission ->
                                                "يرجى تفعيل إذن تثبيت التطبيقات من هذا المصدر ثم الضغط مجدداً على التثبيت."
                                            is ApkInstallStatus.Failure -> installRes.message
                                            else -> "تم فتح شاشة تثبيت التحديث."
                                        }
                                        return@Button
                                    }
                                    statusText = null
                                    isDownloading = true
                                    downloadProgress = 0f
                                    scope.launch {
                                        val dl = GitHubUpdateManager.downloadAndVerifyApk(
                                            context = context,
                                            release = release,
                                            onProgress = { downloadProgress = it }
                                        )
                                        isDownloading = false
                                        dl.onSuccess { file ->
                                            downloadedApk = file
                                            val installRes = GitHubUpdateManager.launchApkInstaller(context, file)
                                            statusText = when (installRes) {
                                                is ApkInstallStatus.NeedsUnknownSourcesPermission ->
                                                    "تم التحقق من التحديث! فعّل إذن التثبيت ثم اضغط تثبيت الآن."
                                                is ApkInstallStatus.Failure -> installRes.message
                                                else -> "تم التحقق من التحديث وفتح شاشة التثبيت."
                                            }
                                        }.onFailure { err ->
                                            statusText = err.localizedMessage ?: "تعذر تنزيل التحديث"
                                        }
                                    }
                                },
                                enabled = !isDownloading,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF167C63)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("download_install_update_button")
                            ) {
                                Icon(
                                    imageVector = if (downloadedApk != null) Icons.Default.InstallMobile else Icons.Default.CloudDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (downloadedApk != null) "تثبيت التحديث الآن" else "تنزيل وتثبيت ${release.tagName}",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
                is UpdateCheckResult.Error -> {
                    Text(
                        text = res.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                null -> Unit
            }

            if (statusText != null) {
                Text(
                    text = statusText!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF167C63),
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
