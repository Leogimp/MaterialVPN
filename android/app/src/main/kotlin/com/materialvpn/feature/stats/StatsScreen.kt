@file:OptIn(ExperimentalMaterial3Api::class)

package com.materialvpn.feature.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.materialvpn.R
import com.materialvpn.core.domain.tunnel.TunnelStatsStatus
import com.materialvpn.ui.components.MetricCard
import com.materialvpn.ui.components.StatusBadge
import com.materialvpn.ui.components.StatusTone
import com.materialvpn.ui.components.VpnCard
import com.materialvpn.ui.components.VpnScreenHeader
import com.materialvpn.ui.format.rememberDataFormat
import com.materialvpn.ui.theme.Dimens

@Composable
fun StatsScreen(
    state: StatsUiState,
    onEvent: (StatsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dataFormat = rememberDataFormat()
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.stats_title)) })
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(Dimens.ScreenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.CardGap),
        ) {
            VpnScreenHeader(title = stringResource(R.string.stats_title))

            val statusText =
                when (state.statsStatus) {
                    TunnelStatsStatus.IDLE -> stringResource(R.string.stats_status_idle)
                    TunnelStatsStatus.AVAILABLE -> stringResource(R.string.stats_status_available)
                    TunnelStatsStatus.UNAVAILABLE -> stringResource(R.string.stats_status_unavailable)
                }
            val tone =
                when (state.statsStatus) {
                    TunnelStatsStatus.IDLE -> StatusTone.NEUTRAL
                    TunnelStatsStatus.AVAILABLE -> StatusTone.ACTIVE
                    TunnelStatsStatus.UNAVAILABLE -> StatusTone.ERROR
                }
            StatusBadge(text = statusText, tone = tone)

            if (state.statsSource == com.materialvpn.core.domain.tunnel.TunnelStatsSourceKind.SIMULATED) {
                Text(
                    text = stringResource(R.string.stats_simulated_connection),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }

            VpnCard {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.InlineGap)) {
                    Text(
                        text = state.currentProfileName ?: stringResource(R.string.stats_not_connected),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    state.latencyMs?.let { ms ->
                        Text(
                            text = "${stringResource(R.string.stats_latency)}: ${dataFormat.formatLatency(ms)}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.CardGap),
            ) {
                MetricCard(
                    label = stringResource(R.string.stats_session_time),
                    value = dataFormat.formatDuration(state.sessionDurationSeconds),
                    icon = Icons.Rounded.Schedule,
                    modifier = Modifier.weight(1f),
                )
                MetricCard(
                    label = stringResource(R.string.stats_downloaded),
                    value = dataFormat.formatBytes(state.downloadedBytes),
                    icon = Icons.Rounded.CloudDownload,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.CardGap),
            ) {
                MetricCard(
                    label = stringResource(R.string.stats_uploaded),
                    value = dataFormat.formatBytes(state.uploadedBytes),
                    icon = Icons.Rounded.CloudUpload,
                    modifier = Modifier.weight(1f),
                )
                MetricCard(
                    label = stringResource(R.string.stats_download_speed),
                    value = dataFormat.formatSpeed(state.downloadMbps),
                    icon = Icons.Rounded.Speed,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.CardGap),
            ) {
                MetricCard(
                    label = stringResource(R.string.stats_upload_speed),
                    value = dataFormat.formatSpeed(state.uploadMbps),
                    icon = Icons.Rounded.Speed,
                    modifier = Modifier.weight(1f),
                )
                MetricCard(
                    label = stringResource(R.string.stats_library_count),
                    value = dataFormat.formatCount(state.libraryProfileCount),
                    icon = Icons.Rounded.Storage,
                    modifier = Modifier.weight(1f),
                )
            }

            if (state.statsStatus == TunnelStatsStatus.UNAVAILABLE) {
                Text(
                    text = stringResource(R.string.stats_status_unavailable),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
