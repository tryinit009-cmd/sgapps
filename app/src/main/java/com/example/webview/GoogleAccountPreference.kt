package com.example.webview

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import java.util.Locale

/**
 * Mengingat indeks akun Google terakhir yang dibuka pengguna (mis. `/u/3/` atau `?authuser=3`)
 * sehingga saat membuka tautan layanan Google berikutnya tanpa indeks akun, aplikasi otomatis
 * mengarahkan ke akun terakhir yang digunakan — bukan selalu kembali ke akun pertama (`/u/0/`).
 */
object GoogleAccountPreference {
  private const val PREFS_NAME = "sgapps_google_account"
  private const val KEY_LAST_AUTHUSER = "last_google_authuser"
  private const val MAX_AUTHUSER_INDEX = 19

  private val AUTH_PATH_REGEX = Regex("/u/(\\d+)(?:/|$)")
  private val AUTHUSER_QUERY_REGEX = Regex("(?:^|&)authuser=(\\d+)(?:&|$)")

  private val SKIP_REWRITE_HOSTS =
    setOf(
      "accounts.google.com",
      "accounts.youtube.com",
      "oauth2.googleapis.com",
      "apis.google.com",
      "www.googleapis.com",
      "ssl.gstatic.com",
      "www.gstatic.com",
      "fonts.googleapis.com",
      "lh3.googleusercontent.com",
    )

  private val SKIP_PATH_PREFIXES =
    listOf(
      "/_/",
      "/static/",
      "/images/",
      "/api/",
      "/rpc/",
      "/o/oauth2/",
      "/signin/",
      "/logout",
      "/signout",
      "/addsession",
      "/accountchooser",
      "/rotatecookies",
      "/setosid",
      "/checkcookie",
      "/generate_204",
      "/favicon",
      "/manifest",
    )

  @Volatile private var cachedIndex: Int? = null

  fun getLastAuthUser(context: Context): Int {
    cachedIndex?.let { return it }
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val stored = prefs.getInt(KEY_LAST_AUTHUSER, 0).coerceIn(0, MAX_AUTHUSER_INDEX)
    cachedIndex = stored
    return stored
  }

  fun recordFromUrlIfPresent(context: Context, url: String?): Boolean {
    val index = extractAuthUserIndex(url) ?: return false
    val current = getLastAuthUser(context)
    if (index == current) return false
    cachedIndex = index
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putInt(KEY_LAST_AUTHUSER, index)
      .apply()
    runCatching { CookieManager.getInstance().flush() }
    return true
  }

  fun isGoogleWebHost(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    val lower = host.lowercase(Locale.ROOT)
    return lower == "google.com" ||
      lower.endsWith(".google.com") ||
      lower == "youtube.com" ||
      lower.endsWith(".youtube.com")
  }

  fun isEligibleForRewriteHost(host: String?): Boolean {
    if (!isGoogleWebHost(host)) return false
    val lower = host!!.lowercase(Locale.ROOT)
    return lower !in SKIP_REWRITE_HOSTS
  }

  private fun splitUrl(rawUrl: String): UrlParts? {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("https://", ignoreCase = true)) return null
    val afterScheme = trimmed.substring(8)
    val fragmentIdx = afterScheme.indexOf('#')
    val withoutFragment = if (fragmentIdx >= 0) afterScheme.substring(0, fragmentIdx) else afterScheme
    val fragment = if (fragmentIdx >= 0) afterScheme.substring(fragmentIdx + 1) else null

    val queryIdx = withoutFragment.indexOf('?')
    val hostAndPath = if (queryIdx >= 0) withoutFragment.substring(0, queryIdx) else withoutFragment
    val query = if (queryIdx >= 0) withoutFragment.substring(queryIdx + 1) else null

    val slashIdx = hostAndPath.indexOf('/')
    val authority = if (slashIdx >= 0) hostAndPath.substring(0, slashIdx) else hostAndPath
    val path = if (slashIdx >= 0) hostAndPath.substring(slashIdx) else "/"
    val host = authority.substringAfterLast('@').substringBefore(':').lowercase(Locale.ROOT)
    if (host.isBlank()) return null

