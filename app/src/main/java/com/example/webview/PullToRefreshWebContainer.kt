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
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * WebView yang:
 * - Memakai compositor hardware native Android tanpa double-buffer.
 * - Menyinkronkan izin pull-to-refresh per sentuhan (anti stale flag) dengan dukungan
 *   Shadow DOM, kontainer overflow-y, iframe, overscroll-behavior, dan defaultPrevented.
 * - Mendeteksi perubahan `<meta name="theme-color">` agar warna floating button selalu selaras.
 */
class AppWebView(context: Context) : WebView(context) {
  @Volatile private var currentTouchSeq: Long = 0L
  @Volatile private var confirmedTouchSeq: Long = -1L
  @Volatile private var confirmedCanPull: Boolean = false
  @Volatile var hasPageHelpersInstalled: Boolean = false

  private val downloadNamesByUrl = ConcurrentHashMap<String, String>()
  @Volatile private var lastSuggestedDownloadName: String? = null
  @Volatile private var lastSuggestedDownloadAtMs: Long = 0L

  var onBlobDataReady: ((dataUrl: String, fileName: String, mimeType: String) -> Unit)? = null
  var onBlobDownloadFailed: (() -> Unit)? = null
  var onThemeColorChanged: ((colorCss: String?) -> Unit)? = null

  private val scrollBridge =
    object {
      @JavascriptInterface
      fun setCanPullToRefresh(canPull: Boolean) {
        confirmedTouchSeq = currentTouchSeq
        confirmedCanPull = canPull
      }

      @JavascriptInterface
      fun invalidatePullToRefresh() {
        confirmedCanPull = false
      }

      @JavascriptInterface
      fun registerDownloadFileName(url: String?, fileName: String?) {
        val cleanName = DownloadFileNameResolver.sanitizeFileName(fileName) ?: return
        if (DownloadFileNameResolver.isPlaceholderFileName(cleanName)) return
        if (!url.isNullOrBlank()) {
          if (downloadNamesByUrl.size > 64) {
            downloadNamesByUrl.clear()
          }
          downloadNamesByUrl[url.trim()] = cleanName
        }
        lastSuggestedDownloadName = cleanName
        lastSuggestedDownloadAtMs = System.currentTimeMillis()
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

  fun consumeSuggestedDownloadName(url: String?): String? {
    if (!url.isNullOrBlank()) {
      downloadNamesByUrl.remove(url.trim())?.let { return it }
    }
    val recent = lastSuggestedDownloadName
    val elapsed = System.currentTimeMillis() - lastSuggestedDownloadAtMs
    if (!recent.isNullOrBlank() && elapsed in 0L..5_000L) {
      lastSuggestedDownloadName = null
      return recent
    }
    return null
  }

  init {
    // Biarkan default LAYER_TYPE_NONE agar Chromium memakai compositor hardware native tanpa double-buffer
    overScrollMode = View.OVER_SCROLL_NEVER
    isFocusable = true
    isFocusableInTouchMode = true
    addJavascriptInterface(scrollBridge, BRIDGE_NAME)
  }

  override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
    super.onScrollChanged(l, t, oldl, oldt)
    if (t > 0) {
      confirmedCanPull = false
    }
  }

  fun beginTouchSequence() {
    currentTouchSeq += 1L
    confirmedCanPull = false
  }

  /**
   * Mengembalikan keputusan apakah pull-to-refresh aman dimulai:
   * - Harus berada di puncak native WebView (`scrollY == 0` dan `!canScrollVertically(-1)`).
   * - Jika helper JS halaman sudah terpasang, WAJIB menunggu konfirmasi eksplisit dari JS untuk
   *   sentuhan aktif (`confirmedTouchSeq == currentTouchSeq && confirmedCanPull`) agar scroll
   *   di dalam SPA / kontainer `overflow-y: auto` tidak pernah terpotong menjadi refresh.
   */
  fun canStartPullToRefresh(): Boolean {
    if (scrollY > 0 || canScrollVertically(-1)) return false
    return if (hasPageHelpersInstalled) {
      confirmedTouchSeq == currentTouchSeq && confirmedCanPull
    } else {
      true
    }
  }

