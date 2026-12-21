package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppConfig
import com.example.BuildConfig
import com.example.ui.theme.ThemeColorParser
import com.example.updater.AppUpdateInfo
import com.example.updater.GitHubUpdateChecker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PaneId {
  PRIMARY,
  SECONDARY,
}

data class WebErrorState(
  val isSslError: Boolean,
  val message: String?,
  val failingUrl: String,
  val requiresWebViewRecreate: Boolean = false,
)

data class WebPaneState(
  val isLoading: Boolean = true,
  val progress: Int = 0,
  val canGoBack: Boolean = false,
  val canGoForward: Boolean = false,
  val isPullRefreshing: Boolean = false,
  val pullOffsetPx: Float = 0f,
  val pullThresholdPx: Float = 1f,
  val errorState: WebErrorState? = null,
  val webViewSessionKey: Int = 0,
  val themeColorArgb: Long? = null,
) {
  val pullFraction: Float
    get() = (pullOffsetPx / pullThresholdPx.coerceAtLeast(1f)).coerceIn(0f, 1.3f)
}

data class WebUiState(
  val isSplashVisible: Boolean = true,
  val primaryPane: WebPaneState = WebPaneState(),
  val secondaryPane: WebPaneState = WebPaneState(),
  val isSplitScreen: Boolean = false,
  val activePane: PaneId = PaneId.PRIMARY,
  val splitRatio: Float = 0.5f,
  val isMenuExpanded: Boolean = false,
  val showExitDialog: Boolean = false,
  val availableUpdate: AppUpdateInfo? = null,
) {
  val activePaneState: WebPaneState
    get() = if (isSplitScreen && activePane == PaneId.SECONDARY) secondaryPane else primaryPane

  val activeThemeColorArgb: Long?
    get() = activePaneState.themeColorArgb ?: primaryPane.themeColorArgb

  fun paneState(paneId: PaneId): WebPaneState {
    return if (paneId == PaneId.PRIMARY) primaryPane else secondaryPane
  }
}

class WebAppViewModel : ViewModel() {
  private val _uiState = MutableStateFlow(WebUiState())
  val uiState: StateFlow<WebUiState> = _uiState.asStateFlow()

  private var minSplashElapsed = false
  private var firstLoadSettled = false

  init {
    viewModelScope.launch {
      delay(AppConfig.SPLASH_MIN_DURATION_MS)
      minSplashElapsed = true
      tryDismissSplash()
    }
    viewModelScope.launch {
      delay(AppConfig.SPLASH_MAX_DURATION_MS)
      firstLoadSettled = true
      tryDismissSplash()
    }
    checkForAppUpdate()
  }

  private fun checkForAppUpdate() {
    if (!GitHubUpdateChecker.isConfigured()) return
    viewModelScope.launch {
      val update = GitHubUpdateChecker.checkForUpdate(currentVersion = BuildConfig.VERSION_NAME)
      if (update != null) {
        _uiState.update { it.copy(availableUpdate = update) }
      }
    }
  }

  private fun tryDismissSplash() {
    if (minSplashElapsed && firstLoadSettled) {
      _uiState.update { if (it.isSplashVisible) it.copy(isSplashVisible = false) else it }
    }
  }

  private fun updatePane(paneId: PaneId, transform: (WebPaneState) -> WebPaneState) {
    _uiState.update { state ->
      when (paneId) {
        PaneId.PRIMARY -> {
          val next = transform(state.primaryPane)
          if (next == state.primaryPane) state else state.copy(primaryPane = next)
        }
        PaneId.SECONDARY -> {
          val next = transform(state.secondaryPane)
          if (next == state.secondaryPane) state else state.copy(secondaryPane = next)
        }
      }
    }
  }

  fun onPageStarted(paneId: PaneId, canGoBack: Boolean, canGoForward: Boolean) {
    updatePane(paneId) {
      it.copy(
        isLoading = true,
        errorState = null,
        canGoBack = canGoBack,
        canGoForward = canGoForward,
      )
    }
  }

  fun onProgressChanged(paneId: PaneId, newProgress: Int) {
    val clamped = newProgress.coerceIn(0, 100)
    val finished = clamped >= 100
    if (paneId == PaneId.PRIMARY && finished) {
      firstLoadSettled = true
    }
    updatePane(paneId) { state ->
      state.copy(
        progress = clamped,
        isLoading = !finished,
        isPullRefreshing = if (finished) false else state.isPullRefreshing,
      )
    }
    if (paneId == PaneId.PRIMARY && finished) {
      tryDismissSplash()
    }
  }

  fun onPageFinished(paneId: PaneId, canGoBack: Boolean, canGoForward: Boolean) {
    if (paneId == PaneId.PRIMARY) {
      firstLoadSettled = true
    }
    updatePane(paneId) {
      it.copy(
        isLoading = false,
        progress = 100,
        isPullRefreshing = false,
        canGoBack = canGoBack,
        canGoForward = canGoForward,
      )
    }
    if (paneId == PaneId.PRIMARY) {
      tryDismissSplash()
    }
  }

