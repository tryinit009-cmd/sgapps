package com.example

import com.example.updater.GitHubReleaseAsset
import com.example.updater.GitHubUpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubUpdateCheckerTest {

  @Test
  fun `isConfigured returns true only when owner and repo are non-blank`() {
    assertFalse(GitHubUpdateChecker.isConfigured("", ""))
    assertFalse(GitHubUpdateChecker.isConfigured("user", "  "))
    assertFalse(GitHubUpdateChecker.isConfigured("", "repo"))
    assertTrue(GitHubUpdateChecker.isConfigured("ariakilla", "webapp-android"))
  }

  @Test
  fun `parseVersion handles prefixes and prerelease suffixes`() {
    assertEquals(listOf(1, 2, 3), GitHubUpdateChecker.parseVersion("v1.2.3"))
    assertEquals(listOf(2, 0), GitHubUpdateChecker.parseVersion("V2.0"))
    assertEquals(listOf(1, 0, 5), GitHubUpdateChecker.parseVersion("1.0.5-beta1"))
    assertEquals(emptyList<Int>(), GitHubUpdateChecker.parseVersion(""))
  }

  @Test
  fun `isNewerVersion compares semantic version segments numerically`() {
    assertTrue(GitHubUpdateChecker.isNewerVersion("1.0", "v1.0.1"))
    assertTrue(GitHubUpdateChecker.isNewerVersion("1.0.2", "1.0.10"))
    assertTrue(GitHubUpdateChecker.isNewerVersion("1.9", "2.0"))
    assertFalse(GitHubUpdateChecker.isNewerVersion("1.0", "v1.0.0"))
    assertFalse(GitHubUpdateChecker.isNewerVersion("1.2.0", "1.1.9"))
    assertFalse(GitHubUpdateChecker.isNewerVersion("1.0", "invalid"))
  }

  @Test
  fun `selectApkAssetUrl prefers signed https apk asset`() {
    val assets =
      listOf(
        GitHubReleaseAsset("notes.txt", "https://github.com/u/r/releases/download/v1/notes.txt"),
        GitHubReleaseAsset("app-unsigned.apk", "https://github.com/u/r/releases/download/v1/app-unsigned.apk"),
        GitHubReleaseAsset("SGApps-v1.1.apk", "http://github.com/u/r/releases/download/v1/http.apk"),
        GitHubReleaseAsset("SGApps-v1.1.apk", "https://github.com/u/r/releases/download/v1/SGApps-v1.1.apk"),
      )
    assertEquals(
      "https://github.com/u/r/releases/download/v1/SGApps-v1.1.apk",
      GitHubUpdateChecker.selectApkAssetUrl(assets),
    )

    val httpOnly =
      listOf(GitHubReleaseAsset("app.apk", "http://example.com/app.apk"))
    assertNull(GitHubUpdateChecker.selectApkAssetUrl(httpOnly))
  }

  @Test
  fun `sanitizeReleaseNotes strips github links and boilerplate headers`() {
    val raw =
      """
      ## What's Changed
      * Perbaikan performa scroll by @dev in https://github.com/u/r/pull/12
      * Tampilan update lebih rapi
      **Full Changelog**: https://github.com/u/r/compare/v1.0.1...v1.0.2
      """.trimIndent()
    val cleaned = GitHubUpdateChecker.sanitizeReleaseNotes(raw)
    assertFalse(cleaned.contains("github", ignoreCase = true))
    assertFalse(cleaned.contains("What's Changed", ignoreCase = true))
    assertTrue(cleaned.contains("Perbaikan performa scroll"))
    assertTrue(cleaned.contains("Tampilan update lebih rapi"))
  }
}
