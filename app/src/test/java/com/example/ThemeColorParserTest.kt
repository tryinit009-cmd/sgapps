package com.example

import com.example.ui.theme.ThemeColorParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThemeColorParserTest {

  @Test
  fun parseHexColors() {
    assertEquals(0xFF0B7A6EL, ThemeColorParser.parseCssColorToArgb("#0B7A6E"))
    assertEquals(0xFF0B7A6EL, ThemeColorParser.parseCssColorToArgb("  #0b7a6e  "))
    assertEquals(0xFFFF00AAL, ThemeColorParser.parseCssColorToArgb("#f0a"))
    assertEquals(0xFF112233L, ThemeColorParser.parseCssColorToArgb("#112233ff"))
  }

  @Test
  fun parseRgbAndRgbaColors() {
    assertEquals(0xFF0B7A6EL, ThemeColorParser.parseCssColorToArgb("rgb(11, 122, 110)"))
    assertEquals(0xFF0B7A6EL, ThemeColorParser.parseCssColorToArgb("rgba(11, 122, 110, 0.9)"))
    assertEquals(0xFFFF8800L, ThemeColorParser.parseCssColorToArgb("rgb(255 136 0 / 1)"))
  }

  @Test
  fun rejectsTransparentAndInvalidValues() {
    assertNull(ThemeColorParser.parseCssColorToArgb(null))
    assertNull(ThemeColorParser.parseCssColorToArgb(""))
    assertNull(ThemeColorParser.parseCssColorToArgb("transparent"))
    assertNull(ThemeColorParser.parseCssColorToArgb("none"))
    assertNull(ThemeColorParser.parseCssColorToArgb("#11223320"))
    assertNull(ThemeColorParser.parseCssColorToArgb("rgba(255, 255, 255, 0.1)"))
    assertNull(ThemeColorParser.parseCssColorToArgb("#12"))
    assertNull(ThemeColorParser.parseCssColorToArgb("hsl(120, 50%, 50%)"))
  }

  @Test
  fun contrastSelectionForDarkAndLightBackgrounds() {
    // Teal gelap -> ikon putih
    assertEquals(0xFFFFFFFFL, ThemeColorParser.computeContrastingContentArgb(0xFF0B7A6EL))
    // Hitam -> ikon putih
    assertEquals(0xFFFFFFFFL, ThemeColorParser.computeContrastingContentArgb(0xFF000000L))
    // Putih / kuning terang -> ikon gelap
    assertEquals(0xFF101816L, ThemeColorParser.computeContrastingContentArgb(0xFFFFFFFFL))
    assertEquals(0xFF101816L, ThemeColorParser.computeContrastingContentArgb(0xFFFFEE58L))
  }
}
