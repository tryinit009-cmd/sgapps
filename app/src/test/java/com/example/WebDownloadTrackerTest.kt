package com.example

import com.example.webview.WebDownloadTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebDownloadTrackerTest {

  @Test
  fun computesDownloadProgressPercentSafely() {
    assertNull(WebDownloadTracker.computeProgressPercent(downloadedBytes = 100L, totalBytes = -1L))
    assertNull(WebDownloadTracker.computeProgressPercent(downloadedBytes = 100L, totalBytes = 0L))
    assertEquals(0, WebDownloadTracker.computeProgressPercent(downloadedBytes = -5L, totalBytes = 1000L))
    assertEquals(50, WebDownloadTracker.computeProgressPercent(downloadedBytes = 500L, totalBytes = 1000L))
    assertEquals(100, WebDownloadTracker.computeProgressPercent(downloadedBytes = 1200L, totalBytes = 1000L))
  }

  @Test
  fun formatsProgressSummaryWithPercentageAndSizes() {
    assertEquals(
      "50% • 1.0 MB / 2.0 MB",
      WebDownloadTracker.formatProgressSummary(
        downloadedBytes = 1024L * 1024L,
        totalBytes = 2L * 1024L * 1024L,
        progressPercent = 50,
      ),
    )
    assertEquals(
      "2.0 MB",
      WebDownloadTracker.formatProgressSummary(
        downloadedBytes = 0L,
        totalBytes = 2L * 1024L * 1024L,
        progressPercent = null,
      ),
    )
    assertEquals(
      "45%",
      WebDownloadTracker.formatProgressSummary(
        downloadedBytes = 0L,
        totalBytes = -1L,
        progressPercent = 45,
      ),
    )
    assertNull(
      WebDownloadTracker.formatProgressSummary(
        downloadedBytes = 0L,
        totalBytes = -1L,
        progressPercent = null,
      ),
    )
  }
}
