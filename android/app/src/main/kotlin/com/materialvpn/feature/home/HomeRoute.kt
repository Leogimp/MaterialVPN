package com.materialvpn.feature.home

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun HomeRoute(
    viewModel: HomeViewModel = viewModel(),
    onOpenConfigs: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The system VPN consent dialog is launched from the composable and the
    // outcome returns to the view model, which retries the pending connect.
    val consentLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            viewModel.onVpnConsentResult(result.resultCode == Activity.RESULT_OK)
        }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                HomeEvent.OpenConfigs -> onOpenConfigs()
                is HomeEvent.RequestVpnConsent -> consentLauncher.launch(event.intent)
                else -> Unit
            }
        }
    }
    HomeScreen(state = state, onEvent = viewModel::onEvent, modifier = modifier)
}
