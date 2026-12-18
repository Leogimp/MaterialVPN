package com.materialvpn.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.materialvpn.R
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.ui.components.MetricCard
import com.materialvpn.ui.components.VpnCard
import com.materialvpn.ui.components.VpnIconTile
import com.materialvpn.ui.format.DataFormat
import com.materialvpn.ui.format.rememberDataFormat
import com.materialvpn.ui.theme.Dimens

@Composable
fun HomeScreen(
    state: HomeUiState,
    onEvent: (HomeEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dataFormat = rememberDataFormat()
    // Connect presses re-roll the decorative edge curls (a fresh random pair,
    // like Windows); disconnect presses must NOT re-roll, so the retract
    // animates the exact pair currently on screen back into its edges.
    var curlGeneration by remember { mutableIntStateOf(0) }
    Box(modifier = modifier.fillMaxSize()) {
        EdgeCurls(
            tunnelState = state.tunnelState,
            generation = curlGeneration,
        )
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(Dimens.ScreenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.CardContentGap),
        ) {
            StateHeader(state = state.tunnelState)
            // The orb block claims all free vertical space between the status
            // header and the bottom-anchored cards, so the status stays at the
            // top and the orb floats in the upper-center of the screen.
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier =
                            Modifier
                                .padding(vertical = Dimens.CardPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        val status = stringResource(statusText(state.tunnelState))
                        val orbDescription = stringResource(R.string.home_orb_state, status)
                        val orbActionLabel =
                            stringResource(
                                if (state.tunnelState.togglesOff()) R.string.home_disconnect else R.string.home_connect,
                            )
                        OrbVisual(
                            tunnelState = state.tunnelState,
                            contentDescription = orbDescription,
                            onClickLabel = orbActionLabel,
                            onClick = {
                                // only a press that connects rolls a new pair;
                                // a disconnect retracts the visible curls
                                if (!state.tunnelState.togglesOff()) curlGeneration++
                                onEvent(HomeEvent.ToggleTunnel)
                            },
                        )
                    }
                }
            }
            // Bottom-anchored group: current config plus the speed metric
            // cards, horizontally centered within the screen padding and kept
            // above the bottom navigation by the surrounding scaffold.
            CurrentConfigCard(
                state = state,
                dataFormat = dataFormat,
                onOpenConfigs = { onEvent(HomeEvent.OpenConfigs) },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.CardContentGap),
            ) {
                MetricCard(
                    label = stringResource(R.string.home_download),
                    value = dataFormat.formatSpeed(state.downloadMbps),
                    icon = Icons.Rounded.Download,
                    modifier = Modifier.weight(1f),
                )
                MetricCard(
                    label = stringResource(R.string.home_upload),
                    value = dataFormat.formatSpeed(state.uploadMbps),
                    icon = Icons.Rounded.Upload,
                    modifier = Modifier.weight(1f),
                )
            }
            state.message?.let { message ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Dimens.TightGap),
                ) {
                    Text(
                        text =
                            if (message.key == HomeScreenMessageKey.ALWAYS_ON_VPN_BLOCKED) {
                                stringResource(messageText(message), message.args.firstOrNull().orEmpty())
                            } else {
                                stringResource(messageText(message))
                            },
                        color =
                            if (message.tone == ScreenMessageTone.ERROR) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    if (message.key == HomeScreenMessageKey.ALWAYS_ON_VPN_BLOCKED) {
                        TextButton(onClick = { onEvent(HomeEvent.OpenVpnSettings) }) {
                            Text(stringResource(R.string.common_open_vpn_settings))
                        }
                    }
                }
            }
        }

        state.configWarning?.let { warning ->
            AlertDialog(
                onDismissRequest = { /* explicit action required */ },
                title = { Text(text = stringResource(R.string.home_config_warning_title)) },
                text = { Text(text = warning.message) },
                confirmButton = {
                    TextButton(onClick = { onEvent(HomeEvent.ConnectAnywayFromWarning) }) {
                        Text(stringResource(R.string.home_config_warning_connect))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { onEvent(HomeEvent.ManageConfigsFromWarning) }) {
                        Text(stringResource(R.string.home_config_warning_manage))
                    }
                },
            )
        }

        // One-time "help us improve" dialog, queued after the fourth working
        // connection and shown the next time the app is resumed. Back press /
        // tap-outside counts as declining (onDismissRequest).
        if (state.showTelemetryPrompt) {
            AlertDialog(
                onDismissRequest = { onEvent(HomeEvent.DeclineTelemetry) },
                title = { Text(text = stringResource(R.string.home_telemetry_prompt_title)) },
                text = { Text(text = stringResource(R.string.home_telemetry_prompt_body)) },
                confirmButton = {
                    TextButton(onClick = { onEvent(HomeEvent.AcceptTelemetry) }) {
                        Text(stringResource(R.string.home_telemetry_accept))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { onEvent(HomeEvent.DeclineTelemetry) }) {
                        Text(stringResource(R.string.home_telemetry_decline))
                    }
                },
            )
        }
    }
}

