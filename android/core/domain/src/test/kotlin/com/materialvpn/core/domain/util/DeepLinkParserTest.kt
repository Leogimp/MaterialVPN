package com.materialvpn.core.domain.util

import com.materialvpn.core.domain.model.AddSubDeepLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeepLinkParserTest {
    @Test
    fun parsesEncodedSubscriptionUrl() {
        val raw = "materialvpn://add-sub?url=https%3A%2F%2Fsub.example.com%2Flist%3Ftoken%3Dabc"
        assertEquals(
            AddSubDeepLink("https://sub.example.com/list?token=abc"),
            DeepLinkParser.parse(raw),
        )
    }

    @Test
    fun parsesUrlAndName() {
        val raw = "materialvpn://add-sub?url=http%3A%2F%2Fhost%3A2096%2Fs%2Fsub&name=My%20Sub"
        assertEquals(
            AddSubDeepLink("http://host:2096/s/sub", "My Sub"),
            DeepLinkParser.parse(raw),
        )
    }

    @Test
    fun parsesPlainUnencodedUrl() {
        assertEquals(
            AddSubDeepLink("https://sub.example.com/list"),
            DeepLinkParser.parse("materialvpn://add-sub?url=https://sub.example.com/list"),
        )
    }

    @Test
    fun rejectsWrongScheme() {
        assertNull(DeepLinkParser.parse("v2rayng://install-sub?url=https://sub.example.com"))
        assertNull(DeepLinkParser.parse("https://sub.example.com/list"))
        assertNull(DeepLinkParser.parse("not a link"))
        assertNull(DeepLinkParser.parse(""))
        assertNull(DeepLinkParser.parse(null))
    }

    @Test
    fun rejectsWrongHost() {
        assertNull(DeepLinkParser.parse("materialvpn://import?url=https://sub.example.com"))
        assertNull(DeepLinkParser.parse("materialvpn://add-sub"))
    }

    @Test
    fun rejectsNonHttpUrls() {
        assertNull(DeepLinkParser.parse("materialvpn://add-sub?url=vless://uuid@host:443"))
        assertNull(DeepLinkParser.parse("materialvpn://add-sub?url=ftp://sub.example.com"))
        assertNull(DeepLinkParser.parse("materialvpn://add-sub?url="))
        assertNull(DeepLinkParser.parse("materialvpn://add-sub?name=only"))
    }
}
