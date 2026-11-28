package com.materialvpn.core.domain.subscription

import com.materialvpn.core.domain.model.ProxyKind
import com.materialvpn.core.domain.model.VlessProfile
import com.materialvpn.core.domain.model.VlessTransport
import com.materialvpn.core.domain.parseProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ProfileDeduplicatorTest {
    private val vless =
        VlessProfile(
            uuid = UUID.fromString("11111111-2222-3333-4444-555555555555"),
            host = "example.com",
            port = 443,
            sni = "example.com",
            name = "first",
        )

    private val shadowsocks =
        VlessProfile(
            kind = ProxyKind.SHADOWSOCKS,
            host = "example.com",
            port = 8388,
            ssMethod = "aes-256-gcm",
            ssPassword = "password",
            name = "first",
        )

    @Test
    fun sameShadowsocksLinkProducesStableIdentity() {
        val first =
            parseProfile(
                "ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206dGVzdHBhc3M=@1.2.3.4:443#dup",
            )
        val second =
            parseProfile(
                "ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206dGVzdHBhc3M=@1.2.3.4:443#dup",
            )
        assertEquals(first, second)
        assertTrue(ProfileDeduplicator.areDuplicates(first, second))
    }

    @Test
    fun vlessIdentityIgnoresNameAndTransport() {
        val duplicate = vless.copy(name = "second", transport = VlessTransport.WS, path = "/ws")
        assertEquals(listOf(vless), ProfileDeduplicator.deduplicate(listOf(vless, duplicate)))
    }

    @Test
    fun vlessSniAndHostUseDesktopCaseSensitiveComparison() {
        assertTrue(ProfileDeduplicator.areDuplicates(vless, vless.copy()))
        assertFalse(ProfileDeduplicator.areDuplicates(vless, vless.copy(sni = "EXAMPLE.COM")))
        assertFalse(ProfileDeduplicator.areDuplicates(vless, vless.copy(host = "EXAMPLE.COM")))
    }

    @Test
    fun shadowsocksHostMethodAndSniAreCaseInsensitive() {
        val first = shadowsocks.copy(shadowTlsPort = 443, shadowTlsSni = "TLS.EXAMPLE.COM")
        val second =
            shadowsocks.copy(
                host = "EXAMPLE.COM",
                ssMethod = "AES-256-GCM",
                shadowTlsPort = 443,
                shadowTlsSni = "tls.example.com",
            )
        assertTrue(ProfileDeduplicator.areDuplicates(first, second))
    }

    @Test
    fun shadowsocksPasswordIsCaseSensitive() {
        assertFalse(ProfileDeduplicator.areDuplicates(shadowsocks, shadowsocks.copy(ssPassword = "Password")))
        assertFalse(ProfileDeduplicator.areDuplicates(shadowsocks, shadowsocks.copy(ssPassword = "other")))
    }

    @Test
    fun shadowsocksNullAndEmptyShadowTlsStringsMatch() {
        assertTrue(
            ProfileDeduplicator.areDuplicates(
                shadowsocks,
                shadowsocks.copy(shadowTlsPassword = "", shadowTlsSni = ""),
            ),
        )
    }

    @Test
    fun everyShadowTlsFieldParticipatesInIdentity() {
        val base =
            shadowsocks.copy(
                shadowTlsPort = 443,
                shadowTlsPassword = "secret",
                shadowTlsSni = "example.com",
                shadowTlsVersion = 3,
            )
        val variants =
            listOf(
                base.copy(shadowTlsPort = 8443),
                base.copy(shadowTlsPassword = "other"),
                base.copy(shadowTlsSni = "other.example.com"),
                base.copy(shadowTlsVersion = 2),
            )
        for (variant in variants) {
            assertFalse(ProfileDeduplicator.areDuplicates(base, variant))
        }
        assertEquals(5, ProfileDeduplicator.deduplicate(listOf(base) + variants).size)
    }

    @Test
    fun differentKindsNeverDeduplicate() {
        assertFalse(ProfileDeduplicator.areDuplicates(vless, shadowsocks))
    }

    @Test
    fun mergeKeepsExistingProfileFirst() {
        val incoming = vless.copy(name = "incoming")
        val merged = ProfileDeduplicator.merge(listOf(vless), listOf(incoming, shadowsocks))
        assertEquals(2, merged.size)
        assertSame(vless, merged[0])
        assertSame(shadowsocks, merged[1])
    }
}
