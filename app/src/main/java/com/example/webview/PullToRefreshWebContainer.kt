package com.example.webview

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * WebView yang:
 * - Memakai layer hardware GPU untuk animasi scroll & keyboard yang mulus.
 * - Melacak batas scroll halaman & elemen internal agar pull-to-refresh tidak mengganggu scroll.
 * - Mendeteksi perubahan `<meta name="theme-color">` agar warna floating button selalu selaras.
 */
class AppWebView(context: Context) : WebView(context) {
  @Volatile private var jsAllowsPullToRefresh: Boolean = true
  var onBlobDataReady: ((dataUrl: String, fileName: String, mimeType: String) -> Unit)? = null
  var onBlobDownloadFailed: (() -> Unit)? = null
  var onThemeColorChanged: ((colorCss: String?) -> Unit)? = null

  private val scrollBridge =
    object {
      @JavascriptInterface
      fun setCanPullToRefresh(canPull: Boolean) {
        jsAllowsPullToRefresh = canPull
      }

      @JavascriptInterface
      fun onBlobDownloaded(dataUrl: String, fileName: String, mimeType: String) {
        post { onBlobDataReady?.invoke(dataUrl, fileName, mimeType) }
      }

      @JavascriptInterface
      fun onBlobFailed() {
        post { onBlobDownloadFailed?.invoke() }
      }

      @JavascriptInterface
      fun onThemeColorChanged(colorCss: String?) {
        post { onThemeColorChanged?.invoke(colorCss) }
      }
    }

  init {
    // Biarkan default LAYER_TYPE_NONE agar Chromium memakai compositor hardware native tanpa double-buffer
    overScrollMode = View.OVER_SCROLL_NEVER
    isFocusable = true
    isFocusableInTouchMode = true
    addJavascriptInterface(scrollBridge, BRIDGE_NAME)
  }

  fun resetTouchScrollCheck() {
    jsAllowsPullToRefresh = scrollY == 0 && !canScrollVertically(-1)
  }

  fun isAtPageTop(): Boolean {
    return scrollY == 0 && !canScrollVertically(-1) && jsAllowsPullToRefresh
  }

  fun installPageHelpers() {
    evaluateJavascript(PAGE_HELPERS_JS, null)
  }

  fun downloadHttpsBlob(blobUrl: String, suggestedFileName: String, mimeType: String) {
    if (!blobUrl.startsWith("blob:https://", ignoreCase = true)) {
      onBlobDownloadFailed?.invoke()
      return
    }
    val quotedUrl = org.json.JSONObject.quote(blobUrl)
    val quotedName = org.json.JSONObject.quote(suggestedFileName)
    val quotedMime = org.json.JSONObject.quote(mimeType)
    val js =
      """
      (function() {
        try {
          fetch($quotedUrl)
            .then(function(res) { return res.blob(); })
            .then(function(blob) {
              var reader = new FileReader();
              reader.onloadend = function() {
                if (typeof reader.result === 'string' && window.$BRIDGE_NAME && window.$BRIDGE_NAME.onBlobDownloaded) {
                  window.$BRIDGE_NAME.onBlobDownloaded(reader.result, $quotedName, blob.type || $quotedMime);
                } else if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onBlobFailed) {
                  window.$BRIDGE_NAME.onBlobFailed();
                }
              };
              reader.onerror = function() {
                if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onBlobFailed) window.$BRIDGE_NAME.onBlobFailed();
              };
              reader.readAsDataURL(blob);
            })
            .catch(function() {
              if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onBlobFailed) window.$BRIDGE_NAME.onBlobFailed();
            });
        } catch (_) {
          if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onBlobFailed) window.$BRIDGE_NAME.onBlobFailed();
        }
      })();
      """
        .trimIndent()
    evaluateJavascript(js, null)
  }

  companion object {
    private const val BRIDGE_NAME = "__AppScrollBridge"

    private val PAGE_HELPERS_JS =
      """
      (function() {
        var themeTimer = null;
        function emitThemeColor() {
          try {
            var meta = document.querySelector('meta[name="theme-color"]');
            var value = meta ? (meta.getAttribute('content') || '') : '';
            if (value !== window.__lastEmittedThemeColor) {
              window.__lastEmittedThemeColor = value;
              if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.onThemeColorChanged) {
                window.$BRIDGE_NAME.onThemeColorChanged(value);
              }
            }
          } catch (_) {}
        }
        function scheduleThemeEmit() {
          if (themeTimer !== null) return;
          themeTimer = window.setTimeout(function() {
            themeTimer = null;
            emitThemeColor();
          }, 150);
        }
        emitThemeColor();
        if (window.__appScrollDetectorInstalled) return;
        window.__appScrollDetectorInstalled = true;

        function checkCanPull(target) {
          if ((window.scrollY || window.pageYOffset || 0) > 0) return false;
          if (document.documentElement && document.documentElement.scrollTop > 0) return false;
          if (document.body && document.body.scrollTop > 0) return false;
          var el = target;
          while (el && el !== document && el !== document.documentElement && el !== document.body) {
            if (el.nodeType === 1) {
              var style = window.getComputedStyle ? window.getComputedStyle(el) : null;
              if (style) {
                if (style.touchAction === 'none' || style.touchAction === 'pan-x') return false;
                var overflowY = style.overflowY;
                if ((overflowY === 'auto' || overflowY === 'scroll' || overflowY === 'overlay') &&
                    el.scrollHeight > el.clientHeight && el.scrollTop > 0) {
                  return false;
                }
              } else if (el.scrollTop > 0) {
                return false;
              }
              if (el.tagName === 'CANVAS' || (el.tagName === 'INPUT' && el.type === 'range')) {
                return false;
              }
            }
            el = el.parentElement;
          }
          return true;
        }

        document.addEventListener('touchstart', function(e) {
          try {
            var canPull = checkCanPull(e.target);
            if (canPull !== window.__lastCanPull) {
              window.__lastCanPull = canPull;
              if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.setCanPullToRefresh) {
                window.$BRIDGE_NAME.setCanPullToRefresh(canPull);
              }
            }
          } catch (_) {}
        }, { passive: true, capture: true });

        try {
          if (document.head && typeof MutationObserver !== 'undefined') {
            var observer = new MutationObserver(scheduleThemeEmit);
            observer.observe(document.head, {
              childList: true,
              subtree: true,
              attributes: true,
              attributeFilter: ['content']
            });
          }
        } catch (_) {}
      })();
      """
        .trimIndent()
  }
}

