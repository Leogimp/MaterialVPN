package com.materialvpn.feature.configs

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.materialvpn.R
import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.ui.components.ProfileTile
import com.materialvpn.ui.components.StatePlaceholder
import com.materialvpn.ui.components.VpnScaffold
import com.materialvpn.ui.format.rememberDataFormat
import com.materialvpn.ui.theme.Dimens
import com.materialvpn.ui.theme.VpnPillShape

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigsScreen(
    state: ConfigsUiState,
    onEvent: (ConfigsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.configs_title)
    val (statusLine, onProfileDeleted) = rememberStatusFeedback(state)
    val listState = rememberLazyListState()

    VpnScaffold(
        modifier = modifier,
        title = title,
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
        ) {
            // Segmented pill group switcher; while no group exists yet it is
            // replaced by an "Add config" button, mirroring the desktop page.
            if (state.groups.isNotEmpty()) {
                var contextMenuGroupId by remember { mutableStateOf<ConfigGroupId?>(null) }
                val contextMenuGroup = state.groups.firstOrNull { it.id == contextMenuGroupId }
                ConfigsTabPills(
                    groups = state.groups,
                    selectedGroupId = state.selectedGroupId,
                    onSelect = { onEvent(ConfigsEvent.SelectGroup(it)) },
                    onLongPress = { contextMenuGroupId = it },
                    modifier = Modifier.padding(bottom = Dimens.CardGap),
                )
                if (contextMenuGroup != null) {
                    AlertDialog(
                        onDismissRequest = { contextMenuGroupId = null },
                        title = { Text(contextMenuGroup.name) },
                        text = { Text(stringResource(R.string.configs_group_actions)) },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    val groupId = contextMenuGroupId
                                    contextMenuGroupId = null
                                    if (groupId != null) onEvent(ConfigsEvent.RequestDeleteGroup(groupId))
                                },
                            ) {
                                Text(stringResource(R.string.configs_delete_group))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { contextMenuGroupId = null }) {
                                Text(stringResource(R.string.configs_cancel))
                            }
                        },
                    )
                }
            } else {
                Button(
                    onClick = { onEvent(ConfigsEvent.AddConfig) },
                    modifier =
                        Modifier
                            .padding(horizontal = Dimens.ScreenHorizontalPadding)
                            .heightIn(min = Dimens.MinTouchTarget),
                ) {
                    Icon(imageVector = Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(Dimens.InlineGap))
                    Text(stringResource(R.string.common_add_config))
                }
            }

            state.configWarning?.let { warning ->
                AlertDialog(
                    onDismissRequest = { /* explicit action required */ },
                    title = { Text(text = stringResource(R.string.home_config_warning_title)) },
                    text = { Text(text = warning.message) },
                    confirmButton = {
                        TextButton(onClick = { onEvent(ConfigsEvent.ConnectAnywayFromWarning) }) {
                            Text(stringResource(R.string.home_config_warning_connect))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { onEvent(ConfigsEvent.ManageConfigsFromWarning) }) {
                            Text(stringResource(R.string.home_config_warning_manage))
                        }
                    },
                )
            }

            val selectedGroup =
                state.groups.firstOrNull { it.id == state.selectedGroupId } ?: state.groups.firstOrNull()

            when {
                selectedGroup == null ->
                    ConfigsEmptyArea(
                        withAction = true,
                        onAdd = { onEvent(ConfigsEvent.AddConfig) },
                        modifier = Modifier.weight(1f),
                    )
                // Per-tab empty state: a group can exist without any profiles.
                selectedGroup.profiles.isEmpty() ->
                    ConfigsEmptyArea(withAction = false, onAdd = {}, modifier = Modifier.weight(1f))
                else ->
                    ConfigsProfileList(
                        group = selectedGroup,
                        state = state,
                        onEvent = onEvent,
                        onProfileDeleted = onProfileDeleted,
                        modifier = Modifier.weight(1f),
                    )
            }

            ConfigsActionBar(
                state = state,
                statusLine = statusLine,
                onEvent = onEvent,
            )
        }

        val pendingDeleteGroup = state.pendingDeleteGroup
        if (pendingDeleteGroup != null) {
            AlertDialog(
                onDismissRequest = { onEvent(ConfigsEvent.CancelDeleteGroup) },
                title = { Text(stringResource(R.string.configs_delete_group_confirm_title)) },
                text = { Text(stringResource(R.string.configs_delete_group_confirm_body)) },
                confirmButton = {
                    TextButton(onClick = { onEvent(ConfigsEvent.ConfirmDeleteGroup) }) {
                        Text(stringResource(R.string.configs_delete))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { onEvent(ConfigsEvent.CancelDeleteGroup) }) {
                        Text(stringResource(R.string.configs_cancel))
                    }
                },
            )
        }
    }
}

