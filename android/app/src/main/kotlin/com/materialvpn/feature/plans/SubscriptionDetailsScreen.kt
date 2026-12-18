@file:OptIn(ExperimentalMaterial3Api::class)

package com.materialvpn.feature.plans

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.materialvpn.R
import com.materialvpn.ui.accessibility.rememberReducedMotion
import com.materialvpn.ui.components.VpnCard
import com.materialvpn.ui.components.VpnScaffold
import com.materialvpn.ui.format.DataFormat
import com.materialvpn.ui.format.rememberDataFormat
import com.materialvpn.ui.theme.Dimens
import java.text.DateFormat
import java.util.Date

private val RingSize = 232.dp
private val RingStrokeWidth = 18.dp

/**
 * The subscription-details page, opened by tapping the current-plan card on
 * the Plans tab. It is only reachable while a plan is active. Contents: the
 * monthly usage ring (a bold clockwise arc with used/remaining GB in the
 * middle), the total sessions time, the download-invoice action, a bounded
 * scrollable payment history, and the cancel subscription action pinned at
 * the bottom with its confirmation dialog.
 */
@Composable
fun SubscriptionDetailsScreen(
    state: SubscriptionDetailsUiState,
    onEvent: (SubscriptionDetailsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    // The page exists only for subscribers: after a confirmed cancellation the
    // view model closes it, and if it is ever reached without a plan it shows
    // an empty state instead of subscription content.
    VpnScaffold(
        modifier = modifier,
        title = stringResource(R.string.plans_details_title),
        navigationIcon = {
            IconButton(onClick = { onEvent(SubscriptionDetailsEvent.Back) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.plans_details_back),
                )
            }
        },
    ) { padding ->
        if (!state.isSubscribed) {
            if (state.loaded) {
                Text(
                    text = stringResource(R.string.plans_no_active_plan),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(padding)
                            .padding(horizontal = Dimens.ScreenHorizontalPadding, vertical = Dimens.ScreenTopPadding),
                )
            }
            return@VpnScaffold
        }
        val dataFormat = rememberDataFormat()
        // Opening the page recomputes the time-derived values (usage day,
        // total sessions time) so they are current on every visit.
        LaunchedEffect(Unit) { onEvent(SubscriptionDetailsEvent.Refresh) }
        // Fixed layout: the usage and actions stay put, the payment history
        // scrolls in the remaining space, and the cancel action stays visible.
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = Dimens.ScreenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.CardGap),
        ) {
            UsageRingCard(state = state, dataFormat = dataFormat)

            SessionsTimeCard(state = state, dataFormat = dataFormat)

            DownloadInvoiceCard(
                state = state,
                onEvent = onEvent,
                modifier = Modifier.padding(top = Dimens.InlineGap),
            )

            Text(
                text = stringResource(R.string.plans_details_payment_history),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Dimens.InlineGap),
            )
            // Bounded, independently scrollable payment list: it fills the
            // space between the header above and the actions pinned below,
            // so a long history no longer pushes the page out of shape.
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Dimens.CardGap),
            ) {
                state.payments.forEach { payment ->
                    PaymentHistoryCard(payment = payment)
                }
                if (state.payments.isEmpty()) {
                    Text(
                        text = stringResource(R.string.plans_details_no_payments),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Button(
                onClick = { onEvent(SubscriptionDetailsEvent.OpenCancelDialog) },
                enabled = !state.cancelInFlight,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = Dimens.InlineGap),
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
            ) {
                Text(
                    text = stringResource(R.string.plans_details_cancel_button),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                )
            }

            Text(
                text = stringResource(R.string.plans_details_footnote),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = Dimens.CardPadding),
            )
        }
    }

    if (state.cancelOpen) {
        CancelSubscriptionDialog(state = state, onEvent = onEvent)
    }
}

/**
 * The usage ring: a bold track with the used share filled clockwise from 12
 * o'clock. The center shows the GB used this month and the GB left.
 */
