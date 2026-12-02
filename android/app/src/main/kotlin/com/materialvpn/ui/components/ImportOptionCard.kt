package com.materialvpn.ui.components

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.materialvpn.ui.theme.Dimens

/** A tall, clearly clickable import option with a decorative leading icon. */
@Composable
fun ImportOptionCard(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    VpnCard(
        modifier = modifier.heightIn(min = Dimens.ImportOptionMinHeight),
        onClick = onClick,
    ) {
        VpnIconTile(
            icon = icon,
            size = Dimens.IconTileSmall,
            iconSize = Dimens.CompactIconSize,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
