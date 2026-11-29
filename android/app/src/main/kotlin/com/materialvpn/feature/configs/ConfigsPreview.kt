package com.materialvpn.feature.configs

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.ui.theme.MaterialVpnTheme

@Preview(showBackground = true)
@Composable
fun ConfigsPreview() {
    MaterialVpnTheme {
        ConfigsScreen(
            state =
                ConfigsUiState(
                    groups =
                        listOf(
                            ConfigGroup(
                                id = ConfigGroupId("manual"),
                                name = "Manual",
                                type = ConfigGroupType.MANUAL,
                                profiles =
                                    listOf(
                                        StoredProfile(
                                            id = ProfileId("p1"),
                                            groupId = ConfigGroupId("manual"),
                                            profile =
                                                VlessProfile(
                                                    name = "Amsterdam",
                                                    host = "example.com",
                                                    port = 443,
                                                    uuid = java.util.UUID.randomUUID(),
                                                    security = com.materialvpn.core.domain.model.VlessSecurity.TLS,
                                                    transport = com.materialvpn.core.domain.model.VlessTransport.WS,
                                                ),
                                            latencyMs = 42,
                                        ),
                                    ),
                            ),
                        ),
                    selectedGroupId = ConfigGroupId("manual"),
                    selectedProfileId = ProfileId("p1"),
                ),
            onEvent = {},
        )
    }
}