/** Segmented pill strip matching the desktop group switcher: a fully rounded
 * container holding radio-style pill items. The strip adapts to the tab count:
 * pills keep their natural (content) width so the control adapts to the
 * number/labels of subscriptions, and once the natural widths overflow it
 * becomes horizontally scrollable. */
@Composable
private fun ConfigsTabPills(
    groups: List<ConfigGroup>,
    selectedGroupId: ConfigGroupId?,
    onSelect: (ConfigGroupId) -> Unit,
    onLongPress: (ConfigGroupId) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.ScreenHorizontalPadding),
        shape = VpnPillShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        SubcomposeLayout { constraints ->
            // desktop pill container: 5 dp all around, 4 dp between items
            val containerPadding = 5.dp.roundToPx()
            val pillGap = 4.dp.roundToPx()
            val availableWidth = constraints.maxWidth - containerPadding * 2

            if (groups.isEmpty()) {
                return@SubcomposeLayout layout(0, 0) {}
            }

            val pillContent: @Composable (ConfigGroup) -> Unit = { group ->
                ConfigsTabPill(
                    label = group.name,
                    selected = group.id == selectedGroupId,
                    onClick = { onSelect(group.id) },
                    onLongPress = { onLongPress(group.id) },
                )
            }

            // Cap each pill so ~3 max-length subscriptions fit in the header.
            // Pills are dynamic (sized by name) up to that cap.
            val maxPillWidth = ((availableWidth - pillGap * 2) / 3).coerceAtLeast(1)
            val naturalWidths =
                groups.mapIndexed { index, group ->
                    subcompose("pill-natural-$index") { pillContent(group) }
                        .first()
                        .measure(Constraints())
                        .width
                        .coerceIn(0, maxPillWidth)
                }
            val naturalTotal = naturalWidths.sum() + pillGap * (groups.size - 1)

            if (constraints.hasBoundedWidth && naturalTotal > availableWidth) {
                // More tabs than fit: keep capped widths and scroll horizontally.
                val density = this
                val scroller =
                    subcompose("pill-scroller") {
                        Row(
                            modifier =
                                Modifier
                                    .horizontalScroll(rememberScrollState())
                                    .padding(5.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            groups.forEachIndexed { index, group ->
                                val widthDp = with(density) { naturalWidths[index].toDp() }
                                Box(modifier = Modifier.width(widthDp)) {
                                    pillContent(group)
                                }
                            }
                        }
                    }.first()
                        .measure(Constraints(maxWidth = Constraints.Infinity))
                layout(
                    constraints.maxWidth.coerceAtLeast(constraints.minWidth),
                    scroller.height,
                ) {
                    scroller.placeRelative(0, 0)
                }
            } else {
                // Tabs fit: fill the whole header, distributing extra space
                // proportionally to each pill's (capped) name width.
                val totalGap = pillGap * (groups.size - 1)
                val fillWidth = availableWidth.coerceAtLeast(naturalTotal)
                val extra = (fillWidth - naturalTotal).coerceAtLeast(0)
                val base = naturalWidths.sum().coerceAtLeast(1)
                val widths = IntArray(groups.size)
                var assigned = 0
                for (i in widths.indices) {
                    val w =
                        if (i == widths.lastIndex) {
                            (fillWidth - totalGap - assigned).coerceAtLeast(0)
                        } else {
                            naturalWidths[i] + extra * naturalWidths[i] / base
                        }
                    widths[i] = w
                    assigned += w
                }

                val placeables =
                    groups.mapIndexed { index, group ->
                        subcompose("pill-fit-$index") { pillContent(group) }
                            .first()
                            .measure(
                                Constraints(
                                    minWidth = widths[index],
                                    maxWidth = widths[index],
                                ),
                            )
                    }
                val rowHeight = placeables.maxOfOrNull { it.height } ?: 0
                val contentWidth = fillWidth + containerPadding * 2
                layout(contentWidth.coerceAtLeast(constraints.minWidth), rowHeight + containerPadding * 2) {
                    var x = containerPadding
                    placeables.forEachIndexed { index, placeable ->
                        placeable.placeRelative(x, containerPadding)
                        x += widths[index] + pillGap
                    }
                }
            }
        }
    }
}

