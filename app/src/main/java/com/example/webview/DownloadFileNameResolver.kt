package com.example.webview

import android.webkit.MimeTypeMap
import java.net.URLDecoder
import java.util.Locale

/**
 * Menyelesaikan nama file dan ekstensi asli secara akurat agar file seperti `.md`, `.zip`,
 * `.json`, `.csv`, dll. tidak pernah berubah menjadi `.bin` akibat kelemahan bawaan
 * `URLUtil.guessFileName` maupun `MediaStore`/`DownloadManager`.
 */
object DownloadFileNameResolver {
  private val GENERIC_MIME_TYPES =
    setOf(
      "application/octet-stream",
      "binary/octet-stream",
      "application/unknown",
      "application/force-download",
      "application/x-download",
      "*/*",
    )

  private val MIME_TO_EXTENSION =
    mapOf(
      "text/markdown" to "md",
      "text/x-markdown" to "md",
      "application/markdown" to "md",
      "application/x-markdown" to "md",
      "application/zip" to "zip",
      "application/x-zip" to "zip",
      "application/x-zip-compressed" to "zip",
      "multipart/x-zip" to "zip",
      "application/gzip" to "gz",
      "application/x-gzip" to "gz",
      "application/x-tar" to "tar",
      "application/x-7z-compressed" to "7z",
      "application/x-rar-compressed" to "rar",
      "application/vnd.rar" to "rar",
      "text/plain" to "txt",
      "text/csv" to "csv",
      "text/tab-separated-values" to "tsv",
      "text/html" to "html",
      "text/css" to "css",
      "text/xml" to "xml",
      "application/xml" to "xml",
      "application/json" to "json",
      "text/json" to "json",
      "application/yaml" to "yaml",
      "text/yaml" to "yaml",
      "application/x-yaml" to "yaml",
      "text/x-yaml" to "yaml",
      "text/javascript" to "js",
      "application/javascript" to "js",
      "application/x-javascript" to "js",
      "application/typescript" to "ts",
      "text/x-python" to "py",
      "application/sql" to "sql",
      "application/pdf" to "pdf",
      "application/rtf" to "rtf",
      "text/rtf" to "rtf",
      "application/epub+zip" to "epub",
      "text/calendar" to "ics",
      "text/vcard" to "vcf",
      "image/svg+xml" to "svg",
      "image/png" to "png",
      "image/jpeg" to "jpg",
      "image/webp" to "webp",
      "image/gif" to "gif",
      "audio/mpeg" to "mp3",
      "audio/wav" to "wav",
      "video/mp4" to "mp4",
      "application/msword" to "doc",
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
      "application/vnd.ms-excel" to "xls",
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
      "application/vnd.ms-powerpoint" to "ppt",
      "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
    )

  private val EXTENSION_TO_MIME =
    mapOf(
      "md" to "text/markdown",
      "markdown" to "text/markdown",
      "mdown" to "text/markdown",
      "zip" to "application/zip",
      "gz" to "application/gzip",
      "tgz" to "application/gzip",
      "tar" to "application/x-tar",
      "7z" to "application/x-7z-compressed",
      "rar" to "application/vnd.rar",
      "txt" to "text/plain",
      "log" to "text/plain",
      "csv" to "text/csv",
      "tsv" to "text/tab-separated-values",
      "json" to "application/json",
      "jsonl" to "application/json",
      "yaml" to "text/yaml",
      "yml" to "text/yaml",
      "xml" to "application/xml",
      "html" to "text/html",
      "htm" to "text/html",
      "css" to "text/css",
      "js" to "text/javascript",
      "mjs" to "text/javascript",
      "cjs" to "text/javascript",
      "ts" to "text/plain",
      "tsx" to "text/plain",
      "jsx" to "text/plain",
      "py" to "text/plain",
      "kt" to "text/plain",
      "kts" to "text/plain",
      "java" to "text/plain",
      "sh" to "text/plain",
      "sql" to "application/sql",
      "pdf" to "application/pdf",
      "svg" to "image/svg+xml",
      "png" to "image/png",
      "jpg" to "image/jpeg",
      "jpeg" to "image/jpeg",
      "webp" to "image/webp",
      "gif" to "image/gif",
      "mp3" to "audio/mpeg",
      "wav" to "audio/wav",
      "mp4" to "video/mp4",
      "doc" to "application/msword",
      "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
      "xls" to "application/vnd.ms-excel",
      "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      "ppt" to "application/vnd.ms-powerpoint",
      "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
      "rtf" to "application/rtf",
      "epub" to "application/epub+zip",
      "ics" to "text/calendar",
      "vcf" to "text/vcard",
      "apk" to "application/vnd.android.package-archive",
    )

