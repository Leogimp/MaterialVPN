package com.materialvpn.feature.configs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import com.materialvpn.R
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.ui.components.ProfileTile
import com.materialvpn.ui.components.StatePlaceholder
import com.materialvpn.ui.theme.Dimens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigsScreen(
    state: ConfigsUiState,
    onEvent: (ConfigsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.configs_title)
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                actions = {
                    IconButton(onClick = { onEvent(ConfigsEvent.RefreshSubscriptions) }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.configs_refresh))
                    }
                    IconButton(onClick = { onEvent(ConfigsEvent.AddConfig) }) {
                        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.common_add_config))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
        ) {
            if (state.groups.isNotEmpty()) {
                TabRow(
                    selectedTabIndex = state.groups.indexOfFirst { it.id == state.selectedGroupId }.coerceAtLeast(0),
                ) {
                    state.groups.forEach { group ->
                        Tab(
                            selected = group.id == state.selectedGroupId,
                            onClick = { onEvent(ConfigsEvent.SelectGroup(group.id)) },
                            text = { Text(group.name) },
                        )
                    }
                }
            }

            state.message?.let { msg ->
                Text(
                    text = messageText(msg),
                    color =
                        if (msg.tone ==
                            ScreenMessageTone.ERROR
                        ) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    modifier = Modifier.padding(Dimens.ScreenHorizontalPadding),
                )
            }

            when {
                state.groups.isEmpty() -> {
                    StatePlaceholder(
                        icon = Icons.Rounded.WifiTethering,
                        title = stringResource(R.string.configs_empty_title),
                        body = stringResource(R.string.configs_empty_body),
                        actionLabel = stringResource(R.string.common_add_config),
                        onAction = { onEvent(ConfigsEvent.AddConfig) },
                    )
                }
                else -> {
                    val selectedGroup =
                        state.groups.firstOrNull { it.id == state.selectedGroupId } ?: state.groups.first()
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(Dimens.CardGap),
                    ) {
                        item {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(Dimens.ScreenHorizontalPadding),
                                horizontalArrangement = Arrangement.spacedBy(Dimens.InlineGap),
                            ) {
                                AssistChip(
                                    onClick = { onEvent(ConfigsEvent.PingSelectedGroup) },
                                    label = {
                                        if (state.isPinging) {
                                            Text(stringResource(R.string.configs_pinging))
                                        } else {
                                            Text(stringResource(R.string.configs_ping))
                                        }
                                    },
                                    leadingIcon = {
                                        if (state.isPinging) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.padding(Dimens.TightGap),
                                                strokeWidth = Dimens.OutlineWidth,
                                            )
                                        }
                                    },
                                )
                            }
                        }
                        items(selectedGroup.profiles, key = { it.id.value }) { profile ->
                            ProfileTile(
                                title = profile.profile.name.ifBlank { profile.profile.host },
                                subtitle = "${profile.profile.security} · ${profile.profile.transport}",
                                latencyText = latencyText(profile, state),
                                selected = profile.id == state.selectedProfileId,
                                onClick = { onEvent(ConfigsEvent.SelectProfile(profile.id)) },
                                onConnect = { onEvent(ConfigsEvent.Connect(profile.id)) },
                                onDelete = { onEvent(ConfigsEvent.RequestDelete(profile.id)) },
                                modifier = Modifier.padding(horizontal = Dimens.ScreenHorizontalPadding),
                            )
                        }
                    }
                }
            }
        }

        if (state.pendingDeleteProfile != null) {
            AlertDialog(
                onDismissRequest = { onEvent(ConfigsEvent.CancelDelete) },
                title = { Text(stringResource(R.string.configs_delete_confirm_title)) },
                text = { Text(stringResource(R.string.configs_delete_confirm_body)) },
                confirmButton = {
                    TextButton(onClick = { onEvent(ConfigsEvent.ConfirmDelete) }) {
                        Text(stringResource(R.string.configs_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { onEvent(ConfigsEvent.CancelDelete) }) {
                        Text(stringResource(R.string.configs_cancel))
                    }
                },
            )
        }
    }
}

@Composable
private fun messageText(msg: ScreenMessage): String =
    when (msg.key) {
        ScreenMessageKey.REFRESH_PARTIAL_FAILURE ->
            stringResource(
                R.string.configs_refresh_partial_failure,
                msg.args.firstOrNull() ?: "0",
            )
        ScreenMessageKey.DELETE_REJECTED_TUNNEL_ACTIVE -> stringResource(R.string.configs_delete_rejected_tunnel_active)
        ScreenMessageKey.DELETE_FAILED -> stringResource(R.string.common_retry)
        ScreenMessageKey.PING_TIMEOUT -> stringResource(R.string.configs_latency_timeout)
        ScreenMessageKey.LOAD_FAILED -> stringResource(R.string.configs_failed)
        ScreenMessageKey.CONNECT_FAILED -> stringResource(R.string.common_not_available)
    }

@Composable
private fun latencyText(
    profile: StoredProfile,
    state: ConfigsUiState,
): String {
    if (profile.id in state.pingingProfileIds) return stringResourceFallback("…")
    val latency = profile.latencyMs
    return when {
        latency == null && state.isPinging -> stringResource(R.string.configs_pinging)
        latency == null -> ""
        latency < 0 -> stringResource(R.string.configs_latency_timeout)
        else -> "$latency ${stringResource(R.string.common_unit_millisecond)}"
    }
}

private fun stringResourceFallback(value: String): String = value