/**
 * Container FrameLayout yang mendeteksi gestur tarik ke bawah hanya saat WebView berada di puncak
 * halaman, serta melaporkan fokus sentuhan untuk mode Split Screen.
 */
@SuppressLint("ViewConstructor")
class PullToRefreshWebContainer(
  context: Context,
  val webView: AppWebView,
  private val onPaneTouched: () -> Unit,
  private val onPullChanged: (pullPx: Float, thresholdPx: Float) -> Unit,
  private val onRefreshTriggered: () -> Unit,
) : FrameLayout(context) {

  private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
  private val triggerThresholdPx = 88f * resources.displayMetrics.density
  private val maxPullPx = 150f * resources.displayMetrics.density

  var isPullEnabled: Boolean = true
  var isRefreshing: Boolean = false

  private var startX = 0f
  private var startY = 0f
  private var pullStartY = 0f
  private var currentPullPx = 0f
  private var lastReportedPullPx = 0f
  private var isDraggingDown = false
  private var gestureBlocked = false

  init {
    addView(
      webView,
      LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
    )
  }

  override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
    if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
      onPaneTouched()
    }
    return super.dispatchTouchEvent(ev)
  }

  override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
    if (!isPullEnabled || isRefreshing) {
      return false
    }

    when (ev.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        startX = ev.x
        startY = ev.y
        pullStartY = ev.y
        isDraggingDown = false
        currentPullPx = 0f
        lastReportedPullPx = 0f
        webView.resetTouchScrollCheck()
        gestureBlocked = webView.scrollY > 0 || webView.canScrollVertically(-1)
      }
      MotionEvent.ACTION_MOVE -> {
        if (gestureBlocked) return false
        if (!webView.isAtPageTop()) {
          gestureBlocked = true
          return false
        }

        val dx = ev.x - startX
        val dy = ev.y - startY

        if (abs(dx) > touchSlop && abs(dx) >= abs(dy)) {
          gestureBlocked = true
          return false
        }
        if (dy < -touchSlop) {
          gestureBlocked = true
          return false
        }
        if (dy > touchSlop && dy > abs(dx) * 1.5f) {
          isDraggingDown = true
          pullStartY = ev.y
          parent?.requestDisallowInterceptTouchEvent(true)
          return true
        }
      }
      MotionEvent.ACTION_UP,
      MotionEvent.ACTION_CANCEL -> {
        isDraggingDown = false
        gestureBlocked = false
      }
    }
    return false
  }

  @SuppressLint("ClickableViewAccessibility")
  override fun onTouchEvent(event: MotionEvent): Boolean {
    if (!isDraggingDown) {
      return super.onTouchEvent(event)
    }

    when (event.actionMasked) {
      MotionEvent.ACTION_MOVE -> {
        val rawDy = (event.y - pullStartY).coerceAtLeast(0f)
        currentPullPx = (rawDy * 0.45f).coerceIn(0f, maxPullPx)
        if (abs(currentPullPx - lastReportedPullPx) >= 1.5f) {
          lastReportedPullPx = currentPullPx
          onPullChanged(currentPullPx, triggerThresholdPx)
        }
        return true
      }
      MotionEvent.ACTION_UP -> {
        val shouldRefresh = currentPullPx >= triggerThresholdPx && !isRefreshing
        isDraggingDown = false
        currentPullPx = 0f
        lastReportedPullPx = 0f
        onPullChanged(0f, triggerThresholdPx)
        if (shouldRefresh) {
          onRefreshTriggered()
        }
        return true
      }
      MotionEvent.ACTION_CANCEL -> {
        isDraggingDown = false
        currentPullPx = 0f
        lastReportedPullPx = 0f
        onPullChanged(0f, triggerThresholdPx)
        return true
      }
    }
    return super.onTouchEvent(event)
  }
}
