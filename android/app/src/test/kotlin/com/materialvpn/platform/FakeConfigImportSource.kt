package com.materialvpn.platform

/**
 * Scripted [ConfigImportSource] for Add Config ViewModel and platform tests.
 * It records reads, returns configured results, never touches Android APIs, and
 * keeps imported content only inside the values the caller configures.
 */
class FakeConfigImportSource(
    var documentResult: ConfigImportResult = ConfigImportResult.ReadFailed(ImportReadFailure.UNREADABLE),
    var clipboardResult: ConfigImportResult = ConfigImportResult.ReadFailed(ImportReadFailure.CLIPBOARD_UNAVAILABLE),
) : ConfigImportSource {
    val documentCalls = mutableListOf<ImportDocument>()
    var clipboardCallCount = 0

    /** When set, the next document read throws instead of returning a result. */
    var documentError: Throwable? = null

    /** When set, the next clipboard read throws instead of returning a result. */
    var clipboardError: Throwable? = null

    override suspend fun importDocument(document: ImportDocument): ConfigImportResult {
        documentCalls += document
        documentError?.let { throw it }
        return documentResult
    }

    override suspend fun importClipboard(): ConfigImportResult {
        clipboardCallCount += 1
        clipboardError?.let { throw it }
        return clipboardResult
    }

    /** Clears recorded calls so each test starts from a known state. */
    fun reset() {
        documentCalls.clear()
        clipboardCallCount = 0
        documentError = null
        clipboardError = null
    }
}
