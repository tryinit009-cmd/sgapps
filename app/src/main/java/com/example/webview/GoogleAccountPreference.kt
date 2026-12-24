package com.example.webview

import android.content.Context
import android.webkit.CookieManager
import java.util.Locale

enum class GoogleAccountNavigationAction {
  ALLOW_AS_IS,
  ALLOW_AND_SAVE_INDEX,
  REWRITE_TO_PREFERRED,
}

data class GoogleAccountDecision(
  val action: GoogleAccountNavigationAction,
  val targetUrl: String? = null,
  val indexToSave: Int? = null,
  val enterAccountsFlow: Boolean = false,
  val clearAccountsFlow: Boolean = false,
  val markHostRewritten: String? = null,
)

/**
 * Mengingat indeks akun Google terakhir yang dibuka pengguna (mis. `/u/3/` atau `?authuser=3`)
 * sehingga saat membuka layanan Google dari awal aplikasi, akun terakhir dapat dibuka otomatis
 * TANPA PERNAH mengunci atau menghalangi pengguna saat berpindah kembali ke akun pertama (`/u/0/`).
 */
object GoogleAccountPreference {
  private const val PREFS_NAME = "sgapps_google_account"
  private const val KEY_LAST_AUTHUSER = "last_google_authuser"
  private const val MAX_AUTHUSER_INDEX = 19
  const val ACCOUNTS_FLOW_WINDOW_MS = 20_000L

  private val AUTH_PATH_REGEX = Regex("/u/(\\d+)(?:/|$)")
  private val AUTHUSER_QUERY_REGEX = Regex("(?:^|&)authuser=(\\d+)(?:&|$)")

  private val ACCOUNTS_HOSTS = setOf("accounts.google.com", "accounts.youtube.com")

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
      "/generate_24",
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

  fun setLastAuthUser(context: Context, index: Int): Boolean {
    val clamped = index.coerceIn(0, MAX_AUTHUSER_INDEX)
    val current = getLastAuthUser(context)
    if (clamped == current) return false
    cachedIndex = clamped
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putInt(KEY_LAST_AUTHUSER, clamped)
      .apply()
    runCatching { CookieManager.getInstance().flush() }
    return true
  }

  fun recordFromUrlIfPresent(context: Context, url: String?): Int? {
    val index = extractAuthUserIndex(url) ?: return null
    setLastAuthUser(context, index)
    return index
  }

