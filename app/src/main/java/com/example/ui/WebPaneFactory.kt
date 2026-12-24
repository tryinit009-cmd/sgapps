package com.example.ui

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Environment
import android.os.Message
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import com.example.R
import com.example.webview.AppWebView
import com.example.webview.DownloadFileNameResolver
import com.example.webview.GoogleAccountNavigationAction
import com.example.webview.GoogleAccountPreference
import com.example.webview.WebDownloadTracker
import com.example.webview.WebSecurityPolicy
import java.io.File
import java.io.FileOutputStream

@SuppressLint("SetJavaScriptEnabled")
internal fun createConfiguredWebView(
  context: Context,
  onUrlIntercepted: (String) -> Boolean,
  onPageStarted: (AppWebView, String?) -> Unit,
  onPageCommitVisible: (AppWebView) -> Unit,
  onPageFinished: (AppWebView) -> Unit,
  onHistoryUpdated: (AppWebView) -> Unit,
  onProgress: (Int) -> Unit,
  onThemeColorChanged: (String?) -> Unit,
  onMainFrameError: (isSsl: Boolean, message: String?, failingUrl: String) -> Unit,
  onRendererGone: (AppWebView, didCrash: Boolean) -> Unit,
  onShowFileChooser: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams?) -> Boolean,
  onCameraPermissionRequested: (PermissionRequest) -> Unit,
  onGeolocationRequested: (String, GeolocationPermissions.Callback) -> Unit,
  onDownload: (AppWebView, url: String, userAgent: String, contentDisposition: String?, mimeType: String?) -> Unit,
  onShowCustomVideoView: (View, WebChromeClient.CustomViewCallback) -> Unit,
  onHideCustomVideoView: () -> Unit,
): AppWebView {
  val webView = AppWebView(context)
  webView.setBackgroundColor(android.graphics.Color.TRANSPARENT)

  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
  }

  CookieManager.getInstance().apply {
    setAcceptCookie(true)
    setAcceptThirdPartyCookies(webView, true)
  }

  webView.settings.apply {
    javaScriptEnabled = true
    domStorageEnabled = true
    @Suppress("DEPRECATION")
    databaseEnabled = true
    loadsImagesAutomatically = true
    useWideViewPort = true
    loadWithOverviewMode = true
    mediaPlaybackRequiresUserGesture = false
    allowFileAccess = false
    allowContentAccess = true
    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    setSupportMultipleWindows(true)
    javaScriptCanOpenWindowsAutomatically = true
    builtInZoomControls = true
    displayZoomControls = false
    cacheMode = WebSettings.LOAD_DEFAULT
  }

  webView.onThemeColorChanged = onThemeColorChanged

  webView.webViewClient =
    object : WebViewClient() {
      private val rewrittenHostsInSession = mutableSetOf<String>()
      private var accountsFlowUntilMs: Long = 0L

      private fun isInAccountsFlow(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        return nowMs < accountsFlowUntilMs
      }

      private fun markAccountsFlow(nowMs: Long = SystemClock.elapsedRealtime()) {
        accountsFlowUntilMs = nowMs + GoogleAccountPreference.ACCOUNTS_FLOW_WINDOW_MS
        rewrittenHostsInSession.clear()
      }

      private fun handleAccountStateOnUrl(url: String?, isFinished: Boolean) {
        if (url.isNullOrBlank()) return
        val now = SystemClock.elapsedRealtime()
        if (GoogleAccountPreference.isAccountsHost(url)) {
          markAccountsFlow(now)
          return
        }
        val explicitIdx = GoogleAccountPreference.recordFromUrlIfPresent(context, url)
        if (explicitIdx != null) {
          accountsFlowUntilMs = 0L
          return
        }
        if (isFinished && isInAccountsFlow(now) && GoogleAccountPreference.isBareGoogleAppUrl(url)) {
          GoogleAccountPreference.setLastAuthUser(context, 0)
        }
      }

      override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val url = request?.url?.toString() ?: return false
        if (onUrlIntercepted(url)) return true
        if (!request.isForMainFrame) return false

        val now = SystemClock.elapsedRealtime()
        val decision =
          GoogleAccountPreference.decideNavigation(
            url = url,
            currentUrl = view?.url,
            hasUserGesture = request.hasGesture(),
            preferredIndex = GoogleAccountPreference.getLastAuthUser(context),
            isInAccountsFlow = isInAccountsFlow(now),
            alreadyRewrittenHosts = rewrittenHostsInSession,
          )

        if (decision.enterAccountsFlow) {
          markAccountsFlow(now)
        } else if (decision.clearAccountsFlow) {
          accountsFlowUntilMs = 0L
        }

        return when (decision.action) {
          GoogleAccountNavigationAction.ALLOW_AS_IS -> false
          GoogleAccountNavigationAction.ALLOW_AND_SAVE_INDEX -> {
            decision.indexToSave?.let { GoogleAccountPreference.setLastAuthUser(context, it) }
            if (decision.indexToSave == 0) {
              rewrittenHostsInSession.clear()
            }
            false
          }
          GoogleAccountNavigationAction.REWRITE_TO_PREFERRED -> {
            val target = decision.targetUrl ?: return false
            decision.markHostRewritten?.let { rewrittenHostsInSession.add(it) }
            view?.loadUrl(target)
            true
          }
        }
      }

      override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        handleAccountStateOnUrl(url, isFinished = false)
        webView.hasPageHelpersInstalled = false
        onPageStarted(webView, url)
      }

      override fun onPageCommitVisible(view: WebView?, url: String?) {
        super.onPageCommitVisible(view, url)
        onPageCommitVisible(webView)
      }

      override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        handleAccountStateOnUrl(url, isFinished = true)
        onPageFinished(webView)
      }

      override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        handleAccountStateOnUrl(url, isFinished = false)
        onHistoryUpdated(webView)
      }

      override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?,
      ) {
        super.onReceivedError(view, request, error)
        if (request?.isForMainFrame == true) {
          onMainFrameError(
            false,
            error?.description?.toString(),
            request.url?.toString().orEmpty(),
          )
        }
      }

      override fun onReceivedSslError(
        view: WebView?,
        handler: SslErrorHandler?,
        error: SslError?,
      ) {
        // Jangan pernah abaikan error SSL!
        handler?.cancel()
        onMainFrameError(true, null, error?.url.orEmpty())
      }

      override fun onRenderProcessGone(
        view: WebView?,
        detail: RenderProcessGoneDetail?,
      ): Boolean {
        val didCrash =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            detail?.didCrash() == true
          } else {
            true
          }
        onRendererGone(webView, didCrash)
        return true
      }
    }

  webView.webChromeClient =
    object : WebChromeClient() {
      override fun onProgressChanged(view: WebView?, newProgress: Int) {
        super.onProgressChanged(view, newProgress)
        if (newProgress >= 85 && !webView.hasPageHelpersInstalled) {
          webView.installPageHelpers()
        }
        onProgress(newProgress)
      }

      override fun onShowFileChooser(
        webView: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: FileChooserParams?,
      ): Boolean {
        if (filePathCallback == null) return false
        return onShowFileChooser(filePathCallback, fileChooserParams)
      }

      override fun onPermissionRequest(request: PermissionRequest?) {
        if (request == null) return
        onCameraPermissionRequested(request)
      }

      override fun onGeolocationPermissionsShowPrompt(
        origin: String?,
        callback: GeolocationPermissions.Callback?,
      ) {
        if (origin == null || callback == null) {
          callback?.invoke(origin, false, false)
          return
        }
        onGeolocationRequested(origin, callback)
      }

      override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?,
      ): Boolean {
        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
        val tempWebView = WebView(context)
        tempWebView.webViewClient =
          object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
              popupView: WebView?,
              request: WebResourceRequest?,
            ): Boolean {
              val targetUrl = request?.url?.toString() ?: return true
              val intercepted = onUrlIntercepted(targetUrl)
              if (!intercepted) {
                val decision =
                  GoogleAccountPreference.decideNavigation(
                    url = targetUrl,
                    currentUrl = webView.url,
                    hasUserGesture = true,
                    preferredIndex = GoogleAccountPreference.getLastAuthUser(context),
                    isInAccountsFlow = false,
                    alreadyRewrittenHosts = emptySet(),
                  )
                val finalUrl =
                  when (decision.action) {
                    GoogleAccountNavigationAction.REWRITE_TO_PREFERRED -> decision.targetUrl ?: targetUrl
                    GoogleAccountNavigationAction.ALLOW_AND_SAVE_INDEX -> {
                      decision.indexToSave?.let { GoogleAccountPreference.setLastAuthUser(context, it) }
                      targetUrl
                    }
                    GoogleAccountNavigationAction.ALLOW_AS_IS -> targetUrl
                  }
                webView.loadUrl(finalUrl)
              }
              popupView?.post { popupView.destroy() }
              return true
            }
          }
        transport.webView = tempWebView
        resultMsg.sendToTarget()
        return true
      }

      override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
        if (view != null && callback != null) {
          onShowCustomVideoView(view, callback)
        }
      }

      override fun onHideCustomView() {
        onHideCustomVideoView()
      }
    }

  webView.onBlobDataReady = { dataUrl, fileName, mimeType ->
    val saved = saveDataUriToDownloads(context, dataUrl, mimeType, fileName)
    if (saved != null) {
      WebDownloadTracker.completeLocalDownload(
        context = context.applicationContext,
        trackingId = null,
        fileName = saved.fileName,
        mimeType = saved.mimeType,
        fileUri = saved.fileUri,
        totalBytes = saved.sizeBytes,
      )
    } else {
      WebDownloadTracker.failLocalDownload(trackingId = null, fileName = fileName)
      Toast.makeText(context, context.getString(R.string.download_failed), Toast.LENGTH_SHORT).show()
    }
  }
  webView.onBlobDownloadFailed = {
    WebDownloadTracker.failLocalDownload(trackingId = null)
    Toast.makeText(context, context.getString(R.string.download_failed), Toast.LENGTH_SHORT).show()
  }

  webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
    onDownload(webView, url, userAgent, contentDisposition, mimeType)
  }

  return webView
}