  private val VALID_EXT_REGEX = Regex("^[A-Za-z0-9]{1,12}$")

  fun sanitizeFileName(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val cleaned =
      raw
        .trim()
        .replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .trim('.')
        .trim()
    return cleaned.takeIf { it.isNotEmpty() }
  }

  private val GENERATED_BIN_REGEX = Regex("^download_\\d+\\.bin$", RegexOption.IGNORE_CASE)

  fun isPlaceholderFileName(name: String?): Boolean {
    if (name.isNullOrBlank()) return true
    val lower = name.trim().lowercase(Locale.ROOT)
    return lower == "downloadfile" ||
      lower == "downloadfile.bin" ||
      lower == "download.bin" ||
      GENERATED_BIN_REGEX.matches(lower)
  }

  fun hasValidExtension(fileName: String): Boolean {
    val dotIdx = fileName.lastIndexOf('.')
    if (dotIdx <= 0 || dotIdx == fileName.lastIndex) return false
    val ext = fileName.substring(dotIdx + 1)
    return VALID_EXT_REGEX.matches(ext)
  }

  fun extractExtension(fileName: String): String? {
    if (!hasValidExtension(fileName)) return null
    return fileName.substringAfterLast('.').lowercase(Locale.ROOT)
  }

  fun isGenericMimeType(mimeType: String?): Boolean {
    val normalized = normalizeMimeType(mimeType) ?: return true
    return normalized in GENERIC_MIME_TYPES
  }

