package com.materialvpn.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.materialvpn.ui.theme.Dimens
import com.materialvpn.ui.theme.VpnPillShape

/** Semantic status colors are always paired with an icon and a text label. */
enum class StatusTone {
    NEUTRAL,
    ACTIVE,
    BUSY,
    ERROR,
}

@Composable
fun StatusBadge(
    text: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
) {
    val icon = tone.icon()
    val containerColor = tone.containerColor()
    val contentColor = tone.contentColor()
    Surface(
        modifier = modifier.heightIn(min = Dimens.BadgeMinHeight),
        shape = VpnPillShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier =
                Modifier.padding(
                    horizontal = Dimens.BadgeHorizontalPadding,
                    vertical = Dimens.BadgeVerticalPadding,
                ),
            horizontalArrangement = Arrangement.spacedBy(Dimens.InlineGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(Dimens.BadgeIconSize),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun StatusTone.icon(): ImageVector =
    when (this) {
        StatusTone.NEUTRAL -> Icons.Rounded.Info
        StatusTone.ACTIVE -> Icons.Rounded.CheckCircle
        StatusTone.BUSY -> Icons.Rounded.Refresh
        StatusTone.ERROR -> Icons.Rounded.Warning
    }

@Composable
private fun StatusTone.containerColor(): Color =
    when (this) {
        StatusTone.NEUTRAL -> MaterialTheme.colorScheme.surfaceContainerHighest
        StatusTone.ACTIVE -> MaterialTheme.colorScheme.primaryContainer
        StatusTone.BUSY -> MaterialTheme.colorScheme.tertiaryContainer
        StatusTone.ERROR -> MaterialTheme.colorScheme.errorContainer
    }

@Composable
private fun StatusTone.contentColor(): Color =
    when (this) {
        StatusTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
        StatusTone.ACTIVE -> MaterialTheme.colorScheme.onPrimaryContainer
        StatusTone.BUSY -> MaterialTheme.colorScheme.onTertiaryContainer
        StatusTone.ERROR -> MaterialTheme.colorScheme.onErrorContainer
    }
