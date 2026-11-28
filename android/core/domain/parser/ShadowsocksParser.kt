package com.materialvpn.core.domain.parser

import com.materialvpn.core.domain.model.ProxyKind
import com.materialvpn.core.domain.model.VlessParseResult
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.parser.internal.containsControlCharacters
import com.materialvpn.core.domain.parser.internal.decodeBase64
import com.materialvpn.core.domain.parser.internal.parseHostAndPort
import com.materialvpn.core.domain.parser.internal.parseQuery
import com.materialvpn.core.domain.parser.internal.percentDecode
import java.security.MessageDigest
import java.util.Collections
import java.util.TreeMap
import java.util.UUID

object ShadowsocksParser {
    fun parse(input: String): VlessParseResult {
        if (input.isBlank()) return VlessParseResult.fail("Input is empty.")
        val trimmed = input.trim()
        if (!trimmed.startsWith("ss://", ignoreCase = true)) {
            return VlessParseResult.fail("Unsupported scheme; expected ss://.")
        }
        if (trimmed.containsControlCharacters()) {
            return VlessParseResult.fail("Input contains control characters.")
        }

        return try {
            parseShadowsocks(trimmed)
        } catch (_: Exception) {
            VlessParseResult.fail("Invalid ss:// link.")
        }
    }

    private fun parseShadowsocks(input: String): VlessParseResult {
        var remainder = input.substring("ss://".length)
        if (remainder.isEmpty()) return VlessParseResult.fail("Empty ss:// link.")

        var name = ""
        val fragmentIndex = remainder.indexOf('#')
        if (fragmentIndex >= 0) {
            name = percentDecode(remainder.substring(fragmentIndex + 1))
                ?: return VlessParseResult.fail("Invalid ss:// link: invalid fragment.")
            remainder = remainder.substring(0, fragmentIndex)
        }

        val queryIndex = remainder.indexOf('?')
        val rawQuery = if (queryIndex < 0) "" else remainder.substring(queryIndex + 1)
        if (queryIndex >= 0) remainder = remainder.substring(0, queryIndex)
        val query = parseQuery(rawQuery) ?: return VlessParseResult.fail("Invalid ss:// link: invalid query.")

        val rawUserInfo: String
        val rawHostAndPort: String
        val atIndex = remainder.lastIndexOf('@')
        if (atIndex >= 0) {
            rawUserInfo = remainder.substring(0, atIndex)
            rawHostAndPort = remainder.substring(atIndex + 1)
        } else {
            val decoded = decodeBase64(remainder)
                ?: return VlessParseResult.fail("Invalid ss:// link: cannot decode.")
            if (decoded.containsControlCharacters()) {
                return VlessParseResult.fail("Invalid ss:// link: control character in credentials.")
            }
            val decodedAt = decoded.lastIndexOf('@')
            if (decodedAt < 0) return VlessParseResult.fail("Invalid ss:// link: cannot decode.")
            rawUserInfo = decoded.substring(0, decodedAt)
            rawHostAndPort = decoded.substring(decodedAt + 1)
        }

        val base64UserInfo = decodeBase64(rawUserInfo)
        val userInfo = when {
            base64UserInfo != null && base64UserInfo.contains(':') -> base64UserInfo
            else -> percentDecode(rawUserInfo)
        } ?: return VlessParseResult.fail("Invalid ss:// link: invalid credentials.")
        if (userInfo.containsControlCharacters()) {
            return VlessParseResult.fail("Invalid ss:// link: control character in credentials.")
        }

        val separator = userInfo.indexOf(':')
        if (separator <= 0) return VlessParseResult.fail("Invalid ss:// link: expected method:password.")
        val method = userInfo.substring(0, separator)
        val password = userInfo.substring(separator + 1)
        if (method.isEmpty() || method.any(Char::isWhitespace)) {
            return VlessParseResult.fail("Invalid ss:// link: invalid method.")
        }
        if (password.isEmpty()) return VlessParseResult.fail("Invalid ss:// link: missing password.")

        val endpoint = parseHostAndPort(rawHostAndPort)
            ?: return VlessParseResult.fail("Invalid ss:// link: bad host/port.")

        val unknownParams = TreeMap<String, String>(java.lang.String.CASE_INSENSITIVE_ORDER)
        var shadowTlsPort: Int? = null
        var shadowTlsPassword: String? = null
        var shadowTlsSni: String? = null
        var shadowTlsVersion = 3
        for ((rawKey, value) in query) {
            when (rawKey.lowercase()) {
                "shadowtls-port" -> {
                    val parsed = value.toIntOrNull()
                    if (parsed == null || parsed !in 1..65535) {
                        return VlessParseResult.fail("Invalid ss:// link: bad ShadowTLS port.")
                    }
                    shadowTlsPort = parsed
                }
                "shadowtls-password" -> shadowTlsPassword = value
                "shadowtls-sni" -> shadowTlsSni = value
                "shadowtls-version" -> {
                    val parsed = value.toIntOrNull()
                    if (parsed == null || parsed !in 2..3) {
                        return VlessParseResult.fail("Invalid ss:// link: unsupported ShadowTLS version.")
                    }
                    shadowTlsVersion = parsed
                }
                else -> unknownParams[rawKey] = value
            }
        }

        val uuid = stableShadowsocksUuid(
            host = endpoint.host,
            port = endpoint.port,
            method = method,
            password = password,
            shadowTlsPort = shadowTlsPort,
            shadowTlsPassword = shadowTlsPassword,
            shadowTlsSni = shadowTlsSni,
            shadowTlsVersion = shadowTlsVersion,
        )
        return VlessParseResult.ok(
            VlessProfile(
                kind = ProxyKind.SHADOWSOCKS,
                uuid = uuid,
                host = endpoint.host,
                port = endpoint.port,
                name = name.ifEmpty { endpoint.host },
                ssMethod = method,
                ssPassword = password,
                shadowTlsPort = shadowTlsPort,
                shadowTlsPassword = shadowTlsPassword,
                shadowTlsSni = shadowTlsSni,
                shadowTlsVersion = shadowTlsVersion,
                unknownParams = Collections.unmodifiableMap(unknownParams),
            ),
        )
    }

