package com.materialvpn.feature.configs

import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun ConfigsRoute(
    viewModel: ConfigsViewModel = viewModel(),
    onAddConfig: () -> Unit = {},
    onConnectToProfile: () -> Unit = {},
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    ConfigsScreen(
        state = state,
        onEvent = { event ->
            when (event) {
                ConfigsEvent.AddConfig -> onAddConfig()
                ConfigsEvent.OpenVpnSettings -> context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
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
