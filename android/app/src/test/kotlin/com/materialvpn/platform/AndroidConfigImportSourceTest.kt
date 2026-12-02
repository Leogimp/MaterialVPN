package com.materialvpn.platform

import com.materialvpn.core.domain.model.ImportFailure
import com.materialvpn.core.domain.model.ImportRequest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

/** Fixture link from `shared/fixtures/frontend/manual_links.txt`; documentation-only values. */
private const val FIXTURE_VLESS_LINK =
    "vless://11111111-2222-3333-4444-555555555555@192.0.2.10:443?encryption=none" +
        "&security=reality&sni=example.com&fp=chrome" +
        "&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=&sid=0123456789abcdef" +
        "&type=tcp#Demo%20VLESS"

private const val FIXTURE_SS_LINK = "ss://MjAyMi1ibGFrZTMtYWVzLTI1Ni1nY206dGVzdHBhc3M=@1.2.3.4:443#b64ss"

private const val FIXTURE_SUBSCRIPTION_URL = "https://subscriptions.example.invalid/list?token=fake-token"

private class StubDocumentStreams(
    private val declaredSize: Long? = null,
    private val stream: InputStream? = null,
    private val openError: Exception? = null,
) : DocumentStreams {
    val opened = mutableListOf<ImportDocument>()
    val sizeQueried = mutableListOf<ImportDocument>()

    override fun querySize(document: ImportDocument): Long? {
        sizeQueried += document
        return declaredSize
    }

    override fun open(document: ImportDocument): InputStream? {
        opened += document
        openError?.let { throw it }
        return stream
    }
}

private fun streamOf(content: String): InputStream = ByteArrayInputStream(content.toByteArray(Charsets.UTF_8))

private fun streamOf(content: ByteArray): InputStream = ByteArrayInputStream(content)

class AndroidConfigImportSourceTest {
    private val document = ImportDocument("content://docs.example.invalid/document/1")

    @Test
    fun documentParsesFirstSupportedLineThroughDomainParser() =
        runTest {
            val streams = StubDocumentStreams(stream = streamOf("# comment\nplain text\n\n$FIXTURE_SS_LINK\n"))
            val source = AndroidConfigImportSource(streams, { null })

            val result = source.importDocument(document)

            assertEquals(
                ConfigImportResult.Parsed(ImportRequest.ProfileLink(FIXTURE_SS_LINK)),
                result,
            )
            assertEquals(listOf(document), streams.opened)
        }

    @Test
    fun documentAcceptsFixtureVlessLinkAfterJunkLines() =
        runTest {
            val streams =
                StubDocumentStreams(
                    stream = streamOf("# My configs\n\nunrelated text\n$FIXTURE_VLESS_LINK\n"),
                )
            val source = AndroidConfigImportSource(streams, { null })

            val result = source.importDocument(document)

            assertEquals(
                ConfigImportResult.Parsed(ImportRequest.ProfileLink(FIXTURE_VLESS_LINK)),
                result,
            )
        }

    @Test
    fun documentStripsByteOrderMarkBeforePrefixCheck() =
        runTest {
            val streams = StubDocumentStreams(stream = streamOf("\uFEFF# note\n$FIXTURE_SS_LINK"))
            val source = AndroidConfigImportSource(streams, { null })

            val result = source.importDocument(document)

            assertEquals(
                ConfigImportResult.Parsed(ImportRequest.ProfileLink(FIXTURE_SS_LINK)),
                result,
            )
        }

    @Test
    fun documentWithoutSupportedLineReturnsDomainFailure() =
        runTest {
            val streams = StubDocumentStreams(stream = streamOf("random notes\nmore notes"))
            val source = AndroidConfigImportSource(streams, { null })

            val result = source.importDocument(document)

            assertEquals(
                ConfigImportResult.Parsed(ImportRequest.Invalid(ImportFailure.UNSUPPORTED_SCHEME)),
                result,
            )
        }

    @Test
    fun documentAboveDeclaredBoundRejectsWithoutOpening() =
        runTest {
            val streams =
                StubDocumentStreams(
                    declaredSize = AndroidConfigImportSource.MAX_DOCUMENT_BYTES + 1,
                    openError = IllegalStateException("open must not be called"),
                )
            val source = AndroidConfigImportSource(streams, { null })

            val result = source.importDocument(document)

            assertEquals(ConfigImportResult.ReadFailed(ImportReadFailure.TOO_LARGE), result)
            assertTrue(streams.sizeQueried.contains(document))
            assertTrue(streams.opened.isEmpty())
        }

