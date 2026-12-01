package com.family.messenger.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GitHubUpdateManagerTest {

    private lateinit var context: Context
    private val sampleApkBytes = "PK\u0003\u0004-Simulated-Signed-Family-APK-Payload-v1.0.15".toByteArray()
    private lateinit var sampleApkSha256: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("family_github_update_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        GitHubUpdateManager.resetSessionStateForTesting()
        sampleApkSha256 = GitHubUpdateManager.sha256Hex(sampleApkBytes)
    }

    @After
    fun tearDown() {
        GitHubUpdateManager.resetSessionStateForTesting()
    }

    private fun buildLatestReleaseApiJson(
        tagName: String = "v1.0.15",
        apkName: String = "family-latest.apk",
        apkUrl: String = "https://github.com/mahmoudhindam9-stack/Family/releases/download/$tagName/$apkName",
        releaseJsonUrl: String? = "https://github.com/mahmoudhindam9-stack/Family/releases/download/$tagName/release.json",
        sha256: String = sampleApkSha256
    ): String {
        val releaseJsonAsset = if (releaseJsonUrl != null) {
            """,
            {
              "name": "release.json",
              "browser_download_url": "$releaseJsonUrl"
            }"""
        } else ""

        return """
        {
          "tag_name": "$tagName",
          "name": "Family $tagName",
          "body": "تحسينات في التحديث التلقائي والمحادثات الفورية",
          "published_at": "2026-12-01T12:00:00Z",
          "html_url": "https://github.com/mahmoudhindam9-stack/Family/releases/tag/$tagName",
          "assets": [
            {
              "name": "$apkName",
              "browser_download_url": "$apkUrl",
              "digest": "sha256:$sha256"
            }$releaseJsonAsset
          ]
        }
        """.trimIndent()
    }

    private fun buildReleaseMetadataJson(
        versionName: String = "1.0.15",
        versionCode: Long = 25L,
        tagName: String = "v1.0.15",
        apkFileName: String = "family-latest.apk",
        apkSha256: String = sampleApkSha256,
        downloadUrl: String = "https://github.com/mahmoudhindam9-stack/Family/releases/download/$tagName/$apkFileName"
    ): String {
        return """
        {
          "versionName": "$versionName",
          "versionCode": $versionCode,
          "tagName": "$tagName",
          "publishedAt": "2026-12-01T12:00:00Z",
          "apkFileName": "$apkFileName",
          "apkSha256": "$apkSha256",
          "releaseNotes": "تحديث رسمي لتطبيق Family",
          "downloadUrl": "$downloadUrl"
        }
        """.trimIndent()
    }

    @Test
    fun scenario01_noNewReleaseExists_whenInstalledVersionIsUpToDate() = runTest {
        GitHubUpdateManager.installedVersionOverride = { "1.0.14" to 24L }
        GitHubUpdateManager.networkClient = object : UpdateNetworkClient {
            override fun isNetworkConnected(context: Context): Boolean = true
            override fun performGet(url: String, headers: Map<String, String>): HttpResponseData {
                return if (url.endsWith("/releases/latest")) {
                    HttpResponseData(
                        statusCode = 200,
                        body = buildLatestReleaseApiJson(tagName = "v1.0.14", releaseJsonUrl = null)
                    )
                } else {
                    HttpResponseData(statusCode = 404, body = "")
                }
            }
            override fun openDownloadStream(url: String): DownloadStreamData =
                throw UnsupportedOperationException()
        }

        val result = GitHubUpdateManager.checkLatestRelease(context)
        assertTrue(result.isSuccess)
        val info = result.getOrThrow()
        assertEquals("v1.0.14", info.tagName)
        assertEquals(24L, info.versionCode)
        assertFalse("Should not report update when installed versionCode == remote versionCode", info.isUpdateAvailable)
    }

    @Test
    fun scenario02_newStableReleaseAvailable_parsesReleaseJsonAndDetectsUpgrade() = runTest {
        GitHubUpdateManager.installedVersionOverride = { "1.0.14" to 24L }
        GitHubUpdateManager.networkClient = object : UpdateNetworkClient {
            override fun isNetworkConnected(context: Context): Boolean = true
            override fun performGet(url: String, headers: Map<String, String>): HttpResponseData {
                return when {
                    url.endsWith("/releases/latest") -> HttpResponseData(
                        statusCode = 200,
                        body = buildLatestReleaseApiJson(tagName = "v1.0.15"),
                        etag = "\"etag-v1.0.15\""
                    )
                    url.endsWith("/release.json") -> HttpResponseData(
                        statusCode = 200,
                        body = buildReleaseMetadataJson(versionName = "1.0.15", versionCode = 25L, tagName = "v1.0.15")
                    )
                    else -> HttpResponseData(statusCode = 404, body = "")
                }
            }
            override fun openDownloadStream(url: String): DownloadStreamData =
                throw UnsupportedOperationException()
        }

        val result = GitHubUpdateManager.checkLatestRelease(context)
        assertTrue(result.isSuccess)
        val info = result.getOrThrow()
        assertTrue("Expected update available from v1.0.14 (24) to v1.0.15 (25)", info.isUpdateAvailable)
        assertEquals("1.0.15", info.versionName)
        assertEquals(25L, info.versionCode)
        assertEquals(sampleApkSha256, info.apkSha256)
        assertEquals(
            "https://github.com/mahmoudhindam9-stack/Family/releases/download/v1.0.15/family-latest.apk",
            info.apkDownloadUrl
        )
    }

    @Test
    fun scenario03_startupCheckThrottlingAndEtag304Caching() = runTest {
        val now = 1_700_000_000_000L
        assertTrue("Startup check should be allowed initially", GitHubUpdateManager.shouldPerformStartupCheck(context, now))

        GitHubUpdateManager.markStartupCheckCompleted(context, now)
        assertFalse(
            "Startup check must not run twice in the same app session",
            GitHubUpdateManager.shouldPerformStartupCheck(context, now + 1000L)
        )

        // Simulate new process within 6-hour interval
        GitHubUpdateManager.resetSessionStateForTesting()
        assertFalse(
            "Startup check must respect 6-hour interval across restarts",
            GitHubUpdateManager.shouldPerformStartupCheck(context, now + 60_000L)
        )
        assertTrue(
            "Startup check should run after 6-hour interval expires",
            GitHubUpdateManager.shouldPerformStartupCheck(context, now + GitHubUpdateManager.AUTO_CHECK_INTERVAL_MS + 1L)
        )

        // Verify HTTP 304 Not Modified returns cached release info
        GitHubUpdateManager.installedVersionOverride = { "1.0.14" to 24L }
        var sentIfNoneMatch: String? = null
        GitHubUpdateManager.networkClient = object : UpdateNetworkClient {
            var callCount = 0
            override fun isNetworkConnected(context: Context): Boolean = true
            override fun performGet(url: String, headers: Map<String, String>): HttpResponseData {
                callCount++
                sentIfNoneMatch = headers["If-None-Match"]
                return if (callCount == 1) {
                    HttpResponseData(
                        statusCode = 200,
                        body = buildLatestReleaseApiJson(tagName = "v1.0.15", releaseJsonUrl = null),
                        etag = "\"etag-15\""
                    )
                } else {
                    HttpResponseData(statusCode = 304, body = "", etag = "\"etag-15\"")
                }
            }
            override fun openDownloadStream(url: String): DownloadStreamData =
                throw UnsupportedOperationException()
        }

        val first = GitHubUpdateManager.checkLatestRelease(context, forceRefresh = false).getOrThrow()
        assertEquals("v1.0.15", first.tagName)
        val second = GitHubUpdateManager.checkLatestRelease(context, forceRefresh = false).getOrThrow()
        assertEquals("\"etag-15\"", sentIfNoneMatch)
        assertEquals("v1.0.15", second.tagName)
        assertTrue(second.isUpdateAvailable)
    }

    @Test
    fun scenario04_downloadSucceeds_tracksProgressAndVerifiesApk() = runTest {
        GitHubUpdateManager.installedVersionOverride = { "1.0.14" to 24L }
        GitHubUpdateManager.installedCertSha256Override = {
            setOf(GitHubUpdateManager.OFFICIAL_V1_0_14_CERT_SHA256)
        }
        GitHubUpdateManager.archiveInspectorOverride = { _, _ ->
            ApkArchiveMetadata(
                packageName = "com.family.messenger",
                versionName = "1.0.15",
                versionCode = 25L,
                signingCertSha256 = setOf(GitHubUpdateManager.OFFICIAL_V1_0_14_CERT_SHA256)
            )
        }
        GitHubUpdateManager.networkClient = object : UpdateNetworkClient {
            override fun isNetworkConnected(context: Context): Boolean = true
            override fun performGet(url: String, headers: Map<String, String>): HttpResponseData =
                throw UnsupportedOperationException()
            override fun openDownloadStream(url: String): DownloadStreamData {
                return DownloadStreamData(
                    statusCode = 200,
                    contentLength = sampleApkBytes.size.toLong(),
                    inputStream = ByteArrayInputStream(sampleApkBytes)
                )
            }
        }

        val releaseInfo = GitHubReleaseInfo(
            tagName = "v1.0.15",
            versionName = "1.0.15",
            versionCode = 25L,
            releaseTitle = "Family v1.0.15",
            releaseNotes = "Update",
            publishedAt = "2026-12-01",
            htmlUrl = "https://github.com/mahmoudhindam9-stack/Family/releases/tag/v1.0.15",
            apkFileName = "family-latest.apk",
            apkDownloadUrl = "https://github.com/mahmoudhindam9-stack/Family/releases/download/v1.0.15/family-latest.apk",
            apkSha256 = sampleApkSha256,
            isUpdateAvailable = true,
            installedVersionName = "1.0.14",
            installedVersionCode = 24L
        )

        val progressUpdates = mutableListOf<Int>()
        val result = GitHubUpdateManager.downloadAndVerifyApk(context, releaseInfo) { pct ->
            progressUpdates.add(pct)
        }
        assertTrue(result.isSuccess)
        val file = result.getOrThrow()
        assertTrue(file.exists())
        assertEquals(sampleApkBytes.size.toLong(), file.length())
        assertTrue(progressUpdates.contains(0))
        assertTrue(progressUpdates.contains(100))
    }

    @Test
    fun scenario05_downloadFailsOrInterrupted_cleansUpPartialFile() = runTest {
        GitHubUpdateManager.installedVersionOverride = { "1.0.14" to 24L }
        GitHubUpdateManager.networkClient = object : UpdateNetworkClient {
            override fun isNetworkConnected(context: Context): Boolean = true
            override fun performGet(url: String, headers: Map<String, String>): HttpResponseData =
                throw UnsupportedOperationException()
            override fun openDownloadStream(url: String): DownloadStreamData {
                // Return stream that only yields half of declared contentLength
                val truncated = sampleApkBytes.copyOf(10)
                return DownloadStreamData(
                    statusCode = 200,
                    contentLength = sampleApkBytes.size.toLong(),
                    inputStream = ByteArrayInputStream(truncated)
                )
            }
        }

        val releaseInfo = GitHubReleaseInfo(
            tagName = "v1.0.15",
            versionName = "1.0.15",
            versionCode = 25L,
            releaseTitle = "Family v1.0.15",
            releaseNotes = "Update",
            publishedAt = "2026-12-01",
            htmlUrl = "https://github.com/mahmoudhindam9-stack/Family/releases/tag/v1.0.15",
            apkFileName = "interrupted.apk",
            apkDownloadUrl = "https://github.com/mahmoudhindam9-stack/Family/releases/download/v1.0.15/interrupted.apk",
            apkSha256 = sampleApkSha256,
            isUpdateAvailable = true,
            installedVersionName = "1.0.14",
            installedVersionCode = 24L
        )

        val result = GitHubUpdateManager.downloadAndVerifyApk(context, releaseInfo)
        assertTrue(result.isFailure)
        val partFile = File(context.cacheDir, "updates/interrupted.apk.part")
        assertFalse("Partial download file must be cleaned up", partFile.exists())
    }

    @Test
    fun scenario06_incorrectSha256Checksum_isRejectedAndDeleted() = runTest {
        GitHubUpdateManager.installedVersionOverride = { "1.0.14" to 24L }
        GitHubUpdateManager.networkClient = object : UpdateNetworkClient {
            override fun isNetworkConnected(context: Context): Boolean = true
            override fun performGet(url: String, headers: Map<String, String>): HttpResponseData =
                throw UnsupportedOperationException()
            override fun openDownloadStream(url: String): DownloadStreamData {
                return DownloadStreamData(
                    statusCode = 200,
                    contentLength = sampleApkBytes.size.toLong(),
                    inputStream = ByteArrayInputStream(sampleApkBytes)
                )
            }
        }

        val wrongSha = "0000000000000000000000000000000000000000000000000000000000000000"
        val releaseInfo = GitHubReleaseInfo(
            tagName = "v1.0.15",
            versionName = "1.0.15",
            versionCode = 25L,
            releaseTitle = "Family v1.0.15",
            releaseNotes = "Update",
            publishedAt = "2026-12-01",
            htmlUrl = "https://github.com/mahmoudhindam9-stack/Family/releases/tag/v1.0.15",
            apkFileName = "bad-sha.apk",
            apkDownloadUrl = "https://github.com/mahmoudhindam9-stack/Family/releases/download/v1.0.15/bad-sha.apk",
            apkSha256 = wrongSha,
            isUpdateAvailable = true,
            installedVersionName = "1.0.14",
            installedVersionCode = 24L
        )

        val result = GitHubUpdateManager.downloadAndVerifyApk(context, releaseInfo)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("SHA-256") == true)
        assertFalse(File(context.cacheDir, "updates/bad-sha.apk").exists())
    }

    @Test
    fun scenario07_differentSigningCertificate_isRejected() = runTest {
        GitHubUpdateManager.installedVersionOverride = { "1.0.14" to 24L }
        GitHubUpdateManager.installedCertSha256Override = {
            setOf(GitHubUpdateManager.OFFICIAL_V1_0_14_CERT_SHA256)
        }
        GitHubUpdateManager.archiveInspectorOverride = { _, _ ->
            ApkArchiveMetadata(
                packageName = "com.family.messenger",
                versionName = "1.0.15",
                versionCode = 25L,
                signingCertSha256 = setOf("ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff")
            )
        }

        val tempApk = File(context.cacheDir, "mismatched_cert.apk").apply {
            writeBytes(sampleApkBytes)
        }
        val err = runCatching {
            GitHubUpdateManager.verifyDownloadedApkArchive(
                context = context,
                apkFile = tempApk,
                expectedSha256 = sampleApkSha256
            )
        }.exceptionOrNull()

        assertNotNull("Expected certificate mismatch failure", err)
        assertTrue(err!!.message!!.contains("شهادة التوقيع الرقمي"))
        tempApk.delete()
    }

    @Test
    fun scenario08_differentPackageName_isRejected() = runTest {
        GitHubUpdateManager.installedVersionOverride = { "1.0.14" to 24L }
        GitHubUpdateManager.installedCertSha256Override = {
            setOf(GitHubUpdateManager.OFFICIAL_V1_0_14_CERT_SHA256)
        }
        GitHubUpdateManager.archiveInspectorOverride = { _, _ ->
            ApkArchiveMetadata(
                packageName = "com.evil.impersonator",
                versionName = "1.0.15",
                versionCode = 25L,
                signingCertSha256 = setOf(GitHubUpdateManager.OFFICIAL_V1_0_14_CERT_SHA256)
            )
        }

        val tempApk = File(context.cacheDir, "wrong_pkg.apk").apply {
            writeBytes(sampleApkBytes)
        }
        val err = runCatching {
            GitHubUpdateManager.verifyDownloadedApkArchive(
                context = context,
                apkFile = tempApk,
                expectedSha256 = sampleApkSha256
            )
        }.exceptionOrNull()

        assertNotNull("Expected package name mismatch failure", err)
        assertTrue(err!!.message!!.contains("اسم الحزمة"))
        tempApk.delete()
    }

    @Test
    fun scenario09_lowerOrEqualVersionCode_isRejected() = runTest {
        GitHubUpdateManager.installedVersionOverride = { "1.0.14" to 24L }
        GitHubUpdateManager.installedCertSha256Override = {
            setOf(GitHubUpdateManager.OFFICIAL_V1_0_14_CERT_SHA256)
        }
        GitHubUpdateManager.archiveInspectorOverride = { _, _ ->
            ApkArchiveMetadata(
                packageName = "com.family.messenger",
                versionName = "1.0.14",
                versionCode = 24L,
                signingCertSha256 = setOf(GitHubUpdateManager.OFFICIAL_V1_0_14_CERT_SHA256)
            )
        }

        val tempApk = File(context.cacheDir, "downgrade.apk").apply {
            writeBytes(sampleApkBytes)
        }
        val err = runCatching {
            GitHubUpdateManager.verifyDownloadedApkArchive(
                context = context,
                apkFile = tempApk,
                expectedSha256 = sampleApkSha256
            )
        }.exceptionOrNull()

        assertNotNull("Expected versionCode downgrade/same-version rejection", err)
        assertTrue(err!!.message!!.contains("أقدم من أو يساوي"))
        tempApk.delete()
    }

    @Test
    fun scenario10_githubApiReturns404_403_429_returnsClearArabicErrors() = runTest {
        for (code in listOf(404, 403, 429)) {
            GitHubUpdateManager.networkClient = object : UpdateNetworkClient {
                override fun isNetworkConnected(context: Context): Boolean = true
                override fun performGet(url: String, headers: Map<String, String>): HttpResponseData {
                    return HttpResponseData(statusCode = code, body = "{\"message\":\"error\"}")
                }
                override fun openDownloadStream(url: String): DownloadStreamData =
                    throw UnsupportedOperationException()
            }

            val res = GitHubUpdateManager.checkLatestRelease(context, forceRefresh = true)
            assertTrue("Expected failure for HTTP $code", res.isFailure)
            val msg = res.exceptionOrNull()?.message.orEmpty()
            if (code == 404) {
                assertTrue(msg.contains("لم يتم العثور على إصدارات"))
            } else {
                assertTrue(msg.contains("تم تجاوز حد الطلبات"))
            }
        }
    }

    @Test
    fun scenario11_internetConnectionUnavailable_returnsClearArabicError() = runTest {
        GitHubUpdateManager.networkClient = object : UpdateNetworkClient {
            override fun isNetworkConnected(context: Context): Boolean = false
            override fun performGet(url: String, headers: Map<String, String>): HttpResponseData =
                throw UnsupportedOperationException()
            override fun openDownloadStream(url: String): DownloadStreamData =
                throw UnsupportedOperationException()
        }

        val res = GitHubUpdateManager.checkLatestRelease(context)
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()?.message?.contains("لا يتوفر اتصال بالإنترنت") == true)
    }

    @Test
    fun scenario12_installPermissionDisabled_requestsPermissionAndBuildsSettingsIntent() {
        GitHubUpdateManager.canInstallUnknownAppsOverride = { false }
        val dummyApk = File(context.cacheDir, "valid.apk").apply { writeBytes(sampleApkBytes) }

        val result = GitHubUpdateManager.initiateVerifiedApkInstallation(context, dummyApk)
        assertTrue(result is InstallInitiationResult.PermissionRequired)

        val settingsIntent = GitHubUpdateManager.createUnknownAppSourcesSettingsIntent(context)
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, settingsIntent.action)
        assertEquals("package:com.family.messenger", settingsIntent.dataString)
        dummyApk.delete()
    }

    @Test
    fun scenario13_userCancelsInstallation_updatesStatusToCancelled() {
        val receiver = ApkInstallResultReceiver()
        val cancelIntent = Intent().apply {
            putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED)
        }
        receiver.onReceive(context, cancelIntent)
        assertEquals(InstallStatus.CancelledByUser, GitHubUpdateManager.installStatus.value)
    }

    private suspend fun executeV1_0_14_UpgradeFlow() {
        // Simulate existing v1.0.14 (versionCode 24) signed with the official v1.0.14 certificate
        GitHubUpdateManager.installedVersionOverride = { "1.0.14" to 24L }
        GitHubUpdateManager.installedCertSha256Override = {
            setOf(GitHubUpdateManager.OFFICIAL_V1_0_14_CERT_SHA256)
        }
        GitHubUpdateManager.canInstallUnknownAppsOverride = { true }
        GitHubUpdateManager.archiveInspectorOverride = { _, _ ->
            ApkArchiveMetadata(
                packageName = "com.family.messenger",
                versionName = "1.0.15",
                versionCode = 25L,
                signingCertSha256 = setOf(GitHubUpdateManager.OFFICIAL_V1_0_14_CERT_SHA256)
            )
        }
        GitHubUpdateManager.networkClient = object : UpdateNetworkClient {
            override fun isNetworkConnected(context: Context): Boolean = true
            override fun performGet(url: String, headers: Map<String, String>): HttpResponseData {
                return if (url.endsWith("/releases/latest")) {
                    HttpResponseData(statusCode = 200, body = buildLatestReleaseApiJson(tagName = "v1.0.15"))
                } else {
                    HttpResponseData(
                        statusCode = 200,
                        body = buildReleaseMetadataJson(versionName = "1.0.15", versionCode = 25L, tagName = "v1.0.15")
                    )
                }
            }
            override fun openDownloadStream(url: String): DownloadStreamData {
                return DownloadStreamData(
                    statusCode = 200,
                    contentLength = sampleApkBytes.size.toLong(),
                    inputStream = ByteArrayInputStream(sampleApkBytes)
                )
            }
        }

        val releaseInfo = GitHubUpdateManager.checkLatestRelease(context).getOrThrow()
        assertTrue(releaseInfo.isUpdateAvailable)
        assertEquals(24L, releaseInfo.installedVersionCode)
        assertEquals(25L, releaseInfo.versionCode)

        val downloadedApk = GitHubUpdateManager.downloadAndVerifyApk(context, releaseInfo).getOrThrow()
        val installResult = GitHubUpdateManager.initiateVerifiedApkInstallation(context, downloadedApk)
        assertEquals(InstallInitiationResult.LaunchedInstaller, installResult)

        // Verify installer intent was launched with FileProvider URI and read permission
        val appShadow = shadowOf(context as android.app.Application)
        val startedIntent = appShadow.nextStartedActivity
        assertNotNull("Expected Android package installer Activity intent", startedIntent)
        assertEquals(Intent.ACTION_VIEW, startedIntent.action)
        assertEquals("application/vnd.android.package-archive", startedIntent.type)
        assertTrue(
            "Installer URI must use FileProvider content:// scheme",
            startedIntent.dataString?.startsWith("content://com.family.messenger.fileprovider/") == true
        )
        assertTrue(
            "Installer intent must grant temporary read URI permission",
            (startedIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
        )
        assertTrue(
            "Status must be PendingUserConfirmation until Android confirms completion",
            GitHubUpdateManager.installStatus.value is InstallStatus.PendingUserConfirmation
        )
    }

    @Test
    fun scenario14_upgradeOverV1_0_14_versionCode24_launchesAndroidPackageInstaller() = runTest {
        executeV1_0_14_UpgradeFlow()
    }

    @Test
    fun scenario15_existingUserSessionAndPreferencesRemainIntactAcrossUpgradeFlow() = runTest {
        // Store simulated user session preferences
        val sessionPrefs = context.getSharedPreferences("family_user_session", Context.MODE_PRIVATE)
        sessionPrefs.edit()
            .putString("uid", "google-uid-mahmoud")
            .putString("displayName", "محمود هندم")
            .commit()

        GitHubUpdateManager.setAutoCheckEnabled(context, true)
        GitHubUpdateManager.setConfiguredRepo(context, "mahmoudhindam9-stack/Family")

        // Run scenario 14 upgrade flow
        executeV1_0_14_UpgradeFlow()

        // Verify user session data & update preferences are untouched
        assertEquals("google-uid-mahmoud", sessionPrefs.getString("uid", null))
        assertEquals("محمود هندم", sessionPrefs.getString("displayName", null))
        assertTrue(GitHubUpdateManager.isAutoCheckEnabled(context))
        assertEquals("mahmoudhindam9-stack/Family", GitHubUpdateManager.getConfiguredRepo(context))
    }
}