  fun isExplicitlyBlockedByJs(): Boolean {
    return hasPageHelpersInstalled && confirmedTouchSeq == currentTouchSeq && !confirmedCanPull
  }

  fun installPageHelpers() {
    hasPageHelpersInstalled = true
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

        if (!window.__appDownloadNameHookInstalled) {
          window.__appDownloadNameHookInstalled = true;
          function reportDownloadAnchor(el) {
            try {
              if (!el || el.tagName !== 'A') return;
              var dl = el.getAttribute ? el.getAttribute('download') : '';
              if (!dl && el.download) dl = el.download;
              var href = el.href || (el.getAttribute ? el.getAttribute('href') : '') || '';
              if (dl && window.$BRIDGE_NAME && window.$BRIDGE_NAME.registerDownloadFileName) {
                window.$BRIDGE_NAME.registerDownloadFileName(href, dl);
              }
            } catch (_) {}
          }
          document.addEventListener('click', function(e) {
            try {
              var target = e.target;
              var anchor = target && target.closest ? target.closest('a[download]') : null;
              if (anchor) reportDownloadAnchor(anchor);
            } catch (_) {}
          }, { passive: true, capture: true });

          try {
            var origAnchorClick = HTMLAnchorElement.prototype.click;
            HTMLAnchorElement.prototype.click = function() {
              reportDownloadAnchor(this);
              return origAnchorClick.apply(this, arguments);
            };
          } catch (_) {}

          try {
            if (window.URL && typeof window.URL.createObjectURL === 'function') {
              var origCreateObjectURL = window.URL.createObjectURL;
              window.URL.createObjectURL = function(obj) {
                var resultUrl = origCreateObjectURL.apply(this, arguments);
                try {
                  if (obj && typeof obj.name === 'string' && obj.name &&
                      window.$BRIDGE_NAME && window.$BRIDGE_NAME.registerDownloadFileName) {
                    window.$BRIDGE_NAME.registerDownloadFileName(resultUrl, obj.name);
                  }
                } catch (_) {}
                return resultUrl;
              };
            }
          } catch (_) {}
        }

        if (window.__appScrollDetectorInstalled) return;
        window.__appScrollDetectorInstalled = true;

        function hasDisabledOverscroll(el) {
          if (!el || !window.getComputedStyle) return false;
          var style = window.getComputedStyle(el);
          if (!style) return false;
          var obY = style.overscrollBehaviorY || style.overscrollBehavior || '';
          return obY === 'contain' || obY === 'none';
        }

        function checkCanPull(event) {
          if (event.touches && event.touches.length > 1) return false;
          if ((window.scrollY || window.pageYOffset || 0) > 1) return false;
          if (document.documentElement && document.documentElement.scrollTop > 1) return false;
          if (document.body && document.body.scrollTop > 1) return false;
          if (hasDisabledOverscroll(document.documentElement) || hasDisabledOverscroll(document.body)) {
            return false;
          }

          var path = event.composedPath ? event.composedPath() : null;
          var nodes = path && path.length ? path : (function() {
            var arr = [];
            var cur = event.target;
            while (cur) { arr.push(cur); cur = cur.parentNode || cur.host || null; }
            return arr;
          })();

          for (var i = 0; i < nodes.length; i++) {
            var el = nodes[i];
            if (!el || el === document || el === window || el.nodeType !== 1) continue;
            var tag = el.tagName;
            if (tag === 'CANVAS' || tag === 'VIDEO' || tag === 'SELECT' || tag === 'IFRAME') {
              return false;
            }
            if (tag === 'INPUT' && el.type === 'range') {
              return false;
            }
            if (tag === 'TEXTAREA' && el.scrollHeight > el.clientHeight + 1) {
              return false;
            }
            var style = window.getComputedStyle ? window.getComputedStyle(el) : null;
            if (style) {
              if (style.touchAction === 'none' || style.touchAction === 'pan-x') return false;
              var obY = style.overscrollBehaviorY || style.overscrollBehavior || '';
              if (obY === 'contain' || obY === 'none') return false;
              var overflowY = style.overflowY;
              if ((overflowY === 'auto' || overflowY === 'scroll' || overflowY === 'overlay') &&
                  el.scrollHeight > el.clientHeight + 1 && el.scrollTop > 1) {
                return false;
              }
            } else if (el.scrollTop > 1) {
              return false;
            }
          }
          return true;
        }

        document.addEventListener('touchstart', function(e) {
          try {
            var canPull = checkCanPull(e);
            if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.setCanPullToRefresh) {
              window.$BRIDGE_NAME.setCanPullToRefresh(canPull);
            }
          } catch (_) {}
        }, { passive: true, capture: true });