    @Test
    fun documentLargerThanBoundWhileStreamingRejectsTooLarge() =
        runTest {
            val oversized = ByteArray((AndroidConfigImportSource.MAX_DOCUMENT_BYTES + 1).toInt()) { 'a'.code.toByte() }
            val streams = StubDocumentStreams(stream = streamOf(oversized))
            val source = AndroidConfigImportSource(streams, { null })

            val result = source.importDocument(document)

            assertEquals(ConfigImportResult.ReadFailed(ImportReadFailure.TOO_LARGE), result)
        }

    @Test
    fun documentAtExactBoundStillParses() =
        runTest {
            val link = "$FIXTURE_SS_LINK\n".toByteArray(Charsets.UTF_8)
            val bounded = ByteArray(AndroidConfigImportSource.MAX_DOCUMENT_BYTES.toInt()) { 'a'.code.toByte() }
            link.copyInto(bounded)
            val streams = StubDocumentStreams(stream = streamOf(bounded))
            val source = AndroidConfigImportSource(streams, { null })

            val result = source.importDocument(document)

            assertEquals(
                ConfigImportResult.Parsed(ImportRequest.ProfileLink(FIXTURE_SS_LINK)),
                result,
            )
        }

    @Test
    fun documentWithUnknownNegativeDeclaredSizeFallsBackToStreaming() =
        runTest {
            val streams = StubDocumentStreams(declaredSize = -1L, stream = streamOf(FIXTURE_SS_LINK))
            val source = AndroidConfigImportSource(streams, { null })

            val result = source.importDocument(document)

            assertEquals(
                ConfigImportResult.Parsed(ImportRequest.ProfileLink(FIXTURE_SS_LINK)),
                result,
            )
        }

    @Test
    fun documentProviderReturningNullFailsUnreadable() =
        runTest {
            val streams = StubDocumentStreams(stream = null)
            val source = AndroidConfigImportSource(streams, { null })

            val result = source.importDocument(document)

            assertEquals(ConfigImportResult.ReadFailed(ImportReadFailure.UNREADABLE), result)
        }

    @Test
    fun documentProviderThrowingFailsUnreadableWithoutLeakingDetails() =
        runTest {
            val streams = StubDocumentStreams(openError = IOException("provider details"))
            val source = AndroidConfigImportSource(streams, { null })

            val result = source.importDocument(document)

            assertEquals(ConfigImportResult.ReadFailed(ImportReadFailure.UNREADABLE), result)
        }

    @Test
    fun clipboardParsesFirstSupportedLine() =
        runTest {
            val source =
                AndroidConfigImportSource(
                    StubDocumentStreams(),
                    { "\nnote: not a link\n$FIXTURE_SUBSCRIPTION_URL\n" },
                )

            val result = source.importClipboard()

            assertEquals(
                ConfigImportResult.Parsed(ImportRequest.SubscriptionUrl(FIXTURE_SUBSCRIPTION_URL)),
                result,
            )
        }

    @Test
    fun clipboardWithoutSupportedLineSurfacesDomainFailureNotRawText() =
        runTest {
            val source = AndroidConfigImportSource(StubDocumentStreams(), { "shopping list\nmilk, eggs" })

            val result = source.importClipboard()

            assertEquals(
                ConfigImportResult.Parsed(ImportRequest.Invalid(ImportFailure.UNSUPPORTED_SCHEME)),
                result,
            )
        }

    @Test
    fun clipboardWithNoTextFailsUnavailable() =
        runTest {
            val source = AndroidConfigImportSource(StubDocumentStreams(), { null })

            val result = source.importClipboard()

            assertEquals(ConfigImportResult.ReadFailed(ImportReadFailure.CLIPBOARD_UNAVAILABLE), result)
        }

    @Test
    fun clipboardWithBlankTextFailsUnavailable() =
        runTest {
            val source = AndroidConfigImportSource(StubDocumentStreams(), { "  \n  " })

            val result = source.importClipboard()

            assertEquals(ConfigImportResult.ReadFailed(ImportReadFailure.CLIPBOARD_UNAVAILABLE), result)
        }

    @Test
    fun clipboardReaderThrowingFailsUnavailable() =
        runTest {
            val source =
                AndroidConfigImportSource(
                    StubDocumentStreams(),
                    { throw IllegalStateException("clipboard hidden") },
                )

            val result = source.importClipboard()

            assertEquals(ConfigImportResult.ReadFailed(ImportReadFailure.CLIPBOARD_UNAVAILABLE), result)
        }
}
