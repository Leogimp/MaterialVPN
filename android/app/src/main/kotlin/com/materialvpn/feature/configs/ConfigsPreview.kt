package com.materialvpn.feature.configs

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.materialvpn.ui.theme.MaterialVpnTheme

@Preview(showBackground = true)
@Composable
fun ConfigsPreview() {
    MaterialVpnTheme {
        ConfigsScreen(
            state = ConfigsUiState(),
            onEvent = {},
        )
    }
}
