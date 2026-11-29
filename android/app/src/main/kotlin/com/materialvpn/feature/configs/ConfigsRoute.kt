package com.materialvpn.feature.configs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun ConfigsRoute(
    viewModel: ConfigsViewModel = viewModel(),
    onAddConfig: () -> Unit = {},
) {
    val state by viewModel.state.collectAsState()
    ConfigsScreen(
        state = state,
        onEvent = { event ->
            when (event) {
                ConfigsEvent.AddConfig -> onAddConfig()
                else -> viewModel.onEvent(event)
            }
        },
    )
}
