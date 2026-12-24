package com.example

import com.example.webview.GoogleAccountNavigationAction
import com.example.webview.GoogleAccountPreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleAccountPreferenceTest {

  @Test
  fun extractsAuthUserIndexFromGooglePathAndQuery() {
    assertEquals(3, GoogleAccountPreference.extractAuthUserIndex("https://myaccount.google.com/u/3/"))
    assertEquals(0, GoogleAccountPreference.extractAuthUserIndex("https://myaccount.google.com/u/0/"))
    assertEquals(2, GoogleAccountPreference.extractAuthUserIndex("https://mail.google.com/mail/u/2/#inbox"))
    assertEquals(4, GoogleAccountPreference.extractAuthUserIndex("https://aistudio.google.com/app/prompts?authuser=4"))
    assertEquals(1, GoogleAccountPreference.extractAuthUserIndex("https://drive.google.com/drive/u/1/my-drive"))
    assertNull(GoogleAccountPreference.extractAuthUserIndex("https://myaccount.google.com/"))
    assertNull(GoogleAccountPreference.extractAuthUserIndex("https://accounts.google.com/AccountChooser?authuser=0"))
    assertNull(GoogleAccountPreference.extractAuthUserIndex("https://sgapps.ai.studio/?authuser=3"))
  }

  @Test
  fun appliesPreferredAuthUserToGenericGoogleUrlsPreservingQueryAndFragment() {
    assertEquals(
      "https://myaccount.google.com/?authuser=3",
      GoogleAccountPreference.applyPreferredAuthUser("https://myaccount.google.com/", 3),
    )
    assertEquals(
      "https://mail.google.com/mail/?authuser=2#inbox",
      GoogleAccountPreference.applyPreferredAuthUser("https://mail.google.com/mail/#inbox", 2),
    )
    assertEquals(
      "https://drive.google.com/drive/search?q=pdf&authuser=4",
      GoogleAccountPreference.applyPreferredAuthUser("https://drive.google.com/drive/search?q=pdf", 4),
    )
  }

  @Test
  fun doesNotRewriteWhenIndexIsZeroAlreadyPresentOrNonGoogleOrAuthEndpoint() {
    assertNull(GoogleAccountPreference.applyPreferredAuthUser("https://myaccount.google.com/", 0))
    assertNull(GoogleAccountPreference.applyPreferredAuthUser("https://myaccount.google.com/u/1/", 3))
    assertNull(GoogleAccountPreference.applyPreferredAuthUser("https://drive.google.com/?authuser=2", 4))
    assertNull(GoogleAccountPreference.applyPreferredAuthUser("https://accounts.google.com/ServiceLogin", 3))
    assertNull(GoogleAccountPreference.applyPreferredAuthUser("https://sgapps.ai.studio/", 3))
  }

  @Test
  fun allowsSwitchingBackToAccountZeroThroughAccountsFlowWithoutRedirectingBack() {
    val enterAccounts =
      GoogleAccountPreference.decideNavigation(
        url = "https://accounts.google.com/AccountChooser?continue=https://myaccount.google.com/",
        currentUrl = "https://myaccount.google.com/u/3/",
        hasUserGesture = true,
        preferredIndex = 3,
        isInAccountsFlow = false,
        alreadyRewrittenHosts = emptySet(),
      )
    assertEquals(GoogleAccountNavigationAction.ALLOW_AS_IS, enterAccounts.action)
    assertTrue(enterAccounts.enterAccountsFlow)

    // Google mengarahkan balik ke URL polos untuk akun pertama (slot 0)
    val landOnAccountZero =
      GoogleAccountPreference.decideNavigation(
        url = "https://myaccount.google.com/",
        currentUrl = "https://accounts.google.com/AccountChooser",
        hasUserGesture = false,
        preferredIndex = 3,
        isInAccountsFlow = true,
        alreadyRewrittenHosts = emptySet(),
      )
    assertEquals(GoogleAccountNavigationAction.ALLOW_AND_SAVE_INDEX, landOnAccountZero.action)
    assertEquals(0, landOnAccountZero.indexToSave)
  }

  @Test
  fun allowsDirectGestureSwitchToDefaultAccountZeroOnSameGoogleHost() {
    val switchToZero =
      GoogleAccountPreference.decideNavigation(
        url = "https://mail.google.com/mail/",
        currentUrl = "https://mail.google.com/mail/u/2/#inbox",
        hasUserGesture = true,
        preferredIndex = 2,
        isInAccountsFlow = false,
        alreadyRewrittenHosts = emptySet(),
      )
    assertEquals(GoogleAccountNavigationAction.ALLOW_AND_SAVE_INDEX, switchToZero.action)
    assertEquals(0, switchToZero.indexToSave)
  }

  @Test
  fun rewritesOnlyOncePerHostWhenOpeningGoogleServiceFromOutside() {
    val firstOpen =
      GoogleAccountPreference.decideNavigation(
        url = "https://drive.google.com/",
        currentUrl = "https://sgapps.ai.studio/",
        hasUserGesture = true,
        preferredIndex = 4,
        isInAccountsFlow = false,
        alreadyRewrittenHosts = emptySet(),
      )
    assertEquals(GoogleAccountNavigationAction.REWRITE_TO_PREFERRED, firstOpen.action)
    assertEquals("https://drive.google.com/?authuser=4", firstOpen.targetUrl)
    assertEquals("drive.google.com", firstOpen.markHostRewritten)

    val secondOpenSameHost =
      GoogleAccountPreference.decideNavigation(
        url = "https://drive.google.com/",
        currentUrl = "https://drive.google.com/drive/u/0/",
        hasUserGesture = false,
        preferredIndex = 4,
        isInAccountsFlow = false,
        alreadyRewrittenHosts = setOf("drive.google.com"),
      )
    assertEquals(GoogleAccountNavigationAction.ALLOW_AS_IS, secondOpenSameHost.action)
  }
}