  fun isAccountsHost(url: String?): Boolean {
    val host = splitUrl(url ?: return false)?.host ?: return false
    return host in ACCOUNTS_HOSTS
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

  fun isBareGoogleAppUrl(url: String?): Boolean {
    val parts = splitUrl(url ?: return false) ?: return false
    if (!isEligibleForRewriteHost(parts.host)) return false
    val lowerPath = parts.path.lowercase(Locale.ROOT)
    if (SKIP_PATH_PREFIXES.any { lowerPath.startsWith(it) }) return false
    if (AUTH_PATH_REGEX.containsMatchIn(parts.path)) return false
    if (!parts.query.isNullOrBlank() && AUTHUSER_QUERY_REGEX.containsMatchIn(parts.query)) {
      return false
    }
    return true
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

  fun extractAuthUserIndex(url: String?): Int? {
    if (url.isNullOrBlank()) return null
    val parts = splitUrl(url) ?: return null
    if (!isGoogleWebHost(parts.host)) return null

    val lowerHost = parts.host
    val lowerPath = parts.path.lowercase(Locale.ROOT)
    if (lowerHost in ACCOUNTS_HOSTS && SKIP_PATH_PREFIXES.any { lowerPath.startsWith(it) }) {
      return null
    }

    AUTH_PATH_REGEX.find(parts.path)?.let { match ->
      val idx = match.groupValues[1].toIntOrNull()
      if (idx != null && idx in 0..MAX_AUTHUSER_INDEX) return idx
    }

    if (lowerHost !in SKIP_REWRITE_HOSTS && !parts.query.isNullOrBlank()) {
      AUTHUSER_QUERY_REGEX.find(parts.query)?.let { match ->
        val idx = match.groupValues[1].toIntOrNull()
        if (idx != null && idx in 0..MAX_AUTHUSER_INDEX) return idx
      }
    }

    return null
  }

  fun applyPreferredAuthUser(url: String?, preferredIndex: Int): String? {
    if (url.isNullOrBlank() || preferredIndex <= 0 || preferredIndex > MAX_AUTHUSER_INDEX) {
      return null
    }
    val parts = splitUrl(url) ?: return null
    if (!isEligibleForRewriteHost(parts.host)) return null

    val lowerPath = parts.path.lowercase(Locale.ROOT)
    if (SKIP_PATH_PREFIXES.any { lowerPath.startsWith(it) }) return null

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
   * Menentukan aksi navigasi aman agar:
   * - Membuka layanan Google pertama kali pada sesi baru mengarah ke akun terakhir.
   * - Pergantian akun lewat `accounts.google.com` atau klik akun pertama (`/u/0/` maupun URL
   *   tanpa `/u/N/` dari halaman Google yang sama) SELALU diizinkan dan tidak pernah dipaksa balik.
   */
  fun decideNavigation(
    url: String,
    currentUrl: String?,
    hasUserGesture: Boolean,
    preferredIndex: Int,
    isInAccountsFlow: Boolean,
    alreadyRewrittenHosts: Set<String>,
  ): GoogleAccountDecision {
    val parts = splitUrl(url) ?: return GoogleAccountDecision(GoogleAccountNavigationAction.ALLOW_AS_IS)

    // Masuk ke halaman login / pemilih akun / logout Google -> jangan pernah intersep, buka mode bypass
    if (parts.host in ACCOUNTS_HOSTS) {
      return GoogleAccountDecision(
        action = GoogleAccountNavigationAction.ALLOW_AS_IS,
        enterAccountsFlow = true,
      )
    }

    if (!isEligibleForRewriteHost(parts.host)) {
      return GoogleAccountDecision(GoogleAccountNavigationAction.ALLOW_AS_IS)
    }

    // 1. Jika URL memiliki indeks eksplisit (/u/N/ atau authuser=N), selalu hormati dan simpan nilainya
    val explicitIndex = extractAuthUserIndex(url)
    if (explicitIndex != null) {
      return GoogleAccountDecision(
        action = GoogleAccountNavigationAction.ALLOW_AND_SAVE_INDEX,
        indexToSave = explicitIndex,
        clearAccountsFlow = true,
      )
    }

    val lowerPath = parts.path.lowercase(Locale.ROOT)
    if (SKIP_PATH_PREFIXES.any { lowerPath.startsWith(it) }) {
      return GoogleAccountDecision(GoogleAccountNavigationAction.ALLOW_AS_IS)
    }

    // 2. Jika baru saja melalui alur accounts.google.com (pemilih akun / login / logout),
    //    biarkan URL polos terbuka apa adanya agar akun pertama (/u/0/) selalu bisa diakses!
    if (isInAccountsFlow) {
      return GoogleAccountDecision(
        action = GoogleAccountNavigationAction.ALLOW_AND_SAVE_INDEX,
        indexToSave = 0,
      )
    }

    val currentParts = splitUrl(currentUrl.orEmpty())
    val currentExplicitIndex = extractAuthUserIndex(currentUrl)
    val sameGoogleHost = currentParts != null && currentParts.host == parts.host

    // 3. Jika pengguna sedang berada di akun non-0 pada host yang sama lalu mengetuk tautan polos
    //    (mis. memilih akun pertama yang tidak menyertakan /u/0/), izinkan pindah ke akun 0!
    if (hasUserGesture && sameGoogleHost && currentExplicitIndex != null && currentExplicitIndex > 0) {
      return GoogleAccountDecision(
        action = GoogleAccountNavigationAction.ALLOW_AND_SAVE_INDEX,
        indexToSave = 0,
      )
    }

    // 4. Jika host ini sudah pernah diarahkan dalam sesi ini (atau tidak ada preferensi > 0), jangan paksa ulang
    if (preferredIndex <= 0 || parts.host in alreadyRewrittenHosts) {
      return GoogleAccountDecision(GoogleAccountNavigationAction.ALLOW_AS_IS)
    }

    val rewritten = applyPreferredAuthUser(url, preferredIndex)
      ?: return GoogleAccountDecision(GoogleAccountNavigationAction.ALLOW_AS_IS)

    return GoogleAccountDecision(
      action = GoogleAccountNavigationAction.REWRITE_TO_PREFERRED,
      targetUrl = rewritten,
      markHostRewritten = parts.host,
    )
  }
}
