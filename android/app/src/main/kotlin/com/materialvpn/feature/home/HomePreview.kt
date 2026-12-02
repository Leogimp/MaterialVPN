package com.materialvpn.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.materialvpn.core.domain.tunnel.TunnelMode
import com.materialvpn.core.domain.tunnel.TunnelState

@Preview(showBackground = true)
@Composable
fun HomePreview() {
    HomeScreen(
        state =
            HomeUiState(
                tunnelState = TunnelState.DISCONNECTED,
                tunnelMode = TunnelMode.DEMO,
                currentProfileName = "Amsterdam · Primary",
                latencyMs = 42,
                downloadMbps = 12.3,
                uploadMbps = 4.5,
                statsAvailable = true,
            ),
        onEvent = {},
    )
}

@Preview(showBackground = true, widthDp = 840)
@Composable
fun HomePreviewExpanded() {
    HomeScreen(
        state =
            HomeUiState(
                tunnelState = TunnelState.CONNECTED,
                tunnelMode = TunnelMode.DEMO,
                currentProfileName = "Amsterdam · Primary",
                latencyMs = 42,
                downloadMbps = 12.3,
                uploadMbps = 4.5,
                statsAvailable = true,
            ),
        onEvent = {},
    )
}
