package com.materialvpn.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.materialvpn.R
import com.materialvpn.ui.theme.Dimens

/**
 * A selectable profile with explicit Connect and Delete actions. Selection uses
 * a tonal fill, border, icon, and accessibility state rather than color alone.
 */
@OptIn(ExperimentalLayoutApi::class)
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
) {
    val selectedState =
        stringResource(
            if (selected) R.string.common_profile_selected_state else R.string.common_profile_not_selected_state,
        )
    val selectDescription = stringResource(R.string.common_profile_select_description, title)
    val connectDescription = stringResource(R.string.common_profile_connect_description, title)
    val deleteDescription = stringResource(R.string.common_profile_delete_description, title)
    val selectedContainer = MaterialTheme.colorScheme.secondaryContainer
    val selectedContent = MaterialTheme.colorScheme.onSecondaryContainer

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
                containerColor = if (selected) selectedContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = if (selected) selectedContent else MaterialTheme.colorScheme.onSurface,
            ),
        border = if (selected) BorderStroke(Dimens.OutlineWidth, MaterialTheme.colorScheme.primary) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = Dimens.ElevationNone),
    ) {
        Column(
            modifier = Modifier.padding(Dimens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.CardContentGap),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Dimens.CardGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VpnIconTile(
                    icon = Icons.Rounded.Lock,
                    containerColor =
                        if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                    contentColor =
                        if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                )
                Column(
                    modifier = Modifier.weight(1F),
                    verticalArrangement = Arrangement.spacedBy(Dimens.TightGap),
                ) {
                    Text(text = title, style = MaterialTheme.typography.titleMedium)
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (latencyText.isNotEmpty()) {
                        Text(
                            text = latencyText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(Dimens.IconSize),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Spacer(Modifier.size(Dimens.IconSize))
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.InlineGap),
                verticalArrangement = Arrangement.spacedBy(Dimens.InlineGap),
            ) {
                FilledTonalButton(
                    onClick = onConnect,
                    modifier =
                        Modifier
                            .heightIn(min = Dimens.MinTouchTarget)
                            .semantics { contentDescription = connectDescription },
                ) {
                    Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.size(Dimens.InlineGap))
                    Text(stringResource(R.string.common_connect))
                }
                OutlinedButton(
                    onClick = onDelete,
                    modifier =
                        Modifier
                            .heightIn(min = Dimens.MinTouchTarget)
                            .semantics { contentDescription = deleteDescription },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(imageVector = Icons.Rounded.Delete, contentDescription = null)
                    Spacer(Modifier.size(Dimens.InlineGap))
                    Text(stringResource(R.string.common_delete))
                }
            }
        }
    }
}
