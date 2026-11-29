package com.materialvpn.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.materialvpn.R
import com.materialvpn.core.domain.tunnel.TunnelMode
import com.materialvpn.core.domain.tunnel.TunnelState
import com.materialvpn.ui.components.MetricCard
import com.materialvpn.ui.components.StatusBadge
import com.materialvpn.ui.components.StatusTone
import com.materialvpn.ui.components.VpnCard
import com.materialvpn.ui.components.VpnScreenHeader
import com.materialvpn.ui.format.rememberDataFormat
import com.materialvpn.ui.theme.Dimens

@Composable
fun HomeScreen(
    state: HomeUiState,
    onEvent: (HomeEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dataFormat = rememberDataFormat()
    Box(modifier = modifier.fillMaxSize()) {
        EdgeCurls(tunnelState = state.tunnelState)
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(Dimens.ScreenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.CardContentGap),
        ) {
            VpnScreenHeader(title = stringResource(R.string.home_title))
            if (state.tunnelMode == TunnelMode.DEMO) {
                StatusBadge(
                    text = stringResource(R.string.home_demo_badge),
                    tone = StatusTone.NEUTRAL,
                )
            }
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = Dimens.CardPadding),
                contentAlignment = Alignment.Center,
            ) {
                val orbDescription = stringResource(R.string.home_orb_state, statusText(state.tunnelState))
                OrbVisual(
                    tunnelState = state.tunnelState,
                    contentDescription = orbDescription,
                    onClick = { onEvent(HomeEvent.ToggleTunnel) },
                )
            }
            Text(
                text = statusText(state.tunnelState),
                style = MaterialTheme.typography.titleMedium,
                modifier =
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (state.tunnelMode == TunnelMode.DEMO && state.tunnelState == TunnelState.CONNECTED) {
                Text(
                    text = stringResource(R.string.common_demo_connection_notice),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
            VpnCard(
                onClick = { onEvent(HomeEvent.OpenConfigs) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.home_current_config),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = state.currentProfileName ?: stringResource(R.string.home_no_config),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (state.latencyMs != null) {
                    Text(
                        text = stringResource(R.string.home_latency, dataFormat.formatLatency(state.latencyMs)),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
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
                Text(
                    text = messageText(message),
                    color =
                        if (message.tone == ScreenMessageTone.ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

@Composable
private fun statusText(state: TunnelState): String =
    when (state) {
        TunnelState.DISCONNECTED -> stringResource(R.string.home_status_disconnected)
        TunnelState.PREPARING -> stringResource(R.string.home_status_preparing)
        TunnelState.CONNECTING -> stringResource(R.string.home_status_connecting)
        TunnelState.CONNECTED -> stringResource(R.string.home_status_connected)
        TunnelState.RECONNECTING -> stringResource(R.string.home_status_reconnecting)
        TunnelState.STOPPING -> stringResource(R.string.home_status_stopping)
        TunnelState.ERROR -> stringResource(R.string.home_status_error)
        TunnelState.REVOKED -> stringResource(R.string.home_status_revoked)
    }

@Composable
private fun messageText(message: ScreenMessage): String =
    when (message.key) {
        HomeScreenMessageKey.NO_SELECTION -> stringResource(R.string.home_message_no_selection)
        HomeScreenMessageKey.TOGGLE_FAILED -> stringResource(R.string.home_status_error)
    }
