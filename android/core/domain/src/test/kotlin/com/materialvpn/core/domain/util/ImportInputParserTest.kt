package com.materialvpn.core.domain.util

import com.materialvpn.core.domain.REALITY_LINK
import com.materialvpn.core.domain.SIMPLE_SS_LINK
import com.materialvpn.core.domain.model.ImportFailure
import com.materialvpn.core.domain.model.ImportRequest
import com.materialvpn.core.domain.model.ImportTextMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ImportInputParserTest {
    @Test
    fun manualAcceptsTrimmedVlessAndShadowsocksLinks() {
        assertEquals(
            ImportRequest.ProfileLink(REALITY_LINK),
            ImportInputParser.parse("  $REALITY_LINK\n", ImportTextMode.MANUAL),
        )
        assertEquals(
            ImportRequest.ProfileLink(SIMPLE_SS_LINK),
            ImportInputParser.parse("\t$SIMPLE_SS_LINK  ", ImportTextMode.MANUAL),
        )
    }

    @Test
    fun manualAcceptsSubscriptionUrlWithQueryToken() {
        val url = "https://subscriptions.example.invalid/list?token=fake-token&format=plain"
        assertEquals(
            ImportRequest.SubscriptionUrl(url),
            ImportInputParser.parse(" $url ", ImportTextMode.MANUAL),
        )
    }

    @Test
    fun manualRejectsMultipleValuesInsteadOfSilentlyChoosingOne() {
        assertInvalid(
            "$REALITY_LINK\nhttps://subscriptions.example.invalid/list",
            ImportTextMode.MANUAL,
            ImportFailure.INVALID_PROFILE_LINK,
        )
    }

    @Test
    fun blankInputHasItsOwnFailure() {
        for (mode in ImportTextMode.entries) {
            assertInvalid(" \n\t ", mode, ImportFailure.EMPTY_INPUT)
        }
    }

    @Test
    fun unsupportedSchemeIsDistinctFromMalformedSupportedInput() {
        assertInvalid("ftp://example.invalid/list", ImportTextMode.MANUAL, ImportFailure.UNSUPPORTED_SCHEME)
        assertInvalid("vless://", ImportTextMode.MANUAL, ImportFailure.INVALID_PROFILE_LINK)
        assertInvalid("ss://not-base64", ImportTextMode.MANUAL, ImportFailure.INVALID_PROFILE_LINK)
    }

    @Test
    fun subscriptionUrlsRequireHttpHostAndNoUserInfo() {
        val invalidUrls =
            listOf(
                "https:///missing-host",
                "https://user:password@example.invalid/list",
                "https://example.invalid:0/list",
                "https://example.invalid:65536/list",
                "https://example.invalid:not-a-port/list",
            )
        for (url in invalidUrls) {
            assertInvalid(url, ImportTextMode.MANUAL, ImportFailure.INVALID_SUBSCRIPTION_URL)
        }
    }

    @Test
    fun textModesSelectFirstSupportedLineAndTrimIt() {
        val input =
            """
            # exported profiles
            unsupported line
            vmess://not-supported
              $REALITY_LINK  
            $SIMPLE_SS_LINK
            https://subscriptions.example.invalid/later
            """.trimIndent()

        for (mode in listOf(ImportTextMode.FILE, ImportTextMode.CLIPBOARD, ImportTextMode.QR)) {
            assertEquals(ImportRequest.ProfileLink(REALITY_LINK), ImportInputParser.parse(input, mode))
        }
    }

    @Test
    fun textModesDoNotSkipFirstSupportedLineWhenItIsMalformed() {
        val input = "vless://broken\n$REALITY_LINK"
        assertEquals(
            ImportRequest.Invalid(ImportFailure.INVALID_PROFILE_LINK),
            ImportInputParser.parse(input, ImportTextMode.FILE),
        )
    }

    @Test
    fun textModesCanSelectSubscriptionBeforeProfile() {
        val url = "http://example.invalid:8080/sub?token=abc"
        val input = "comment\n$url\n$REALITY_LINK"
        assertEquals(
            ImportRequest.SubscriptionUrl(url),
            ImportInputParser.parse(input, ImportTextMode.CLIPBOARD),
        )
    }

    @Test
    fun textModesWithoutSupportedLineReportUnsupportedScheme() {
        val input = "# comment\nvmess://example\nplain text"
        for (mode in listOf(ImportTextMode.FILE, ImportTextMode.CLIPBOARD, ImportTextMode.QR)) {
            assertInvalid(input, mode, ImportFailure.UNSUPPORTED_SCHEME)
        }
    }

    @Test
    fun supportedPrefixesAreCaseInsensitive() {
        val upperVless = REALITY_LINK.replaceFirst("vless://", "VLESS://")
        val upperUrl = "HTTPS://example.invalid/sub?token=abc"
        assertEquals(
            ImportRequest.ProfileLink(upperVless),
            ImportInputParser.parse(upperVless, ImportTextMode.MANUAL),
        )
        assertEquals(
            ImportRequest.SubscriptionUrl(upperUrl),
            ImportInputParser.parse(upperUrl, ImportTextMode.QR),
        )
    }

    private fun assertInvalid(
        input: String,
        mode: ImportTextMode,
        failure: ImportFailure,
    ) {
        assertEquals(ImportRequest.Invalid(failure), ImportInputParser.parse(input, mode))
    }
}
