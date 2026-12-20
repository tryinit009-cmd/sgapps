package com.example.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Environment
import android.os.Message
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.AppConfig
import com.example.R
import com.example.webview.AppWebView
import com.example.webview.BackAction
import com.example.webview.BackPressController
import com.example.webview.NavigationDecision
import com.example.updater.GitHubUpdateChecker
import com.example.webview.PullToRefreshWebContainer
import com.example.webview.WebSecurityPolicy
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

@Composable
fun WebAppScreen(
  viewModel: WebAppViewModel = viewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val activity = context as? Activity
  val lifecycleOwner = LocalLifecycleOwner.current

  val backPressController = remember { BackPressController() }
  var activeToast by remember { mutableStateOf<Toast?>(null) }

  fun showToast(message: String) {
    activeToast?.cancel()
    activeToast = Toast.makeText(context, message, Toast.LENGTH_SHORT).also { it.show() }
  }

  var webViewRef by remember { mutableStateOf<AppWebView?>(null) }
  var lastRequestedUrl by remember { mutableStateOf(AppConfig.HOME_URL) }
  var lastRendererAutoRecoverMs by remember { mutableLongStateOf(0L) }

  // Fullscreen HTML5 video view state
  var customVideoView by remember { mutableStateOf<View?>(null) }
  var customVideoCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

  // File upload callback state
  var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

  val singleFileLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      pendingFileCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
      pendingFileCallback = null
    }

  val multiFileLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      pendingFileCallback?.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
      pendingFileCallback = null
    }

  // Camera permission state (only for home domain when requested)
  var pendingCameraRequest by remember { mutableStateOf<PermissionRequest?>(null) }

  val cameraPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      val request = pendingCameraRequest
      pendingCameraRequest = null
      if (request != null) {
        if (granted) {
          request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
        } else {
          request.deny()
        }
      }
    }

  // Location permission state (only for home domain when requested)
  var pendingGeoOrigin by remember { mutableStateOf<String?>(null) }
  var pendingGeoCallback by remember { mutableStateOf<GeolocationPermissions.Callback?>(null) }

  val locationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
      val origin = pendingGeoOrigin
      val callback = pendingGeoCallback
      pendingGeoOrigin = null
      pendingGeoCallback = null
      val granted =
        result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
          result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
      if (origin != null && callback != null) {
        callback.invoke(origin, granted, false)
      }
    }

  // Lifecycle synchronization for WebView
  DisposableEffect(lifecycleOwner, webViewRef) {
    val observer = LifecycleEventObserver { _, event ->
      val wv = webViewRef ?: return@LifecycleEventObserver
      when (event) {
        Lifecycle.Event.ON_RESUME -> wv.onResume()
        Lifecycle.Event.ON_PAUSE -> wv.onPause()
        Lifecycle.Event.ON_DESTROY -> {
          pendingFileCallback?.onReceiveValue(null)
          pendingFileCallback = null
          pendingCameraRequest?.deny()
          pendingCameraRequest = null
          pendingGeoCallback?.invoke(pendingGeoOrigin, false, false)
          pendingGeoCallback = null
          wv.stopLoading()
          (wv.parent as? ViewGroup)?.removeView(wv)
          wv.destroy()
          webViewRef = null
        }
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  // Hardware / gesture back handler
  BackHandler {
    val customView = customVideoView
    if (customView != null) {
      customVideoCallback?.onCustomViewHidden()
      customVideoView = null
      customVideoCallback = null
      return@BackHandler
    }

    if (uiState.showExitDialog) {
      viewModel.dismissExitDialog()
      return@BackHandler
    }

    if (uiState.availableUpdate != null) {
      viewModel.dismissUpdateDialog()
      return@BackHandler
    }

    val webView = webViewRef
    val canGoBack = webView?.canGoBack() == true
    when (backPressController.onBackPressed(canGoBack)) {
      BackAction.GoBack -> {
        viewModel.closeMenu()
        webView?.goBack()
      }
      BackAction.ShowExitPrompt -> {
        showToast(context.getString(R.string.press_back_again_to_exit))
      }
      BackAction.ExitApp -> {
        activeToast?.cancel()
        activity?.finish()
      }
    }
  }

  fun reloadCurrentOrHome() {
    val wv = webViewRef
    if (wv == null || uiState.errorState?.requiresWebViewRecreate == true) {
      viewModel.recreateWebViewSession()
      return
    }
    viewModel.onRetryRequested()
    val current = wv.url
    if (current.isNullOrBlank() || current == "about:blank") {
      wv.loadUrl(lastRequestedUrl.ifBlank { AppConfig.HOME_URL })
    } else {
      wv.reload()
    }
  }

  fun loadHome() {
    lastRequestedUrl = AppConfig.HOME_URL
    val wv = webViewRef
    if (wv == null || uiState.errorState?.requiresWebViewRecreate == true) {
      viewModel.recreateWebViewSession()
      return
    }
    viewModel.onRetryRequested()
    wv.loadUrl(AppConfig.HOME_URL)
  }

  Box(
    modifier =
      Modifier
        .fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .windowInsetsPadding(WindowInsets.safeDrawing),
  ) {
    // 1. WebView + PullToRefresh Container (keyed so crashed renderers recreate cleanly)
    key(uiState.webViewSessionKey) {
      AndroidView(
        factory = { ctx ->
          val initialUrl = lastRequestedUrl.ifBlank { AppConfig.HOME_URL }
          val appWebView =
            createConfiguredWebView(
              context = ctx,
            onUrlIntercepted = { url ->
              when (WebSecurityPolicy.classifyUrl(url)) {
                NavigationDecision.ALLOW_IN_WEBVIEW -> false
                NavigationDecision.OPEN_EXTERNAL_APP -> {
                  if (!WebSecurityPolicy.openExternalUri(ctx, url)) {
                    showToast(ctx.getString(R.string.external_app_unavailable))
                  }
                  true
                }
                NavigationDecision.BLOCK_NON_HTTPS -> {
                  showToast(ctx.getString(R.string.error_https_only))
                  true
                }
              }
            },
            onPageStarted = { wv, url ->
              if (!url.isNullOrBlank() && url.startsWith("https://", ignoreCase = true)) {
                lastRequestedUrl = url
              }
              viewModel.onPageStarted(wv.canGoBack(), wv.canGoForward())
            },
            onPageFinished = { wv ->
              if (viewModel.uiState.value.errorState == null) {
                wv.installScrollBoundaryDetector()
              }
              CookieManager.getInstance().flush()
              viewModel.onPageFinished(wv.canGoBack(), wv.canGoForward())
            },
            onHistoryUpdated = { wv ->
              viewModel.onNavigationHistoryChanged(wv.canGoBack(), wv.canGoForward())
            },
            onProgress = { progress -> viewModel.onProgressChanged(progress) },
            onMainFrameError = { isSsl, msg, failingUrl ->
              viewModel.onErrorReceived(isSsl, msg, failingUrl)
            },
            onRendererGone = { crashedWv, didCrash ->
              crashedWv.stopLoading()
              (crashedWv.parent as? ViewGroup)?.removeView(crashedWv)
              crashedWv.destroy()
              if (webViewRef === crashedWv) {
                webViewRef = null
              }
              val now = android.os.SystemClock.elapsedRealtime()
              if (!didCrash && now - lastRendererAutoRecoverMs > 10_000L) {
                lastRendererAutoRecoverMs = now
                viewModel.recreateWebViewSession()
              } else {
                viewModel.onRendererCrashed(
                  message = ctx.getString(R.string.error_renderer_crashed),
                  failingUrl = lastRequestedUrl,
                )
              }
            },
            onShowFileChooser = { callback, params ->
              pendingFileCallback?.onReceiveValue(null)
              pendingFileCallback = callback
              val mimeTypes = extractAcceptedMimeTypes(params?.acceptTypes)
              val allowMultiple = params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
              if (allowMultiple) {
                multiFileLauncher.launch(mimeTypes)
              } else {
                singleFileLauncher.launch(mimeTypes)
              }
              true
            },
            onCameraPermissionRequested = { request ->
              val origin = request.origin?.toString()
              val wantsCamera =
                request.resources?.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) == true
              if (!WebSecurityPolicy.isHomeDomain(origin) || !wantsCamera) {
                request.deny()
              } else {
                val granted =
                  ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                if (granted) {
                  request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                } else {
                  pendingCameraRequest?.deny()
                  pendingCameraRequest = request
                  cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
              }
            },
            onGeolocationRequested = { origin, callback ->
              if (!WebSecurityPolicy.isHomeDomain(origin)) {
                callback.invoke(origin, false, false)
              } else {
                val hasFine =
                  ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                val hasCoarse =
                  ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                if (hasFine || hasCoarse) {
                  callback.invoke(origin, true, false)
                } else {
                  pendingGeoCallback?.invoke(pendingGeoOrigin, false, false)
                  pendingGeoOrigin = origin
                  pendingGeoCallback = callback
                  locationPermissionLauncher.launch(
                    arrayOf(
                      Manifest.permission.ACCESS_COARSE_LOCATION,
                      Manifest.permission.ACCESS_FINE_LOCATION,
                    )
                  )
                }
              }
            },
            onDownload = { url, ua, disposition, mimeType ->
              handleDownloadRequest(ctx, webViewRef, url, ua, disposition, mimeType, ::showToast)
            },
            onShowCustomVideoView = { view, callback ->
              customVideoCallback?.onCustomViewHidden()
              customVideoView = view
              customVideoCallback = callback
            },
            onHideCustomVideoView = {
              customVideoView = null
              customVideoCallback = null
            },
          )

        val container =
          PullToRefreshWebContainer(
            context = ctx,
            webView = appWebView,
            onPullChanged = { pullPx, thresholdPx ->
              viewModel.onPullOffsetChanged(pullPx, thresholdPx)
            },
            onRefreshTriggered = {
              viewModel.onPullRefreshTriggered()
              reloadCurrentOrHome()
            },
          )

        webViewRef = appWebView
        appWebView.loadUrl(initialUrl)
        container
      },
      update = { container ->
        container.isPullEnabled = uiState.errorState == null && !uiState.isSplashVisible
        container.isRefreshing = uiState.isPullRefreshing
      },
      modifier = Modifier.fillMaxSize().testTag("webview_container"),
      )
    }

    // 2. Halaman gagal memuat + tombol "Coba lagi"
    if (uiState.errorState != null) {
      WebErrorScreen(
        errorState = uiState.errorState!!,
        onRetry = { reloadCurrentOrHome() },
        modifier = Modifier.fillMaxSize(),
      )
    }

    // 3. Progress bar di bagian atas
    AnimatedVisibility(
      visible = uiState.isLoading && uiState.progress in 1..99 && !uiState.isSplashVisible,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.align(Alignment.TopCenter),
    ) {
      LinearProgressIndicator(
        progress = { uiState.progress / 100f },
        modifier = Modifier.fillMaxWidth().height(3.dp).testTag("web_progress_bar"),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
      )
    }

    // 4. Indikator Pull-to-Refresh
    val showPullIndicator = uiState.isPullRefreshing || uiState.pullOffsetPx > 6f
    if (showPullIndicator) {
      val indicatorY =
        if (uiState.isPullRefreshing) 18.dp
        else ((uiState.pullOffsetPx / context.resources.displayMetrics.density) * 0.55f).dp
      Surface(
        modifier =
          Modifier
            .align(Alignment.TopCenter)
            .offset { IntOffset(0, indicatorY.roundToPx()) }
            .size(42.dp)
            .alpha(if (uiState.isPullRefreshing) 1f else uiState.pullFraction.coerceIn(0.25f, 1f)),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
      ) {
        Box(contentAlignment = Alignment.Center) {
          if (uiState.isPullRefreshing) {
            CircularProgressIndicator(
              modifier = Modifier.size(20.dp),
              strokeWidth = 2.4.dp,
              color = MaterialTheme.colorScheme.primary,
            )
          } else {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = stringResource(R.string.pull_to_refresh),
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(20.dp).rotate(uiState.pullFraction * 270f),
            )
          }
        }
      }
    }

    // 5. Floating Button + 5 Tombol Menu (Back, Forward, Home, Refresh, Exit)
    if (!uiState.isSplashVisible && customVideoView == null) {
      FloatingNavOverlay(
        isExpanded = uiState.isMenuExpanded,
        canGoBack = uiState.canGoBack,
        canGoForward = uiState.canGoForward,
        onToggleMenu = { viewModel.toggleMenu() },
        onCloseMenu = { viewModel.closeMenu() },
        onBack = {
          val wv = webViewRef
          if (wv != null && wv.canGoBack()) {
            wv.goBack()
          }
        },
        onForward = {
          val wv = webViewRef
          if (wv != null && wv.canGoForward()) {
            wv.goForward()
          }
        },
        onHome = { loadHome() },
        onRefresh = { reloadCurrentOrHome() },
        onExit = { viewModel.requestExitDialog() },
      )
    }

    // 6. Fullscreen Video Overlay (jika web app memutar video layar penuh)
    customVideoView?.let { videoView ->
      AndroidView(
        factory = { ctx ->
          FrameLayout(ctx).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            (videoView.parent as? ViewGroup)?.removeView(videoView)
            addView(
              videoView,
              FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
              ),
            )
          }
        },
        modifier = Modifier.fillMaxSize().background(Color.Black),
      )
    }

    // 7. Konfirmasi Exit
    if (uiState.showExitDialog) {
      ExitConfirmationDialog(
        onConfirmExit = {
          viewModel.dismissExitDialog()
          activity?.finish()
        },
        onDismiss = { viewModel.dismissExitDialog() },
      )
    }

    // 8. Notifikasi Update dari GitHub Releases
    val pendingUpdate = uiState.availableUpdate
    if (!uiState.isSplashVisible && pendingUpdate != null) {
      AppUpdateDialog(
        updateInfo = pendingUpdate,
        onDownload = {
          viewModel.dismissUpdateDialog()
          if (!GitHubUpdateChecker.openUpdateDownload(context, pendingUpdate.apkDownloadUrl)) {
            showToast(context.getString(R.string.update_open_failed))
          }
        },
        onDismiss = { viewModel.dismissUpdateDialog() },
      )
    }

    // 9. Splash Screen
    SplashScreenOverlay(visible = uiState.isSplashVisible)
  }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createConfiguredWebView(
  context: Context,
  onUrlIntercepted: (String) -> Boolean,
  onPageStarted: (AppWebView, String?) -> Unit,
  onPageFinished: (AppWebView) -> Unit,
  onHistoryUpdated: (AppWebView) -> Unit,
  onProgress: (Int) -> Unit,
  onMainFrameError: (isSsl: Boolean, message: String?, failingUrl: String) -> Unit,
  onRendererGone: (AppWebView, didCrash: Boolean) -> Unit,
  onShowFileChooser: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams?) -> Boolean,
  onCameraPermissionRequested: (PermissionRequest) -> Unit,
  onGeolocationRequested: (String, GeolocationPermissions.Callback) -> Unit,
  onDownload: (url: String, userAgent: String, contentDisposition: String?, mimeType: String?) -> Unit,
  onShowCustomVideoView: (View, WebChromeClient.CustomViewCallback) -> Unit,
  onHideCustomVideoView: () -> Unit,
): AppWebView {
  val webView = AppWebView(context)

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
  }

  webView.webViewClient =
    object : WebViewClient() {
      override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val url = request?.url?.toString() ?: return false
        return onUrlIntercepted(url)
      }

      override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        onPageStarted(webView, url)
      }

      override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        onPageFinished(webView)
      }

      override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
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
        onMainFrameError(
          true,
          null,
          error?.url.orEmpty(),
        )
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
                webView.loadUrl(targetUrl)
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
    val savedName = saveDataUriToDownloads(context, dataUrl, mimeType, fileName)
    if (savedName != null) {
      Toast.makeText(context, context.getString(R.string.downloading_file, savedName), Toast.LENGTH_SHORT).show()
    } else {
      Toast.makeText(context, context.getString(R.string.download_failed), Toast.LENGTH_SHORT).show()
    }
  }
  webView.onBlobDownloadFailed = {
    Toast.makeText(context, context.getString(R.string.download_failed), Toast.LENGTH_SHORT).show()
  }

  webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
    onDownload(url, userAgent, contentDisposition, mimeType)
  }

  return webView
}

