package com.materialvpn.feature.plans

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun PlansRoute(
    viewModel: PlansViewModel = viewModel(),
    onOpenSubscriptionDetails: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    PlansScreen(
        state = state,
        onEvent = viewModel::onEvent,
        onOpenSubscriptionDetails = onOpenSubscriptionDetails,
    )
}
