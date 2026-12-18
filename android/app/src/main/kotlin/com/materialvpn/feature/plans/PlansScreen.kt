@file:OptIn(ExperimentalLayoutApi::class)

package com.materialvpn.feature.plans

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.materialvpn.R
import com.materialvpn.ui.components.VpnCard
import com.materialvpn.ui.components.VpnScaffold
import com.materialvpn.ui.theme.Dimens
import java.text.DateFormat
import java.util.Date

private const val MONTH_MS = 365L * 24 * 60 * 60 * 1000 / 12
private const val YEAR_MS = 365L * 24 * 60 * 60 * 1000

/**
 * The subscription page, mirroring the Windows client's Plans screen under
 * Material 3: a current-plan status card, the billing-period segmented
 * control, three selectable tier radio-cards (Native, Adaptive, Expressive)
 * with feature lists and flag chips for every location, and a persistent
 * checkout CTA bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlansScreen(
    state: PlansUiState,
    onEvent: (PlansEvent) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSubscriptionDetails: () -> Unit = {},
) {
    VpnScaffold(
        modifier = modifier,
        title = stringResource(R.string.plans_title),
        bottomBar = { CheckoutBar(state = state, onEvent = onEvent) },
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
            ActivePlanCard(state = state, onOpenSubscriptionDetails = onOpenSubscriptionDetails)
            BillingToggle(state = state, onEvent = onEvent)
            state.tiers.forEach { tier ->
                TierCard(
                    tier = tier,
                    selected = tier.id == state.selectedTierId,
                    yearly = state.yearly,
                    isCurrentPlan = state.isSubscribed && tier.id == state.activePlanId,
                    action = state.actionFor(tier.id),
                    onEvent = onEvent,
                )
            }
            Text(
                text = stringResource(R.string.plans_footnote),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = Dimens.CardPadding),
            )
        }
    }
    if (state.checkoutOpen) {
        CheckoutDialog(state = state, onEvent = onEvent)
    }
}

/** Current plan status card: purple tile when subscribed, neutral otherwise.
 * Subscribers can tap it to open the subscription-details page (usage ring,
 * payment history, cancellation). */
@Composable
private fun ActivePlanCard(
    state: PlansUiState,
    onOpenSubscriptionDetails: () -> Unit,
) {
    VpnCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = if (state.isSubscribed) onOpenSubscriptionDetails else null,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Dimens.InlineGap + 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color =
                    if (state.isSubscribed) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                modifier = Modifier.size(Dimens.IconTile),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint =
                        if (state.isSubscribed) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    modifier = Modifier.padding(Dimens.InlineGap + 4.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.plans_current_plan),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = state.activeTier?.name ?: stringResource(R.string.plans_no_active_plan),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = activePlanDetail(state),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (state.isSubscribed) {
                Text(
                    text = stringResource(R.string.plans_details_view_usage),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** "Monthly billing · renews Jan 18, 2027" or the empty-plan hint. */
private fun activePlanDetail(state: PlansUiState): String {
    if (!state.isSubscribed) return "Pick a tier below to unlock the network"
    val yearly = state.activePlanCycle.equals("yearly", ignoreCase = true)
    val cycle = if (yearly) "Yearly" else "Monthly"
    val renewed = if (yearly) state.activePlanSinceEpochMs + YEAR_MS else state.activePlanSinceEpochMs + MONTH_MS
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(renewed))
    return "$cycle billing · renews $date"
}

/** M3 segmented control picking the billing period. */
@Composable
private fun BillingToggle(
    state: PlansUiState,
    onEvent: (PlansEvent) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = !state.yearly,
            onClick = { onEvent(PlansEvent.SetYearly(false)) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            label = { Text(stringResource(R.string.plans_billing_monthly)) },
        )
        SegmentedButton(
            selected = state.yearly,
            onClick = { onEvent(PlansEvent.SetYearly(true)) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            label = { Text(stringResource(R.string.plans_billing_yearly)) },
        )
    }
}

/**
 * One tier as a selectable radio-card: the purple outline and lifted surface
 * mark the selection, matching the Windows PlanCardStyle.
 */
@Composable
private fun TierCard(
    tier: PlanTier,
    selected: Boolean,
    yearly: Boolean,
    isCurrentPlan: Boolean,
    action: PlanTierAction,
    onEvent: (PlansEvent) -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    Card(
        onClick = { onEvent(PlansEvent.SelectTier(tier.id)) },
        modifier =
            Modifier
                .fillMaxWidth()
                .then(
                    if (selected) {
                        Modifier.border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary), shape)
                    } else {
                        Modifier
                    },
                ),
        shape = shape,
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (selected) {
                        MaterialTheme.colorScheme.surfaceContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = Dimens.ElevationNone),
    ) {
        Column(
            modifier = Modifier.padding(Dimens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.TightGap),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = tier.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (tier.isFeatured) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.plans_best_value),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                // Relative to the active plan: buy buttons frame the tier as an
                // upgrade or downgrade once the user already has a plan.
                when (action) {
                    PlanTierAction.UPGRADE ->
                        TierActionChip(
                            label = stringResource(R.string.plans_action_upgrade),
                            icon = Icons.Rounded.ArrowUpward,
                            container = MaterialTheme.colorScheme.primaryContainer,
                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    PlanTierAction.DOWNGRADE ->
                        TierActionChip(
                            label = stringResource(R.string.plans_action_downgrade),
                            icon = Icons.Rounded.ArrowDownward,
                            container = MaterialTheme.colorScheme.secondaryContainer,
                            content = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    PlanTierAction.CURRENT ->
                        TierActionChip(
                            label = stringResource(R.string.plans_action_current),
                            icon = Icons.Rounded.Check,
                            container = MaterialTheme.colorScheme.surfaceContainerHighest,
                            content = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    PlanTierAction.SUBSCRIBE -> Unit
                }
            }
            Text(
                text = tier.tagline,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = if (yearly) tier.yearlyPriceText else tier.monthlyPriceText,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = if (yearly) "/yr" else "/mo",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 5.dp),
                )
            }
            Text(
                text = if (yearly) "billed yearly · 2 months free" else "billed monthly · cancel anytime",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            androidx.compose.material3.HorizontalDivider(
                modifier = Modifier.padding(vertical = Dimens.InlineGap),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            tier.features.forEach { feature ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(Dimens.CompactIconSize),
                    )
                    Text(
                        text = feature,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = Dimens.InlineGap),
                    )
                }
            }

            Text(
                text = stringResource(R.string.plans_locations_included),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Dimens.InlineGap),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                tier.locations.forEach { location ->
                    LocationChip(location = location)
                }
            }
            tier.moreLocations?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Small pill next to a tier name framing the buy action: upgrade, downgrade or current. */
