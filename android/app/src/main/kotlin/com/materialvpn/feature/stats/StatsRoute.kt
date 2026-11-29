package com.materialvpn.feature.stats

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun StatsRoute(
    viewModel: StatsViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsState()
    StatsScreen(
        state = state,
        onEvent = viewModel::onEvent,
    )
}
