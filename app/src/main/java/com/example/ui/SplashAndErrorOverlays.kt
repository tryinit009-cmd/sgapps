package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.updater.AppUpdateInfo
import com.example.updater.UpdateDownloadState
import com.example.updater.UpdateDownloader
import com.example.updater.UpdateInstallState
import com.example.ui.theme.SplashAccentMint
import com.example.ui.theme.SplashGradientBottom
import com.example.ui.theme.SplashGradientTop

@Composable
fun SplashScreenOverlay(
  visible: Boolean,
  modifier: Modifier = Modifier,
) {
  AnimatedVisibility(
    visible = visible,
    enter = fadeIn(tween(100)),
    exit =
      fadeOut(tween(durationMillis = 220, easing = FastOutSlowInEasing)) +
        scaleOut(
          targetScale = 1.035f,
          animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        ),
    modifier = modifier,
  ) {
    Box(
      modifier =
        Modifier
          .fillMaxSize()
          .background(
            brush = Brush.verticalGradient(listOf(SplashGradientTop, SplashGradientBottom))
          )
          .padding(32.dp),
      contentAlignment = Alignment.Center,
    ) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        Surface(
          modifier = Modifier.size(108.dp),
          shape = RoundedCornerShape(28.dp),
          shadowElevation = 8.dp,
          color = Color.White,
        ) {
          Image(
            painter = painterResource(id = R.drawable.img_launcher_foreground),
            contentDescription = stringResource(R.string.app_name),
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(6.dp),
          )
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
          text = stringResource(R.string.app_name),
          style = MaterialTheme.typography.headlineMedium,
          color = Color.White,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text = stringResource(R.string.loading_app),
          style = MaterialTheme.typography.bodyMedium,
          color = SplashAccentMint.copy(alpha = 0.9f),
        )
        Spacer(modifier = Modifier.height(28.dp))
        CircularProgressIndicator(
          modifier = Modifier.size(28.dp),
          strokeWidth = 2.5.dp,
          color = SplashAccentMint,
          trackColor = Color.White.copy(alpha = 0.2f),
        )
      }
    }
  }
}

@Composable
fun WebErrorScreen(
  errorState: WebErrorState,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier.fillMaxSize(),
    color = MaterialTheme.colorScheme.background,
  ) {
    Box(
      modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 32.dp),
      contentAlignment = Alignment.Center,
    ) {
      Column(
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        if (errorState.isSslError) {
          Surface(
            modifier = Modifier.size(96.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.errorContainer,
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.GppBad,
                contentDescription = stringResource(R.string.error_ssl_title),
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(48.dp),
              )
            }
          }
        } else {
          Image(
            painter = painterResource(id = R.drawable.img_offline_signal),
            contentDescription = stringResource(R.string.error_title),
            contentScale = ContentScale.Crop,
            modifier =
              Modifier
                .fillMaxWidth(0.76f)
                .height(176.dp)
                .clip(RoundedCornerShape(24.dp)),
          )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
          text =
            stringResource(
              if (errorState.isSslError) R.string.error_ssl_title else R.string.error_title
            ),
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onBackground,
          textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
          text =
            when {
              errorState.isSslError -> stringResource(R.string.error_ssl_message)
              !errorState.message.isNullOrBlank() -> errorState.message
              else -> stringResource(R.string.error_default_message)
            },
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )

        if (errorState.failingUrl.isNotBlank()) {
          Spacer(modifier = Modifier.height(14.dp))
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
          ) {
            Text(
              text = errorState.failingUrl,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
          }
        }

        Spacer(modifier = Modifier.height(28.dp))

        Button(
          onClick = onRetry,
          modifier = Modifier.height(48.dp).testTag("retry_button"),
          shape = RoundedCornerShape(14.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.size(8.dp))
          Text(
            text = stringResource(R.string.retry),
            style = MaterialTheme.typography.labelLarge,
          )
        }
      }
    }
  }
}

