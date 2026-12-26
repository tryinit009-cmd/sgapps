package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R

/**
 * Tombol mengambang yang dapat digeser bebas tanpa relayout (GPU graphicsLayer) dan otomatis
 * mengikuti warna tema utama aplikasi/halaman web. Membuka menu Back, Forward, Home, Refresh,
 * Split Screen, dan Exit.
 */
@Composable
fun FloatingNavOverlay(
  isExpanded: Boolean,
  canGoBack: Boolean,
  canGoForward: Boolean,
  isSplitScreen: Boolean,
  accentColor: Color,
  onAccentColor: Color,
  onToggleMenu: () -> Unit,
  onCloseMenu: () -> Unit,
  onBack: () -> Unit,
  onForward: () -> Unit,
  onHome: () -> Unit,
  onRefresh: () -> Unit,
  onToggleSplitScreen: () -> Unit,
  onOpenInBrowser: () -> Unit,
  onExit: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val animatedAccent by
    animateColorAsState(
      targetValue = accentColor,
      animationSpec = tween(durationMillis = 280),
      label = "FloatingAccentColor",
    )
  val animatedOnAccent by
    animateColorAsState(
      targetValue = onAccentColor,
      animationSpec = tween(durationMillis = 280),
      label = "FloatingOnAccentColor",
    )

  BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val buttonSizeDp = 48.dp
    val marginDp = 14.dp
    val menuWidthDp = 196.dp
    val estimatedMenuHeightDp = 362.dp
    val gapDp = 10.dp

    val buttonSizePx = with(density) { buttonSizeDp.toPx() }
    val marginPx = with(density) { marginDp.toPx() }
    val menuWidthPx = with(density) { menuWidthDp.toPx() }
    val menuHeightPx = with(density) { estimatedMenuHeightDp.toPx() }
    val gapPx = with(density) { gapDp.toPx() }

    val maxWidthPx = constraints.maxWidth.toFloat()
    val maxHeightPx = constraints.maxHeight.toFloat()

    val minX = marginPx
    val minY = marginPx
    val maxX = (maxWidthPx - buttonSizePx - marginPx).coerceAtLeast(minX)
    val maxY = (maxHeightPx - buttonSizePx - marginPx).coerceAtLeast(minY)
    val defaultCenterY = ((minY + maxY) / 2f).coerceIn(minY, maxY)

    var hasUserDragged by remember { mutableStateOf(false) }
    var rawOffsetX by remember { mutableFloatStateOf(maxX) }
    var rawOffsetY by remember { mutableFloatStateOf(defaultCenterY) }

    // Clamping langsung tanpa LaunchedEffect agar animasi keyboard tidak memicu extra recomposition
    val clampedX = (if (hasUserDragged) rawOffsetX else maxX).coerceIn(minX, maxX)
    val clampedY =
      (if (hasUserDragged) rawOffsetY else defaultCenterY).coerceIn(minY, maxY)

    val latestMinX by rememberUpdatedState(minX)
    val latestMinY by rememberUpdatedState(minY)
    val latestMaxX by rememberUpdatedState(maxX)
    val latestMaxY by rememberUpdatedState(maxY)

    // Scrim transparan untuk menutup menu saat area luar disentuh
    if (isExpanded) {
      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .clickable(
              interactionSource = remember { MutableInteractionSource() },
              indication = null,
              onClick = onCloseMenu,
            )
      )
    }

    val isRightHalf = clampedX + buttonSizePx / 2f > maxWidthPx / 2f
    val isBottomHalf = clampedY + buttonSizePx / 2f > maxHeightPx / 2f

    val menuMaxX = (maxWidthPx - menuWidthPx - marginPx).coerceAtLeast(marginPx)
    val menuMaxY = (maxHeightPx - menuHeightPx - marginPx).coerceAtLeast(marginPx)

    val menuX =
      if (isRightHalf) {
        (clampedX + buttonSizePx - menuWidthPx).coerceIn(marginPx, menuMaxX)
      } else {
        clampedX.coerceIn(marginPx, menuMaxX)
      }

    val menuY =
      if (isBottomHalf) {
        (clampedY - menuHeightPx - gapPx).coerceIn(marginPx, menuMaxY)
      } else {
        (clampedY + buttonSizePx + gapPx).coerceIn(marginPx, menuMaxY)
      }

    val transformOrigin =
      TransformOrigin(
        pivotFractionX = if (isRightHalf) 0.9f else 0.1f,
        pivotFractionY = if (isBottomHalf) 1f else 0f,
      )

    AnimatedVisibility(
      visible = isExpanded,
      enter =
        fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
          scaleIn(
            initialScale = 0.88f,
            transformOrigin = transformOrigin,
            animationSpec =
              spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium,
              ),
          ),
      exit =
        fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
          scaleOut(targetScale = 0.88f, transformOrigin = transformOrigin),
      modifier =
        Modifier.graphicsLayer {
          translationX = menuX
          translationY = menuY
        },
    ) {
      Surface(
        modifier = Modifier.width(menuWidthDp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        tonalElevation = 8.dp,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
      ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
          FloatingMenuActionRow(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            label = stringResource(R.string.nav_back),
            enabled = canGoBack,
            testTag = "menu_back_button",
            onClick = {
              onCloseMenu()
              onBack()
            },
          )
          FloatingMenuActionRow(
            icon = Icons.AutoMirrored.Rounded.ArrowForward,
            label = stringResource(R.string.nav_forward),
            enabled = canGoForward,
            testTag = "menu_forward_button",
            onClick = {
              onCloseMenu()
              onForward()
            },
          )
          FloatingMenuActionRow(
            icon = Icons.Rounded.Home,
            label = stringResource(R.string.nav_home),
            enabled = true,
            testTag = "menu_home_button",
            onClick = {
              onCloseMenu()
              onHome()
            },
          )
          FloatingMenuActionRow(
            icon = Icons.Rounded.Refresh,
            label = stringResource(R.string.nav_refresh),
            enabled = true,
            testTag = "menu_refresh_button",
            onClick = {
              onCloseMenu()
              onRefresh()
            },
          )
          FloatingMenuActionRow(
            icon = if (isSplitScreen) Icons.Rounded.Fullscreen else Icons.Rounded.VerticalSplit,
            label = stringResource(if (isSplitScreen) R.string.nav_close_split else R.string.nav_split_screen),
            enabled = true,
            tint = if (isSplitScreen) animatedAccent else MaterialTheme.colorScheme.onSurface,
            testTag = "menu_split_button",
            onClick = {
              onCloseMenu()
              onToggleSplitScreen()
            },
          )
          FloatingMenuActionRow(
            icon = Icons.Rounded.OpenInBrowser,
            label = stringResource(R.string.nav_open_in_browser),
            enabled = true,
            testTag = "menu_open_browser_button",
            onClick = {
              onCloseMenu()
              onOpenInBrowser()
            },
          )
          HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
          )
          FloatingMenuActionRow(
            icon = Icons.AutoMirrored.Rounded.ExitToApp,
            label = stringResource(R.string.nav_exit),
            enabled = true,
            tint = MaterialTheme.colorScheme.error,
            testTag = "menu_exit_button",
            onClick = {
              onCloseMenu()
              onExit()
            },
          )
        }
      }
    }

    val iconRotation by
      animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "FloatingMenuIconRotation",
      )

    Surface(
      onClick = onToggleMenu,
      modifier =
        Modifier
          .graphicsLayer {
            translationX = clampedX
            translationY = clampedY
          }
          .size(buttonSizeDp)
          .minimumInteractiveComponentSize()
          .testTag("floating_nav_button")
          .pointerInput(Unit) {
            detectDragGestures { change, dragAmount ->
              change.consume()
              if (!hasUserDragged) {
                rawOffsetX = latestMaxX.coerceIn(latestMinX, latestMaxX)
                rawOffsetY = ((latestMinY + latestMaxY) / 2f).coerceIn(latestMinY, latestMaxY)
                hasUserDragged = true
              }
              rawOffsetX = (rawOffsetX + dragAmount.x).coerceIn(latestMinX, latestMaxX)
              rawOffsetY = (rawOffsetY + dragAmount.y).coerceIn(latestMinY, latestMaxY)
            }
          },
      shape = CircleShape,
      color = animatedAccent,
      contentColor = animatedOnAccent,
      shadowElevation = 6.dp,
      tonalElevation = 2.dp,
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          imageVector = if (isExpanded) Icons.Rounded.Close else Icons.Rounded.Apps,
          contentDescription = stringResource(if (isExpanded) R.string.menu_close else R.string.menu_open),
          modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = iconRotation },
        )
      }
    }
  }
}

@Composable
private fun FloatingMenuActionRow(
  icon: ImageVector,
  label: String,
  enabled: Boolean,
  testTag: String,
  onClick: () -> Unit,
  tint: Color = MaterialTheme.colorScheme.onSurface,
) {
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .testTag(testTag)
        .clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 10.dp)
        .alpha(if (enabled) 1f else 0.36f),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.Start,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = label,
      tint = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(20.dp),
    )
    Spacer(modifier = Modifier.width(12.dp))
    Text(
      text = label,
      style = MaterialTheme.typography.labelLarge,
      color = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
