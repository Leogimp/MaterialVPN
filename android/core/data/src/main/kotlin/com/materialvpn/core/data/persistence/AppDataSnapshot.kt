package com.materialvpn.core.data.persistence

import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.DnsMode
import com.materialvpn.core.domain.model.TunStack
import kotlinx.serialization.Serializable

/**
 * Snapshot schema version 1. Bumped only together with an explicit migration;
 * unknown future versions are rejected with `UNSUPPORTED_SCHEMA`.
 */
const val SNAPSHOT_SCHEMA_VERSION = 1

/**
 * Upper bound for a single serialized snapshot, both in memory and on disk.
 * The data contract fixes this at 64 MiB for the frontend build.
 */
const val MAX_SNAPSHOT_BYTES = 64 * 1024 * 1024

@Serializable
data class SnapshotProfileData(
    val kind: String = "VLESS",
    val uuid: String = "",
    val host: String = "",
    val port: Int = 0,
    val encryption: String = "none",
    val security: String = "NONE",
    val sni: String = "",
    val fp: String = "",
    val alpn: List<String> = emptyList(),
    val allowInsecure: Boolean = false,
    val pbk: String = "",
    val sid: String = "",
    val spx: String = "",
    val supportX25519Mlkem768: Boolean = false,
    val flow: String = "",
    val transport: String = "TCP",
    val path: String = "",
    val transportHost: String = "",
    val serviceName: String = "",
    val mode: String = "",
    val name: String = "",
    val description: String = "",
    val ssMethod: String = "",
    val ssPassword: String = "",
    val shadowTlsPort: Int? = null,
    val shadowTlsPassword: String? = null,
    val shadowTlsSni: String? = null,
    val shadowTlsVersion: Int = 3,
    val unknownParams: Map<String, String> = emptyMap(),
)

@Serializable
data class SnapshotProfile(
    /** Stable storage ID, independent of protocol credentials. */
    val id: String,
    val groupId: String,
    val latencyMs: Int? = null,
    val profile: SnapshotProfileData,
)

@Serializable
data class SnapshotGroup(
    val id: String,
    val name: String,
    val type: String,
    /** Subscription URL; non-null only for subscription groups. */
    val url: String? = null,
    val profiles: List<SnapshotProfile> = emptyList(),
    val lastRefreshEpochMs: Long? = null,
)

@Serializable
data class SnapshotSettings(
    val mtu: Int = 1400,
    val tunStack: String = TunStack.SYSTEM.name,
    /** Opt-in beta feedback ("Protelemetry"); off by default. */
    val telemetryEnabled: Boolean = false,
    /** Self-hosted OpenTelemetry collector (OTLP/HTTP) base URL. */
    val telemetryEndpoint: String = "https://telem.localcon.space",
    /** Bearer token for the collector; injected at build time, not in source. */
    val telemetryToken: String = "",
    /** Anonymous install fingerprint, generated once on first load. */
    val telemetryFingerprint: String = "",
    /** User-selected accent color; defaults to the original purple brand. */
    val themeColor: String = "PURPLE",
    /** Active subscription tier id; empty when no plan is active. */
    val activePlanId: String = "",
    /** Billing cycle of the active plan: "monthly" or "yearly". */
    val activePlanCycle: String = "",
    /** Epoch millis the active plan was purchased; drives the renewal date. */
    val activePlanSinceEpochMs: Long = 0L,
    /** DNS resolution mode: AUTO, CLOUDFLARE or CUSTOM. */
    val dnsMode: String = "AUTO",
    /** Comma/space separated custom DNS server IPs used in CUSTOM mode. */
    val customDnsServers: String = "",
    /** Working connections (probe-verified); drives the data-collection prompt. */
    val successfulConnections: Int = 0,
    /** The data-collection prompt was shown once: never shown again. */
    val telemetryPrompted: Boolean = false,
    /** Tunnel status entry in the shade; off removes every entry. */
    val showNotification: Boolean = true,
    /** Check GitHub for a newer release on every process start. */
    val checkForUpdatesOnLaunch: Boolean = true,
)

/**
 * The whole persisted application state. One snapshot is encrypted and stored
 * atomically; every mutation rewrites it through a single mutex-serialized path.
 */
@Serializable
data class AppDataSnapshot(
    val schemaVersion: Int = SNAPSHOT_SCHEMA_VERSION,
    val groups: List<SnapshotGroup> = emptyList(),
    val selectedGroupId: String? = null,
    val selectedProfileId: String? = null,
    val settings: SnapshotSettings = SnapshotSettings(),
)

/** Resolves the [ConfigGroupType] stored as a string, defaulting safely. */
fun String.toSnapshotGroupType(): ConfigGroupType =
    ConfigGroupType.entries.firstOrNull { it.name == this } ?: ConfigGroupType.SUBSCRIPTION

/** Resolves the [TunStack] stored as a string, defaulting safely. */
fun String.toSnapshotTunStack(): TunStack = TunStack.entries.firstOrNull { it.name == this } ?: TunStack.SYSTEM

/** Resolves the [ThemeColor] stored as a string, defaulting to the brand purple. */
fun String.toSnapshotThemeColor(): com.materialvpn.core.domain.model.ThemeColor =
    com.materialvpn.core.domain.model.ThemeColor.entries
        .firstOrNull { it.name == this }
        ?: com.materialvpn.core.domain.model.ThemeColor.PURPLE

/** Resolves the [DnsMode] stored as a string, defaulting safely. */
fun String.toSnapshotDnsMode(): DnsMode = DnsMode.entries.firstOrNull { it.name == this } ?: DnsMode.AUTO
