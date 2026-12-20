package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppConfig
import com.example.BuildConfig
import com.example.updater.AppUpdateInfo
import com.example.updater.GitHubUpdateChecker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WebErrorState(
  val isSslError: Boolean,
  val message: String?,
  val failingUrl: String,
  val requiresWebViewRecreate: Boolean = false,
)

data class WebUiState(
  val isSplashVisible: Boolean = true,
  val isLoading: Boolean = true,
  val progress: Int = 0,
  val canGoBack: Boolean = false,
  val canGoForward: Boolean = false,
  val isPullRefreshing: Boolean = false,
  val pullOffsetPx: Float = 0f,
  val pullThresholdPx: Float = 1f,
  val errorState: WebErrorState? = null,
  val isMenuExpanded: Boolean = false,
  val showExitDialog: Boolean = false,
  val webViewSessionKey: Int = 0,
  val availableUpdate: AppUpdateInfo? = null,
) {
  val pullFraction: Float
    get() = (pullOffsetPx / pullThresholdPx.coerceAtLeast(1f)).coerceIn(0f, 1.3f)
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
      _uiState.update { it.copy(isSplashVisible = false) }
    }
  }

  fun onPageStarted(canGoBack: Boolean, canGoForward: Boolean) {
    _uiState.update {
      it.copy(
        isLoading = true,
        errorState = null,
        canGoBack = canGoBack,
        canGoForward = canGoForward,
      )
    }
  }

  fun onProgressChanged(newProgress: Int) {
    _uiState.update { state ->
      val finished = newProgress >= 100
      if (finished) {
        firstLoadSettled = true
      }
      state.copy(
        progress = newProgress.coerceIn(0, 100),
        isLoading = !finished,
        isPullRefreshing = if (finished) false else state.isPullRefreshing,
      )
    }
    if (newProgress >= 100) {
      tryDismissSplash()
    }
  }

  fun onPageFinished(canGoBack: Boolean, canGoForward: Boolean) {
    firstLoadSettled = true
    _uiState.update {
      it.copy(
        isLoading = false,
        progress = 100,
        isPullRefreshing = false,
        canGoBack = canGoBack,
        canGoForward = canGoForward,
      )
    }
    tryDismissSplash()
  }

  fun onNavigationHistoryChanged(canGoBack: Boolean, canGoForward: Boolean) {
    _uiState.update {
      it.copy(
        canGoBack = canGoBack,
        canGoForward = canGoForward,
      )
    }
  }

  fun onErrorReceived(isSslError: Boolean, message: String?, failingUrl: String) {
    firstLoadSettled = true
    _uiState.update {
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
    tryDismissSplash()
  }

  fun onRendererCrashed(message: String, failingUrl: String) {
    firstLoadSettled = true
    _uiState.update {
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
    tryDismissSplash()
  }

  fun recreateWebViewSession() {
    _uiState.update {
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

  fun onRetryRequested() {
    _uiState.update {
      it.copy(
        errorState = null,
        isLoading = true,
        progress = 10,
      )
    }
  }

  fun onPullOffsetChanged(pullPx: Float, thresholdPx: Float) {
    _uiState.update {
      it.copy(
        pullOffsetPx = pullPx,
        pullThresholdPx = thresholdPx,
      )
    }
  }

  fun onPullRefreshTriggered() {
    _uiState.update {
      it.copy(
        isPullRefreshing = true,
        pullOffsetPx = 0f,
        errorState = null,
      )
    }
  }

  fun toggleMenu() {
    _uiState.update { it.copy(isMenuExpanded = !it.isMenuExpanded) }
  }

  fun closeMenu() {
    _uiState.update { it.copy(isMenuExpanded = false) }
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
