package com.materialvpn.core.data.persistence

import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ConfigLibrary
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.ProxyKind
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.core.domain.model.TunStack
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.model.VlessTransport
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class SnapshotMapperTest {
    private val profile =
        VlessProfile(
            uuid = UUID.fromString("11111111-2222-3333-4444-555555555555"),
            host = "192.0.2.10",
            port = 443,
            security = com.materialvpn.core.domain.model.VlessSecurity.REALITY,
            sni = "example.invalid",
            fp = "chrome",
            pbk = "k",
            sid = "s",
            transport = VlessTransport.WS,
            path = "/demo",
            name = "Demo",
        )

    @Test
    fun snapshotRoundTripsLibraryAndSettings() {
        val library =
            ConfigLibrary(
                groups =
                    listOf(
                        ConfigGroup(
                            id = ConfigGroupId("manual"),
                            name = "Manual",
                            type = ConfigGroupType.MANUAL,
                            profiles =
                                listOf(
                                    StoredProfile(
                                        id = ProfileId("p-1"),
                                        groupId = ConfigGroupId("manual"),
                                        profile = profile,
                                        latencyMs = 42,
                                    ),
                                ),
                        ),
                        ConfigGroup(
                            id = ConfigGroupId("sub-1"),
                            name = "Sub 1",
                            type = ConfigGroupType.SUBSCRIPTION,
                            url = "https://example.invalid/sub",
                            lastRefreshEpochMs = 1234L,
                        ),
                    ),
                selectedGroupId = ConfigGroupId("manual"),
                selectedProfileId = ProfileId("p-1"),
            )
        val settings =
            com.materialvpn.core.domain.model
                .AppSettings(
                    mtu = 1420,
                    tunStack = TunStack.GVISOR,
                    themeColor = com.materialvpn.core.domain.model.ThemeColor.BLUE,
                )

        val snapshot = buildSnapshot(library, settings)
        val json = Json.encodeToString(AppDataSnapshot.serializer(), snapshot)
        val decoded = Json.decodeFromString(AppDataSnapshot.serializer(), json)

        val restoredLibrary = decoded.toLibrary()
        assertEquals(library, restoredLibrary)
        assertEquals(settings, decoded.toSettings())
        assertEquals(SNAPSHOT_SCHEMA_VERSION, snapshot.schemaVersion)
    }

    @Test
    fun telemetrySettingsRoundTripThroughSnapshot() {
        val settings =
            com.materialvpn.core.domain.model
                .AppSettings(
                    mtu = 1400,
                    tunStack = TunStack.SYSTEM,
                    telemetryEnabled = true,
                    telemetryEndpoint = "https://otel.example.invalid:4318",
                    telemetryToken = "tok",
                    telemetryFingerprint = "fp-1",
                )

        val snapshot = buildSnapshot(ConfigLibrary(), settings)
        val json = Json.encodeToString(AppDataSnapshot.serializer(), snapshot)
        val decoded = Json.decodeFromString(AppDataSnapshot.serializer(), json)

        assertEquals(settings, decoded.toSettings())
        assertTrue(decoded.settings.telemetryEnabled)
        assertEquals("https://otel.example.invalid:4318", decoded.settings.telemetryEndpoint)
        assertEquals("tok", decoded.settings.telemetryToken)
        assertEquals("fp-1", decoded.settings.telemetryFingerprint)
    }

    @Test
    fun telemetryDefaultsAreOptIn() {
        val settings =
            com.materialvpn.core.domain.model
                .AppSettings()

        assertFalse(settings.telemetryEnabled)
        assertEquals("https://telem.localcon.space", settings.telemetryEndpoint)
        assertEquals("", settings.telemetryToken)
    }

    @Test
    fun dnsSettingsRoundTripThroughSnapshot() {
        val settings =
            com.materialvpn.core.domain.model
                .AppSettings(
                    dnsMode = com.materialvpn.core.domain.model.DnsMode.CUSTOM,
                    customDnsServers = "8.8.8.8, 1.0.0.1",
                )

        val snapshot = buildSnapshot(ConfigLibrary(), settings)
        val json = Json.encodeToString(AppDataSnapshot.serializer(), snapshot)
        val decoded = Json.decodeFromString(AppDataSnapshot.serializer(), json)

        assertEquals(settings, decoded.toSettings())
        assertEquals("CUSTOM", decoded.settings.dnsMode)
        assertEquals("8.8.8.8, 1.0.0.1", decoded.settings.customDnsServers)
    }

    @Test
    fun unknownDnsModeFallsBackToAuto() {
        val snapshot = AppDataSnapshot(settings = SnapshotSettings(dnsMode = "NEON"))
        assertEquals(
            com.materialvpn.core.domain.model.DnsMode.AUTO,
            snapshot.toSettings().dnsMode,
        )
    }

    @Test
    fun manualGroupNeverPersistsUrl() {
        val group =
            ConfigGroup(
                id = ConfigGroupId("manual"),
                name = "Manual",
                type = ConfigGroupType.MANUAL,
                url = "accidental",
            )
        val snapshot =
            buildSnapshot(
                ConfigLibrary(listOf(group)),
                com.materialvpn.core.domain.model
                    .AppSettings(),
            )
        assertNull(snapshot.groups.single().url)
    }

    @Test
    fun unknownEnumValuesFallBackSafely() {
        val snapshot =
            AppDataSnapshot(
                groups =
                    listOf(
                        SnapshotGroup(
                            id = "sub",
                            name = "Sub",
                            type = "WEIRD",
                            profiles =
                                listOf(
                                    SnapshotProfile(
                                        id = "p-1",
                                        groupId = "sub",
                                        profile =
                                            SnapshotProfileData(
                                                uuid = "11111111-2222-3333-4444-555555555555",
                                                transport = "PIGEON",
                                                kind = ProxyKind.VLESS.name,
                                            ),
                                    ),
                                ),
                        ),
                    ),
            )

        val restored = snapshot.toLibrary()
        assertEquals(ConfigGroupType.SUBSCRIPTION, restored.groups.single().type)
        assertEquals(
            VlessTransport.TCP,
            restored.groups
                .single()
                .profiles
                .single()
                .profile.transport,
        )
    }

    @Test
    fun invalidStoredUuidFailsClosed() {
        val snapshot =
            AppDataSnapshot(
                groups =
                    listOf(
                        SnapshotGroup(
                            id = "manual",
                            name = "Manual",
                            type = ConfigGroupType.MANUAL.name,
                            profiles =
                                listOf(
                                    SnapshotProfile(
                                        id = "p-1",
                                        groupId = "manual",
                                        profile = SnapshotProfileData(uuid = "not-a-uuid"),
                                    ),
                                ),
                        ),
                    ),
            )

        assertThrows(IllegalStateException::class.java) { snapshot.toLibrary() }
    }

    @Test
    fun unknownThemeColorFallsBackToPurple() {
        val snapshot = AppDataSnapshot(settings = SnapshotSettings(themeColor = "NEON"))
        assertEquals(
            com.materialvpn.core.domain.model.ThemeColor.PURPLE,
            snapshot.toSettings().themeColor,
        )
    }

    @Test
    fun missingThemeColorDefaultsToPurple() {
        val json = """{"schemaVersion":1,"settings":{"mtu":1400,"tunStack":"SYSTEM"}}"""
        val decoded = Json.decodeFromString(AppDataSnapshot.serializer(), json)
        assertEquals(
            com.materialvpn.core.domain.model.ThemeColor.PURPLE,
            decoded.toSettings().themeColor,
        )
    }

    @Test
    fun jsonSnapshotStaysWithinFixtureSize() {
        val library = ConfigLibrary(listOf(manualGroupWithProfile()))
        val json =
            Json.encodeToString(
                AppDataSnapshot.serializer(),
                buildSnapshot(
                    library,
                    com.materialvpn.core.domain.model
                        .AppSettings(),
                ),
            )
        // A single profile serializes to a few hundred bytes; bounds the DTO shape.
        assert(json.encodeToByteArray().size < 4 * 1024)
    }

    companion object {
        fun manualGroupWithProfile(): ConfigGroup =
            ConfigGroup(
                id = ConfigGroupId("manual"),
                name = "Manual",
                type = ConfigGroupType.MANUAL,
                profiles =
                    listOf(
                        StoredProfile(
                            id = ProfileId("p-1"),
                            groupId = ConfigGroupId("manual"),
                            profile = VlessProfile(host = "192.0.2.10", port = 443, name = "Demo"),
                        ),
                    ),
            )
    }
}
