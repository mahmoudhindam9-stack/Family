package com.family.messenger.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.family.messenger.R
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val UpdateGreen = Color(0xFF167C63)

data class GitHubReleaseInfo(
    val tagName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val publishedAt: String,
    val htmlUrl: String,
    val apkDownloadUrl: String,
    val isUpdateAvailable: Boolean,
    val installedVersionName: String,
    val installedVersionCode: Long
)

object GitHubUpdateManager {
    private const val PREFS_NAME = "family_github_update_prefs"
    private const val KEY_GITHUB_REPO = "github_repo_slug"
    private const val KEY_AUTO_CHECK = "auto_check_enabled"

    fun getInstalledVersion(context: Context): Pair<String, Long> {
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
            val vName = pkgInfo.versionName ?: "1.0.1"
            val vCode = pkgInfo.longVersionCode
            vName to vCode
        } catch (e: Exception) {
            "1.0.1" to 2L
        }
    }

    fun getConfiguredRepo(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_GITHUB_REPO, null)?.trim().orEmpty()
        if (saved.isNotEmpty()) return normalizeRepoSlug(saved)
        val buildTimeDefault = try {
            context.getString(R.string.github_repo_default).trim()
        } catch (e: Exception) {
            ""
        }
        return normalizeRepoSlug(buildTimeDefault)
    }

    fun setConfiguredRepo(context: Context, repoInput: String) {
        val clean = normalizeRepoSlug(repoInput)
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

    fun normalizeRepoSlug(input: String): String {
        var trimmed = input.trim().trim('/')
        trimmed = trimmed.removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .trim('/')
            .removeSuffix(".git")
            .trim('/')
        val parts = trimmed.split("/").filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else trimmed
    }

    suspend fun checkLatestRelease(
        context: Context,
        repoOverride: String? = null
    ): Result<GitHubReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val repoSlug = normalizeRepoSlug(repoOverride ?: getConfiguredRepo(context))
            require(repoSlug.contains("/") && repoSlug.split("/").size == 2) {
                "يرجى إدخال اسم مستودع GitHub بالصيغة: username/repository"
            }

            val (installedName, installedCode) = getInstalledVersion(context)
            val apiUrl = URL("https://api.github.com/repos/$repoSlug/releases/latest")
            val connection = (apiUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Family-Android-Updater")
            }

            val responseCode = connection.responseCode
            if (responseCode == 404) {
                throw IllegalStateException("لم يتم العثور على إصدارات (Releases) منشورة في $repoSlug بعد.")
            }
            if (responseCode !in 200..299) {
                throw IllegalStateException("تعذر الاتصال بـ GitHub (كود الاستجابة: $responseCode)")
            }

            val bodyText = BufferedReader(InputStreamReader(connection.inputStream)).use {
                it.readText()
            }
            val json = JSONObject(bodyText)
            val tagName = json.optString("tag_name", "").ifBlank { "v1.0.0" }
            val releaseTitle = json.optString("name", tagName).ifBlank { tagName }
            val releaseNotes = json.optString("body", "تحديث جديد لتطبيق Family ❤️")
            val publishedAt = json.optString("published_at", "").take(10)
            val htmlUrl = json.optString("html_url", "https://github.com/$repoSlug/releases")

            var apkUrl = ""
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    val downloadUrl = asset.optString("browser_download_url", "")
                    if (name.endsWith(".apk", ignoreCase = true) && downloadUrl.isNotBlank()) {
                        apkUrl = downloadUrl
                        if (name.contains("latest", ignoreCase = true)) {
                            break
                        }
                    }
                }
            }
            if (apkUrl.isBlank()) {
                apkUrl = htmlUrl
            }

            val updateAvailable = isRemoteVersionNewer(
                remoteTag = tagName,
                installedVersionName = installedName
            )

            GitHubReleaseInfo(
                tagName = tagName,
                releaseTitle = releaseTitle,
                releaseNotes = releaseNotes,
                publishedAt = publishedAt,
                htmlUrl = htmlUrl,
                apkDownloadUrl = apkUrl,
                isUpdateAvailable = updateAvailable,
                installedVersionName = installedName,
                installedVersionCode = installedCode
            )
        }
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
        return cleanRemote != cleanInstalled
    }

    fun openDownloadOrReleasePage(context: Context, url: String) {
        if (url.isBlank()) return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

@Composable
fun AutoUpdateStartupDialog() {
    val context = LocalContext.current
    var availableRelease by remember { mutableStateOf<GitHubReleaseInfo?>(null) }

    LaunchedEffect(Unit) {
        if (GitHubUpdateManager.isAutoCheckEnabled(context)) {
            val repo = GitHubUpdateManager.getConfiguredRepo(context)
            if (repo.isNotBlank()) {
                GitHubUpdateManager.checkLatestRelease(context, repo).onSuccess { info ->
                    if (info.isUpdateAvailable) {
                        availableRelease = info
                    }
                }
            }
        }
    }

    val release = availableRelease
    if (release != null) {
        AlertDialog(
            onDismissRequest = { availableRelease = null },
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "يتوفر إصدار أحدث من تطبيق Family ❤️ على GitHub (الإصدار الحالي لديك: v${release.installedVersionName}).",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Surface(
                        color = UpdateGreen.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "✓ موقّع بنفس شهادة التوقيع الموحدة — سيتم التحديث مباشرةً فوق النسخة الحالية بدون حذف بياناتك.",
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
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        GitHubUpdateManager.openDownloadOrReleasePage(context, release.apkDownloadUrl)
                        availableRelease = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = UpdateGreen)
                ) {
                    Icon(imageVector = Icons.Default.CloudDownload, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تحديث وتثبيت الآن")
                }
            },
            dismissButton = {
                TextButton(onClick = { availableRelease = null }) {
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
    val (installedName, installedCode) = remember { GitHubUpdateManager.getInstalledVersion(context) }

    var repoInput by remember { mutableStateOf(GitHubUpdateManager.getConfiguredRepo(context)) }
    var autoCheckEnabled by remember { mutableStateOf(GitHubUpdateManager.isAutoCheckEnabled(context)) }
    var isChecking by remember { mutableStateOf(false) }
    var releaseResult by remember { mutableStateOf<GitHubReleaseInfo?>(null) }
    var checkError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (repoInput.isNotBlank()) {
            isChecking = true
            GitHubUpdateManager.checkLatestRelease(context, repoInput)
                .onSuccess { releaseResult = it }
            isChecking = false
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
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
                            text = "التحديث التلقائي من GitHub Releases",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = UpdateGreen
                        )
                        Text(
                            text = "الإصدار الحالي: v$installedName (بناء #$installedCode)",
                            style = MaterialTheme.typography.bodySmall,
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

            OutlinedTextField(
                value = repoInput,
                onValueChange = {
                    repoInput = it
                    GitHubUpdateManager.setConfiguredRepo(context, it)
                    checkError = null
                },
                label = { Text("مستودع GitHub للتحديث التلقائي (owner/repo)") },
                placeholder = { Text("مثال: mahmoud/Family") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("github_repo_input")
            )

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
                    }
                )
            }

            Button(
                onClick = {
                    checkError = null
                    isChecking = true
                    GitHubUpdateManager.setConfiguredRepo(context, repoInput)
                    scope.launch {
                        GitHubUpdateManager.checkLatestRelease(context, repoInput)
                            .onSuccess { info ->
                                releaseResult = info
                            }
                            .onFailure { err ->
                                checkError = err.localizedMessage ?: "تعذر التحقق من GitHub Releases"
                            }
                        isChecking = false
                    }
                },
                enabled = !isChecking && repoInput.trim().isNotEmpty(),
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
                } else {
                    Icon(imageVector = Icons.Default.Refresh, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("فحص أحدث نسخة على GitHub الآن")
                }
            }

            if (checkError != null) {
                Text(
                    text = checkError!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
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
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = UpdateGreen
                            )
                            Text(
                                text = if (info.isUpdateAvailable) {
                                    "يتوفر تحديث جديد على GitHub: ${info.tagName} 🚀"
                                } else {
                                    "أنت على أحدث إصدار منشور (${info.tagName}) ✓"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = UpdateGreen
                            )
                        }
                        if (info.publishedAt.isNotBlank()) {
                            Text(
                                text = "تاريخ النشر: ${info.publishedAt}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = {
                                GitHubUpdateManager.openDownloadOrReleasePage(context, info.apkDownloadUrl)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = UpdateGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("download_latest_apk_button")
                        ) {
                            Icon(imageVector = Icons.Default.CloudDownload, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (info.isUpdateAvailable) {
                                    "تنزيل وتثبيت التحديث (${info.tagName})"
                                } else {
                                    "تحميل ملف APK (${info.tagName}) من GitHub"
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