private fun extractAcceptedMimeTypes(acceptTypes: Array<String>?): Array<String> {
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

private fun handleDownloadRequest(
  context: Context,
  webView: AppWebView?,
  url: String,
  userAgent: String,
  contentDisposition: String?,
  mimeType: String?,
  showToast: (String) -> Unit,
) {
  if (url.startsWith("blob:https://", ignoreCase = true)) {
    val guessed = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType)
    webView?.downloadHttpsBlob(url, guessed, mimeType ?: "application/octet-stream")
    return
  }

  if (url.startsWith("data:", ignoreCase = true)) {
    val savedName = saveDataUriToDownloads(context, url, mimeType)
    if (savedName != null) {
      showToast(context.getString(R.string.downloading_file, savedName))
    } else {
      showToast(context.getString(R.string.download_failed))
    }
    return
  }

  if (!url.startsWith("https://", ignoreCase = true)) {
    showToast(context.getString(R.string.error_https_only))
    return
  }

  val fileName =
    WebSecurityPolicy.enqueueHttpsDownload(
      context = context,
      url = url,
      userAgent = userAgent,
      contentDisposition = contentDisposition,
      mimeType = mimeType,
    )
  if (fileName != null) {
    showToast(context.getString(R.string.downloading_file, fileName))
  } else {
    showToast(context.getString(R.string.download_failed))
  }
}

private fun saveDataUriToDownloads(
  context: Context,
  dataUri: String,
  fallbackMimeType: String?,
  preferredFileName: String? = null,
): String? {
  return try {
    val commaIndex = dataUri.indexOf(',')
    if (commaIndex == -1) return null
    val header = dataUri.substring(5, commaIndex)
    val payload = dataUri.substring(commaIndex + 1)
    val isBase64 = header.contains(";base64", ignoreCase = true)
    val mimeType = header.substringBefore(';').ifBlank { fallbackMimeType ?: "application/octet-stream" }
    val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "bin"
    val sanitizedPreferred =
      preferredFileName
        ?.trim()
        ?.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        ?.takeIf { it.isNotBlank() && it != "downloadfile.bin" }
    val fileName = sanitizedPreferred ?: "download_${System.currentTimeMillis()}.$ext"
    val bytes =
      if (isBase64) Base64.decode(payload, Base64.DEFAULT) else Uri.decode(payload).toByteArray()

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
    } else {
      @Suppress("DEPRECATION")
      val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
      dir.mkdirs()
      FileOutputStream(File(dir, fileName)).use { it.write(bytes) }
    }
    fileName
  } catch (_: Exception) {
    null
  }
}
