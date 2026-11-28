package com.materialvpn.core.domain.parser

import com.materialvpn.core.domain.model.ProxyKind
import com.materialvpn.core.domain.model.VlessParseResult
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.model.VlessSecurity
import com.materialvpn.core.domain.model.VlessTransport
import com.materialvpn.core.domain.parser.internal.containsControlCharacters
import com.materialvpn.core.domain.parser.internal.decodeBase64
import com.materialvpn.core.domain.parser.internal.parseHostAndPort
import com.materialvpn.core.domain.parser.internal.parseQuery
import com.materialvpn.core.domain.parser.internal.percentDecode
import java.util.Collections
import java.util.TreeMap
import java.util.UUID

object VlessParser {
    private val canonicalUuidPattern = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val compactUuidPattern = Regex("^[0-9a-fA-F]{32}$")

    fun parse(input: String): VlessParseResult {
        if (input.isBlank()) return VlessParseResult.fail("Input is empty.")

        val trimmed = input.trim()
        if (trimmed.containsControlCharacters()) {
            return VlessParseResult.fail("Input contains control characters.")
        }
        if (trimmed.startsWith("ss://", ignoreCase = true)) return ShadowsocksParser.parse(trimmed)
        if (!trimmed.startsWith("vless://", ignoreCase = true)) {
            return VlessParseResult.fail("Unsupported scheme; expected vless:// or ss://.")
        }

        return try {
            parseVless(trimmed)
        } catch (_: Exception) {
            VlessParseResult.fail("Invalid VLESS link.")
        }
    }

    private fun parseVless(input: String): VlessParseResult {
        val remainder = input.substring("vless://".length)
        val fragmentIndex = remainder.indexOf('#')
        val beforeFragment = if (fragmentIndex < 0) remainder else remainder.substring(0, fragmentIndex)
        val rawFragment = if (fragmentIndex < 0) null else remainder.substring(fragmentIndex + 1)

        val queryIndex = beforeFragment.indexOf('?')
        val authorityAndPath = if (queryIndex < 0) beforeFragment else beforeFragment.substring(0, queryIndex)
        val rawQuery = if (queryIndex < 0) "" else beforeFragment.substring(queryIndex + 1)
        val authority = authorityAndPath.substringBefore('/')
        if (authority.isEmpty()) return VlessParseResult.fail("Missing host.")

        val separator = authority.lastIndexOf('@')
        if (separator < 0) return VlessParseResult.fail("Missing UUID.")
        val rawUserInfo = authority.substring(0, separator)
        val rawHostAndPort = authority.substring(separator + 1)
        val userInfo = percentDecode(rawUserInfo) ?: return VlessParseResult.fail("Invalid UUID.")
        val uuid = parseUuid(userInfo) ?: return VlessParseResult.fail("Invalid UUID.")

        val endpoint = parseHostAndPort(rawHostAndPort, defaultPort = 443)
            ?: return VlessParseResult.fail("Invalid host or port.")
        val query = parseQuery(rawQuery) ?: return VlessParseResult.fail("Invalid query parameters.")

        val security = parseSecurity(query["security"]) ?: return VlessParseResult.fail(
            "Unknown security value: ${query["security"]}.",
        )
        val transport = parseTransport(query["type"]) ?: return VlessParseResult.fail(
            "Unknown transport value: ${query["type"]}.",
        )

        val unknownParams = TreeMap<String, String>(java.lang.String.CASE_INSENSITIVE_ORDER)
        var encryption = query["encryption"] ?: "none"
        var sni = ""
        var fp = ""
        var alpn = emptyList<String>()
        var allowInsecure = false
        var pbk = ""
        var sid = ""
        var spx = ""
        var supportX25519Mlkem768 = false
        var flow = ""
        var path = ""
        var transportHost = ""
        var serviceName = ""
        var mode = ""
        var description = ""

        for ((rawKey, value) in query) {
            when (rawKey.lowercase()) {
                "encryption" -> encryption = value
                "security", "type" -> Unit
                "sni", "servername" -> sni = value
                "fp" -> fp = value
                "alpn" -> alpn = value.split(',').map(String::trim).filter(String::isNotEmpty)
                "allowinsecure" -> allowInsecure = isTruthy(value)
                "pbk", "publickey" -> pbk = value
                "sid", "shortid" -> sid = value
                "spx" -> spx = percentDecode(value) ?: return VlessParseResult.fail("Invalid spx value.")
                "support-x25519mlkem768" -> supportX25519Mlkem768 = isTruthy(value)
                "flow" -> flow = value
                "path" -> path = percentDecode(value) ?: return VlessParseResult.fail("Invalid path value.")
                "host" -> transportHost = value
                "servicename", "service_name" -> serviceName = value
                "mode" -> mode = value
                "serverdescription" -> {
                    val decoded = decodeDescription(value)
                        ?: return VlessParseResult.fail("Invalid server description.")
                    description = decoded
                }
                else -> unknownParams[rawKey] = value
            }
        }

        var name = ""
        if (rawFragment != null) {
            val fragmentQueryIndex = rawFragment.indexOf('?')
            val rawName = if (fragmentQueryIndex < 0) rawFragment else rawFragment.substring(0, fragmentQueryIndex)
            name = percentDecode(rawName) ?: return VlessParseResult.fail("Invalid fragment name.")

            if (fragmentQueryIndex >= 0) {
                val fragmentQuery = parseQuery(rawFragment.substring(fragmentQueryIndex + 1))
                    ?: return VlessParseResult.fail("Invalid fragment parameters.")
                for ((rawKey, value) in fragmentQuery) {
                    if (rawKey.equals("serverDescription", ignoreCase = true)) {
                        val decoded = decodeDescription(value)
                            ?: return VlessParseResult.fail("Invalid server description.")
                        description = decoded
                    } else {
                        unknownParams[rawKey] = value
                    }
                }
            }
        }

        return VlessParseResult.ok(
            VlessProfile(
                kind = ProxyKind.VLESS,
                uuid = uuid,
                host = endpoint.host,
                port = endpoint.port,
                encryption = encryption.ifEmpty { "none" },
                security = security,
                sni = sni,
                fp = fp,
                alpn = alpn,
                allowInsecure = allowInsecure,
                pbk = pbk,
                sid = sid,
                spx = spx,
                supportX25519Mlkem768 = supportX25519Mlkem768,
                flow = flow,
                transport = transport,
                path = path,
                transportHost = transportHost,
                serviceName = serviceName,
                mode = mode,
                name = name,
                description = description,
                unknownParams = Collections.unmodifiableMap(unknownParams),
            ),
        )
    }