/**
 * State-driven home header, matching the Windows client: a small label above a
 * large display line ("Material VPN / Off", "Establishing Connection /
 * Connecting", "Connection Established / Protected", "Connection Failed /
 * Error"). Extra Android tunnel states keep their own copy. The display is
 * primary while connected, error-toned on failure, and announced politely.
 */
@Composable
private fun StateHeader(
    state: TunnelState,
    modifier: Modifier = Modifier,
) {
    val displayColor =
        when (state) {
            TunnelState.CONNECTED -> MaterialTheme.colorScheme.primary
            TunnelState.ERROR, TunnelState.REVOKED -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurface
        }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.TightGap)) {
        Text(
            text = stringResource(headerLabel(state)),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(statusText(state)),
            style = MaterialTheme.typography.displaySmall,
            color = displayColor,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** Windows parity: icon tile, name, latency line with "--ms" placeholder, chevron. */
@Composable
private fun CurrentConfigCard(
    state: HomeUiState,
    dataFormat: DataFormat,
    onOpenConfigs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    VpnCard(
        onClick = onOpenConfigs,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Dimens.CardContentGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VpnIconTile(
                icon = Icons.Rounded.Shield,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(Dimens.TightGap),
            ) {
                Text(
                    text = stringResource(R.string.home_current_config),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = state.currentProfileName ?: stringResource(R.string.home_no_config),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text =
                        stringResource(
                            R.string.home_latency,
                            state.latencyMs
                                ?.let { dataFormat.formatLatency(it) }
                                ?: stringResource(R.string.home_latency_unknown),
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

/** Windows parity: small header label driven by the connection state. */
private fun headerLabel(state: TunnelState): Int =
    when (state) {
        TunnelState.DISCONNECTED, TunnelState.STOPPING -> R.string.home_header_idle
        TunnelState.PREPARING, TunnelState.CONNECTING, TunnelState.RECONNECTING -> R.string.home_header_connecting
        TunnelState.CONNECTED -> R.string.home_header_connected
        TunnelState.ERROR, TunnelState.REVOKED -> R.string.home_header_failed
    }

private fun statusText(state: TunnelState): Int =
    when (state) {
        TunnelState.DISCONNECTED -> R.string.home_status_disconnected
        TunnelState.PREPARING -> R.string.home_status_preparing
        TunnelState.CONNECTING -> R.string.home_status_connecting
        TunnelState.CONNECTED -> R.string.home_status_connected
        TunnelState.RECONNECTING -> R.string.home_status_reconnecting
        TunnelState.STOPPING -> R.string.home_status_stopping
        TunnelState.ERROR -> R.string.home_status_error
        TunnelState.REVOKED -> R.string.home_status_revoked
    }

private fun TunnelState.togglesOff(): Boolean =
    this == TunnelState.CONNECTED ||
        this == TunnelState.PREPARING ||
        this == TunnelState.CONNECTING ||
        this == TunnelState.RECONNECTING

private fun messageText(message: ScreenMessage): Int =
    when (message.key) {
        HomeScreenMessageKey.NO_SELECTION -> R.string.home_message_no_selection
        HomeScreenMessageKey.TOGGLE_FAILED -> R.string.home_message_toggle_failed
        HomeScreenMessageKey.CONSENT_DENIED -> R.string.home_message_consent_denied
        HomeScreenMessageKey.ALWAYS_ON_VPN_BLOCKED -> R.string.home_message_always_on_vpn_blocked
        HomeScreenMessageKey.TELEMETRY_DECLINED -> R.string.home_message_telemetry_declined
    }
