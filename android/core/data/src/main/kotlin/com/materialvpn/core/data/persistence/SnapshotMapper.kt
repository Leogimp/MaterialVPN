package com.materialvpn.core.data.persistence

import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ConfigLibrary
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.ProxyKind
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.model.VlessSecurity
import com.materialvpn.core.domain.model.VlessTransport
import java.util.UUID

/**
 * Converts between the persisted snapshot DTOs and immutable domain models.
 * Domain models never see persistence types.
 */
fun AppDataSnapshot.toLibrary(): ConfigLibrary =
    ConfigLibrary(
        groups = groups.map { group -> group.toDomain() },
        selectedGroupId = selectedGroupId?.let(::ConfigGroupId),
        selectedProfileId = selectedProfileId?.let(::ProfileId),
    )

fun AppDataSnapshot.toSettings(): AppSettings =
    AppSettings(
        mtu = settings.mtu,
        tunStack = settings.tunStack.toSnapshotTunStack(),
        telemetryEnabled = settings.telemetryEnabled,
        telemetryEndpoint = settings.telemetryEndpoint,
        telemetryToken = settings.telemetryToken,
        telemetryFingerprint = settings.telemetryFingerprint,
        themeColor = settings.themeColor.toSnapshotThemeColor(),
        activePlanId = settings.activePlanId,
        activePlanCycle = settings.activePlanCycle,
        activePlanSinceEpochMs = settings.activePlanSinceEpochMs,
        dnsMode = settings.dnsMode.toSnapshotDnsMode(),
        customDnsServers = settings.customDnsServers,
        successfulConnections = settings.successfulConnections,
        telemetryPrompted = settings.telemetryPrompted,
        showNotification = settings.showNotification,
        checkForUpdatesOnLaunch = settings.checkForUpdatesOnLaunch,
    )

fun buildSnapshot(
    library: ConfigLibrary,
    settings: AppSettings,
    schemaVersion: Int = SNAPSHOT_SCHEMA_VERSION,
): AppDataSnapshot =
    AppDataSnapshot(
        schemaVersion = schemaVersion,
        groups = library.groups.map { group -> group.toSnapshot() },
        selectedGroupId = library.selectedGroupId?.value,
        selectedProfileId = library.selectedProfileId?.value,
        settings =
            SnapshotSettings(
                mtu = settings.mtu,
                tunStack = settings.tunStack.name,
                telemetryEnabled = settings.telemetryEnabled,
                telemetryEndpoint = settings.telemetryEndpoint,
                telemetryToken = settings.telemetryToken,
                telemetryFingerprint = settings.telemetryFingerprint,
                themeColor = settings.themeColor.name,
                activePlanId = settings.activePlanId,
                activePlanCycle = settings.activePlanCycle,
                activePlanSinceEpochMs = settings.activePlanSinceEpochMs,
                dnsMode = settings.dnsMode.name,
                customDnsServers = settings.customDnsServers,
                successfulConnections = settings.successfulConnections,
                telemetryPrompted = settings.telemetryPrompted,
                showNotification = settings.showNotification,
                checkForUpdatesOnLaunch = settings.checkForUpdatesOnLaunch,
            ),
    )

private fun SnapshotGroup.toDomain(): ConfigGroup =
    ConfigGroup(
        id = ConfigGroupId(id),
        name = name,
        type = type.toSnapshotGroupType(),
        url = url,
        profiles = profiles.map { profile -> profile.toDomain(this) },
        lastRefreshEpochMs = lastRefreshEpochMs,
    )

private fun SnapshotProfile.toDomain(group: SnapshotGroup): StoredProfile =
    StoredProfile(
        id = ProfileId(id),
        groupId = ConfigGroupId(group.id),
        profile = profile.toDomain(),
        latencyMs = latencyMs,
    )

private fun ConfigGroup.toSnapshot(): SnapshotGroup =
    SnapshotGroup(
        id = id.value,
        name = name,
        type = type.name,
        url = url.takeIf { type == ConfigGroupType.SUBSCRIPTION },
        profiles = profiles.map { profile -> profile.toSnapshot(id.value) },
        lastRefreshEpochMs = lastRefreshEpochMs,
    )

private fun StoredProfile.toSnapshot(groupId: String): SnapshotProfile =
    SnapshotProfile(
        id = id.value,
        groupId = groupId,
        latencyMs = latencyMs,
        profile = profile.toSnapshot(),
    )

private fun VlessProfile.toSnapshot(): SnapshotProfileData =
    SnapshotProfileData(
        kind = kind.name,
        uuid = uuid.toString(),
        host = host,
        port = port,
        encryption = encryption,
        security = security.name,
        sni = sni,
        fp = fp,
        alpn = alpn,
        allowInsecure = allowInsecure,
        pbk = pbk,
        sid = sid,
        spx = spx,
        supportX25519Mlkem768 = supportX25519Mlkem768,
        flow = flow,
        transport = transport.name,
        path = path,
        transportHost = transportHost,
        serviceName = serviceName,
        mode = mode,
        name = name,
        description = description,
        ssMethod = ssMethod,
        ssPassword = ssPassword,
        shadowTlsPort = shadowTlsPort,
        shadowTlsPassword = shadowTlsPassword,
        shadowTlsSni = shadowTlsSni,
        shadowTlsVersion = shadowTlsVersion,
        unknownParams = unknownParams,
    )

private fun SnapshotProfileData.toDomain(): VlessProfile =
    VlessProfile(
        kind = parseEnum(kind, ProxyKind.VLESS),
        uuid = parseUuid(uuid),
        host = host,
        port = port,
        encryption = encryption,
        security = parseEnum(security, VlessSecurity.NONE),
        sni = sni,
        fp = fp,
        alpn = alpn,
        allowInsecure = allowInsecure,
        pbk = pbk,
        sid = sid,
        spx = spx,
        supportX25519Mlkem768 = supportX25519Mlkem768,
        flow = flow,
        transport = parseEnum(transport, VlessTransport.TCP),
        path = path,
        transportHost = transportHost,
        serviceName = serviceName,
        mode = mode,
        name = name,
        description = description,
        ssMethod = ssMethod,
        ssPassword = ssPassword,
        shadowTlsPort = shadowTlsPort,
        shadowTlsPassword = shadowTlsPassword,
        shadowTlsSni = shadowTlsSni,
        shadowTlsVersion = shadowTlsVersion,
        unknownParams = unknownParams,
    )

private inline fun <reified T : Enum<T>> parseEnum(
    value: String,
    fallback: T,
): T = enumValues<T>().firstOrNull { it.name == value } ?: fallback

private fun parseUuid(value: String): UUID {
    require(value.isNotBlank()) { "Stored profile UUID is missing." }
    return try {
        UUID.fromString(value)
    } catch (_: IllegalArgumentException) {
        throw IllegalStateException("Stored profile UUID is not a valid UUID.")
    }
}
