package com.materialvpn.core.domain.subscription

import com.materialvpn.core.domain.model.ProxyKind
import com.materialvpn.core.domain.model.VlessProfile
import java.util.UUID

object ProfileDeduplicator {
    fun areDuplicates(first: VlessProfile, second: VlessProfile): Boolean {
        if (first.kind != second.kind) return false
        return when (first.kind) {
            ProxyKind.VLESS ->
                first.host == second.host &&
                    first.port == second.port &&
                    first.uuid == second.uuid &&
                    first.sni == second.sni
            ProxyKind.SHADOWSOCKS ->
                first.host.equals(second.host, ignoreCase = true) &&
                    first.port == second.port &&
                    first.ssMethod.equals(second.ssMethod, ignoreCase = true) &&
                    first.ssPassword == second.ssPassword &&
                    first.shadowTlsPort == second.shadowTlsPort &&
                    first.shadowTlsPassword.orEmpty() == second.shadowTlsPassword.orEmpty() &&
                    first.shadowTlsSni.orEmpty().equals(second.shadowTlsSni.orEmpty(), ignoreCase = true) &&
                    first.shadowTlsVersion == second.shadowTlsVersion
        }
    }

    /** Preserves the first profile for each desktop-equivalent identity. */
    fun deduplicate(profiles: Iterable<VlessProfile>): List<VlessProfile> {
        val seen = HashSet<Any>()
        val result = ArrayList<VlessProfile>()
        for (profile in profiles) {
            if (seen.add(identity(profile))) result.add(profile)
        }
        return result
    }

    fun merge(existing: Iterable<VlessProfile>, incoming: Iterable<VlessProfile>): List<VlessProfile> =
        deduplicate(existing + incoming)

    private fun identity(profile: VlessProfile): Any = when (profile.kind) {
        ProxyKind.VLESS -> VlessIdentity(
            host = profile.host,
            port = profile.port,
            uuid = profile.uuid,
            sni = profile.sni,
        )
        ProxyKind.SHADOWSOCKS -> ShadowsocksIdentity(
            host = profile.host.lowercase(),
            port = profile.port,
            method = profile.ssMethod.lowercase(),
            password = profile.ssPassword,
            shadowTlsPort = profile.shadowTlsPort,
            shadowTlsPassword = profile.shadowTlsPassword.orEmpty(),
            shadowTlsSni = profile.shadowTlsSni.orEmpty().lowercase(),
            shadowTlsVersion = profile.shadowTlsVersion,
        )
    }

    private data class VlessIdentity(
        val host: String,
        val port: Int,
        val uuid: UUID,
        val sni: String,
    )

    private data class ShadowsocksIdentity(
        val host: String,
        val port: Int,
        val method: String,
        val password: String,
        val shadowTlsPort: Int?,
        val shadowTlsPassword: String,
        val shadowTlsSni: String,
        val shadowTlsVersion: Int,
    )
}
