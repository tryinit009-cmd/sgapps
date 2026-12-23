package com.example

import com.example.webview.DownloadFileNameResolver
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadFileNameResolverTest {

  @Test
  fun preservesMdAndZipExtensionsFromSuggestedDownloadAttributeEvenWithOctetStream() {
    assertEquals(
      "catatan.md",
      DownloadFileNameResolver.resolveFileName(
        url = "blob:https://claude.ai/12345678-abcd-efgh",
        contentDisposition = null,
        mimeType = "application/octet-stream",
        suggestedName = "catatan.md",
        systemMimeToExt = { null },
      ),
    )
    assertEquals(
      "proyek-saya.zip",
      DownloadFileNameResolver.resolveFileName(
        url = "blob:https://claude.ai/87654321-abcd-efgh",
        contentDisposition = null,
        mimeType = "application/octet-stream",
        suggestedName = "proyek-saya.zip",
        systemMimeToExt = { null },
      ),
    )
  }

  @Test
  fun parsesRfc5987AndStandardContentDispositionHeaders() {
    assertEquals(
      "laporan akhir.md",
      DownloadFileNameResolver.parseContentDispositionFileName(
        "attachment; filename*=UTF-8''laporan%20akhir.md"
      ),
    )
    assertEquals(
      "bundle-v2.zip",
      DownloadFileNameResolver.parseContentDispositionFileName(
        "attachment; filename=\"bundle-v2.zip\""
      ),
    )
    assertEquals(
      "readme.md",
      DownloadFileNameResolver.parseContentDispositionFileName(
        "attachment; filename=readme.md"
      ),
    )
  }

  @Test
  fun mapsMarkdownAndZipMimeTypesInsteadOfFallingBackToBin() {
    assertEquals(
      "download_100.md",
      DownloadFileNameResolver.resolveFileName(
        url = "blob:https://claude.ai/abcdef",
        contentDisposition = null,
        mimeType = "text/markdown; charset=utf-8",
        suggestedName = null,
        timestampMs = 100L,
        systemMimeToExt = { null },
      ),
    )
    assertEquals(
      "download_200.zip",
      DownloadFileNameResolver.resolveFileName(
        url = "blob:https://claude.ai/abcdef",
        contentDisposition = null,
        mimeType = "application/x-zip-compressed",
        suggestedName = null,
        timestampMs = 200L,
        systemMimeToExt = { null },
      ),
    )
  }

  @Test
  fun extractsOriginalExtensionFromHttpsUrlAndIgnoresPlaceholderBinName() {
    assertEquals(
      "guide.md",
      DownloadFileNameResolver.resolveFileName(
        url = "https://example.com/files/guide.md?token=abc",
        contentDisposition = null,
        mimeType = "application/octet-stream",
        suggestedName = "downloadfile.bin",
        systemMimeToExt = { null },
      ),
    )
  }

  @Test
  fun resolvesProperMimeTypeFromExtensionSoMediaStoreDoesNotAppendBin() {
    assertEquals(
      "text/markdown",
      DownloadFileNameResolver.mimeTypeForFileName(
        fileName = "notes.md",
        incomingMimeType = "application/octet-stream",
        systemExtToMime = { null },
      ),
    )
    assertEquals(
      "application/zip",
      DownloadFileNameResolver.mimeTypeForFileName(
        fileName = "archive.zip",
        incomingMimeType = "application/octet-stream",
        systemExtToMime = { null },
      ),
    )
  }

  @Test
  fun appendsInferredExtensionWhenSuggestedNameHasNoExtension() {
    assertEquals(
      "summary.md",
      DownloadFileNameResolver.resolveFileName(
        url = "blob:https://claude.ai/xyz",
        contentDisposition = null,
        mimeType = "text/markdown",
        suggestedName = "summary",
        systemMimeToExt = { null },
      ),
    )
  }
}
