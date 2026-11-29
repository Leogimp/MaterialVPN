package com.materialvpn.platform

import com.materialvpn.core.domain.model.ImportRequest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FakeConfigImportSourceTest {
    private val document = ImportDocument("content://docs.example.invalid/document/1")

    @Test
    fun recordsReadsAndReturnsScriptedResults() =
        runTest {
            val fake =
                FakeConfigImportSource(
                    documentResult = ConfigImportResult.Parsed(ImportRequest.ProfileLink("ss://x")),
                    clipboardResult = ConfigImportResult.ReadFailed(ImportReadFailure.CLIPBOARD_UNAVAILABLE),
                )

            assertEquals(
                ConfigImportResult.Parsed(ImportRequest.ProfileLink("ss://x")),
                fake.importDocument(document),
            )
            assertEquals(
                ConfigImportResult.ReadFailed(ImportReadFailure.CLIPBOARD_UNAVAILABLE),
                fake.importClipboard(),
            )

            assertEquals(listOf(document), fake.documentCalls)
            assertEquals(1, fake.clipboardCallCount)
        }

    @Test
    fun canThrowScriptedReadErrors() =
        runTest {
            val fake = FakeConfigImportSource().apply { documentError = IllegalStateException("read failed") }

            val thrown = runCatching { fake.importDocument(document) }.exceptionOrNull()

            assertEquals(IllegalStateException::class, thrown!!::class)
            assertEquals(listOf(document), fake.documentCalls)
        }

    @Test
    fun resetClearsRecordedState() =
        runTest {
            val fake = FakeConfigImportSource()

            fake.importDocument(document)
            fake.importClipboard()
            fake.reset()

            assertEquals(0, fake.documentCalls.size)
            assertEquals(0, fake.clipboardCallCount)
        }
}
