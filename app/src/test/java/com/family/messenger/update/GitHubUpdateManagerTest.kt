package com.family.messenger.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GitHubUpdateManagerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("family_github_update_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun normalizeRepoSlug_stripsHttpsGitAndSlashes() {
        assertEquals(
            "mahmoudhindam9-stack/Family",
            GitHubUpdateManager.normalizeRepoSlug("https://github.com/mahmoudhindam9-stack/Family.git/")
        )
        assertEquals(
            "mahmoudhindam9-stack/Family",
            GitHubUpdateManager.normalizeRepoSlug("mahmoudhindam9-stack/Family")
        )
    }

    @Test
    fun configuredRepo_andAutoCheckPreferences_persistAcrossReads() {
        GitHubUpdateManager.setConfiguredRepo(context, "https://github.com/mahmoudhindam9-stack/Family")
        assertEquals("mahmoudhindam9-stack/Family", GitHubUpdateManager.getConfiguredRepo(context))

        assertTrue(GitHubUpdateManager.isAutoCheckEnabled(context))
        GitHubUpdateManager.setAutoCheckEnabled(context, false)
        assertFalse(GitHubUpdateManager.isAutoCheckEnabled(context))
    }

    @Test
    fun isRemoteVersionNewer_comparesSemanticVersionsCorrectly() {
        assertFalse(GitHubUpdateManager.isRemoteVersionNewer("v1.0.14", "1.0.14"))
        assertTrue(GitHubUpdateManager.isRemoteVersionNewer("v1.0.15", "1.0.14"))
        assertFalse(GitHubUpdateManager.isRemoteVersionNewer("v1.0.13", "1.0.14"))
        assertTrue(GitHubUpdateManager.isRemoteVersionNewer("v1.1.0", "1.0.99"))
    }
}