@Composable
private fun UsageRingCard(
    state: SubscriptionDetailsUiState,
    dataFormat: DataFormat,
) {
    val reducedMotion = rememberReducedMotion()
    var targetFraction by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.usedFraction) { targetFraction = state.usedFraction }
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = 700),
        label = "usageRing",
    )
    val fraction = if (reducedMotion) state.usedFraction else animatedFraction

    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val progressColor = MaterialTheme.colorScheme.primary
    val usedText = dataFormat.formatBytes(state.usedBytes)
    val remainingText = dataFormat.formatBytes(state.remainingBytes)
    val capText = dataFormat.formatBytes(state.capBytes)
    val ringDescription = stringResource(R.string.plans_details_ring_a11y, usedText, capText)

    VpnCard(modifier = Modifier.fillMaxWidth()) {
        // fillMaxWidth so the ring is centered in the card, not shifted by
        // the caption width.
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(RingSize)
                        .semantics { contentDescription = ringDescription },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val strokePx = RingStrokeWidth.toPx()
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    val topLeft = Offset(strokePx / 2f, strokePx / 2f)
                    drawArc(
                        color = trackColor,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                    if (fraction > 0f) {
                        drawArc(
                            color = progressColor,
                            startAngle = -90f,
                            // Positive sweep runs clockwise from 12 o'clock.
                            sweepAngle = 360f * fraction,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = usedText,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.plans_details_used_this_month),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(Dimens.InlineGap))
                    Text(
                        text = stringResource(R.string.plans_details_remaining, remainingText),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Text(
                text = stringResource(R.string.plans_details_allowance, state.planName, capText),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = Dimens.CardContentGap),
            )
            val period = periodSummary(state.periodStartEpochMs, state.periodEndEpochMs, state.planCycle)
            if (period.isNotEmpty()) {
                Text(
                    text = period,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Total connected time across sessions, in its own compact block: a small
 * label over the formatted duration.
 */
@Composable
private fun SessionsTimeCard(
    state: SubscriptionDetailsUiState,
    dataFormat: DataFormat,
) {
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.plans_details_sessions_time),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = dataFormat.formatDuration(state.totalSessionsSeconds),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** "Monthly billing · Dec 18, 2026 – Jan 18, 2027". */
private fun periodSummary(
    startMs: Long,
    endMs: Long,
    cycle: String,
): String {
    if (startMs <= 0L || endMs <= 0L) return ""
    val cycleLabel = if (cycle.equals("yearly", ignoreCase = true)) "Yearly" else "Monthly"
    val formatter = DateFormat.getDateInstance(DateFormat.MEDIUM)
    val start = formatter.format(Date(startMs))
    val end = formatter.format(Date(endMs))
    return "$cycleLabel billing · $start – $end"
}

/** The extra useful action: downloads the last invoice (simulated). */
@Composable
private fun DownloadInvoiceCard(
    state: SubscriptionDetailsUiState,
    onEvent: (SubscriptionDetailsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        FilledTonalButton(
            onClick = { onEvent(SubscriptionDetailsEvent.DownloadInvoice) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Rounded.Receipt,
                contentDescription = null,
                modifier = Modifier.size(Dimens.CompactIconSize),
            )
            Text(
                text = stringResource(R.string.plans_details_download_invoice),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = Dimens.InlineGap),
            )
        }
        state.invoiceNote?.let { note ->
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = Dimens.TightGap, start = Dimens.InlineGap),
            )
        }
    }
}

/** One charged line: product and amount, with the method and date below. */
@Composable
private fun PaymentHistoryCard(payment: PaymentHistoryEntry) {
    VpnCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = payment.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text =
                        buildString {
                            append(payment.method)
                            append(" · ")
                            append(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(payment.paidOnEpochMs)))
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.Rounded.Subscriptions,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(Dimens.CompactIconSize),
            )
            Text(
                text = payment.amount,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = Dimens.InlineGap),
            )
        }
    }
}

/** "Cancel subscription?" confirmation; cancelling clears the active plan. */
@Composable
private fun CancelSubscriptionDialog(
    state: SubscriptionDetailsUiState,
    onEvent: (SubscriptionDetailsEvent) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onEvent(SubscriptionDetailsEvent.DismissCancelDialog) },
        icon = {
            Icon(imageVector = Icons.Rounded.ArrowDownward, contentDescription = null)
        },
        title = { Text(stringResource(R.string.plans_details_cancel_title)) },
        text = {
            Text(stringResource(R.string.plans_details_cancel_body))
        },
        confirmButton = {
            Button(
                onClick = { onEvent(SubscriptionDetailsEvent.ConfirmCancel) },
                enabled = !state.cancelInFlight,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
            ) {
                Text(stringResource(R.string.plans_details_cancel_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onEvent(SubscriptionDetailsEvent.DismissCancelDialog) },
                enabled = !state.cancelInFlight,
            ) {
                Text(stringResource(R.string.plans_details_cancel_keep))
            }
        },
    )
}
