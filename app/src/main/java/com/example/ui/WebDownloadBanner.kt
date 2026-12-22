package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.webview.WebDownloadItem
import com.example.webview.WebDownloadStatus
import com.example.webview.WebDownloadTracker

/**
 * Kartu status mengambang di bagian atas layar untuk menampilkan progres unduhan file
 * dari web app (persentase, ukuran, bilah progres) serta status selesai dengan tombol Buka.
 */
@Composable
fun WebDownloadBanner(
  items: List<WebDownloadItem>,
  accentColor: Color,
  onOpenItem: (WebDownloadItem) -> Unit,
  onDismissItem: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  AnimatedVisibility(
    visible = items.isNotEmpty(),
    enter =
      fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
        slideInVertically(
          initialOffsetY = { -it },
          animationSpec =
            spring(
              dampingRatio = Spring.DampingRatioNoBouncy,
              stiffness = Spring.StiffnessMediumLow,
            ),
        ),
    exit =
      fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
        slideOutVertically(targetOffsetY = { -it }),
    modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
  ) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
      Surface(
        modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth().testTag("web_download_banner"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        tonalElevation = 8.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
      ) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
          items.forEachIndexed { index, item ->
            WebDownloadRow(
              item = item,
              accentColor = accentColor,
              onOpen = { onOpenItem(item) },
              onDismiss = { onDismissItem(item.id) },
            )
            if (index < items.lastIndex) {
              HorizontalDivider(
                modifier = Modifier.padding(horizontal = 14.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun WebDownloadRow(
  item: WebDownloadItem,
  accentColor: Color,
  onOpen: () -> Unit,
  onDismiss: () -> Unit,
) {
  val isActive =
    item.status == WebDownloadStatus.PREPARING || item.status == WebDownloadStatus.DOWNLOADING
  val isCompleted = item.status == WebDownloadStatus.COMPLETED
  val isFailed = item.status == WebDownloadStatus.FAILED

  val badgeColor =
    when {
      isCompleted -> MaterialTheme.colorScheme.secondary
      isFailed -> MaterialTheme.colorScheme.error
      else -> accentColor
    }

  val statusText =
    when (item.status) {
      WebDownloadStatus.PREPARING -> stringResource(R.string.web_download_preparing)
      WebDownloadStatus.DOWNLOADING -> {
        WebDownloadTracker.formatProgressSummary(
          downloadedBytes = item.downloadedBytes,
          totalBytes = item.totalBytes,
          progressPercent = item.progressPercent,
        ) ?: stringResource(R.string.web_download_in_progress)
      }
      WebDownloadStatus.COMPLETED -> {
        val sizeSummary =
          WebDownloadTracker.formatProgressSummary(
            downloadedBytes = item.downloadedBytes,
            totalBytes = item.totalBytes,
            progressPercent = null,
          )
        if (!sizeSummary.isNullOrBlank()) {
          stringResource(R.string.web_download_completed_size, sizeSummary)
        } else {
          stringResource(R.string.web_download_completed)
        }
      }
      WebDownloadStatus.FAILED -> stringResource(R.string.download_failed)
    }

  Row(
    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Surface(
      modifier = Modifier.size(36.dp),
      shape = CircleShape,
      color = badgeColor.copy(alpha = 0.14f),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          imageVector =
            when {
              isCompleted -> Icons.Rounded.CheckCircle
              isFailed -> Icons.Rounded.ErrorOutline
              else -> Icons.Rounded.Download
            },
          contentDescription = statusText,
          tint = badgeColor,
          modifier = Modifier.size(20.dp),
        )
      }
    }

    Spacer(modifier = Modifier.width(12.dp))

    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Text(
        text = item.fileName,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = statusText,
        style = MaterialTheme.typography.labelSmall,
        color = if (isActive) MaterialTheme.colorScheme.onSurfaceVariant else badgeColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (isActive) {
        val pct = item.progressPercent
        Spacer(modifier = Modifier.height(1.dp))
        if (pct != null && pct > 0) {
          LinearProgressIndicator(
            progress = { pct / 100f },
            color = accentColor,
            trackColor = accentColor.copy(alpha = 0.16f),
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
          )
        } else {
          LinearProgressIndicator(
            color = accentColor,
            trackColor = accentColor.copy(alpha = 0.16f),
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
          )
        }
      }
    }

    if (isCompleted) {
      TextButton(
        onClick = onOpen,
        modifier = Modifier.height(48.dp).testTag("web_download_open_button"),
      ) {
        Text(
          text = stringResource(R.string.web_download_open),
          color = badgeColor,
        )
      }
    }

    IconButton(
      onClick = onDismiss,
      modifier = Modifier.testTag("web_download_dismiss_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.Close,
        contentDescription = stringResource(R.string.web_download_dismiss),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}
