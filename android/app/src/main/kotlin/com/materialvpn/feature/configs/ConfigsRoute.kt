package com.materialvpn.feature.configs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun ConfigsRoute(
    viewModel: ConfigsViewModel = viewModel(),
    onAddConfig: () -> Unit = {},
    onConnectToProfile: () -> Unit = {},
) {
    val state by viewModel.state.collectAsState()
    ConfigsScreen(
        state = state,
        onEvent = { event ->
            when (event) {
                ConfigsEvent.AddConfig -> onAddConfig()
                is ConfigsEvent.Connect -> {
                    // Navigate optimistically to Home only when the tapped
                    // profile is actually present; when it is not, the
                    // view-model keeps its existing failure behavior and no
                    // navigation happens.
                    val profileExists =
                        state.groups.any { group ->
                            group.profiles.any { it.id == event.profileId }
                        }
                    viewModel.onEvent(event)
                    if (profileExists) onConnectToProfile()
                }
                else -> viewModel.onEvent(event)
            }
        },
    )
}