@Composable
fun ExitConfirmationDialog(
  onConfirmExit: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = stringResource(R.string.exit_dialog_title),
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Text(
        text = stringResource(R.string.exit_dialog_message),
        style = MaterialTheme.typography.bodyMedium,
      )
    },
    confirmButton = {
      Button(
        onClick = onConfirmExit,
        modifier = Modifier.height(48.dp).testTag("exit_confirm_button"),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
          ),
      ) {
        Text(text = stringResource(R.string.exit_confirm))
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp).testTag("exit_cancel_button"),
      ) {
        Text(text = stringResource(R.string.cancel))
      }
    },
  )
}

@Composable
fun AppUpdateDialog(
  updateInfo: AppUpdateInfo,
  downloadState: UpdateDownloadState,
  installState: UpdateInstallState,
  onStartUpdate: () -> Unit,
  onInstallReady: () -> Unit,
  onGrantInstallPermission: () -> Unit,
  onRetryDownload: () -> Unit,
  onDismiss: () -> Unit,
) {
  val isIdle = downloadState is UpdateDownloadState.Idle
  val isDownloading = downloadState is UpdateDownloadState.Downloading
  val isDownloadReady = downloadState is UpdateDownloadState.Ready
  val isDownloadFailed = downloadState is UpdateDownloadState.Failed

  val isInstalling =
    installState is UpdateInstallState.Preparing ||
      installState is UpdateInstallState.WaitingConfirmation ||
      installState is UpdateInstallState.Installing
  val needsPermission = installState is UpdateInstallState.NeedsPermission
  val isBusy = isDownloading || isInstalling

  AlertDialog(
    onDismissRequest = { if (!isInstalling) onDismiss() },
    icon = {
      Icon(
        imageVector =
          if (isDownloadReady && !isInstalling && !needsPermission) {
            Icons.Rounded.CheckCircle
          } else {
            Icons.Rounded.SystemUpdate
          },
        contentDescription = stringResource(R.string.update_available_title),
        tint =
          if (isDownloadReady && !isInstalling && !needsPermission) {
            MaterialTheme.colorScheme.secondary
          } else {
            MaterialTheme.colorScheme.primary
          },
        modifier = Modifier.size(28.dp),
      )
    },
    title = {
      Text(
        text =
          stringResource(
            if (isInstalling) R.string.update_installing_title else R.string.update_available_title
          ),
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
      )
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
        ) {
          Text(
            text =
              stringResource(
                R.string.update_available_version,
                BuildConfig.VERSION_NAME,
                updateInfo.versionName,
              ),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          )
        }

        if (!isInstalling) {
          Text(
            text = updateInfo.releaseNotes.ifBlank { stringResource(R.string.update_default_notes) },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        when {
          installState is UpdateInstallState.Preparing -> {
            ProgressStatusBlock(
              label = stringResource(R.string.update_preparing_percent, installState.progressPercent),
              sizeText = null,
              progressPercent = installState.progressPercent,
              accentColor = MaterialTheme.colorScheme.primary,
            )
          }
          installState is UpdateInstallState.WaitingConfirmation -> {
            ProgressStatusBlock(
              label = stringResource(R.string.update_waiting_confirm),
              sizeText = null,
              progressPercent = null,
              accentColor = MaterialTheme.colorScheme.primary,
            )
          }
          installState is UpdateInstallState.Installing -> {
            ProgressStatusBlock(
              label = stringResource(R.string.update_installing_percent, installState.progressPercent),
              sizeText = null,
              progressPercent = installState.progressPercent.takeIf { it > 0 },
              accentColor = MaterialTheme.colorScheme.secondary,
            )
          }
          installState is UpdateInstallState.NeedsPermission -> {
            Text(
              text = stringResource(R.string.update_install_permission_hint),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          installState is UpdateInstallState.Cancelled -> {
            Text(
              text = stringResource(R.string.update_install_cancelled),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          installState is UpdateInstallState.Failed -> {
            Text(
              text = installState.reason?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.update_install_failed),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
            )
          }
          downloadState is UpdateDownloadState.Downloading -> {
            val pct = downloadState.progressPercent
            val downloadedStr = UpdateDownloader.formatBytesShort(downloadState.downloadedBytes)
            val totalStr = UpdateDownloader.formatBytesShort(downloadState.totalBytes)
            val sizeText =
              when {
                downloadedStr != null && totalStr != null -> "$downloadedStr / $totalStr"
                downloadedStr != null -> downloadedStr
                else -> null
              }
            ProgressStatusBlock(
              label =
                if (pct != null) {
                  stringResource(R.string.update_downloading_percent, pct)
                } else {
                  stringResource(R.string.update_downloading_simple)
                },
              sizeText = sizeText,
              progressPercent = pct?.takeIf { it > 0 },
              accentColor = MaterialTheme.colorScheme.primary,
            )
          }
          downloadState is UpdateDownloadState.Ready -> {
            val totalStr = UpdateDownloader.formatBytesShort(downloadState.totalBytes)
            Text(
              text =
                if (totalStr != null) {
                  stringResource(R.string.update_ready_hint_size, totalStr)
                } else {
                  stringResource(R.string.update_ready_hint)
                },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.secondary,
            )
          }
          isDownloadFailed -> {
            Text(
              text = stringResource(R.string.update_download_failed),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          when {
            needsPermission -> onGrantInstallPermission()
            isDownloadReady -> onInstallReady()
            isDownloadFailed -> onRetryDownload()
            isIdle -> onStartUpdate()
          }
        },
        enabled = !isBusy && (needsPermission || isDownloadReady || isDownloadFailed || isIdle),
        modifier = Modifier.height(48.dp).testTag("update_download_button"),
        shape = RoundedCornerShape(12.dp),
      ) {
        Icon(
          imageVector = if (isDownloading) Icons.Rounded.Download else Icons.Rounded.SystemUpdate,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.size(6.dp))
        Text(
          text =
            stringResource(
              when {
                needsPermission -> R.string.update_grant_permission
                isInstalling -> R.string.update_installing_label
                isDownloading -> R.string.update_downloading_label
                isDownloadReady -> R.string.update_install_now
                isDownloadFailed -> R.string.update_retry_simple
                else -> R.string.update_action_now
              }
            ),
        )
      }
    },
    dismissButton = {
      if (!isInstalling) {
        TextButton(
          onClick = onDismiss,
          modifier = Modifier.height(48.dp).testTag("update_later_button"),
        ) {
          Text(text = stringResource(R.string.update_later))
        }
      }
    },
  )
}

@Composable
private fun ProgressStatusBlock(
  label: String,
  sizeText: String?,
  progressPercent: Int?,
  accentColor: Color,
) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = accentColor,
      )
      if (!sizeText.isNullOrBlank()) {
        Text(
          text = sizeText,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    if (progressPercent != null) {
      LinearProgressIndicator(
        progress = { progressPercent / 100f },
        color = accentColor,
        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
      )
    } else {
      LinearProgressIndicator(
        color = accentColor,
        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
      )
    }
  }
}

@Composable
fun UpdateSuccessDialog(
  versionName: String,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector = Icons.Rounded.CheckCircle,
        contentDescription = stringResource(R.string.update_success_dialog_title),
        tint = MaterialTheme.colorScheme.secondary,
        modifier = Modifier.size(30.dp),
      )
    },
    title = {
      Text(
        text = stringResource(R.string.update_success_dialog_title),
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
      )
    },
    text = {
      Text(
        text = stringResource(R.string.update_success_dialog_message, versionName),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      Button(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp).testTag("update_success_ok_button"),
        shape = RoundedCornerShape(12.dp),
      ) {
        Text(text = stringResource(R.string.update_success_dialog_ok))
      }
    },
  )
}