internal fun extractAcceptedMimeTypes(acceptTypes: Array<String>?): Array<String> {
  if (acceptTypes.isNullOrEmpty()) return arrayOf("*/*")
  val mimeMap = MimeTypeMap.getSingleton()
  val resolved =
    acceptTypes
      .flatMap { it.split(",") }
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .mapNotNull { entry ->
        when {
          entry == "*/*" -> "*/*"
          entry.contains("/") -> entry
          entry.startsWith(".") ->
            mimeMap.getMimeTypeFromExtension(entry.removePrefix(".").lowercase())
          else -> mimeMap.getMimeTypeFromExtension(entry.lowercase())
        }
      }
      .distinct()
  return if (resolved.isEmpty()) arrayOf("*/*") else resolved.toTypedArray()
}

internal fun handleDownloadRequest(
  context: Context,
  webView: AppWebView?,
  url: String,
  userAgent: String,
  contentDisposition: String?,
  mimeType: String?,
  showToast: (String) -> Unit,
  onDownloadStarted: () -> Unit = {},
) {
  val suggestedName = webView?.consumeSuggestedDownloadName(url)

  if (url.startsWith("blob:https://", ignoreCase = true)) {
    val resolvedName =
      DownloadFileNameResolver.resolveFileName(
        url = url,
        contentDisposition = contentDisposition,
        mimeType = mimeType,
        suggestedName = suggestedName,
      )
    val resolvedMime =
      DownloadFileNameResolver.mimeTypeForFileName(
        fileName = resolvedName,
        incomingMimeType = mimeType,
      )
    onDownloadStarted()
    WebDownloadTracker.registerPreparingDownload(
      fileName = resolvedName,
      mimeType = resolvedMime,
    )
    webView?.downloadHttpsBlob(url, resolvedName, resolvedMime)
    return
  }

  if (url.startsWith("data:", ignoreCase = true)) {
    val headerMime =
      url.substringAfter("data:", missingDelimiterValue = "")
        .substringBefore(',', missingDelimiterValue = "")
        .substringBefore(';')
        .takeIf { it.isNotBlank() }
        ?: mimeType
    val resolvedName =
      DownloadFileNameResolver.resolveFileName(
        url = url,
        contentDisposition = contentDisposition,
        mimeType = headerMime,
        suggestedName = suggestedName,
      )
    onDownloadStarted()
    val trackingId =
      WebDownloadTracker.registerPreparingDownload(
        fileName = resolvedName,
        mimeType = DownloadFileNameResolver.mimeTypeForFileName(resolvedName, headerMime),
      )
    val saved = saveDataUriToDownloads(context, url, headerMime, preferredFileName = resolvedName)
    if (saved != null) {
      WebDownloadTracker.completeLocalDownload(
        context = context.applicationContext,
        trackingId = trackingId,
        fileName = saved.fileName,
        mimeType = saved.mimeType,
        fileUri = saved.fileUri,
        totalBytes = saved.sizeBytes,
      )
    } else {
      WebDownloadTracker.failLocalDownload(trackingId = trackingId, fileName = resolvedName)
      showToast(context.getString(R.string.download_failed))
    }
    return
  }

  if (!url.startsWith("https://", ignoreCase = true)) {
    showToast(context.getString(R.string.error_https_only))
    return
  }

  onDownloadStarted()
  val enqueued =
    WebSecurityPolicy.enqueueHttpsDownloadInfo(
      context = context,
      url = url,
      userAgent = userAgent,
      contentDisposition = contentDisposition,
      mimeType = mimeType,
      suggestedFileName = suggestedName,
    )
  if (enqueued != null) {
    WebDownloadTracker.registerHttpsDownload(
      downloadId = enqueued.downloadId,
      fileName = enqueued.fileName,
      mimeType = enqueued.mimeType,
    )
  } else {
    showToast(context.getString(R.string.download_failed))
  }
}

