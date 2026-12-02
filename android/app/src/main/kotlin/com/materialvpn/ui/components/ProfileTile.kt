package com.materialvpn.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.materialvpn.R
import com.materialvpn.ui.theme.Dimens
import com.materialvpn.ui.theme.VpnPillShape

/**
 * A selectable profile tile in the app's seamless Material 3 style: one flat
 * tonal surface with no border and no shadow, matching the other cards in the
 * app. The whole tile selects; selection is signaled by the card background
 * itself — unselected cards use surfaceContainer, selected cards step up to
 * the slightly brighter surfaceContainerHighest — with no trailing check
 * icon and no saturated fill or outline.
 *
 * Layout follows the M3 list-item pattern: a header row (icon, name, protocol,
 * host) plus a footer row holding the latency pill and two compact icon
 * actions, Connect and Delete, both at the 48 dp touch target. The Connect
 * action promotes from tonal to primary-filled while the tile is selected, so
 * the selected tile reads as "ready to connect".
 */
@Composable
fun ProfileTile(
    title: String,
    subtitle: String,
    latencyText: String,
    selected: Boolean,
    onClick: () -> Unit,
    onConnect: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    host: String = "",
) {
    val selectedState =
        stringResource(
            if (selected) R.string.common_profile_selected_state else R.string.common_profile_not_selected_state,
        )
    val selectDescription = stringResource(R.string.common_profile_select_description, title)
    val connectDescription = stringResource(R.string.common_profile_connect_description, title)
    val deleteDescription = stringResource(R.string.common_profile_delete_description, title)

    Card(
        modifier =
            modifier
                .fillMaxWidth()
                .selectable(
                    selected = selected,
                    onClick = onClick,
                    role = Role.RadioButton,
                ).semantics(mergeDescendants = true) {
                    contentDescription = selectDescription
                    stateDescription = selectedState
                },
        shape = MaterialTheme.shapes.large,
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (selected) {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = Dimens.ElevationNone),
    ) {
        Column(
            modifier = Modifier.padding(Dimens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.CardContentGap),
        ) {
            // Header: icon, identity.
            Row(
                horizontalArrangement = Arrangement.spacedBy(Dimens.CardContentGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VpnIconTile(
                    icon = Icons.Rounded.Lock,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
                Column(
                    modifier = Modifier.weight(1F),
                    verticalArrangement = Arrangement.spacedBy(Dimens.TightGap),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (host.isNotEmpty()) {
                        Text(
                            text = host,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Footer: latency pill at the start, compact actions at the end.
            Row(
                horizontalArrangement = Arrangement.spacedBy(Dimens.InlineGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (latencyText.isNotEmpty()) {
                    LatencyPill(text = latencyText)
                }
                Spacer(modifier = Modifier.weight(1F))
                if (selected) {
                    FilledIconButton(
                        onClick = onConnect,
                        modifier =
                            Modifier
                                .size(Dimens.MinTouchTarget)
                                .semantics { contentDescription = connectDescription },
                        colors =
                            IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                    ) {
                        Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = null)
                    }
                } else {
                    FilledTonalIconButton(
                        onClick = onConnect,
                        modifier =
                            Modifier
                                .size(Dimens.MinTouchTarget)
                                .semantics { contentDescription = connectDescription },
                    ) {
                        Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = null)
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.semantics { contentDescription = deleteDescription },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

/** Compact pill for the per-profile ping result; error-toned on a timeout. */
@Composable
private fun LatencyPill(text: String) {
    val timedOut = text == stringResource(R.string.configs_latency_timeout)
    Surface(
        shape = VpnPillShape,
        color =
            if (timedOut) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHighest
            },
        contentColor =
            if (timedOut) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