        window.addEventListener('touchstart', function(e) {
          try {
            if (e.defaultPrevented && window.$BRIDGE_NAME && window.$BRIDGE_NAME.invalidatePullToRefresh) {
              window.$BRIDGE_NAME.invalidatePullToRefresh();
            }
          } catch (_) {}
        }, { passive: true });

        window.addEventListener('touchmove', function(e) {
          try {
            if (e.defaultPrevented && window.$BRIDGE_NAME && window.$BRIDGE_NAME.invalidatePullToRefresh) {
              window.$BRIDGE_NAME.invalidatePullToRefresh();
            }
          } catch (_) {}
        }, { passive: true });

        document.addEventListener('scroll', function(e) {
          try {
            var t = e.target;
            var top = 0;
            if (t === document) {
              top = window.scrollY || window.pageYOffset || (document.documentElement ? document.documentElement.scrollTop : 0);
            } else if (t && typeof t.scrollTop === 'number') {
              top = t.scrollTop;
            }
            if (top > 1 && window.$BRIDGE_NAME && window.$BRIDGE_NAME.invalidatePullToRefresh) {
              window.$BRIDGE_NAME.invalidatePullToRefresh();
            }
          } catch (_) {}
        }, { passive: true, capture: true });

        try {
          if (document.head && typeof MutationObserver !== 'undefined') {
            var metaAttrObserver = null;
            var observedMeta = null;
            function attachMetaObserver() {
              var meta = document.querySelector('meta[name="theme-color"]');
              if (meta === observedMeta) return;
              if (metaAttrObserver) {
                metaAttrObserver.disconnect();
              }
              observedMeta = meta;
              if (meta) {
                metaAttrObserver = new MutationObserver(scheduleThemeEmit);
                metaAttrObserver.observe(meta, {
                  attributes: true,
                  attributeFilter: ['content']
                });
              }
            }
            attachMetaObserver();
            var headObserver = new MutationObserver(function() {
              attachMetaObserver();
              scheduleThemeEmit();
            });
            headObserver.observe(document.head, { childList: true, subtree: false });
          }
        } catch (_) {}
      })();
      """
        .trimIndent()
  }
}

/**
 * Container FrameLayout yang hanya memicu pull-to-refresh pada tarikan ke bawah yang tegas
 * dari puncak halaman tanpa mengganggu scroll naik/turun di WebView maupun SPA/kontainer dalam.
 */
@SuppressLint("ViewConstructor")
class PullToRefreshWebContainer(
  context: Context,
  val webView: AppWebView,
  private val onPaneTouched: () -> Unit,
  private val onPullChanged: (pullPx: Float, thresholdPx: Float) -> Unit,
  private val onRefreshTriggered: () -> Unit,
) : FrameLayout(context) {

  private val density = resources.displayMetrics.density
  private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
  private val pullActivationSlopPx = maxOf(touchSlop * 2.5f, 28f * density)
  private val triggerThresholdPx = 104f * density
  private val maxPullPx = 160f * density

  var isPullEnabled: Boolean = true
  var isRefreshing: Boolean = false

  private var activePointerId = MotionEvent.INVALID_POINTER_ID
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
        activePointerId = ev.getPointerId(0)
        startX = ev.x
        startY = ev.y
        pullStartY = ev.y
        isDraggingDown = false
        currentPullPx = 0f
        lastReportedPullPx = 0f
        webView.beginTouchSequence()
        gestureBlocked = webView.scrollY > 0 || webView.canScrollVertically(-1)
      }
      MotionEvent.ACTION_POINTER_DOWN -> {
        // Multi-touch (mis. cubit untuk zoom) tidak boleh memicu pull-to-refresh
        gestureBlocked = true
        return false
      }
      MotionEvent.ACTION_MOVE -> {
        if (gestureBlocked) return false
        if (ev.pointerCount > 1) {
          gestureBlocked = true
          return false
        }
        if (webView.scrollY > 0 || webView.canScrollVertically(-1) || webView.isExplicitlyBlockedByJs()) {
          gestureBlocked = true
          return false
        }

        val pointerIndex = ev.findPointerIndex(activePointerId)
        if (pointerIndex < 0) return false
        val x = ev.getX(pointerIndex)
        val y = ev.getY(pointerIndex)

        val dx = x - startX
        val dy = y - startY

        // Segera blokir pull-to-refresh jika pengguna menggeser ke samping atau menggulir ke bawah
        if (abs(dx) > touchSlop && abs(dx) >= abs(dy)) {
          gestureBlocked = true
          return false
        }
        if (dy < -touchSlop) {
          gestureBlocked = true
          return false
        }

        // Hanya aktifkan pull-to-refresh jika tarikan ke bawah jelas (> 28dp & cukup vertikal)
        // dan JS telah mengonfirmasi tidak ada kontainer yang tergulir
        if (dy > pullActivationSlopPx && dy > abs(dx) * 2.2f) {
          if (!webView.canStartPullToRefresh()) {
            gestureBlocked = true
            return false
          }
          isDraggingDown = true
          pullStartY = y
          parent?.requestDisallowInterceptTouchEvent(true)
          return true
        }
      }
      MotionEvent.ACTION_UP,
      MotionEvent.ACTION_CANCEL -> {
        activePointerId = MotionEvent.INVALID_POINTER_ID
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
      MotionEvent.ACTION_POINTER_DOWN -> {
        cancelPullGesture()
        return false
      }
      MotionEvent.ACTION_MOVE -> {
        val pointerIndex = event.findPointerIndex(activePointerId)
        if (pointerIndex < 0) {
          cancelPullGesture()
          return true
        }
        val rawDy = (event.getY(pointerIndex) - pullStartY).coerceAtLeast(0f)
        currentPullPx = (rawDy * 0.45f).coerceIn(0f, maxPullPx)
        if (abs(currentPullPx - lastReportedPullPx) >= 1.5f) {
          lastReportedPullPx = currentPullPx
          onPullChanged(currentPullPx, triggerThresholdPx)
        }
        return true
      }
      MotionEvent.ACTION_UP -> {
        val shouldRefresh = currentPullPx >= triggerThresholdPx && !isRefreshing
        activePointerId = MotionEvent.INVALID_POINTER_ID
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
        cancelPullGesture()
        return true
      }
    }
    return super.onTouchEvent(event)
  }

  private fun cancelPullGesture() {
    activePointerId = MotionEvent.INVALID_POINTER_ID
    isDraggingDown = false
    gestureBlocked = true
    currentPullPx = 0f
    lastReportedPullPx = 0f
    onPullChanged(0f, triggerThresholdPx)
  }
}
