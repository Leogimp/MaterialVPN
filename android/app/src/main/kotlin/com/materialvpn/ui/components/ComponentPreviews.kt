@file:OptIn(ExperimentalLayoutApi::class)

package com.materialvpn.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.materialvpn.R
import com.materialvpn.ui.format.rememberDataFormat
import com.materialvpn.ui.theme.Dimens
import com.materialvpn.ui.theme.MaterialVpnTheme

@Preview(
    name = "Components · Compact · Dark",
    widthDp = 360,
    heightDp = 900,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
internal fun ComponentsCompactPreview() {
    MaterialVpnTheme(darkTheme = true, dynamicColor = false) {
        ComponentGallery()
    }
}

@Preview(
    name = "Components · Expanded · Dark",
    widthDp = 900,
    heightDp = 900,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
internal fun ComponentsExpandedPreview() {
    MaterialVpnTheme(darkTheme = true, dynamicColor = false) {
        ComponentGallery()
    }
}

@Preview(
    name = "Components · Expanded · Light",
    widthDp = 900,
    heightDp = 900,
)
@Composable
internal fun ComponentsExpandedLightPreview() {
    MaterialVpnTheme(darkTheme = false, dynamicColor = false) {
        ComponentGallery()
    }
}

@Preview(
    name = "Components · Compact · Large font · RTL",
    locale = "ar",
    fontScale = 2F,
    widthDp = 360,
    heightDp = 1200,
)
@Composable
internal fun ComponentsCompactLargeRtlPreview() {
    MaterialVpnTheme(darkTheme = false, dynamicColor = false) {
        ComponentGallery()
    }
}

@Composable
private fun ComponentGallery() {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val expanded = maxWidth >= Dimens.ExpandedWidthBreakpoint
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            Box(contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier =
                        Modifier
                            .widthIn(max = Dimens.ReadableContentMaxWidth)
                            .fillMaxSize(),
                    contentPadding = PaddingValues(bottom = Dimens.ScreenTopPadding),
                    verticalArrangement = Arrangement.spacedBy(Dimens.SectionGap),
                ) {
                    item {
                        VpnScreenHeader(title = stringResource(R.string.common_preview_title))
                    }
                    item { PreviewStatusBadges() }
                    if (expanded) {
                        item { ExpandedPreviewContent() }
                    } else {
                        item { PreviewMetrics() }
                        item { PreviewSection { PreviewProfileTile() } }
                    }
                    item { PreviewImportOptions() }
                    if (!expanded) {
                        item { PreviewSection { PreviewStatePlaceholder() } }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewStatusBadges() {
    PreviewSection {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Dimens.InlineGap),
            verticalArrangement = Arrangement.spacedBy(Dimens.InlineGap),
        ) {
            StatusBadge(stringResource(R.string.common_preview_neutral), StatusTone.NEUTRAL)
            StatusBadge(stringResource(R.string.common_preview_active), StatusTone.ACTIVE)
            StatusBadge(stringResource(R.string.common_preview_busy), StatusTone.BUSY)
            StatusBadge(stringResource(R.string.common_preview_error), StatusTone.ERROR)
        }
    }
}

@Composable
private fun PreviewMetrics() {
    PreviewSection {
        PreviewMetricPair()
        val format = rememberDataFormat()
        MetricCard(
            label = stringResource(R.string.common_preview_session),
            value = format.formatDuration(3_723),
            icon = Icons.Rounded.DateRange,
        )
        MetricCard(
            label = stringResource(R.string.common_preview_profiles),
            value = format.formatCount(12),
            icon = Icons.AutoMirrored.Rounded.List,
        )
        MetricCard(
            label = stringResource(R.string.common_preview_download),
            value = format.formatBytes(1_610_612_736L),
            icon = Icons.Rounded.KeyboardArrowDown,
        )
    }
}

@Composable
private fun ExpandedPreviewContent() {
    Row(
        modifier = Modifier.padding(horizontal = Dimens.ScreenHorizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(Dimens.SectionGap),
    ) {
        PreviewSection(modifier = Modifier.weight(1F), horizontalPadding = Dimens.SpacingNone) {
            PreviewMetricPair()
            PreviewProfileTile()
            PreviewSection(horizontalPadding = Dimens.SpacingNone, verticalSpacing = Dimens.CardGap) {
                val format = rememberDataFormat()
                MetricCard(
                    label = stringResource(R.string.common_preview_session),
                    value = format.formatDuration(3_723),
                    icon = Icons.Rounded.DateRange,
                )
                MetricCard(
                    label = stringResource(R.string.common_preview_profiles),
                    value = format.formatCount(12),
                    icon = Icons.AutoMirrored.Rounded.List,
                )
            }
        }
        PreviewSection(modifier = Modifier.weight(1F), horizontalPadding = Dimens.SpacingNone) {
            PreviewStatePlaceholder()
        }
    }
}

@Composable
private fun PreviewMetricPair() {
    val format = rememberDataFormat()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.CardGap),
    ) {
        MetricCard(
            label = stringResource(R.string.common_preview_download),
            value = format.formatSpeed(12.34),
            icon = Icons.Rounded.KeyboardArrowDown,
            modifier = Modifier.weight(1F),
        )
        MetricCard(
            label = stringResource(R.string.common_preview_upload),
            value = format.formatSpeed(2.46),
            icon = Icons.Rounded.KeyboardArrowUp,
            modifier = Modifier.weight(1F),
        )
    }
}

@Composable
private fun PreviewProfileTile() {
    val format = rememberDataFormat()
    ProfileTile(
        title = stringResource(R.string.common_preview_profile_title),
        subtitle = stringResource(R.string.common_preview_profile_subtitle),
        latencyText = format.formatLatency(42),
        selected = true,
        onClick = {},
        onConnect = {},
        onDelete = {},
    )
}

@Composable
private fun PreviewImportOptions() {
    PreviewSection {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.CardGap),
        ) {
            ImportOptionCard(
                icon = Icons.Rounded.Search,
                label = stringResource(R.string.common_preview_import_qr),
                onClick = {},
                modifier = Modifier.weight(1F),
            )
            ImportOptionCard(
                icon = Icons.AutoMirrored.Rounded.List,
                label = stringResource(R.string.common_preview_import_file),
                onClick = {},
                modifier = Modifier.weight(1F),
            )
            ImportOptionCard(
                icon = Icons.Rounded.Create,
                label = stringResource(R.string.common_preview_import_clipboard),
                onClick = {},
                modifier = Modifier.weight(1F),
            )
        }
    }
}

@Composable
private fun PreviewStatePlaceholder() {
    StatePlaceholder(
        icon = Icons.Rounded.Info,
        title = stringResource(R.string.common_preview_empty_title),
        body = stringResource(R.string.common_preview_empty_body),
        actionLabel = stringResource(R.string.common_add_config),
        onAction = {},
    )
}

@Composable
private fun PreviewSection(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = Dimens.ScreenHorizontalPadding,
    verticalSpacing: Dp = Dimens.ContentGap,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = horizontalPadding),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        content = content,
    )
}