  fun onNavigationHistoryChanged(paneId: PaneId, canGoBack: Boolean, canGoForward: Boolean) {
    updatePane(paneId) {
      if (it.canGoBack == canGoBack && it.canGoForward == canGoForward) {
        it
      } else {
        it.copy(canGoBack = canGoBack, canGoForward = canGoForward)
      }
    }
  }

  fun onThemeColorDetected(paneId: PaneId, colorCss: String?) {
    val parsedArgb = ThemeColorParser.parseCssColorToArgb(colorCss)
    updatePane(paneId) {
      if (it.themeColorArgb == parsedArgb) it else it.copy(themeColorArgb = parsedArgb)
    }
  }

  fun onErrorReceived(paneId: PaneId, isSslError: Boolean, message: String?, failingUrl: String) {
    if (paneId == PaneId.PRIMARY) {
      firstLoadSettled = true
    }
    updatePane(paneId) {
      it.copy(
        isLoading = false,
        isPullRefreshing = false,
        errorState =
          WebErrorState(
            isSslError = isSslError,
            message = message,
            failingUrl = failingUrl,
          ),
      )
    }
    if (paneId == PaneId.PRIMARY) {
      tryDismissSplash()
    }
  }

  fun onRendererCrashed(paneId: PaneId, message: String, failingUrl: String) {
    if (paneId == PaneId.PRIMARY) {
      firstLoadSettled = true
    }
    updatePane(paneId) {
      it.copy(
        isLoading = false,
        isPullRefreshing = false,
        canGoBack = false,
        canGoForward = false,
        errorState =
          WebErrorState(
            isSslError = false,
            message = message,
            failingUrl = failingUrl,
            requiresWebViewRecreate = true,
          ),
      )
    }
    if (paneId == PaneId.PRIMARY) {
      tryDismissSplash()
    }
  }

  fun recreateWebViewSession(paneId: PaneId) {
    updatePane(paneId) {
      it.copy(
        webViewSessionKey = it.webViewSessionKey + 1,
        errorState = null,
        isLoading = true,
        progress = 10,
        isPullRefreshing = false,
        canGoBack = false,
        canGoForward = false,
      )
    }
  }

  fun onRetryRequested(paneId: PaneId) {
    updatePane(paneId) {
      it.copy(
        errorState = null,
        isLoading = true,
        progress = 10,
      )
    }
  }

  fun onPullOffsetChanged(paneId: PaneId, pullPx: Float, thresholdPx: Float) {
    updatePane(paneId) {
      if (it.pullOffsetPx == pullPx && it.pullThresholdPx == thresholdPx) {
        it
      } else {
        it.copy(pullOffsetPx = pullPx, pullThresholdPx = thresholdPx)
      }
    }
  }

  fun onPullRefreshTriggered(paneId: PaneId) {
    updatePane(paneId) {
      it.copy(
        isPullRefreshing = true,
        pullOffsetPx = 0f,
        errorState = null,
      )
    }
  }

  fun toggleSplitScreen() {
    _uiState.update { state ->
      if (state.isSplitScreen) {
        state.copy(
          isSplitScreen = false,
          activePane = PaneId.PRIMARY,
          secondaryPane = WebPaneState(),
        )
      } else {
        state.copy(
          isSplitScreen = true,
          activePane = PaneId.SECONDARY,
          splitRatio = 0.5f,
          secondaryPane = WebPaneState(isLoading = true, progress = 0),
        )
      }
    }
  }

  fun closeSplitScreen() {
    _uiState.update { state ->
      if (!state.isSplitScreen) {
        state
      } else {
        state.copy(
          isSplitScreen = false,
          activePane = PaneId.PRIMARY,
          secondaryPane = WebPaneState(),
        )
      }
    }
  }

  fun selectActivePane(paneId: PaneId) {
    _uiState.update { state ->
      if (!state.isSplitScreen || state.activePane == paneId) {
        state
      } else {
        state.copy(activePane = paneId)
      }
    }
  }

  fun updateSplitRatio(ratio: Float) {
    val clamped = ratio.coerceIn(0.25f, 0.75f)
    _uiState.update { state ->
      if (state.splitRatio == clamped) state else state.copy(splitRatio = clamped)
    }
  }

  fun toggleMenu() {
    _uiState.update { it.copy(isMenuExpanded = !it.isMenuExpanded) }
  }

  fun closeMenu() {
    _uiState.update { if (it.isMenuExpanded) it.copy(isMenuExpanded = false) else it }
  }

  fun requestExitDialog() {
    _uiState.update { it.copy(isMenuExpanded = false, showExitDialog = true) }
  }

  fun dismissExitDialog() {
    _uiState.update { it.copy(showExitDialog = false) }
  }

  fun dismissUpdateDialog() {
    _uiState.update { it.copy(availableUpdate = null) }
  }
}