  fun normalizeMimeType(mimeType: String?): String? {
    if (mimeType.isNullOrBlank()) return null
    return mimeType.substringBefore(';').trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() }
  }

  /**
   * Mengurai `Content-Disposition` termasuk format RFC 5987 (`filename*=UTF-8''...`)
   * maupun format standar (`filename="..."` atau `filename=...`).
   */
  fun parseContentDispositionFileName(contentDisposition: String?): String? {
    if (contentDisposition.isNullOrBlank()) return null

    // Prioritas 1: filename*=UTF-8''encoded-name.ext
    val extMatch =
      Regex("filename\\*\\s*=\\s*(?:UTF-8|utf-8)?'[^']*'([^;]+)")
        .find(contentDisposition)
    if (extMatch != null) {
      val rawEncoded = extMatch.groupValues[1].trim().trim('"')
      val decoded = runCatching { URLDecoder.decode(rawEncoded, "UTF-8") }.getOrDefault(rawEncoded)
      val sanitized = sanitizeFileName(decoded)
      if (sanitized != null && !isPlaceholderFileName(sanitized)) return sanitized
    }

    // Prioritas 2: filename="name.ext" atau filename=name.ext
    val stdMatch =
      Regex("filename\\s*=\\s*\"([^\"]+)\"|filename\\s*=\\s*([^;]+)", RegexOption.IGNORE_CASE)
        .find(contentDisposition)
    if (stdMatch != null) {
      val rawName =
        stdMatch.groupValues[1].ifBlank { stdMatch.groupValues[2] }.trim().trim('"')
      val sanitized = sanitizeFileName(rawName)
      if (sanitized != null && !isPlaceholderFileName(sanitized)) return sanitized
    }

    return null
  }

  fun extractFileNameFromUrl(url: String?): String? {
    if (url.isNullOrBlank()) return null
    val trimmed = url.trim()
    if (trimmed.startsWith("blob:", ignoreCase = true) || trimmed.startsWith("data:", ignoreCase = true)) {
      return null
    }
    val withoutQuery = trimmed.substringBefore('#').substringBefore('?')
    val lastSegment = withoutQuery.substringAfterLast('/')
    if (lastSegment.isBlank() || lastSegment.contains(':')) return null
    val decoded = runCatching { URLDecoder.decode(lastSegment, "UTF-8") }.getOrDefault(lastSegment)
    val sanitized = sanitizeFileName(decoded) ?: return null
    if (isPlaceholderFileName(sanitized)) return null
    return if (hasValidExtension(sanitized)) sanitized else null
  }

  fun extensionForMimeType(
    mimeType: String?,
    systemMimeToExt: (String) -> String? = { mime ->
      runCatching { MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) }.getOrNull()
    },
  ): String? {
    val normalized = normalizeMimeType(mimeType) ?: return null
    if (normalized in GENERIC_MIME_TYPES) return null
    MIME_TO_EXTENSION[normalized]?.let { return it }
    val systemExt = systemMimeToExt(normalized)?.trim()?.lowercase(Locale.ROOT)
    return systemExt?.takeIf { it.isNotEmpty() && it != "bin" && VALID_EXT_REGEX.matches(it) }
  }

  fun mimeTypeForFileName(
    fileName: String,
    incomingMimeType: String?,
    systemExtToMime: (String) -> String? = { ext ->
      runCatching { MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) }.getOrNull()
    },
  ): String {
    val ext = extractExtension(fileName)
    val normalizedIncoming = normalizeMimeType(incomingMimeType)

    // Jika ekstensi asli diketahui dan MIME masukannya kosong/generic (seperti application/octet-stream),
    // gunakan MIME yang sesuai ekstensi agar DownloadManager/MediaStore tidak menambahkan ".bin".
    if (ext != null && (normalizedIncoming == null || isGenericMimeType(normalizedIncoming))) {
      EXTENSION_TO_MIME[ext]?.let { return it }
      systemExtToMime(ext)?.takeIf { it.isNotBlank() }?.let { return it }
    }

    if (ext != null) {
      val knownMime = EXTENSION_TO_MIME[ext]
      if (knownMime != null && (normalizedIncoming == null || normalizedIncoming == "text/plain" && ext == "md")) {
        return knownMime
      }
    }

    return normalizedIncoming ?: "application/octet-stream"
  }

  /**
   * Menentukan nama file akhir dengan menjaga ekstensi asli file:
   * 1. Nama dari atribut HTML `<a download="...">` (atau `File.name` dari `createObjectURL`)
   * 2. Nama dari header `Content-Disposition` (termasuk `filename*=`)
   * 3. Segmen nama file dari URL HTTPS
   * 4. Nama cadangan dengan ekstensi dari MIME type (tidak pernah menimpa ekstensi asli dengan `.bin`)
   */
  fun resolveFileName(
    url: String?,
    contentDisposition: String?,
    mimeType: String?,
    suggestedName: String? = null,
    timestampMs: Long = System.currentTimeMillis(),
    systemMimeToExt: (String) -> String? = { mime ->
      runCatching { MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) }.getOrNull()
    },
  ): String {
    val candidate =
      sanitizeFileName(suggestedName)?.takeIf { !isPlaceholderFileName(it) }
        ?: parseContentDispositionFileName(contentDisposition)
        ?: extractFileNameFromUrl(url)

    val inferredExt = extensionForMimeType(mimeType, systemMimeToExt)

    if (candidate != null) {
      return if (hasValidExtension(candidate)) {
        candidate
      } else if (inferredExt != null) {
        "$candidate.$inferredExt"
      } else {
        candidate
      }
    }

    val ext = inferredExt ?: "bin"
    return "download_$timestampMs.$ext"
  }
}
