package com.materialvpn.core.domain.config

import com.materialvpn.core.domain.model.VlessProfile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

object SingBoxConfigBuilder {
    fun build(
        profile: VlessProfile,
        mtu: Int = AndroidTunConfigBuilder.DEFAULT_MTU,
        includeIPv6: Boolean = false,
        legacyStack: String? = null,
    ): JsonObject = buildJsonObject {
        putJsonObject("log") { put("level", "warn") }
        put("dns", AndroidTunConfigBuilder.buildDns())
        putJsonArray("inbounds") { add(AndroidTunConfigBuilder.build(mtu, includeIPv6, legacyStack)) }
        put("outbounds", OutboundConfigBuilder.buildOutbounds(profile))
        put("route", AndroidTunConfigBuilder.buildRoute(profile))
    }
}