/** One radio-style pill inside [ConfigsTabPills]. The label centers whenever
 * the pill is stretched wider than its text, and the 48 dp minimum touch
 * target, selection semantics, and the shared pill rounding are preserved.
 * Long-press reports the group so the screen can show a context menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConfigsTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val pillColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    val textColor =
        if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(pillColor)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongPress,
                    role = Role.RadioButton,
                ).heightIn(min = Dimens.MinTouchTarget),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = textColor,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/** Empty list area. The desktop only shows it while a group exists; the
 * no-groups case additionally offers the Add action for touch reachability. */
@Composable
private fun ColumnScope.ConfigsEmptyArea(
    withAction: Boolean,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        StatePlaceholder(
            icon = Icons.Rounded.WifiTethering,
            title = stringResource(R.string.configs_empty_title),
            body = stringResource(R.string.configs_empty_body),
            actionLabel = if (withAction) stringResource(R.string.common_add_config) else null,
            onAction = if (withAction) onAdd else null,
        )
    }
}

@Composable
private fun ColumnScope.ConfigsProfileList(
    group: ConfigGroup,
    state: ConfigsUiState,
    onEvent: (ConfigsEvent) -> Unit,
    onProfileDeleted: (StoredProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(Dimens.CardGap),
        contentPadding =
            PaddingValues(
                start = Dimens.ScreenHorizontalPadding,
                end = Dimens.ScreenHorizontalPadding,
                bottom = Dimens.CardGap,
            ),
    ) {
        items(group.profiles, key = { it.id.value }) { profile ->
            ProfileTile(
                title = profile.profile.name.ifBlank { profile.profile.host },
                subtitle = "",
                latencyText = latencyText(profile),
                host = profile.profile.host,
                selected = profile.id == state.selectedProfileId,
                onClick = { onEvent(ConfigsEvent.SelectProfile(profile.id)) },
                // the explicit Connect button is the touch equivalent of the
                // desktop row's double-click-to-connect
                onConnect = { onEvent(ConfigsEvent.Connect(profile.id)) },
                onDelete = {
                    onProfileDeleted(profile)
                    onEvent(ConfigsEvent.RequestDelete(profile.id))
                },
            )
        }
    }
}

/** Desktop-style bottom action bar: a status line above Add / Update / Ping. */
@Composable
private fun ConfigsActionBar(
    state: ConfigsUiState,
    statusLine: String?,
    onEvent: (ConfigsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(
                    start = Dimens.ScreenHorizontalPadding,
                    end = Dimens.ScreenHorizontalPadding,
                    bottom = Dimens.InlineGap,
                ),
    ) {
        val message = state.message
        val text = message?.let { messageText(it) } ?: statusLine
        if (text != null) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color =
                    if (message?.tone == ScreenMessageTone.ERROR) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                maxLines = if (message?.key == ScreenMessageKey.ALWAYS_ON_VPN_BLOCKED) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = Dimens.InlineGap),
            )
        }
        if (message?.key == ScreenMessageKey.ALWAYS_ON_VPN_BLOCKED) {
            TextButton(
                onClick = { onEvent(ConfigsEvent.OpenVpnSettings) },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(stringResource(R.string.common_open_vpn_settings))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.InlineGap),
        ) {
            ConfigsActionButton(
                onClick = { onEvent(ConfigsEvent.AddConfig) },
                icon = Icons.Rounded.Add,
                label = stringResource(R.string.configs_add_short),
                modifier = Modifier.weight(1f),
            )
            ConfigsActionButton(
                onClick = { onEvent(ConfigsEvent.RefreshSubscriptions) },
                icon = Icons.Rounded.Refresh,
                label = stringResource(R.string.configs_update),
                tonal = true,
                enabled = !state.isRefreshing,
                modifier = Modifier.weight(1f),
            )
            ConfigsActionButton(
                onClick = { onEvent(ConfigsEvent.PingSelectedGroup) },
                icon = Icons.Rounded.WifiTethering,
                label = stringResource(R.string.configs_ping),
                tonal = true,
                enabled = !state.isPinging,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** Bottom-bar action pill: icon plus a single-line label that ellipsizes
 * instead of wrapping, so all three pills stay on one line and at the same
 * height on compact screens. Tighter horizontal padding than the Material 3
 * default gives the labels room to fit; the 48 dp minimum touch target and
 * pill rounding are preserved. */
@Composable
private fun ConfigsActionButton(
    onClick: () -> Unit,
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    tonal: Boolean = false,
    enabled: Boolean = true,
) {
    val contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    val content: @Composable RowScope.() -> Unit = {
        Icon(imageVector = icon, contentDescription = null)
        Spacer(Modifier.width(Dimens.InlineGap))
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (tonal) {
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = Dimens.MinTouchTarget),
            contentPadding = contentPadding,
            content = content,
        )
    } else {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = Dimens.MinTouchTarget),
            contentPadding = contentPadding,
            content = content,
        )
    }
}