private data class SavedDownloadResult(
  val fileName: String,
  val fileUri: Uri?,
  val mimeType: String,
  val sizeBytes: Long,
)

private fun saveDataUriToDownloads(
  context: Context,
  dataUri: String,
  fallbackMimeType: String?,
  preferredFileName: String? = null,
): SavedDownloadResult? {
  return try {
    val commaIndex = dataUri.indexOf(',')
    if (commaIndex == -1) return null
    val header = dataUri.substring(5, commaIndex)
    val payload = dataUri.substring(commaIndex + 1)
    val isBase64 = header.contains(";base64", ignoreCase = true)
    val rawMime = header.substringBefore(';').ifBlank { fallbackMimeType ?: "application/octet-stream" }
    val fileName =
      DownloadFileNameResolver.resolveFileName(
        url = dataUri,
        contentDisposition = null,
        mimeType = rawMime,
        suggestedName = preferredFileName,
      )
    val mimeType =
      DownloadFileNameResolver.mimeTypeForFileName(
        fileName = fileName,
        incomingMimeType = rawMime,
      )
    val bytes =
      if (isBase64) Base64.decode(payload, Base64.DEFAULT) else Uri.decode(payload).toByteArray()

    var savedUri: Uri? = null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val values =
        ContentValues().apply {
          put(MediaStore.Downloads.DISPLAY_NAME, fileName)
          put(MediaStore.Downloads.MIME_TYPE, mimeType)
          put(MediaStore.Downloads.IS_PENDING, 1)
        }
      val resolver = context.contentResolver
      val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
      resolver.openOutputStream(itemUri)?.use { it.write(bytes) }
      values.clear()
      values.put(MediaStore.Downloads.IS_PENDING, 0)
      resolver.update(itemUri, values, null, null)
      savedUri = itemUri
    } else {
      @Suppress("DEPRECATION")
      val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
      dir.mkdirs()
      FileOutputStream(File(dir, fileName)).use { it.write(bytes) }
    }
    SavedDownloadResult(
      fileName = fileName,
      fileUri = savedUri,
      mimeType = mimeType,
      sizeBytes = bytes.size.toLong(),
    )
  } catch (_: Exception) {
    null
  }
}
