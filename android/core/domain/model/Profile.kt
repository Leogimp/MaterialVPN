package com.materialvpn.core.domain.model

import java.util.UUID

enum class ProxyKind {
    VLESS,
    SHADOWSOCKS,
}

enum class VlessSecurity {
    NONE,
    TLS,
    REALITY,
}

enum class VlessTransport {
    TCP,
    WS,
    GRPC,
    H2,
    HTTP,
    HTTP_UPGRADE,
    XHTTP,
}

/** A validated or manually constructed VLESS/Shadowsocks connection profile. */
data class VlessProfile(
    val kind: ProxyKind = ProxyKind.VLESS,
    val uuid: UUID = UUID(0L, 0L),
    val host: String = "",
    val port: Int = 0,
    val encryption: String = "none",
    val security: VlessSecurity = VlessSecurity.NONE,
    val sni: String = "",
    val fp: String = "",
    val alpn: List<String> = emptyList(),
    val allowInsecure: Boolean = false,
    val pbk: String = "",
    val sid: String = "",
    val spx: String = "",
    val supportX25519Mlkem768: Boolean = false,
    val flow: String = "",
    val transport: VlessTransport = VlessTransport.TCP,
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

sealed interface VlessParseResult {
    val isSuccess: Boolean
        get() = this is Success

    val profile: VlessProfile?
        get() = (this as? Success)?.profile

    val error: String?
        get() = (this as? Failure)?.error

    data class Success(override val profile: VlessProfile) : VlessParseResult

    data class Failure(override val error: String) : VlessParseResult

    companion object {
        fun ok(profile: VlessProfile): VlessParseResult = Success(profile)

        fun fail(error: String): VlessParseResult = Failure(error)
    }
}