/**
 * Bottom-bar status line mirroring the desktop status text: refresh progress
 * and success feedback, the ping-in-progress line, and "Removed X" after a
 * delete (derived from the profile leaving the library, since the view-model
 * message keys stay fixed). View-model messages remain authoritative and
 * replace the transient feedback. Returns the line plus a hook the rows call
 * when a profile is deleted.
 */
@Composable
private fun rememberStatusFeedback(state: ConfigsUiState): Pair<String?, (StoredProfile) -> Unit> {
    val context = LocalContext.current
    var feedback by remember { mutableStateOf<String?>(null) }
    var wasRefreshing by remember { mutableStateOf(false) }
    var wasPinging by remember { mutableStateOf(false) }
    var removedProfile by remember { mutableStateOf<StoredProfile?>(null) }

    LaunchedEffect(state.message) {
        if (state.message != null) feedback = null
    }
    LaunchedEffect(state.isRefreshing) {
        when {
            state.isRefreshing -> feedback = context.getString(R.string.configs_refresh_in_progress)
            wasRefreshing && state.message == null -> feedback = context.getString(R.string.configs_refresh_success)
            wasRefreshing -> feedback = null
        }
        wasRefreshing = state.isRefreshing
    }
    LaunchedEffect(state.isPinging) {
        feedback =
            when {
                state.isPinging -> context.getString(R.string.configs_pinging)
                wasPinging -> null
                else -> feedback
            }
        wasPinging = state.isPinging
    }
    LaunchedEffect(state.groups) {
        val deleted = removedProfile
        if (deleted != null && state.groups.none { group -> group.profiles.any { it.id == deleted.id } }) {
            if (state.message == null) {
                feedback =
                    context.getString(
                        R.string.configs_removed,
                        deleted.profile.name.ifBlank { deleted.profile.host },
                    )
            }
            removedProfile = null
        }
    }
    val markDeleted: (StoredProfile) -> Unit = { removedProfile = it }
    return feedback to markDeleted
}

@Composable
private fun messageText(msg: ScreenMessage): String =
    when (msg.key) {
        ScreenMessageKey.REFRESH_PARTIAL_FAILURE ->
            stringResource(
                R.string.configs_refresh_partial_failure,
                msg.args.firstOrNull() ?: "0",
            )
        ScreenMessageKey.REFRESH_FAILED -> stringResource(R.string.configs_refresh_failed)
        ScreenMessageKey.DELETE_REJECTED_TUNNEL_ACTIVE -> stringResource(R.string.configs_delete_rejected_tunnel_active)
        ScreenMessageKey.DELETE_FAILED -> stringResource(R.string.configs_delete_failed)
        ScreenMessageKey.PING_TIMEOUT -> stringResource(R.string.configs_latency_timeout)
        ScreenMessageKey.LOAD_FAILED -> stringResource(R.string.configs_failed)
        ScreenMessageKey.CONNECT_FAILED -> stringResource(R.string.configs_connect_failed)
        ScreenMessageKey.CONSENT_DENIED -> stringResource(R.string.configs_consent_denied)
        ScreenMessageKey.ALWAYS_ON_VPN_BLOCKED ->
            stringResource(
                R.string.configs_always_on_vpn_blocked,
                msg.args.firstOrNull().orEmpty(),
            )
    }

/** Per-profile ping line: "42 ms", or "Timeout" for a failed probe. */
@Composable
private fun latencyText(profile: StoredProfile): String {
    val latency = profile.latencyMs ?: return ""
    return when {
        latency < 0 -> stringResource(R.string.configs_latency_timeout)
        else -> rememberDataFormat().formatLatency(latency)
    }
}
