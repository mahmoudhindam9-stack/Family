package com.family.messenger.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GitHubUpdateManagerTest {

    @Test
    fun parsesReleaseAndCompanionMetadataCorrectly() {
        val githubJson = """
            {
              "tag_name": "v1.0.17",
              "html_url": "https://github.com/mahmoudhindam9-stack/Family/releases/tag/v1.0.17",
              "published_at": "2026-12-01T12:00:00Z",
              "body": "Release body notes",
              "assets": [
                {
                  "name": "Family-v1.0.17.apk",
                  "browser_download_url": "https://example.com/Family-v1.0.17.apk"
                },
                {
                  "name": "family-latest.apk",
                  "browser_download_url": "https://example.com/family-latest.apk",
                  "digest": "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
                }
              ]
            }
        """.trimIndent()

        val metaJson = """
            {
              "versionName": "1.0.17",
              "versionCode": 27,
              "releaseNotes": "تحديث جديد ومهم",
              "apkSha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
            }
        """.trimIndent()

        val info = GitHubUpdateManager.parseReleaseFromGitHubJson(githubJson, metaJson)
        assertNotNull(info)
        assertEquals("v1.0.17", info!!.tagName)
        assertEquals("1.0.17", info.versionName)
        assertEquals(27, info.versionCode)
        assertEquals("family-latest.apk", info.apkFileName)
        assertEquals("https://example.com/family-latest.apk", info.apkDownloadUrl)
        assertEquals("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", info.apkSha256)
        assertEquals("تحديث جديد ومهم", info.releaseNotes)
    }

    @Test
    fun comparesVersionCodesAndSemVerAccurately() {
        assertTrue(GitHubUpdateManager.isNewerRelease("1.0.17", 27, "1.0.16", 26))
        assertFalse(GitHubUpdateManager.isNewerRelease("1.0.16", 26, "1.0.16", 26))
        assertFalse(GitHubUpdateManager.isNewerRelease("1.0.14", 24, "1.0.16", 26))
        assertTrue(GitHubUpdateManager.compareSemVer("1.0.16", "1.0.14") > 0)
        assertEquals(0, GitHubUpdateManager.compareSemVer("v1.0.16", "1.0.16"))
    }

    @Test
    fun computesFileSha256Correctly() {
        val temp = File.createTempFile("family_sha_test", ".bin")
        try {
            temp.writeText("family-release-check")
            val digest = GitHubUpdateManager.computeSha256Hex(temp)
            assertEquals(64, digest.length)
            assertEquals(digest.lowercase(), digest)
        } finally {
            temp.delete()
        }
    }
}
