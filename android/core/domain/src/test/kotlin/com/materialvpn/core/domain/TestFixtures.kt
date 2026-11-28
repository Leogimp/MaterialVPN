package com.materialvpn.core.domain

import com.materialvpn.core.domain.model.VlessParseResult
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.parser.VlessParser
import java.util.Base64

internal const val TEST_UUID = "11111111-2222-3333-4444-555555555555"

internal const val REALITY_LINK =
    "vless://11111111-2222-3333-4444-555555555555@203.0.113.1:443?encryption=none&fp=chrome&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=&security=reality&sid=0123456789abcdef&sni=example.com&spx=%2Fabc&support-x25519mlkem768=true&type=tcp#VLESS%20REALITY-CLIENT-TEST?serverDescription=VkxFU1MgUkVBTElUWQ=="

internal const val SAMPLE_SS_LINK =
    "ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206TURFeU16UTFOamM0T1dGaVkyUmxaakF4TWpNME5UWTNPRGxoWW1Oa1pXWT06Wm1Wa1kySmhPVGczTmpVME16SXhNR1psWkdOaVlUazROelkxTkRNeU1UQT0=@203.0.113.10:8443#ss-node"

internal const val SIMPLE_SS_LINK =
    "ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206dGVzdHBhc3M=@1.2.3.4:443#b64ss"

internal fun parseProfile(link: String): VlessProfile = (VlessParser.parse(link) as VlessParseResult.Success).profile

internal fun base64(value: String): String = Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))

internal fun base64Url(value: String): String = base64(value).trimEnd('=').replace('+', '-').replace('/', '_')
