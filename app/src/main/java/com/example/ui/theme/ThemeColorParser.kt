package com.example.ui.theme

import kotlin.math.pow

/**
 * Mengurai warna tema CSS dari `<meta name="theme-color" content="...">` menjadi ARGB Long,
 * serta menghitung warna konten (putih/gelap) yang kontras untuk tombol mengambang.
 */
object ThemeColorParser {
  private const val WHITE_ARGB = 0xFFFFFFFFL
  private const val DARK_ARGB = 0xFF101816L

  fun parseCssColorToArgb(raw: String?): Long? {
    val input = raw?.trim()?.lowercase() ?: return null
    if (input.isEmpty() || input == "transparent" || input == "none") return null

    if (input.startsWith("#")) {
      val hex = input.substring(1)
      return when (hex.length) {
        3 -> {
          val r = hex[0].digitToIntOrNull(16) ?: return null
          val g = hex[1].digitToIntOrNull(16) ?: return null
          val b = hex[2].digitToIntOrNull(16) ?: return null
          val rr = (r shl 4) or r
          val gg = (g shl 4) or g
          val bb = (b shl 4) or b
          (0xFFL shl 24) or (rr.toLong() shl 16) or (gg.toLong() shl 8) or bb.toLong()
        }
        6 -> {
          val rgb = hex.toLongOrNull(16) ?: return null
          (0xFFL shl 24) or rgb
        }
        8 -> {
          // Format CSS #RRGGBBAA
          val rr = hex.substring(0, 2).toLongOrNull(16) ?: return null
          val gg = hex.substring(2, 4).toLongOrNull(16) ?: return null
          val bb = hex.substring(4, 6).toLongOrNull(16) ?: return null
          val aa = hex.substring(6, 8).toLongOrNull(16) ?: return null
          if (aa < 0x80L) return null
          (0xFFL shl 24) or (rr shl 16) or (gg shl 8) or bb
        }
        else -> null
      }
    }

    if (input.startsWith("rgb(") || input.startsWith("rgba(")) {
      val inner = input.substringAfter('(').substringBefore(')').trim()
      val parts = inner.split(Regex("[,\\s/]+")).filter { it.isNotEmpty() }
      if (parts.size < 3) return null
      val r = parts[0].toFloatOrNull()?.toInt()?.coerceIn(0, 255) ?: return null
      val g = parts[1].toFloatOrNull()?.toInt()?.coerceIn(0, 255) ?: return null
      val b = parts[2].toFloatOrNull()?.toInt()?.coerceIn(0, 255) ?: return null
      if (parts.size >= 4) {
        val alpha = parts[3].toFloatOrNull() ?: 1f
        if (alpha < 0.5f) return null
      }
      return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }

    return null
  }

  /**
   * Menghitung luminansi relatif WCAG (0..1) untuk memilih warna ikon yang kontras & terbaca jelas.
   */
  fun computeContrastingContentArgb(backgroundArgb: Long): Long {
    val r = linearize(((backgroundArgb shr 16) and 0xFFL) / 255.0)
    val g = linearize(((backgroundArgb shr 8) and 0xFFL) / 255.0)
    val b = linearize((backgroundArgb and 0xFFL) / 255.0)
    val luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b
    return if (luminance > 0.42) DARK_ARGB else WHITE_ARGB
  }

  private fun linearize(channel: Double): Double {
    return if (channel <= 0.03928) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
  }
}
