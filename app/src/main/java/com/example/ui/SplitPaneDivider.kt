package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R

/**
 * Pembatas adaptif untuk mode Split Screen (atas-bawah di potret, kiri-kanan di lanskap).
 * Dapat digeser untuk mengubah rasio layar, mengetuk chip 1/2 untuk memindah fokus, atau menutup split.
 */
@Composable
fun SplitPaneDivider(
  isHorizontalSplit: Boolean,
  activePane: PaneId,
  accentColor: Color,
  onAccentColor: Color,
  onDragDelta: (deltaPx: Float) -> Unit,
  onSelectPane: (PaneId) -> Unit,
  onCloseSplit: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val resizeDescription = stringResource(R.string.split_resize_handle)
  val bgColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f)
  val latestOnDragDelta by rememberUpdatedState(onDragDelta)

  if (isHorizontalSplit) {
    // Lanskap: pembatas vertikal di antara layar kiri & kanan
    Surface(
      color = bgColor,
      tonalElevation = 2.dp,
      modifier =
        modifier
          .fillMaxHeight()
          .width(48.dp)
          .semantics { contentDescription = resizeDescription }
          .pointerInput(Unit) {
            detectDragGestures { change, dragAmount ->
              change.consume()
              latestOnDragDelta(dragAmount.x)
            }
          }
          .testTag("split_divider"),
    ) {
      Column(
        modifier = Modifier.fillMaxHeight().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          PaneChip(
            label = "1",
            selected = activePane == PaneId.PRIMARY,
            accentColor = accentColor,
            onAccentColor = onAccentColor,
            onClick = { onSelectPane(PaneId.PRIMARY) },
            contentDesc = stringResource(R.string.split_pane_1),
            testTag = "split_focus_primary",
          )
          PaneChip(
            label = "2",
            selected = activePane == PaneId.SECONDARY,
            accentColor = accentColor,
            onAccentColor = onAccentColor,
            onClick = { onSelectPane(PaneId.SECONDARY) },
            contentDesc = stringResource(R.string.split_pane_2),
            testTag = "split_focus_secondary",
          )
        }

        Box(
          modifier =
            Modifier
              .width(4.dp)
              .height(36.dp)
              .clip(CircleShape)
              .background(accentColor.copy(alpha = 0.72f))
        )

        IconButton(
          onClick = onCloseSplit,
          modifier = Modifier.testTag("split_close_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.split_close),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
          )
        }
      }
    }
  } else {
    // Potret: pembatas horizontal di antara layar atas & bawah
    Surface(
      color = bgColor,
      tonalElevation = 2.dp,
      modifier =
        modifier
          .fillMaxWidth()
          .height(48.dp)
          .semantics { contentDescription = resizeDescription }
          .pointerInput(Unit) {
            detectDragGestures { change, dragAmount ->
              change.consume()
              latestOnDragDelta(dragAmount.y)
            }
          }
          .testTag("split_divider"),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          PaneChip(
            label = "1",
            selected = activePane == PaneId.PRIMARY,
            accentColor = accentColor,
            onAccentColor = onAccentColor,
            onClick = { onSelectPane(PaneId.PRIMARY) },
            contentDesc = stringResource(R.string.split_pane_1),
            testTag = "split_focus_primary",
          )
          PaneChip(
            label = "2",
            selected = activePane == PaneId.SECONDARY,
            accentColor = accentColor,
            onAccentColor = onAccentColor,
            onClick = { onSelectPane(PaneId.SECONDARY) },
            contentDesc = stringResource(R.string.split_pane_2),
            testTag = "split_focus_secondary",
          )
        }

        Box(
          modifier =
            Modifier
              .width(44.dp)
              .height(4.dp)
              .clip(CircleShape)
              .background(accentColor.copy(alpha = 0.72f))
        )

        IconButton(
          onClick = onCloseSplit,
          modifier = Modifier.testTag("split_close_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.split_close),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun PaneChip(
  label: String,
  selected: Boolean,
  accentColor: Color,
  onAccentColor: Color,
  onClick: () -> Unit,
  contentDesc: String,
  testTag: String,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(10.dp),
    color = if (selected) accentColor else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
    contentColor = if (selected) onAccentColor else MaterialTheme.colorScheme.onSurfaceVariant,
    modifier =
      Modifier
        .minimumInteractiveComponentSize()
        .semantics { contentDescription = contentDesc }
        .testTag(testTag),
  ) {
    Box(
      modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
      )
    }
  }
}