@Composable
private fun TierActionChip(
    label: String,
    icon: ImageVector,
    container: Color,
    content: Color,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = container,
        modifier = Modifier.padding(start = Dimens.InlineGap),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = content,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/** Flag + city pill; the country and its description are exposed to a11y. */
@Composable
private fun LocationChip(location: TierLocation) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier =
            Modifier.semantics {
                contentDescription = "${location.country} — ${location.city}: ${location.description}"
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
        ) {
            CountryFlag(code = location.code)
            Text(
                text = location.city,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 7.dp),
            )
        }
    }
}

/** Persistent bottom CTA bar with the filled subscribe button. */
@Composable
private fun CheckoutBar(
    state: PlansUiState,
    onEvent: (PlansEvent) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Button(
            onClick = { onEvent(PlansEvent.OpenCheckout) },
            enabled = state.selectedTier != null && !state.selectedTierIsCurrentPlan,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.ScreenHorizontalPadding, vertical = Dimens.InlineGap),
            colors = ButtonDefaults.buttonColors(),
        ) {
            Text(
                text = state.ctaLabel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/** Simulated checkout confirmation dialog. */
@Composable
private fun CheckoutDialog(
    state: PlansUiState,
    onEvent: (PlansEvent) -> Unit,
) {
    val tier = state.selectedTier ?: return
    val unit = if (state.yearly) "/yr" else "/mo"
    val price = if (state.yearly) tier.yearlyPriceText else tier.monthlyPriceText
    val cadence = if (state.yearly) "every year" else "every month"
    val actionLabel =
        when (state.actionFor(tier.id)) {
            PlanTierAction.UPGRADE -> "upgrade to"
            PlanTierAction.DOWNGRADE -> "downgrade to"
            else -> "purchase"
        }
    AlertDialog(
        onDismissRequest = { onEvent(PlansEvent.CloseCheckout) },
        icon = { Icon(imageVector = Icons.Rounded.Subscriptions, contentDescription = null) },
        title = { Text(stringResource(R.string.plans_checkout_title)) },
        text = {
            Text(
                text =
                    "${tier.name} · ${if (state.yearly) "yearly" else "monthly"} plan\n" +
                        "$price $unit — billed $cadence.\n\n" +
                        "You will $actionLabel the ${tier.name} plan right away. " +
                        stringResource(R.string.plans_checkout_body),
            )
        },
        confirmButton = {
            Button(
                onClick = { onEvent(PlansEvent.ConfirmPurchase) },
                enabled = !state.purchaseInFlight,
            ) {
                Text(stringResource(R.string.plans_checkout_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onEvent(PlansEvent.CloseCheckout) },
                enabled = !state.purchaseInFlight,
            ) {
                Text(stringResource(R.string.plans_checkout_cancel))
            }
        },
    )
}
