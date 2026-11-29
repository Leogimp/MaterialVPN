package com.materialvpn.platform

import com.materialvpn.core.domain.model.ImportRequest

/**
 * Reasons a platform read can fail before domain input parsing runs. Values are
 * structured and redacted on purpose: they never carry URIs, content, or exception text.
 */
enum class ImportReadFailure {
    TOO_LARGE,
    UNREADABLE,
    CLIPBOARD_UNAVAILABLE,
}

/**
 * Result of a platform import read. Parsed values carry the domain `ImportRequest`
 * produced by `ImportInputParser`, so parse failures stay domain failures and read
 * failures stay redacted read failures.
 */
sealed interface ConfigImportResult {
    data class Parsed(
        val request: ImportRequest,
    ) : ConfigImportResult

    data class ReadFailed(
        val failure: ImportReadFailure,
    ) : ConfigImportResult
}

/**
 * Opaque reference to a Storage Access Framework document picked through
 * `ActivityResultContracts.OpenDocument`. `uri` is the string form of the content
 * URI, kept so the port stays testable on the JVM without Android runtime stubs.
 */
@JvmInline
value class ImportDocument(
    val uri: String,
)

/**
 * Low-level import reads for the Add Config screen. Reads are size-bounded and
 * structured; first-supported-line extraction is delegated to the domain parser,
 * the clipboard is read only through the explicit clipboard API, and the caller
 * owns all `ActivityResultLauncher` orchestration plus the confirmation step.
 */
interface ConfigImportSource {
    /** Reads the picked SAF document and parses it in `ImportTextMode.FILE`. */
    suspend fun importDocument(document: ImportDocument): ConfigImportResult

    /**
     * Reads the primary clipboard text in `ImportTextMode.CLIPBOARD`. Callers must
     * invoke this only after the user pressed the clipboard import control.
     */
    suspend fun importClipboard(): ConfigImportResult
}
