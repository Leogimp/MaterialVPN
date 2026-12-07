package com.materialvpn.core.domain.util

import com.materialvpn.core.domain.model.ProxyKind
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.model.VlessSecurity
import com.materialvpn.core.domain.model.VlessTransport
import java.util.UUID

/**
 * Returns a human-readable warning when the config is obviously invalid/misconfigured,
 * or null when it looks structurally usable.
 */
fun VlessProfile.configWarning(): String? {
    if (host.isBlank()) return "The config is missing a server host."
    if (port !in 1..65535) return "The config has an invalid server port."
    return when (kind) {
        ProxyKind.SHADOWSOCKS -> when {
            ssMethod.isBlank() -> "The Shadowsocks config is missing an encryption method."
            ssPassword.isBlank() -> "The Shadowsocks config is missing a password."
            else -> null
        }
        ProxyKind.VLESS -> when {
            uuid == UUID(0L, 0L) -> "The VLESS config is missing a valid UUID."
            security == VlessSecurity.REALITY && pbk.isBlank() ->
                "The Reality config is missing a public key (pbk)."
            transport == VlessTransport.GRPC && serviceName.isBlank() ->
                "The gRPC config is missing a service name."
            else -> null
        }
    }
}
