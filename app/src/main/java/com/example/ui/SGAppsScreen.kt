package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import com.example.ui.theme.ThemeColorParser
import com.example.updater.UpdateDownloadState
import com.example.updater.UpdateDownloader
import com.example.updater.UpdateInstallNotifier
import com.example.updater.UpdateInstallState
import com.example.updater.UpdateInstaller
import com.example.webview.AppWebView
import com.example.webview.BackAction
import com.example.webview.BackPressController
import com.example.webview.NavigationDecision
import com.example.webview.PullToRefreshWebContainer
import com.example.webview.WebDownloadStatus
import com.example.webview.WebDownloadTracker
import com.example.webview.WebSecurityPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SGAppsScreen(
  viewModel: SGAppsViewModel = viewModel(),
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

  var primaryWebViewRef by remember { mutableStateOf<AppWebView?>(null) }
  var secondaryWebViewRef by remember { mutableStateOf<AppWebView?>(null) }
  var primaryLastUrl by remember { mutableStateOf(AppConfig.HOME_URL) }
  var secondaryLastUrl by remember { mutableStateOf(AppConfig.HOME_URL) }
  var lastRendererAutoRecoverMs by remember { mutableLongStateOf(0L) }
  var updateDownloadState by remember { mutableStateOf<UpdateDownloadState>(UpdateDownloadState.Idle) }
  var updateDownloadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
  var awaitingInstallPermission by remember { mutableStateOf(false) }
  var notificationPermissionRequested by remember { mutableStateOf(false) }
  val installState by UpdateInstaller.state.collectAsStateWithLifecycle()
  val webDownloads by WebDownloadTracker.items.collectAsStateWithLifecycle()
  val coroutineScope = rememberCoroutineScope()

  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

  fun requestNotificationPermissionIfNeeded() {
    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        !notificationPermissionRequested &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      notificationPermissionRequested = true
      notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
  }

  // Pantau progres unduhan file dari web app & bersihkan penanda selesai secara otomatis
  val hasDownloads = webDownloads.isNotEmpty()
  LaunchedEffect(hasDownloads) {
    while (WebDownloadTracker.items.value.isNotEmpty()) {
      withContext(Dispatchers.IO) {
        WebDownloadTracker.pollActiveDownloads(context.applicationContext)
      }
      WebDownloadTracker.pruneExpired()
      val stillActive =
        WebDownloadTracker.items.value.any {
          it.status == WebDownloadStatus.DOWNLOADING || it.status == WebDownloadStatus.PREPARING
        }
      delay(if (stillActive) 450L else 1_000L)
    }
  }

  fun launchUpdateInstall(readyOverride: UpdateDownloadState.Ready? = null) {
    val update = uiState.availableUpdate ?: return
    val ready = readyOverride ?: (updateDownloadState as? UpdateDownloadState.Ready) ?: return
    coroutineScope.launch(Dispatchers.IO) {
      UpdateInstaller.installApk(
        context = context.applicationContext,
        fileUri = ready.fileUri,
        versionName = update.versionName,
      )
    }
  }

  fun startUpdateDownloadAndInstall() {
    val update = uiState.availableUpdate ?: return
    if (updateDownloadJob?.isActive == true) return
    UpdateInstaller.resetState()
    updateDownloadJob =
      coroutineScope.launch {
        val result =
          withContext(Dispatchers.IO) {
            UpdateDownloader.downloadApkDirect(
              context = context.applicationContext,
              updateInfo = update,
              onProgress = { progressState ->
                withContext(Dispatchers.Main.immediate) {
                  updateDownloadState = progressState
                }
              },
            )
          }
        updateDownloadState = result
        if (result is UpdateDownloadState.Ready) {
          if (UpdateDownloader.hasInstallPermission(context)) {
            launchUpdateInstall(readyOverride = result)
          } else {
            awaitingInstallPermission = true
            if (!UpdateDownloader.openUnknownSourcesSettings(context)) {
              awaitingInstallPermission = false
              launchUpdateInstall(readyOverride = result)
            }
          }
        }
      }
  }

  // Deteksi apakah aplikasi baru saja selesai diperbarui (tampilkan pop up selesai)
  LaunchedEffect(Unit) {
    val updatedVersion =
      withContext(Dispatchers.IO) {
        UpdateInstallNotifier.consumePendingUpdateSuccessVersion(context.applicationContext)
      }
    if (!updatedVersion.isNullOrBlank()) {
      viewModel.onAppUpdated(updatedVersion)
    }
  }

  // Cek apakah APK versi terbaru sudah tersimpan di cache lokal; jangan unduh otomatis
  // sebelum pengguna menekan tombol Update pada pop up.
  val availableUpdate = uiState.availableUpdate
  LaunchedEffect(availableUpdate?.tagName) {
    updateDownloadJob?.cancel()
    updateDownloadJob = null
    val update = availableUpdate ?: run {
      updateDownloadState = UpdateDownloadState.Idle
      UpdateInstaller.resetState()
      return@LaunchedEffect
    }
    UpdateInstaller.resetState()
    val existingReady =
      withContext(Dispatchers.IO) {
        UpdateDownloader.findReadyDownload(context.applicationContext, update)
      }
    updateDownloadState = existingReady ?: UpdateDownloadState.Idle
  }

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

  // Camera permission state (hanya untuk domain utama)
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

  // Location permission state (hanya untuk domain utama)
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

  fun webViewFor(paneId: PaneId): AppWebView? =
    if (paneId == PaneId.PRIMARY) primaryWebViewRef else secondaryWebViewRef

  fun setWebViewFor(paneId: PaneId, webView: AppWebView?) {
    if (paneId == PaneId.PRIMARY) {
      primaryWebViewRef = webView
    } else {
      secondaryWebViewRef = webView
    }
  }

  fun lastUrlFor(paneId: PaneId): String =
    if (paneId == PaneId.PRIMARY) primaryLastUrl else secondaryLastUrl

  fun setLastUrlFor(paneId: PaneId, url: String) {
    if (paneId == PaneId.PRIMARY) {
      primaryLastUrl = url
    } else {
      secondaryLastUrl = url
    }
  }

  fun destroyWebView(wv: AppWebView?) {
    if (wv == null) return
    wv.stopLoading()
    (wv.parent as? ViewGroup)?.removeView(wv)
    wv.destroy()
  }

  // Sinkronisasi lifecycle untuk kedua WebView; flush cookie hanya saat ON_PAUSE agar UI mulus
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> {
          primaryWebViewRef?.onResume()
          secondaryWebViewRef?.onResume()
          if (awaitingInstallPermission && UpdateDownloader.hasInstallPermission(context)) {
            awaitingInstallPermission = false
            launchUpdateInstall()
          }
        }
        Lifecycle.Event.ON_PAUSE -> {
          primaryWebViewRef?.onPause()
          secondaryWebViewRef?.onPause()
          CookieManager.getInstance().flush()
        }
        Lifecycle.Event.ON_DESTROY -> {
          pendingFileCallback?.onReceiveValue(null)
          pendingFileCallback = null
          pendingCameraRequest?.deny()
          pendingCameraRequest = null
          pendingGeoCallback?.invoke(pendingGeoOrigin, false, false)
          pendingGeoCallback = null
          destroyWebView(primaryWebViewRef)
          destroyWebView(secondaryWebViewRef)
          primaryWebViewRef = null
          secondaryWebViewRef = null
        }
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  // Bersihkan WebView sekunder secara otomatis saat mode Split Screen ditutup
  DisposableEffect(uiState.isSplitScreen) {
    onDispose {
      if (!viewModel.uiState.value.isSplitScreen && secondaryWebViewRef != null) {
        destroyWebView(secondaryWebViewRef)
        secondaryWebViewRef = null
        secondaryLastUrl = AppConfig.HOME_URL
      }
    }
  }

  fun reloadPane(paneId: PaneId) {
    val wv = webViewFor(paneId)
    val paneState = viewModel.uiState.value.paneState(paneId)
    if (wv == null || paneState.errorState?.requiresWebViewRecreate == true) {
      viewModel.recreateWebViewSession(paneId)
      return
    }
    viewModel.onRetryRequested(paneId)
    val current = wv.url
    if (current.isNullOrBlank() || current == "about:blank") {
      wv.loadUrl(lastUrlFor(paneId).ifBlank { AppConfig.HOME_URL })
    } else {
      wv.reload()
    }
  }

  fun loadHome(paneId: PaneId) {
    setLastUrlFor(paneId, AppConfig.HOME_URL)
    val wv = webViewFor(paneId)
    val paneState = viewModel.uiState.value.paneState(paneId)
    if (wv == null || paneState.errorState?.requiresWebViewRecreate == true) {
      viewModel.recreateWebViewSession(paneId)
      return
    }
    viewModel.onRetryRequested(paneId)
    wv.loadUrl(AppConfig.HOME_URL)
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

    val activePane = uiState.activePane
    val activeWebView = webViewFor(activePane)
    val canGoBack = activeWebView?.canGoBack() == true
    when (backPressController.onBackPressed(canGoBack)) {
      BackAction.GoBack -> {
        viewModel.closeMenu()
        activeWebView?.goBack()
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

  // Warna aksen dinamis: ikuti <meta name="theme-color"> halaman aktif, fallback ke primary tema M3
  val activeThemeArgb = uiState.activeThemeColorArgb
  val targetAccent = activeThemeArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
  val targetOnAccent =
    activeThemeArgb?.let { Color(ThemeColorParser.computeContrastingContentArgb(it)) }
      ?: MaterialTheme.colorScheme.onPrimary

  val animatedAccent by
    animateColorAsState(
      targetValue = targetAccent,
      animationSpec = tween(durationMillis = 260),
      label = "GlobalAccentColor",
    )

  fun buildWebViewForPane(paneId: PaneId, ctx: android.content.Context): AppWebView {
    return createConfiguredWebView(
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
          setLastUrlFor(paneId, url)
        }
        viewModel.onPageStarted(paneId, wv.canGoBack(), wv.canGoForward())
      },
      onPageCommitVisible = { _ ->
        viewModel.onFirstVisualCommit(paneId)
      },
      onPageFinished = { wv ->
        if (viewModel.uiState.value.paneState(paneId).errorState == null) {
          wv.installPageHelpers()
        }
        viewModel.onPageFinished(paneId, wv.canGoBack(), wv.canGoForward())
      },
      onHistoryUpdated = { wv ->
        viewModel.onNavigationHistoryChanged(paneId, wv.canGoBack(), wv.canGoForward())
      },
      onProgress = { progress -> viewModel.onProgressChanged(paneId, progress) },
      onThemeColorChanged = { colorCss -> viewModel.onThemeColorDetected(paneId, colorCss) },
      onMainFrameError = { isSsl, msg, failingUrl ->
        viewModel.onErrorReceived(paneId, isSsl, msg, failingUrl)
      },
      onRendererGone = { crashedWv, didCrash ->
        destroyWebView(crashedWv)
        if (webViewFor(paneId) === crashedWv) {
          setWebViewFor(paneId, null)
        }
        val now = SystemClock.elapsedRealtime()
        if (!didCrash && now - lastRendererAutoRecoverMs > 10_000L) {
          lastRendererAutoRecoverMs = now
          viewModel.recreateWebViewSession(paneId)
        } else {
          viewModel.onRendererCrashed(
            paneId = paneId,
            message = ctx.getString(R.string.error_renderer_crashed),
            failingUrl = lastUrlFor(paneId),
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
      onDownload = { wv, url, ua, disposition, mimeType ->
        handleDownloadRequest(
          context = ctx,
          webView = wv,
          url = url,
          userAgent = ua,
          contentDisposition = disposition,
          mimeType = mimeType,
          showToast = ::showToast,
          onDownloadStarted = ::requestNotificationPermissionIfNeeded,
        )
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
  }

  val staticInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)

  val primaryPaneContent =
    remember {
      movableContentOf { slotModifier: Modifier ->
        WebPaneSlot(
          paneId = PaneId.PRIMARY,
          paneState = uiState.primaryPane,
          progressFlow = viewModel.progressFlow(PaneId.PRIMARY),
          pullFlow = viewModel.pullFlow(PaneId.PRIMARY),
          isSplashVisible = uiState.isSplashVisible,
          isSplitScreen = uiState.isSplitScreen,
          isActivePane = uiState.activePane == PaneId.PRIMARY,
          accentColor = animatedAccent,
          initialUrlProvider = { lastUrlFor(PaneId.PRIMARY).ifBlank { AppConfig.HOME_URL } },
          onCreateWebView = { ctx -> buildWebViewForPane(PaneId.PRIMARY, ctx) },
          onWebViewReady = { wv -> setWebViewFor(PaneId.PRIMARY, wv) },
          onPaneTouched = { viewModel.selectActivePane(PaneId.PRIMARY) },
          onPullChanged = { pullPx, thresholdPx ->
            viewModel.onPullOffsetChanged(PaneId.PRIMARY, pullPx, thresholdPx)
          },
          onRefreshTriggered = {
            viewModel.onPullRefreshTriggered(PaneId.PRIMARY)
            reloadPane(PaneId.PRIMARY)
          },
          onRetry = { reloadPane(PaneId.PRIMARY) },
          modifier = slotModifier,
        )
      }
    }

  val secondaryPaneContent =
    remember {
      movableContentOf { slotModifier: Modifier ->
        WebPaneSlot(
          paneId = PaneId.SECONDARY,
          paneState = uiState.secondaryPane,
          progressFlow = viewModel.progressFlow(PaneId.SECONDARY),
          pullFlow = viewModel.pullFlow(PaneId.SECONDARY),
          isSplashVisible = false,
          isSplitScreen = true,
          isActivePane = uiState.activePane == PaneId.SECONDARY,
          accentColor = animatedAccent,
          initialUrlProvider = { lastUrlFor(PaneId.SECONDARY).ifBlank { AppConfig.HOME_URL } },
          onCreateWebView = { ctx -> buildWebViewForPane(PaneId.SECONDARY, ctx) },
          onWebViewReady = { wv -> setWebViewFor(PaneId.SECONDARY, wv) },
          onPaneTouched = { viewModel.selectActivePane(PaneId.SECONDARY) },
          onPullChanged = { pullPx, thresholdPx ->
            viewModel.onPullOffsetChanged(PaneId.SECONDARY, pullPx, thresholdPx)
          },
          onRefreshTriggered = {
            viewModel.onPullRefreshTriggered(PaneId.SECONDARY)
            reloadPane(PaneId.SECONDARY)
          },
          onRetry = { reloadPane(PaneId.SECONDARY) },
          modifier = slotModifier,
        )
      }
    }

  // Ukur orientasi di luar inset keyboard agar munculnya keyboard di potret tidak membalik layout split.
  // imeAnimationTarget hanya memicu 1x resize WebView ke ukuran akhir keyboard (tanpa patah-patah per frame).
  val imeTargetInsets = WindowInsets.imeAnimationTarget.exclude(staticInsets)

  BoxWithConstraints(
    modifier =
      Modifier
        .fillMaxSize()
        .background(MaterialTheme.colorScheme.background)
        .windowInsetsPadding(staticInsets),
  ) {
    val isHorizontalSplit = maxWidth > maxHeight
    val dividerSizeDp = 48.dp

    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(imeTargetInsets)) {
      // 1. Area WebView Tunggal atau Split Screen Adaptif
      BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val availableMainPx =
          with(density) {
            ((if (isHorizontalSplit) maxWidth else maxHeight) - dividerSizeDp)
              .toPx()
              .coerceAtLeast(1f)
          }

        if (isHorizontalSplit) {
          Row(modifier = Modifier.fillMaxSize()) {
            primaryPaneContent(
              if (uiState.isSplitScreen) {
                Modifier.weight(uiState.splitRatio).fillMaxHeight()
              } else {
                Modifier.fillMaxSize()
              }
            )
            if (uiState.isSplitScreen) {
              SplitPaneDivider(
                isHorizontalSplit = true,
                activePane = uiState.activePane,
                accentColor = animatedAccent,
                onAccentColor = targetOnAccent,
                onDragDelta = { deltaPx ->
                  viewModel.updateSplitRatio(uiState.splitRatio + deltaPx / availableMainPx)
                },
                onSelectPane = { viewModel.selectActivePane(it) },
                onCloseSplit = { viewModel.closeSplitScreen() },
              )
              secondaryPaneContent(Modifier.weight(1f - uiState.splitRatio).fillMaxHeight())
            }
          }
        } else {
          Column(modifier = Modifier.fillMaxSize()) {
            primaryPaneContent(
              if (uiState.isSplitScreen) {
                Modifier.weight(uiState.splitRatio).fillMaxWidth()
              } else {
                Modifier.fillMaxSize()
              }
            )
            if (uiState.isSplitScreen) {
              SplitPaneDivider(
                isHorizontalSplit = false,
                activePane = uiState.activePane,
                accentColor = animatedAccent,
                onAccentColor = targetOnAccent,
                onDragDelta = { deltaPx ->
                  viewModel.updateSplitRatio(uiState.splitRatio + deltaPx / availableMainPx)
                },
                onSelectPane = { viewModel.selectActivePane(it) },
                onCloseSplit = { viewModel.closeSplitScreen() },
              )
              secondaryPaneContent(Modifier.weight(1f - uiState.splitRatio).fillMaxWidth())
            }
          }
        }
      }

      // 2. Floating Button + Menu (Back, Forward, Home, Refresh, Split Screen, Exit)
      if (!uiState.isSplashVisible && customVideoView == null) {
        val activeState = uiState.activePaneState
        FloatingNavOverlay(
          isExpanded = uiState.isMenuExpanded,
          canGoBack = activeState.canGoBack,
          canGoForward = activeState.canGoForward,
          isSplitScreen = uiState.isSplitScreen,
          accentColor = targetAccent,
          onAccentColor = targetOnAccent,
          onToggleMenu = { viewModel.toggleMenu() },
          onCloseMenu = { viewModel.closeMenu() },
          onBack = {
            val wv = webViewFor(uiState.activePane)
            if (wv != null && wv.canGoBack()) {
              wv.goBack()
            }
          },
          onForward = {
            val wv = webViewFor(uiState.activePane)
            if (wv != null && wv.canGoForward()) {
              wv.goForward()
            }
          },
          onHome = { loadHome(uiState.activePane) },
          onRefresh = { reloadPane(uiState.activePane) },
          onToggleSplitScreen = { viewModel.toggleSplitScreen() },
          onOpenInBrowser = {
            val activeUrl =
              webViewFor(uiState.activePane)
                ?.url
                ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                ?: lastUrlFor(uiState.activePane).ifBlank { AppConfig.HOME_URL }
            if (!WebSecurityPolicy.openInBrowserTab(context, activeUrl, targetAccent.toArgb())) {
              showToast(context.getString(R.string.external_app_unavailable))
            }
          },
          onExit = { viewModel.requestExitDialog() },
        )
      }

      // 3. Fullscreen Video Overlay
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

      // 4. Konfirmasi Exit
      if (uiState.showExitDialog) {
        ExitConfirmationDialog(
          onConfirmExit = {
            viewModel.dismissExitDialog()
            activity?.finish()
          },
          onDismiss = { viewModel.dismissExitDialog() },
        )
      }

      // 5. Pop up Update & Instalasi (tanpa notifikasi sistem)
      val pendingUpdate = uiState.availableUpdate
      if (!uiState.isSplashVisible && pendingUpdate != null) {
        AppUpdateDialog(
          updateInfo = pendingUpdate,
          downloadState = updateDownloadState,
          installState = installState,
          onStartUpdate = { startUpdateDownloadAndInstall() },
          onInstallReady = {
            if (UpdateDownloader.hasInstallPermission(context)) {
              launchUpdateInstall()
            } else {
              awaitingInstallPermission = true
              if (!UpdateDownloader.openUnknownSourcesSettings(context)) {
                awaitingInstallPermission = false
                showToast(context.getString(R.string.update_open_failed))
              }
            }
          },
          onGrantInstallPermission = {
            awaitingInstallPermission = true
            if (!UpdateDownloader.openUnknownSourcesSettings(context)) {
              awaitingInstallPermission = false
              showToast(context.getString(R.string.update_open_failed))
            }
          },
          onRetryDownload = { startUpdateDownloadAndInstall() },
          onDismiss = {
            updateDownloadJob?.cancel()
            updateDownloadJob = null
            if (updateDownloadState is UpdateDownloadState.Downloading) {
              updateDownloadState = UpdateDownloadState.Idle
            }
            UpdateInstaller.resetState()
            viewModel.dismissUpdateDialog()
          },
        )
      }

      // 5b. Konfirmasi setelah instalasi pembaruan berhasil
      val updatedVersion = uiState.updatedToVersion
      if (!uiState.isSplashVisible && updatedVersion != null) {
        UpdateSuccessDialog(
          versionName = updatedVersion,
          onDismiss = { viewModel.dismissUpdateSuccessDialog() },
        )
      }

      // 5c. Indikator progres & selesai untuk unduhan file dari halaman web
      if (!uiState.isSplashVisible && customVideoView == null) {
        WebDownloadBanner(
          items = webDownloads,
          accentColor = animatedAccent,
          onOpenItem = { item ->
            if (!WebDownloadTracker.openDownloadedItem(context, item)) {
              showToast(context.getString(R.string.web_download_open_failed))
            }
            WebDownloadTracker.dismiss(item.id)
          },
          onDismissItem = { id -> WebDownloadTracker.dismiss(id) },
          modifier = Modifier.align(Alignment.TopCenter),
        )
      }

      // 6. Splash Screen
      SplashScreenOverlay(visible = uiState.isSplashVisible)
    }
  }
}

@Composable
private fun WebPaneSlot(
  paneId: PaneId,
  paneState: WebPaneState,
  progressFlow: StateFlow<Int>,
  pullFlow: StateFlow<PanePullState>,
  isSplashVisible: Boolean,
  isSplitScreen: Boolean,
  isActivePane: Boolean,
  accentColor: Color,
  initialUrlProvider: () -> String,
  onCreateWebView: (android.content.Context) -> AppWebView,
  onWebViewReady: (AppWebView) -> Unit,
  onPaneTouched: () -> Unit,
  onPullChanged: (pullPx: Float, thresholdPx: Float) -> Unit,
  onRefreshTriggered: () -> Unit,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(modifier = modifier) {
    key(paneState.webViewSessionKey) {
      AndroidView(
        factory = { ctx ->
          val appWebView = onCreateWebView(ctx)
          val container =
            PullToRefreshWebContainer(
              context = ctx,
              webView = appWebView,
              onPaneTouched = onPaneTouched,
              onPullChanged = onPullChanged,
              onRefreshTriggered = onRefreshTriggered,
            )
          onWebViewReady(appWebView)
          appWebView.loadUrl(initialUrlProvider())
          container
        },
        update = { container ->
          container.isPullEnabled = paneState.errorState == null && !isSplashVisible
          container.isRefreshing = paneState.isPullRefreshing
        },
        modifier =
          Modifier
            .fillMaxSize()
            .testTag(if (paneId == PaneId.PRIMARY) "webview_container" else "webview_container_secondary"),
      )
    }

    if (paneState.errorState != null) {
      WebErrorScreen(
        errorState = paneState.errorState,
        onRetry = onRetry,
        modifier = Modifier.fillMaxSize(),
      )
    }

    TopProgressBar(
      isLoading = paneState.isLoading && !isSplashVisible,
      progressFlow = progressFlow,
      color = accentColor,
      modifier = Modifier.align(Alignment.TopCenter),
    )

    PullRefreshBadge(
      isRefreshing = paneState.isPullRefreshing,
      pullFlow = pullFlow,
      accentColor = accentColor,
      modifier = Modifier.align(Alignment.TopCenter),
    )

    if (isSplitScreen && isActivePane) {
      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .height(2.5.dp)
            .align(Alignment.TopCenter)
            .background(accentColor),
      )
    }
  }
}

@Composable
private fun TopProgressBar(
  isLoading: Boolean,
  progressFlow: StateFlow<Int>,
  color: Color,
  modifier: Modifier = Modifier,
) {
  val progress by progressFlow.collectAsStateWithLifecycle()
  val animatedProgress by
    animateFloatAsState(
      targetValue = progress / 100f,
      animationSpec = tween(durationMillis = 140),
      label = "WebLoadProgress",
    )
  AnimatedVisibility(
    visible = isLoading && progress in 1..99,
    enter = fadeIn(tween(120)),
    exit = fadeOut(tween(180)),
    modifier = modifier,
  ) {
    LinearProgressIndicator(
      progress = { animatedProgress },
      modifier = Modifier.fillMaxWidth().height(3.dp).testTag("web_progress_bar"),
      color = color,
      trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    )
  }
}

@Composable
private fun PullRefreshBadge(
  isRefreshing: Boolean,
  pullFlow: StateFlow<PanePullState>,
  accentColor: Color,
  modifier: Modifier = Modifier,
) {
  val pullState by pullFlow.collectAsStateWithLifecycle()
  if (!isRefreshing && pullState.offsetPx <= 6f) return
  val density = LocalDensity.current
  val indicatorYPx = if (isRefreshing) with(density) { 18.dp.toPx() } else pullState.offsetPx * 0.55f
  val pullFraction = pullState.fraction
  val badgeAlpha = if (isRefreshing) 1f else pullFraction.coerceIn(0.25f, 1f)

  Surface(
    modifier =
      modifier
        .graphicsLayer {
          translationY = indicatorYPx
          alpha = badgeAlpha
        }
        .size(42.dp),
    shape = CircleShape,
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 6.dp,
    shadowElevation = 6.dp,
  ) {
    Box(contentAlignment = Alignment.Center) {
      if (isRefreshing) {
        CircularProgressIndicator(
          modifier = Modifier.size(20.dp),
          strokeWidth = 2.4.dp,
          color = accentColor,
        )
      } else {
        Icon(
          imageVector = Icons.Rounded.Refresh,
          contentDescription = stringResource(R.string.pull_to_refresh),
          tint = accentColor,
          modifier =
            Modifier
              .size(20.dp)
              .graphicsLayer { rotationZ = pullFraction * 270f },
        )
      }
    }
  }
}
