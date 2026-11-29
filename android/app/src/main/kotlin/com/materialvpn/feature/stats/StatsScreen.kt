@file:OptIn(ExperimentalMaterial3Api::class)

package com.materialvpn.feature.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.materialvpn.R
import com.materialvpn.core.domain.tunnel.TunnelStatsSourceKind
import com.materialvpn.core.domain.tunnel.TunnelStatsStatus
import com.materialvpn.ui.components.MetricCard
import com.materialvpn.ui.components.VpnCard
import com.materialvpn.ui.components.VpnScaffold
import com.materialvpn.ui.format.DataFormat
import com.materialvpn.ui.format.rememberDataFormat
import com.materialvpn.ui.theme.Dimens

/**
 * Mirrors the Windows statistics page: a session-time hero card, the
 * downloaded/uploaded totals pair, the current config card with a latency
 * pill, and the library count card.
 */
@Composable
fun StatsScreen(
    state: StatsUiState,
    onEvent: (StatsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dataFormat = rememberDataFormat()
    VpnScaffold(
        modifier = modifier,
        title = stringResource(R.string.stats_title),
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Dimens.ScreenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.CardGap),
        ) {
            SessionHeroCard(state = state, dataFormat = dataFormat)

            if (state.statsSource == TunnelStatsSourceKind.SIMULATED) {
                Text(
                    text = stringResource(R.string.stats_simulated_connection),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.CardGap),
            ) {
                MetricCard(
                    label = stringResource(R.string.stats_downloaded),
                    value = dataFormat.formatBytes(state.downloadedBytes),
                    icon = Icons.Rounded.CloudDownload,
                    modifier = Modifier.weight(1f),
                )
                MetricCard(
                    label = stringResource(R.string.stats_uploaded),
                    value = dataFormat.formatBytes(state.uploadedBytes),
                    icon = Icons.Rounded.CloudUpload,
                    modifier = Modifier.weight(1f),
                )
            }

            CurrentConfigCard(state = state, dataFormat = dataFormat)
            LibraryCard(libraryProfileCount = state.libraryProfileCount)
        }
    }
}

/** Hero card: the session-time label, the large elapsed value, and the status line. */
@Composable
private fun SessionHeroCard(
    state: StatsUiState,
    dataFormat: DataFormat,
) {
    val statusText =
        when (state.statsStatus) {
            TunnelStatsStatus.IDLE -> stringResource(R.string.stats_status_idle)
            TunnelStatsStatus.AVAILABLE -> stringResource(R.string.stats_status_available)
            TunnelStatsStatus.UNAVAILABLE -> stringResource(R.string.stats_status_unavailable)
        }
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Dimens.InlineGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                modifier = Modifier.size(Dimens.CompactIconSize),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.stats_session_time),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = dataFormat.formatDuration(state.sessionDurationSeconds),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = statusText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Current config card with the latency pill on the trailing side. */
@Composable
private fun CurrentConfigCard(
    state: StatsUiState,
    dataFormat: DataFormat,
) {
    val latencyText =
        state.latencyMs?.let { dataFormat.formatLatency(it) }
            ?: stringResource(R.string.stats_latency_unknown)
    val latencyA11y =
        if (state.latencyMs != null) {
            "${stringResource(R.string.stats_latency)}: $latencyText"
        } else {
            latencyText
        }
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.InlineGap),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.stats_current_profile),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = state.currentProfileName ?: stringResource(R.string.stats_not_connected),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Text(
                    text = latencyText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier =
                        Modifier
                            .padding(horizontal = Dimens.BadgeHorizontalPadding, vertical = Dimens.InlineGap)
                            .semantics { contentDescription = latencyA11y },
                )
            }
        }
    }
}

/** Library card showing the total number of stored configs ("N configs"). */
@Composable
private fun LibraryCard(libraryProfileCount: Int) {
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.stats_library),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = pluralStringResource(R.plurals.stats_library_configs, libraryProfileCount, libraryProfileCount),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
