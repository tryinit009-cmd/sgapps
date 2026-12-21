package com.example.updater

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.AppConfig
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class GitHubReleaseAsset(
  val name: String,
  val downloadUrl: String,
)

data class AppUpdateInfo(
  val tagName: String,
  val versionName: String,
  val releaseNotes: String,
  val apkDownloadUrl: String,
  val releasePageUrl: String,
)

object GitHubUpdateChecker {
  private const val CONNECT_TIMEOUT_MS = 8_000
  private const val READ_TIMEOUT_MS = 8_000
  private const val MAX_NOTES_LENGTH = 800

  fun isConfigured(
    owner: String = AppConfig.GITHUB_OWNER,
    repo: String = AppConfig.GITHUB_REPO,
  ): Boolean {
    return owner.isNotBlank() && repo.isNotBlank()
  }

  /**
   * Mengurai string versi seperti "v1.2.3", "1.2", atau "v2.0.1-beta" menjadi daftar angka.
   */
  fun parseVersion(raw: String): List<Int> {
    val cleaned =
      raw
        .trim()
        .removePrefix("v")
        .removePrefix("V")
        .substringBefore('-')
        .substringBefore('+')
    if (cleaned.isBlank()) return emptyList()
    return cleaned.split('.').mapNotNull { part -> part.trim().toIntOrNull() }
  }

  fun isNewerVersion(currentVersion: String, latestVersion: String): Boolean {
    val current = parseVersion(currentVersion)
    val latest = parseVersion(latestVersion)
    if (latest.isEmpty()) return false
    if (current.isEmpty()) return true

    val maxLen = maxOf(current.size, latest.size)
    for (i in 0 until maxLen) {
      val c = current.getOrElse(i) { 0 }
      val l = latest.getOrElse(i) { 0 }
      if (l != c) return l > c
    }
    return false
  }

  fun selectApkAssetUrl(assets: List<GitHubReleaseAsset>): String? {
    val httpsApks =
      assets.filter {
        it.name.endsWith(".apk", ignoreCase = true) &&
          it.downloadUrl.startsWith("https://", ignoreCase = true)
      }
    if (httpsApks.isEmpty()) return null
    return httpsApks.firstOrNull { !it.name.contains("unsigned", ignoreCase = true) }?.downloadUrl
      ?: httpsApks.first().downloadUrl
  }

  /**
   * Mengurai respons JSON dari endpoint GitHub Releases (`/releases/latest`).
   * Mengembalikan null jika rilis adalah draft/prerelease, tidak ada APK HTTPS,
   * atau versinya tidak lebih baru dari [currentVersion].
   */
  fun parseLatestReleaseJson(json: String, currentVersion: String): AppUpdateInfo? {
    return try {
      val root = JSONObject(json)
      if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) {
        return null
      }

      val tagName = root.optString("tag_name", "").trim()
      if (tagName.isBlank() || !isNewerVersion(currentVersion, tagName)) {
        return null
      }

      val assetsJson = root.optJSONArray("assets")
      val assets = buildList {
        if (assetsJson != null) {
          for (i in 0 until assetsJson.length()) {
            val item = assetsJson.optJSONObject(i) ?: continue
            val name = item.optString("name", "")
            val url = item.optString("browser_download_url", "")
            if (name.isNotBlank() && url.isNotBlank()) {
              add(GitHubReleaseAsset(name = name, downloadUrl = url))
            }
          }
        }
      }

      val apkUrl = selectApkAssetUrl(assets) ?: return null
      val htmlUrl = root.optString("html_url", "").takeIf { it.startsWith("https://", true) }.orEmpty()
      val notes = root.optString("body", "").trim().take(MAX_NOTES_LENGTH)
      val cleanVersion = tagName.removePrefix("v").removePrefix("V")

      AppUpdateInfo(
        tagName = tagName,
        versionName = cleanVersion,
        releaseNotes = notes,
        apkDownloadUrl = apkUrl,
        releasePageUrl = htmlUrl,
      )
    } catch (_: Exception) {
      null
    }
  }

  suspend fun checkForUpdate(
    currentVersion: String,
    owner: String = AppConfig.GITHUB_OWNER,
    repo: String = AppConfig.GITHUB_REPO,
  ): AppUpdateInfo? =
    withContext(Dispatchers.IO) {
      if (!isConfigured(owner, repo)) return@withContext null

      val encodedOwner = Uri.encode(owner.trim())
      val encodedRepo = Uri.encode(repo.trim())
      val endpoint = "https://api.github.com/repos/$encodedOwner/$encodedRepo/releases/latest"

      var connection: HttpURLConnection? = null
      try {
        connection =
          (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "SGApps-Android-Updater")
          }

        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
          return@withContext null
        }

        val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        parseLatestReleaseJson(body, currentVersion)
      } catch (_: Exception) {
        null
      } finally {
        connection?.disconnect()
      }
    }

  /**
   * Membuka tautan unduhan APK HTTPS melalui browser/pengunduh sistem Android
   * tanpa meminta izin berisiko tinggi REQUEST_INSTALL_PACKAGES.
   */
  fun openUpdateDownload(context: Context, apkDownloadUrl: String): Boolean {
    if (!apkDownloadUrl.startsWith("https://", ignoreCase = true)) {
      return false
    }
    val intent =
      Intent(Intent.ACTION_VIEW, Uri.parse(apkDownloadUrl)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    return try {
      context.startActivity(intent)
      true
    } catch (_: ActivityNotFoundException) {
      false
    } catch (_: SecurityException) {
      false
    }
  }
}
