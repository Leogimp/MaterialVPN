package com.materialvpn.core.domain.parser.internal

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.TreeMap

internal data class HostAndPort(val host: String, val port: Int)

internal fun String.containsControlCharacters(): Boolean = any { character ->
    character.isISOControl() || Character.isSurrogate(character)
}

/** Decodes percent escapes without treating '+' as a space. */
internal fun percentDecode(value: String): String? {
    if (value.containsControlCharacters()) return null

    val bytes = ByteArrayOutputStream(value.length)
    var index = 0
    while (index < value.length) {
        val character = value[index]
        if (character == '%') {
            if (index + 2 >= value.length) return null
            val high = value[index + 1].digitToIntOrNull(16) ?: return null
            val low = value[index + 2].digitToIntOrNull(16) ?: return null
            bytes.write((high shl 4) or low)
            index += 3
        } else {
            val encoded = character.toString().toByteArray(Charsets.UTF_8)
            bytes.write(encoded, 0, encoded.size)
            index += 1
        }
    }

    return try {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
            .takeUnless(String::containsControlCharacters)
    } catch (_: CharacterCodingException) {
        null
    }
}

/** Last value wins, matching the desktop parser's case-insensitive dictionary. */
internal fun parseQuery(query: String): Map<String, String>? {
    val result = TreeMap<String, String>(java.lang.String.CASE_INSENSITIVE_ORDER)
    if (query.isEmpty()) return result

    for (part in query.split('&')) {
        if (part.isEmpty()) continue
        val separator = part.indexOf('=')
        val rawKey = if (separator < 0) part else part.substring(0, separator)
        val rawValue = if (separator < 0) "" else part.substring(separator + 1)
        val key = percentDecode(rawKey) ?: return null
        val value = percentDecode(rawValue) ?: return null
        if (key.isEmpty()) return null
        result[key] = value
    }
    return result
}

internal fun parseHostAndPort(value: String, defaultPort: Int? = null): HostAndPort? {
    if (value.isEmpty() || value.containsControlCharacters()) return null

    val host: String
    val rawPort: String?
    if (value.startsWith('[')) {
        val closingBracket = value.indexOf(']')
        if (closingBracket <= 1) return null
        host = value.substring(1, closingBracket)
        if (!isValidIpv6(host)) return null

        val remainder = value.substring(closingBracket + 1)
        if (remainder.isEmpty()) {
            rawPort = null
        } else {
            if (!remainder.startsWith(':') || remainder.length == 1) return null
            rawPort = remainder.substring(1)
        }
    } else {
        val firstColon = value.indexOf(':')
        if (firstColon >= 0 && value.indexOf(':', firstColon + 1) >= 0) return null
        if (firstColon < 0) {
            host = value
            rawPort = null
        } else {
            host = value.substring(0, firstColon)
            if (firstColon == value.lastIndex) return null
            rawPort = value.substring(firstColon + 1)
        }
    }

    if (!isValidHost(host)) return null
    val port = when {
        rawPort == null -> defaultPort ?: return null
        rawPort.isEmpty() || rawPort.any { it !in '0'..'9' } -> return null
        else -> rawPort.toIntOrNull() ?: return null
    }
    if (port !in 1..65535) return null
    return HostAndPort(host, port)
}

internal fun isValidHost(host: String): Boolean {
    if (host.isEmpty() || host.length > 253 || host.containsControlCharacters()) return false
    if (host.contains(':')) return isValidIpv6(host)

    val candidate = host.removeSuffix(".")
    if (candidate.isEmpty()) return false
    if (isValidIpv4(candidate)) return true
    if (candidate.all { it.isDigit() || it == '.' }) return false

    return candidate.split('.').all { label ->
        label.isNotEmpty() &&
            label.length <= 63 &&
            label.first().isAsciiLetterOrDigit() &&
            label.last().isAsciiLetterOrDigit() &&
            label.all(Char::isAsciiLetterOrDigitOrHyphen)
    }
}

internal fun isIpLiteral(host: String): Boolean = isValidIpv4(host) || isValidIpv6(host)

internal fun isValidIpv6(host: String): Boolean {
    if (host.isEmpty() || host.contains('%')) return false
    if (host.contains('.')) {
        val lastColon = host.lastIndexOf(':')
        if (lastColon < 0 || !isValidIpv4(host.substring(lastColon + 1))) return false
        val expanded = host.substring(0, lastColon + 1) + "0:0"
        return isValidIpv6Groups(expanded)
    }
    return isValidIpv6Groups(host)
}

private fun isValidIpv6Groups(address: String): Boolean {
    if (address.isEmpty()) return false
    val compressionIndex = address.indexOf("::")
    val hasCompression = compressionIndex >= 0
    if (hasCompression && address.indexOf("::", compressionIndex + 2) >= 0) return false

    val left = if (hasCompression) address.substring(0, compressionIndex) else address
    val right = if (hasCompression) address.substring(compressionIndex + 2) else ""
    val leftGroups = ipv6Groups(left)
    val rightGroups = ipv6Groups(right)
    if (leftGroups == null || rightGroups == null) return false

    val groupCount = leftGroups.size + rightGroups.size
    return if (hasCompression) groupCount < 8 else groupCount == 8
}

private fun ipv6Groups(value: String): List<String>? {
    if (value.isEmpty()) return emptyList()
    val groups = value.split(':')
    if (groups.any { it.isEmpty() || it.length !in 1..4 || !it.all(Char::isHexDigit) }) return null
    return groups
}

private fun isValidIpv4(value: String): Boolean {
    val parts = value.split('.')
    if (parts.size != 4) return false
    return parts.all { part ->
        part.isNotEmpty() &&
            part.length <= 3 &&
            part.all { it in '0'..'9' } &&
            part.toIntOrNull()?.let { it in 0..255 } == true
    }
}

private fun Char.isAsciiLetterOrDigit(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

private fun Char.isAsciiLetterOrDigitOrHyphen(): Boolean = isAsciiLetterOrDigit() || this == '-'

private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
