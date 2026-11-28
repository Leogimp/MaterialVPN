package com.materialvpn.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.materialvpn.ui.theme.Dimens

/** A tonal, shadow-free card. Clickable cards retain a 48 dp minimum target. */
@Composable
fun VpnCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors =
        CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        )
    val cardModifier =
        if (onClick != null) {
            modifier.sizeIn(
                minWidth = Dimens.MinTouchTarget,
                minHeight = Dimens.MinTouchTarget,
            )
        } else {
            modifier
        }

    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = cardModifier,
            shape = MaterialTheme.shapes.large,
            colors = colors,
            elevation = CardDefaults.cardElevation(defaultElevation = Dimens.ElevationNone),
        ) {
            CardContent(content)
        }
    } else {
        Card(
            modifier = cardModifier,
            shape = MaterialTheme.shapes.large,
            colors = colors,
            elevation = CardDefaults.cardElevation(defaultElevation = Dimens.ElevationNone),
        ) {
            CardContent(content)
        }
    }
}

@Composable
private fun CardContent(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.padding(Dimens.CardPadding),
        verticalArrangement = Arrangement.spacedBy(Dimens.CardContentGap),
        content = content,
    )
}
