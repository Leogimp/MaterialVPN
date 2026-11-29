package com.materialvpn.feature.home

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialvpn.core.domain.tunnel.TunnelState

@Composable
fun HomeRoute(
    viewModel: HomeViewModel = viewModel(),
    onOpenConfigs: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // The system VPN consent dialog is launched from the composable and the
    // outcome returns to the view model, which retries the pending connect.
    val consentLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            viewModel.onVpnConsentResult(result.resultCode == Activity.RESULT_OK)
        }
    val notificationPermissionRequested = rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val requestNotificationPermission = {
        val permission = android.Manifest.permission.POST_NOTIFICATIONS
        val granted =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !granted &&
            !notificationPermissionRequested.value
        ) {
            notificationPermissionRequested.value = true
            notificationPermissionLauncher.launch(permission)
        }
        Unit
    }
    // Stats polling must stop whenever the UI is not in the foreground.
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> viewModel.setStatsWindowActive(true)
                    Lifecycle.Event.ON_PAUSE -> viewModel.setStatsWindowActive(false)
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setStatsWindowActive(false)
        }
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
    HomeScreen(
        state = state,
        onEvent = { event ->
            if (event == HomeEvent.ToggleTunnel &&
                state.tunnelState in STARTING_TUNNEL_STATES
            ) {
                requestNotificationPermission()
            }
            viewModel.onEvent(event)
        },
        modifier = modifier,
    )
}

/** States from which a toggle starts (not stops) the tunnel. */
private val STARTING_TUNNEL_STATES =
    setOf(
        TunnelState.DISCONNECTED,
        TunnelState.ERROR,
        TunnelState.REVOKED,
    )