    private fun parseUuid(value: String): UUID? {
        var candidate = value.trim()
        if (candidate.length >= 2) {
            val first = candidate.first()
            val last = candidate.last()
            if ((first == '{' && last == '}') || (first == '(' && last == ')')) {
                candidate = candidate.substring(1, candidate.length - 1)
            }
        }

        val canonical = when {
            canonicalUuidPattern.matches(candidate) -> candidate
            compactUuidPattern.matches(candidate) -> buildString {
                append(candidate, 0, 8)
                append('-')
                append(candidate, 8, 12)
                append('-')
                append(candidate, 12, 16)
                append('-')
                append(candidate, 16, 20)
                append('-')
                append(candidate, 20, 32)
            }
            else -> return null
        }
        return try {
            UUID.fromString(canonical)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun parseSecurity(value: String?): VlessSecurity? = when (value?.lowercase()) {
        null -> VlessSecurity.NONE
        "none" -> VlessSecurity.NONE
        "tls" -> VlessSecurity.TLS
        "reality" -> VlessSecurity.REALITY
        else -> null
    }

    private fun parseTransport(value: String?): VlessTransport? = when (value?.lowercase()) {
        null -> VlessTransport.TCP
        "tcp" -> VlessTransport.TCP
        "ws" -> VlessTransport.WS
        "grpc" -> VlessTransport.GRPC
        "h2" -> VlessTransport.H2
        "http" -> VlessTransport.HTTP
        "httpupgrade" -> VlessTransport.HTTP_UPGRADE
        "xhttp" -> VlessTransport.XHTTP
        else -> null
    }

    private fun isTruthy(value: String): Boolean =
        value.equals("true", ignoreCase = true) || value == "1" || value.equals("yes", ignoreCase = true)

    private fun decodeDescription(value: String): String? = decodeBase64(value)?.takeUnless(String::containsControlCharacters)
}
