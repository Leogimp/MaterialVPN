package com.materialvpn.core.domain.parser.internal

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Base64

private val base64Pattern = Regex("^[A-Za-z0-9+/_-]*={0,2}$")

/** Strictly decodes standard or URL-safe Base64, including omitted padding. */
internal fun decodeBase64(value: String): String? {
    val compact = value.filterNot(Char::isWhitespace)
    if (!base64Pattern.matches(compact)) return null
    if (compact.length % 4 == 1) return null
    if (compact.contains('=') && compact.length % 4 != 0) return null

    val normalized = compact.replace('-', '+').replace('_', '/')
    return try {
        val bytes = Base64.getDecoder().decode(normalized)
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: CharacterCodingException) {
        null
    }
}