    return UrlParts(
      baseBeforeQuery = "https://$authority$path",
      host = host,
      path = path,
      query = query,
      fragment = fragment,
    )
  }

  private data class UrlParts(
    val baseBeforeQuery: String,
    val host: String,
    val path: String,
    val query: String?,
    val fragment: String?,
  )

  /**
   * Mengekstrak indeks akun Google (`0..19`) apabila URL secara eksplisit memuat `/u/N/`
   * atau query parameter `authuser=N`. Mengembalikan null jika tidak ada indeks eksplisit
   * atau bila URL merupakan endpoint autentikasi/background.
   */
  fun extractAuthUserIndex(url: String?): Int? {
    if (url.isNullOrBlank()) return null
    val parts = splitUrl(url) ?: return null
    if (!isGoogleWebHost(parts.host)) return null

    val lowerHost = parts.host
    val lowerPath = parts.path.lowercase(Locale.ROOT)
    if (lowerHost == "accounts.google.com" && SKIP_PATH_PREFIXES.any { lowerPath.startsWith(it) }) {
      return null
    }

    // Prioritas 1: path eksplisit /u/{index}/ (paling akurat saat user berpindah akun di Google)
    AUTH_PATH_REGEX.find(parts.path)?.let { match ->
      val idx = match.groupValues[1].toIntOrNull()
      if (idx != null && idx in 0..MAX_AUTHUSER_INDEX) return idx
    }

    // Prioritas 2: query authuser={index} pada layanan Google (bukan accounts.google.com)
    if (lowerHost !in SKIP_REWRITE_HOSTS && !parts.query.isNullOrBlank()) {
      AUTHUSER_QUERY_REGEX.find(parts.query)?.let { match ->
        val idx = match.groupValues[1].toIntOrNull()
        if (idx != null && idx in 0..MAX_AUTHUSER_INDEX) return idx
      }
    }

    return null
  }

  /**
   * Mengembalikan URL Google yang telah dilengkapi `?authuser={preferredIndex}` bila URL
   * tersebut belum memuat indeks akun eksplisit dan aman untuk diarahkan.
   * Mengembalikan null jika URL tidak perlu atau tidak boleh diubah.
   */
  fun applyPreferredAuthUser(url: String?, preferredIndex: Int): String? {
    if (url.isNullOrBlank() || preferredIndex <= 0 || preferredIndex > MAX_AUTHUSER_INDEX) {
      return null
    }
    val parts = splitUrl(url) ?: return null
    if (!isEligibleForRewriteHost(parts.host)) return null

    val lowerPath = parts.path.lowercase(Locale.ROOT)
    if (SKIP_PATH_PREFIXES.any { lowerPath.startsWith(it) }) return null

    // Jangan ubah jika URL sudah memiliki indeks akun eksplisit (/u/N/ atau authuser=N)
    if (AUTH_PATH_REGEX.containsMatchIn(parts.path)) return null
    if (!parts.query.isNullOrBlank() && AUTHUSER_QUERY_REGEX.containsMatchIn(parts.query)) {
      return null
    }

    val newQuery =
      if (parts.query.isNullOrBlank()) {
        "authuser=$preferredIndex"
      } else {
        "${parts.query}&authuser=$preferredIndex"
      }
    val fragmentPart = if (parts.fragment != null) "#${parts.fragment}" else ""
    return "${parts.baseBeforeQuery}?$newQuery$fragmentPart"
  }

  /**
   * Kunci ringkas (host + path) untuk mencegah pengalihan berulang bila sebuah halaman Google
   * menghapus parameter `authuser` tanpa mengarahkan ke `/u/N/`.
   */
  fun rewriteLoopKey(url: String): String? {
    val parts = splitUrl(url) ?: return null
    return parts.baseBeforeQuery.lowercase(Locale.ROOT)
  }

  fun parseSafeHttpsUri(url: String): Uri? = runCatching { Uri.parse(url) }.getOrNull()
}
