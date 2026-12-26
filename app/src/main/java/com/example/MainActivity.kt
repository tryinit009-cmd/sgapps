package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.ui.SGAppsScreen
import com.example.ui.theme.SGAppsTheme
import java.net.InetAddress
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    prewarmHomeHostDns()
    enableEdgeToEdge()
    setContent {
      SGAppsTheme {
        SGAppsScreen()
      }
    }
  }

  private fun prewarmHomeHostDns() {
    val host = runCatching { URI(AppConfig.HOME_URL).host }.getOrNull()?.takeIf { it.isNotBlank() }
      ?: return
    lifecycleScope.launch(Dispatchers.IO) {
      runCatching { InetAddress.getByName(host) }
    }
  }
}
