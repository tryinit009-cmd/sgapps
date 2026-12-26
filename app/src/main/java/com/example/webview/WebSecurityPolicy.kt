package com.example.webview

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import com.example.AppConfig

enum class NavigationDecision {
  ALLOW_IN_WEBVIEW,
  OPEN_EXTERNAL_APP,
  BLOCK_NON_HTTPS,
}

object WebSecurityPolicy {
  private val whatsAppHosts =
    setOf(
      "wa.me",
      "api.whatsapp.com",
      "chat.whatsapp.com",
      "whatsapp.com",
      "www.whatsapp.com",
    )

  private data class ParsedUrlParts(
    val scheme: String,
    val host: String?,
    val port: Int,
  )

  private fun parseUrlParts(rawUrl: String): ParsedUrlParts? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null

    val colonIndex = trimmed.indexOf(':')
    if (colonIndex <= 0) return null

    // Skema tidak boleh mengandung '/', '?', atau '#' sebelum ':'
    val schemePart = trimmed.substring(0, colonIndex)
    if (schemePart.any { it == '/' || it == '?' || it == '#' || it.isWhitespace() }) {
      return null
    }
    val scheme = schemePart.lowercase()
    val afterColon = trimmed.substring(colonIndex + 1)

    if (!afterColon.startsWith("//")) {
      return ParsedUrlParts(scheme = scheme, host = null, port = -1)
    }

    val afterSlashes = afterColon.substring(2)
    val authorityEnd = afterSlashes.indexOfAny(charArrayOf('/', '?', '#')).let { if (it == -1) afterSlashes.length else it }
    val authority = afterSlashes.substring(0, authorityEnd)
    val hostPort = authority.substringAfterLast('@')
    if (hostPort.isEmpty()) {
      return ParsedUrlParts(scheme = scheme, host = null, port = -1)
    }

    val host: String
    val port: Int
    if (hostPort.startsWith("[")) {
      val closeBracket = hostPort.indexOf(']')
      if (closeBracket == -1) return null
      host = hostPort.substring(0, closeBracket + 1).lowercase()
      val rest = hostPort.substring(closeBracket + 1)
      port = if (rest.startsWith(":")) rest.substring(1).toIntOrNull() ?: return null else -1
    } else {
      val portColon = hostPort.indexOf(':')
      if (portColon != -1) {
        host = hostPort.substring(0, portColon).lowercase()
        port = hostPort.substring(portColon + 1).toIntOrNull() ?: return null
      } else {
        host = hostPort.lowercase()
        port = -1
      }
    }

    return ParsedUrlParts(scheme = scheme, host = host.takeIf { it.isNotBlank() }, port = port)
  }

  fun classifyUrl(url: String?): NavigationDecision {
    if (url.isNullOrBlank()) return NavigationDecision.BLOCK_NON_HTTPS
    if (url.trim().equals("about:blank", ignoreCase = true)) return NavigationDecision.ALLOW_IN_WEBVIEW

    val parsed = parseUrlParts(url) ?: return NavigationDecision.BLOCK_NON_HTTPS
    return when (parsed.scheme) {
      "tel", "mailto", "whatsapp" -> NavigationDecision.OPEN_EXTERNAL_APP
      "https" -> {
        if (parsed.host != null && parsed.host in whatsAppHosts) {
          NavigationDecision.OPEN_EXTERNAL_APP
        } else {
          NavigationDecision.ALLOW_IN_WEBVIEW
        }
      }
      else -> NavigationDecision.BLOCK_NON_HTTPS
    }
  }

  fun isHomeDomain(originOrUrl: String?, homeUrl: String = AppConfig.HOME_URL): Boolean {
    if (originOrUrl.isNullOrBlank()) return false
    val target = parseUrlParts(originOrUrl) ?: return false
    val home = parseUrlParts(homeUrl) ?: return false

    if (target.scheme != "https" || home.scheme != "https") return false
    val targetHost = target.host ?: return false
    val homeHost = home.host ?: return false
    if (targetHost != homeHost) return false

    val targetPort = if (target.port == -1) 443 else target.port
    val homePort = if (home.port == -1) 443 else home.port
    return targetPort == homePort
  }

  fun openExternalUri(context: Context, uriString: String): Boolean {
    val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase()
    val intent =
      when (scheme) {
        "tel" -> Intent(Intent.ACTION_DIAL, uri)
        "mailto" -> Intent(Intent.ACTION_SENDTO, uri)
        else -> Intent(Intent.ACTION_VIEW, uri)
      }.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    return try {
      context.startActivity(intent)
      true
    } catch (_: ActivityNotFoundException) {
      false
    } catch (_: SecurityException) {
      false
    }
  }

  /**
   * Membuka URL HTTPS di tab browser penuh (Chrome Custom Tabs bila tersedia, atau browser
   * eksternal bawaan) agar fitur web berat seperti WebCodecs, ekspor MP4, dan ONNX/SharedArrayBuffer
   * berjalan penuh tanpa batasan mesin Android System WebView.
   */
  fun openInBrowserTab(
    context: Context,
    url: String?,
    toolbarColorArgb: Int? = null,
  ): Boolean {
    val cleanUrl = url?.trim().orEmpty()
    if (!cleanUrl.startsWith("https://", ignoreCase = true)) return false
    val uri = runCatching { Uri.parse(cleanUrl) }.getOrNull() ?: return false

    val customTabIntent =
      Intent(Intent.ACTION_VIEW, uri).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        putExtras(
          Bundle().apply {
            putBinder("android.support.customtabs.extra.SESSION", null)
          }
        )
        putExtra("android.support.customtabs.extra.TITLE_VISIBILITY", 1)
        if (toolbarColorArgb != null) {
          putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", toolbarColorArgb)
        }
      }

    return try {
      context.startActivity(customTabIntent)
      true
    } catch (_: Exception) {
      openExternalUri(context, cleanUrl)
    }
  }

  data class EnqueuedDownload(
    val downloadId: Long,
    val fileName: String,
    val mimeType: String?,
  )

  fun enqueueHttpsDownloadInfo(
    context: Context,
    url: String,
    userAgent: String,
    contentDisposition: String?,
    mimeType: String?,
    suggestedFileName: String? = null,
  ): EnqueuedDownload? {
    if (!url.startsWith("https://", ignoreCase = true)) {
      return null
    }
    val fileName =
      DownloadFileNameResolver.resolveFileName(
        url = url,
        contentDisposition = contentDisposition,
        mimeType = mimeType,
        suggestedName = suggestedFileName,
      )
    val resolvedMime =
      DownloadFileNameResolver.mimeTypeForFileName(
        fileName = fileName,
        incomingMimeType = mimeType,
      )
    val request =
      DownloadManager.Request(Uri.parse(url)).apply {
        setMimeType(resolvedMime)
        val cookies = CookieManager.getInstance().getCookie(url)
        if (!cookies.isNullOrBlank()) {
          addRequestHeader("Cookie", cookies)
        }
        if (userAgent.isNotBlank()) {
          addRequestHeader("User-Agent", userAgent)
        }
        setTitle(fileName)
        setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
      }

    return try {
      val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
      val id = downloadManager.enqueue(request)
      EnqueuedDownload(downloadId = id, fileName = fileName, mimeType = resolvedMime)
    } catch (_: Exception) {
      null
    }
  }

  fun enqueueHttpsDownload(
    context: Context,
    url: String,
    userAgent: String,
    contentDisposition: String?,
    mimeType: String?,
  ): String? {
    return enqueueHttpsDownloadInfo(context, url, userAgent, contentDisposition, mimeType)?.fileName
  }
}
