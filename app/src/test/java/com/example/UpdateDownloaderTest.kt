package com.example

import com.example.updater.UpdateDownloader
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateDownloaderTest {

  @Test
  fun sanitizesReleaseTagIntoSafeApkFileName() {
    assertEquals("SGApps-v1.0.12.apk", UpdateDownloader.sanitizeApkFileName("v1.0.12"))
    assertEquals("SGApps-v1.0_beta.apk", UpdateDownloader.sanitizeApkFileName("v1.0/beta"))
    assertEquals("SGApps-latest.apk", UpdateDownloader.sanitizeApkFileName("   "))
  }
}