    /** Matches the desktop MD5/Guid identity, including .NET's little-endian Guid fields. */
    fun stableShadowsocksUuid(
        host: String,
        port: Int,
        method: String,
        password: String,
        shadowTlsPort: Int?,
        shadowTlsPassword: String?,
        shadowTlsSni: String?,
        shadowTlsVersion: Int,
    ): UUID {
        val key = listOf(
            host.lowercase(),
            port.toString(),
            method.lowercase(),
            password,
            shadowTlsPort?.toString().orEmpty(),
            shadowTlsPassword.orEmpty(),
            shadowTlsSni?.lowercase().orEmpty(),
            shadowTlsVersion.toString(),
        ).joinToString("\n")
        val bytes = MessageDigest.getInstance("MD5").digest(key.toByteArray(Charsets.UTF_8))
        fun unsigned(index: Int): Long = bytes[index].toLong() and 0xffL

        val mostSignificantBits = (unsigned(3) shl 56) or
            (unsigned(2) shl 48) or
            (unsigned(1) shl 40) or
            (unsigned(0) shl 32) or
            (unsigned(5) shl 24) or
            (unsigned(4) shl 16) or
            (unsigned(7) shl 8) or
            unsigned(6)
        val leastSignificantBits = (unsigned(8) shl 56) or
            (unsigned(9) shl 48) or
            (unsigned(10) shl 40) or
            (unsigned(11) shl 32) or
            (unsigned(12) shl 24) or
            (unsigned(13) shl 16) or
            (unsigned(14) shl 8) or
            unsigned(15)
        return UUID(mostSignificantBits, leastSignificantBits)
    }
}
